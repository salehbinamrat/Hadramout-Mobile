package com.hadramout.mobile.data

import android.database.sqlite.SQLiteConstraintException
import com.hadramout.mobile.core.router.*
import com.hadramout.mobile.data.local.RouterDao
import com.hadramout.mobile.data.local.RouterEntity
import com.hadramout.mobile.domain.*
import android.os.SystemClock
import java.util.UUID
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal enum class RouterWrite { SAVED, DUPLICATE_OR_INVALID, MISSING, VAULT_ERROR, STORAGE_ERROR, REMOVED }

internal class RouterRepository(private val dao: RouterDao, private val vault: CredentialVault, private val portalBackups: EncryptedPortalBackups, private val journal:PortalMutationJournal, private val client: SecureRouterClient = SecureRouterClient()) {
    private val mutex = Mutex()

    fun observe(network: String) = dao.observe(network).map { rows -> rows.map { it.record() } }

    suspend fun save(record: RouterRecord, edit: Boolean): RouterWrite = mutex.withLock {
        try {
            val network = record.networkId.toString()
            val id = record.id.toString()
            if (!edit) {
                dao.insert(RouterEntity(id, network, record.label, record.host, record.port))
            } else {
                val old = dao.find(network, id)?.record() ?: return@withLock RouterWrite.MISSING
                // Changing an endpoint requires explicit re-entry of its credentials. Remove old secret first.
                // If storage update fails afterward, metadata survives but credentials must be re-entered.
                if ((old.host != record.host || old.port != record.port) && vault.remove(old.endpoint()) != VaultWrite.REMOVED) {
                    return@withLock RouterWrite.VAULT_ERROR
                }
                if (dao.update(network, id, record.label, record.host, record.port) != 1) return@withLock RouterWrite.MISSING
            }
            RouterWrite.SAVED
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: SQLiteConstraintException) { RouterWrite.DUPLICATE_OR_INVALID }
        catch (_: Exception) { RouterWrite.STORAGE_ERROR }
    }

    suspend fun remove(record: RouterRecord): RouterWrite = mutex.withLock {
        try {
            val current = dao.find(record.networkId.toString(), record.id.toString())?.record() ?: return@withLock RouterWrite.MISSING
            if (current != record) return@withLock RouterWrite.MISSING
            if (vault.remove(current.endpoint()) != VaultWrite.REMOVED) return@withLock RouterWrite.VAULT_ERROR
            if (dao.delete(current.networkId.toString(), current.id.toString()) == 1) RouterWrite.REMOVED else RouterWrite.MISSING
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { RouterWrite.STORAGE_ERROR }
    }

    suspend fun check(record: RouterRecord, username: String, password: String, remember: Boolean): RouterProbe = mutex.withLock {
        try {
            val current = dao.find(record.networkId.toString(), record.id.toString())?.record()
            if (current != record) return@withLock RouterProbe.Failed(ProbeFailure.STALE)
            val credentials = if (username.isBlank() && password.isEmpty()) {
                when (val read = vault.load(record.endpoint())) {
                    is VaultRead.Found -> read.credentials
                    else -> return@withLock RouterProbe.Failed(ProbeFailure.CREDENTIALS)
                }
            } else try { RouterCredentials(username, password) } catch (_: IllegalArgumentException) {
                return@withLock RouterProbe.Failed(ProbeFailure.CREDENTIALS)
            }
            when (val result = client.read(record.endpoint(), credentials, ReadCommand.SYSTEM)) {
                is ConnectionResult.Failed -> RouterProbe.Failed(when (result.reason) {
                    ConnectionFailure.TLS -> ProbeFailure.TLS
                    ConnectionFailure.AUTHENTICATION -> ProbeFailure.AUTH
                    ConnectionFailure.TIMEOUT -> ProbeFailure.TIMEOUT
                    ConnectionFailure.LEGACY_UNSUPPORTED -> ProbeFailure.VERSION
                    else -> ProbeFailure.CONNECTION
                })
                is ConnectionResult.Hotspot, is ConnectionResult.Auxiliary -> RouterProbe.Failed(ProbeFailure.CONNECTION)
                is ConnectionResult.Read -> {
                    val rows = (result.result as? ReadResult.Success)?.rows ?: return@withLock RouterProbe.Failed(ProbeFailure.CONNECTION)
                    val version = rows.singleOrNull()?.get("version") ?: return@withLock RouterProbe.Failed(ProbeFailure.CONNECTION)
                    val family = com.hadramout.mobile.core.RouterOsVersion.classify(version)
                    if (family != com.hadramout.mobile.core.RouterOsFamily.MODERN_V6 && family != com.hadramout.mobile.core.RouterOsFamily.V7) return@withLock RouterProbe.Failed(ProbeFailure.VERSION)
                    val saved = !remember || vault.save(record.endpoint(), credentials) == VaultWrite.SAVED
                    RouterProbe.Verified(version, saved)
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { RouterProbe.Failed(ProbeFailure.CONNECTION) }
    }

    /** Explicit, read-only refresh. Each section is independent; failed reads never become empty lists. */
    suspend fun monitor(record: RouterRecord): MonitoringResult = mutex.withLock {
        try {
            if (dao.find(record.networkId.toString(), record.id.toString())?.record() != record)
                return@withLock MonitoringResult.Failed(ProbeFailure.STALE)
            val credentials = (vault.load(record.endpoint()) as? VaultRead.Found)?.credentials
                ?: return@withLock MonitoringResult.Failed(ProbeFailure.CREDENTIALS)
            suspend fun read(command: ReadCommand): List<Map<String, String>>? {
                val answer = client.read(record.endpoint(), credentials, command) as? ConnectionResult.Read
                return (answer?.result as? ReadResult.Success)?.rows
            }
            val system = read(ReadCommand.SYSTEM)?.singleOrNull()?.let(MonitorParser::resources)
                ?: return@withLock MonitoringResult.Failed(ProbeFailure.CONNECTION)
            val family = com.hadramout.mobile.core.RouterOsVersion.classify(system.version)
            if (family != com.hadramout.mobile.core.RouterOsFamily.MODERN_V6 && family != com.hadramout.mobile.core.RouterOsFamily.V7)
                return@withLock MonitoringResult.Failed(ProbeFailure.VERSION)
            val temperatures = read(ReadCommand.HEALTH)?.let(MonitorParser::temperatures)
            val ports = read(ReadCommand.INTERFACE_STATS)?.let(MonitorParser::ports)
            val countersAt = SystemClock.elapsedRealtime()
            val users = read(ReadCommand.HOTSPOT_USERS)?.let(MonitorParser::users)
            val active = read(ReadCommand.HOTSPOT_ACTIVE)?.size
            MonitoringResult.Ready(MonitoringSnapshot(record, System.currentTimeMillis(), system,
                temperatures?.let { Section.Data(it) } ?: Section.Unavailable,
                ports?.let { Section.Data(it) } ?: Section.Unavailable, countersAt,
                users?.let { Section.Data(it) } ?: Section.Unavailable,
                active?.let { Section.Data(it) } ?: Section.Unavailable))
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { MonitoringResult.Failed(ProbeFailure.CONNECTION) }
    }

    suspend fun hotspot(record: RouterRecord, action: HotspotAction): HotspotOutcome = mutex.withLock {
        try {
            if (dao.find(record.networkId.toString(), record.id.toString())?.record() != record) return@withLock HotspotOutcome.Stale
            val credentials = (vault.load(record.endpoint()) as? VaultRead.Found)?.credentials ?: return@withLock HotspotOutcome.Unavailable
            when (val result = client.hotspot(record.endpoint(), credentials, action)) {
                is ConnectionResult.Hotspot -> result.result
                else -> if (action == HotspotAction.ListAll) HotspotOutcome.Unavailable else HotspotOutcome.Unknown
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { if (action == HotspotAction.ListAll) HotspotOutcome.Unavailable else HotspotOutcome.Unknown }
    }

    suspend fun catalog(record: RouterRecord, kind: CatalogKind): CatalogResult = mutex.withLock {
        try {
            if (dao.find(record.networkId.toString(), record.id.toString())?.record() != record) return@withLock CatalogResult.Unavailable
            val credentials = (vault.load(record.endpoint()) as? VaultRead.Found)?.credentials ?: return@withLock CatalogResult.Unavailable
            RouterCatalog { command ->
                val answer = client.read(record.endpoint(), credentials, command) as? ConnectionResult.Read
                (answer?.result as? ReadResult.Success)?.rows
            }.load(kind)
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { CatalogResult.Unavailable }
    }

    suspend fun auxiliary(record: RouterRecord, action: AuxiliaryAction): AuxiliaryOutcome = mutex.withLock {
        try {
            if (dao.find(record.networkId.toString(),record.id.toString())?.record()!=record) return@withLock AuxiliaryOutcome.Stale
            val scoped=portalBackups.scoped(record.endpoint())
            if(action is AuxiliaryAction.InspectJournal || action is AuxiliaryAction.ReviewJournal) {
                val path=when(action) {
                    is AuxiliaryAction.InspectJournal -> action.path
                    is AuxiliaryAction.ReviewJournal -> action.path
                    else -> error("invalid journal action")
                }
                if(!PortalMutationJournal.pathValid(path)) return@withLock AuxiliaryOutcome.Invalid
                val key=PortalMutationJournal.key(record.endpoint(),path)
                return@withLock kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    if(action is AuxiliaryAction.ReviewJournal && !journal.review(key,action.id)) return@withContext AuxiliaryOutcome.JournalFailed
                    when(val read=journal.inspect(key)) {
                        JournalRead.Missing -> AuxiliaryOutcome.JournalStatus(path,null)
                        JournalRead.Failed -> AuxiliaryOutcome.JournalFailed
                        is JournalRead.Present -> AuxiliaryOutcome.JournalStatus(path,read.entry)
                    }
                }
            }
            if(action is AuxiliaryAction.FindBackups) return@withLock kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { PortalRecovery.find(scoped,action.path) }
            if(action is AuxiliaryAction.ListBackups) return@withLock if(AuxiliaryValidation.file(action.row)) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { AuxiliaryOutcome.Backups(scoped.list(action.row.title)) } else AuxiliaryOutcome.Invalid
            if(action is AuxiliaryAction.BinaryPreflight) {
                if(!PortalBinaryPolicy.eligible(action.path,action.payload.intent.size)) return@withLock AuxiliaryOutcome.Invalid
                val key=PortalMutationJournal.key(record.endpoint(),action.path)
                when(val state=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){journal.inspect(key)}) {
                    JournalRead.Failed -> return@withLock AuxiliaryOutcome.JournalFailed
                    is JournalRead.Present -> if(PortalMutationJournal.blocked(state.entry))
                        return@withLock AuxiliaryOutcome.JournalBlocked(action.path,state.entry)
                    JournalRead.Missing -> Unit
                }
            }
            val credentials=(vault.load(record.endpoint()) as? VaultRead.Found)?.credentials ?: return@withLock AuxiliaryOutcome.Unavailable
            if(action is AuxiliaryAction.ReconcileBinary) {
                if(!PortalBinaryPolicy.path(action.path) || !AuxiliaryValidation.backupId(action.id) ||
                    action.port !in 1..65535 || !SftpPolicy.validPin(action.pin)) return@withLock AuxiliaryOutcome.Invalid
                val key=PortalMutationJournal.key(record.endpoint(),action.path)
                suspend fun recorded()=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){journal.inspect(key)}
                val entry=when(val state=recorded()) {
                    JournalRead.Failed -> return@withLock AuxiliaryOutcome.JournalFailed
                    JournalRead.Missing -> return@withLock AuxiliaryOutcome.Stale
                    is JournalRead.Present -> state.entry
                }
                if(entry.id!=action.id) return@withLock AuxiliaryOutcome.Stale
                return@withLock PortalBinaryReconciliation.inspect(action.path,entry,read={command ->
                    val answer=client.read(record.endpoint(),credentials,command) as? ConnectionResult.Read
                    (answer?.result as? ReadResult.Success)?.rows
                },download={row ->
                    PinnedSftpClient.read(record.endpoint(),credentials,row,action.port,action.pin)
                },current={recorded()==JournalRead.Present(entry)})
            }
            if(action is AuxiliaryAction.SftpDownload) {
                if(!SftpPolicy.eligible(action.row,action.port,action.pin)) return@withLock AuxiliaryOutcome.Invalid
                suspend fun current(): CatalogRow? {
                    val result=RouterCatalog { command ->
                        val answer=client.read(record.endpoint(),credentials,command) as? ConnectionResult.Read
                        (answer?.result as? ReadResult.Success)?.rows
                    }.load(CatalogKind.PORTAL) as? CatalogResult.Ready
                    return result?.rows?.singleOrNull { it.id==action.row.id && it.title==action.row.title }
                }
                if(current()!=action.row) return@withLock AuxiliaryOutcome.Stale
                val result=PinnedSftpClient.read(record.endpoint(),credentials,action.row,action.port,action.pin)
                if(result is AuxiliaryOutcome.Downloaded && current()!=action.row) return@withLock AuxiliaryOutcome.Stale
                return@withLock result
            }
            val mutation=action.portalMutation()
            if(mutation==null) {
                return@withLock when(val result=client.auxiliary(record.endpoint(),credentials,action,scoped)) {
                    is ConnectionResult.Auxiliary -> result.result
                    else -> AuxiliaryOutcome.Unknown
                }
            }
            val (path,operation)=mutation
            journal.guarded(record.endpoint(),path,operation) {
                when(val result=client.auxiliary(record.endpoint(),credentials,action,scoped)) {
                    is ConnectionResult.Auxiliary -> result.result
                    else -> AuxiliaryOutcome.Unknown
                }
            }
        } catch(cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch(_: Exception) { AuxiliaryOutcome.Unknown }
    }

    private fun RouterEntity.record() = RouterRecord(UUID.fromString(networkId), UUID.fromString(id), label, host, port)
    private fun RouterRecord.endpoint() = RouterEndpoint(networkId, id, host, port)
}

internal enum class ProbeFailure { STALE, CREDENTIALS, TLS, AUTH, TIMEOUT, VERSION, CONNECTION }
internal sealed interface RouterProbe {
    data class Verified(val version: String, val credentialsSaved: Boolean) : RouterProbe
    data class Failed(val reason: ProbeFailure) : RouterProbe
}

internal sealed interface MonitoringResult {
    data class Ready(val snapshot: MonitoringSnapshot) : MonitoringResult
    data class Failed(val reason: ProbeFailure) : MonitoringResult
}
