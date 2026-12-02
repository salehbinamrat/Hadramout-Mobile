package com.hadramout.mobile.data

import android.database.sqlite.SQLiteConstraintException
import com.hadramout.mobile.core.router.*
import com.hadramout.mobile.data.local.RouterDao
import com.hadramout.mobile.data.local.RouterEntity
import com.hadramout.mobile.domain.RouterRecord
import java.util.UUID
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal enum class RouterWrite { SAVED, DUPLICATE_OR_INVALID, MISSING, VAULT_ERROR, STORAGE_ERROR, REMOVED }

internal class RouterRepository(private val dao: RouterDao, private val vault: CredentialVault, private val client: SecureRouterClient = SecureRouterClient()) {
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

    private fun RouterEntity.record() = RouterRecord(UUID.fromString(networkId), UUID.fromString(id), label, host, port)
    private fun RouterRecord.endpoint() = RouterEndpoint(networkId, id, host, port)
}

internal enum class ProbeFailure { STALE, CREDENTIALS, TLS, AUTH, TIMEOUT, VERSION, CONNECTION }
internal sealed interface RouterProbe {
    data class Verified(val version: String, val credentialsSaved: Boolean) : RouterProbe
    data class Failed(val reason: ProbeFailure) : RouterProbe
}
