package com.hadramout.mobile.core.router

import com.hadramout.mobile.core.RouterOsFamily
import com.hadramout.mobile.core.RouterOsVersion
import java.util.UUID
import java.security.MessageDigest

internal sealed interface AuxiliaryAction {
    data class RemoveCookie(val row: CatalogRow): AuxiliaryAction
    data class AddBinding(val address: String, val mac: String, val server: String): AuxiliaryAction
    data class EditBinding(val row: CatalogRow, val address: String, val mac: String, val server: String, val translated: String): AuxiliaryAction
    data class SetBindingEnabled(val row: CatalogRow, val enabled: Boolean): AuxiliaryAction
    data class RemoveBinding(val row: CatalogRow): AuxiliaryAction
    data class SetBindingType(val row: CatalogRow, val type: String): AuxiliaryAction
    data class Backup(val row: CatalogRow): AuxiliaryAction
    data class ListBackups(val row: CatalogRow): AuxiliaryAction
    data class Preview(val row: CatalogRow): AuxiliaryAction
    data class Download(val row: CatalogRow): AuxiliaryAction
    data class SftpDownload(val row: CatalogRow, val port: Int, val pin: String): AuxiliaryAction
    data class FindBackups(val path: String): AuxiliaryAction
    class BinaryPreflight(val path:String,val payload:PreparedPortalBinary):AuxiliaryAction {
        override fun toString()="BinaryPreflight([REDACTED])"
    }
    data class InspectJournal(val path:String):AuxiliaryAction
    data class ReconcileBinary(val path:String,val id:String,val port:Int,val pin:String):AuxiliaryAction
    data class ReviewJournal(val path:String,val id:String):AuxiliaryAction
    class CreateFile(val path: String, val text: String): AuxiliaryAction {
        override fun toString() = "CreateFile([REDACTED])"
    }
    data class RecreateFile(val path: String, val backupId: String): AuxiliaryAction
    data class RemoveFile(val row: CatalogRow, val expectedDigest: String): AuxiliaryAction
    class Replace(val row: CatalogRow, val text: String, val expectedDigest: String): AuxiliaryAction {
        override fun toString() = "Replace([REDACTED])"
    }
    data class Restore(val row: CatalogRow, val backupId: String, val expectedDigest: String): AuxiliaryAction
}
internal sealed interface AuxiliaryOutcome {
    data object Verified: AuxiliaryOutcome
    data object Invalid: AuxiliaryOutcome
    data object Stale: AuxiliaryOutcome
    data object Unavailable: AuxiliaryOutcome
    data object Unknown: AuxiliaryOutcome
    data object BackupFailed: AuxiliaryOutcome
    data object JournalFailed:AuxiliaryOutcome
    data class BinaryPreflightReady(val path:String,val intent:PortalBinaryIntent):AuxiliaryOutcome
    data class BinaryReconciled(val path:String,val entry:PortalMutationEntry,val observed:PortalBinaryIntent,val comparison:PortalBinaryIntent.Comparison):AuxiliaryOutcome
    data class JournalStatus(val path:String,val entry:PortalMutationEntry?):AuxiliaryOutcome
    data class JournalBlocked(val path:String,val entry:PortalMutationEntry):AuxiliaryOutcome
    data class BackedUp(val id: String): AuxiliaryOutcome
    data class Backups(val ids: List<String>): AuxiliaryOutcome
    data class RecoveryList(val path: String, val ids: List<String>, val unreadable: Int): AuxiliaryOutcome
    data class FileVerified(val backupId: String): AuxiliaryOutcome
    data class RemovedFile(val backupId: String): AuxiliaryOutcome
    class Downloaded(val path: String, bytes: ByteArray): AuxiliaryOutcome {
        private val data=bytes.copyOf()
        val size get()=data.size
        val digest=PortalDownload.sha(data)
        fun write(output: java.io.OutputStream) { output.write(data); output.flush() }
        fun matches(input: java.io.InputStream)=PortalDownload.matches(input,data)
        fun compare(input: java.io.InputStream)=PortalDownload.compare(input,data)
        override fun toString()="Downloaded([REDACTED])"
    }
    class Previewed(val row: CatalogRow, val text: String, val digest: String, val backupIds: List<String>, val maxBytes: Int): AuxiliaryOutcome {
        override fun toString() = "Previewed([REDACTED])"
    }
}
internal interface PortalBackups {
    fun save(path: String, contents: String): String?
    fun load(path: String, id: String): String?
    fun list(path: String): List<String>
}
internal object AuxiliaryValidation {
    private val types = setOf("regular","blocked","bypassed")
    fun type(value: String) = value in types
    fun mac(value: String?) = value != null && Regex("(?i)[0-9a-f]{2}(:[0-9a-f]{2}){5}").matches(value) &&
        value.uppercase() !in setOf("00:00:00:00:00:00","FF:FF:FF:FF:FF:FF")
    fun ipv4(value: String?): Boolean {
        val s = value?.removeSuffix("/32") ?: return false
        val parts = s.split('.')
        return parts.size == 4 && parts.all { it.length in 1..3 && it.all { c -> c in '0'..'9' } && (it.toIntOrNull() ?: -1) in 0..255 && (it.length == 1 || !it.startsWith('0')) } && s != "0.0.0.0" && s != "255.255.255.255"
    }
    fun server(value: String?) = value != null && value.length in 1..80 && value == value.trim() &&
        value.none { it.isISOControl() } && !value.equals("all",true)
    fun unicast(value: String): Boolean {
        if (!ipv4(value) || value.contains('/')) return false
        val first = value.substringBefore('.').toInt()
        return first in 1..223 && first != 127
    }
    fun translation(value: String?): String? {
        if (value == null || value.isEmpty() || value == "0.0.0.0") return ""
        val ip = value.removeSuffix("/32")
        return ip.takeIf(::unicast)
    }
    fun addBinding(address: String, mac: String, server: String) = unicast(address) &&
        mac(mac) && server(server) && (mac.substring(0,2).toInt(16) and 1)==0
    fun disabled(value: String?) = when(value) { "true","yes" -> true; "false","no" -> false; else -> null }
    fun binding(row: CatalogRow) = HotspotValidation.id(row.id) && mac(row.fields["mac-address"]) &&
        ipv4(row.fields["address"]) && type(row.fields["type"].orEmpty()) &&
        row.fields["dynamic"] in setOf("false","no") && row.fields["disabled"] in setOf("false","no","true","yes") &&
        !row.fields["server"].isNullOrBlank() && row.fields["server"] != "all"
    fun editBinding(row: CatalogRow, address: String, mac: String, server: String, translated: String): Boolean =
        binding(row) && disabled(row.fields["disabled"]) == true && row.fields["type"] == "regular" &&
        addBinding(address,mac,server) && (translated.isEmpty() || unicast(translated)) &&
        translation(row.fields["to-address"]) != null
    fun text(value: String, maxBytes: Int = PortalText.LEGACY_LIMIT): Boolean = maxBytes in 1..PortalText.MODERN_LIMIT &&
        value.toByteArray(Charsets.UTF_8).size in 1..maxBytes &&
        value.none { it == '\u0000' || it == '\uFFFD' || (it.isISOControl() && it !in listOf('\n','\r','\t')) } &&
        String(value.toByteArray(Charsets.UTF_8), Charsets.UTF_8) == value
    fun file(row: CatalogRow): Boolean = HotspotValidation.id(row.id) &&
        row.title.substringAfterLast('.').lowercase() in setOf("html","htm","css","js","json","txt") &&
        PortalPath.directory(row.title) == row.title
    // Restrict lifecycle operations to auxiliary text assets; no directory or
    // standard login/logout/status/error file can be created or removed.
    fun customPath(path: String): Boolean = PortalPath.directory(path) == path &&
        Regex("hadramout-[a-z0-9][a-z0-9_-]{0,63}\\.(?:txt|css|json|html|htm|js)").matches(path.substringAfterLast('/')) &&
        path.contains('/')
    fun digest(value: String): String = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 255) }
    fun validDigest(value: String) = Regex("[0-9a-f]{64}").matches(value)
    fun backupId(id: String) = runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)
}

/** All remote changes use the authenticated session and one fixed command, never scripts.
 * Changes can race with another administrator; no automatic retry or rollback on ambiguity. */
internal class AuxiliaryEngine(private val exchange: (List<String>) -> ReadResult, private val backups: PortalBackups, private val chunk: (String,Int,Int)->ByteArray? = { _,_,_ -> null }) {
    private fun read(command: ReadCommand) = rows(command.words())
    private fun rows(words: List<String>) = (exchange(words) as? ReadResult.Success)?.rows
    private fun write(words: List<String>) = exchange(words) is ReadResult.Success
    fun run(action: AuxiliaryAction): AuxiliaryOutcome {
        if (action is AuxiliaryAction.FindBackups) return PortalRecovery.find(backups,action.path)
        val version = read(ReadCommand.SYSTEM)?.singleOrNull()?.get("version") ?: return AuxiliaryOutcome.Unavailable
        if (RouterOsVersion.classify(version) !in listOf(RouterOsFamily.MODERN_V6,RouterOsFamily.V7)) return AuxiliaryOutcome.Unavailable
        val fileLimit = PortalText.limit(version)
        return when(action) {
            is AuxiliaryAction.RemoveCookie -> removeCookie(action.row)
            is AuxiliaryAction.AddBinding -> addBinding(action)
            is AuxiliaryAction.EditBinding -> editBinding(action)
            is AuxiliaryAction.SetBindingEnabled -> changeBindingEnabled(action.row,action.enabled)
            is AuxiliaryAction.RemoveBinding -> removeBinding(action.row)
            is AuxiliaryAction.SetBindingType -> binding(action.row, action.type)
            is AuxiliaryAction.Backup -> portal(action.row, null, null, false, null, fileLimit)
            is AuxiliaryAction.ListBackups -> if (AuxiliaryValidation.file(action.row)) AuxiliaryOutcome.Backups(backups.list(action.row.title)) else AuxiliaryOutcome.Invalid
            is AuxiliaryAction.Preview -> preview(action.row, fileLimit)
            is AuxiliaryAction.BinaryPreflight -> PortalBinaryPreflight.check(action.path,action.payload,::read)
            is AuxiliaryAction.SftpDownload,is AuxiliaryAction.ReconcileBinary -> AuxiliaryOutcome.Invalid // separate SSH transport, never API fallback
            is AuxiliaryAction.Download -> if (fileLimit==PortalText.MODERN_LIMIT) PortalDownload.read(action.row,version,::read,chunk) else downloadLegacy(action.row,fileLimit)
            is AuxiliaryAction.FindBackups,is AuxiliaryAction.InspectJournal,is AuxiliaryAction.ReviewJournal -> AuxiliaryOutcome.Invalid
            is AuxiliaryAction.CreateFile -> createFile(action.path,action.text,null,fileLimit)
            is AuxiliaryAction.RecreateFile -> createFile(action.path,null,action.backupId,fileLimit)
            is AuxiliaryAction.RemoveFile -> removeFile(action.row,action.expectedDigest,fileLimit)
            is AuxiliaryAction.Replace -> portal(action.row, action.text, null, true, action.expectedDigest, fileLimit)
            is AuxiliaryAction.Restore -> portal(action.row, null, action.backupId, true, action.expectedDigest, fileLimit)
        }
    }
    private fun removeCookie(row: CatalogRow): AuxiliaryOutcome {
        if (!HotspotValidation.id(row.id) || row.title.isBlank() || !AuxiliaryValidation.mac(row.fields["mac-address"])) return AuxiliaryOutcome.Invalid
        val before = read(ReadCommand.HOTSPOT_COOKIES) ?: return AuxiliaryOutcome.Unavailable
        val actual = before.singleOrNull { it[".id"] == row.id } ?: return AuxiliaryOutcome.Stale
        // Expiry counts down; do not compare it. All stable identity fields must match.
        if (actual["user"] != row.title || actual["mac-address"] != row.fields["mac-address"] ||
            actual["domain"] != row.fields["domain"]) return AuxiliaryOutcome.Stale
        if (!write(listOf("/ip/hotspot/cookie/remove","=.id=${row.id}"))) return AuxiliaryOutcome.Unknown
        val after = read(ReadCommand.HOTSPOT_COOKIES) ?: return AuxiliaryOutcome.Unknown
        return if (after.none { it[".id"] == row.id }) AuxiliaryOutcome.Verified else AuxiliaryOutcome.Unknown
    }
    private fun binding(row: CatalogRow, type: String): AuxiliaryOutcome {
        if (!AuxiliaryValidation.binding(row) || !AuxiliaryValidation.type(type) || type == row.fields["type"] || AuxiliaryValidation.disabled(row.fields["disabled"]) != true) return AuxiliaryOutcome.Invalid
        val before = read(ReadCommand.HOTSPOT_BINDINGS) ?: return AuxiliaryOutcome.Unavailable
        val actual = before.singleOrNull { it[".id"] == row.id } ?: return AuxiliaryOutcome.Stale
        val fields = ReadCommand.HOTSPOT_BINDINGS.properties.split(',').filter { it != ".id" }
        if (fields.any { actual[it] != row.fields[it] }) return AuxiliaryOutcome.Stale
        if (!write(listOf("/ip/hotspot/ip-binding/set","=.id=${row.id}","=type=$type"))) return AuxiliaryOutcome.Unknown
        val after = read(ReadCommand.HOTSPOT_BINDINGS)?.singleOrNull { it[".id"] == row.id } ?: return AuxiliaryOutcome.Unknown
        return if (fields.all { after[it] == if(it=="type") type else actual[it] }) AuxiliaryOutcome.Verified else AuxiliaryOutcome.Unknown
    }
    private val bindingFields get() = ReadCommand.HOTSPOT_BINDINGS.properties.split(',').filter { it != ".id" }

    // Conservative collision policy: unknown/wildcard/range rules in the same
    // server scope (including all) block creation or enabling; never guess precedence.
    private fun conflicts(rows: List<Map<String,String>>, address: String, mac: String, server: String, except: String? = null, destination: String = ""): Boolean {
        val ids = rows.map { it[".id"] }
        if (ids.any { it == null || !HotspotValidation.id(it) } || ids.toSet().size != ids.size) return true
        val targets = setOf(address.removeSuffix("/32"),destination).filter { it.isNotEmpty() }.toSet()
        return rows.any { r ->
            if (except != null && r[".id"] == except) false
            else {
                val scope = r["server"]
                if (scope.isNullOrBlank()) true
                else if (scope != "all" && scope != server) false
                else {
                    val ip = r["address"]
                    val hardware = r["mac-address"]
                    val translated = r["to-address"]
                    !AuxiliaryValidation.ipv4(ip) || !AuxiliaryValidation.mac(hardware) ||
                        (translated != null && translated.isNotEmpty() && translated != "0.0.0.0" && !AuxiliaryValidation.ipv4(translated)) ||
                        ip?.removeSuffix("/32") in targets ||
                        translated?.removeSuffix("/32") in targets ||
                        hardware.equals(mac,ignoreCase=true)
                }
            }
        }
    }

    private fun serverAvailable(server: String): Boolean =
        read(ReadCommand.HOTSPOT_SERVERS)?.singleOrNull { it["name"]==server }
            ?.let { AuxiliaryValidation.disabled(it["disabled"])==false } == true

    private fun addBinding(action: AuxiliaryAction.AddBinding): AuxiliaryOutcome {
        if (!AuxiliaryValidation.addBinding(action.address,action.mac,action.server)) return AuxiliaryOutcome.Invalid
        if (!serverAvailable(action.server)) return AuxiliaryOutcome.Unavailable
        val before = read(ReadCommand.HOTSPOT_BINDINGS) ?: return AuxiliaryOutcome.Unavailable
        if (conflicts(before,action.address,action.mac,action.server)) return AuxiliaryOutcome.Stale
        // Create disabled regular binding only. Enabling or changing type is a separate confirmed action.
        if (!write(listOf("/ip/hotspot/ip-binding/add","=address=${action.address}","=mac-address=${action.mac.uppercase()}","=server=${action.server}","=type=regular","=disabled=yes"))) return AuxiliaryOutcome.Unknown
        val after = read(ReadCommand.HOTSPOT_BINDINGS) ?: return AuxiliaryOutcome.Unknown
        val ids = before.mapNotNull { it[".id"] }.toSet()
        val added = after.singleOrNull { r ->
            val id = r[".id"]
            id != null && HotspotValidation.id(id) && id !in ids &&
            r["address"]?.removeSuffix("/32")==action.address &&
            r["mac-address"].equals(action.mac,ignoreCase=true) && r["server"]==action.server &&
            r["type"]=="regular" && AuxiliaryValidation.disabled(r["disabled"])==true &&
            AuxiliaryValidation.disabled(r["dynamic"])==false &&
            r["to-address"] in setOf(null,"","0.0.0.0")
        } ?: return AuxiliaryOutcome.Unknown
        return if (!conflicts(after,action.address,action.mac,action.server,added[".id"])) AuxiliaryOutcome.Verified else AuxiliaryOutcome.Unknown
    }

    private fun editBinding(action: AuxiliaryAction.EditBinding): AuxiliaryOutcome {
        val row = action.row
        if (!AuxiliaryValidation.editBinding(row,action.address,action.mac,action.server,action.translated)) return AuxiliaryOutcome.Invalid
        val currentTranslation = AuxiliaryValidation.translation(row.fields["to-address"]) ?: return AuxiliaryOutcome.Invalid
        if (row.fields["address"]?.removeSuffix("/32") == action.address &&
            row.fields["mac-address"].equals(action.mac,ignoreCase=true) && row.fields["server"] == action.server &&
            currentTranslation == action.translated) return AuxiliaryOutcome.Invalid
        if (!serverAvailable(action.server)) return AuxiliaryOutcome.Unavailable
        val before = read(ReadCommand.HOTSPOT_BINDINGS) ?: return AuxiliaryOutcome.Unavailable
        val actual = before.singleOrNull { it[".id"] == row.id } ?: return AuxiliaryOutcome.Stale
        if (bindingFields.any { actual[it] != row.fields[it] }) return AuxiliaryOutcome.Stale
        if (conflicts(before,action.address,action.mac,action.server,row.id,action.translated)) return AuxiliaryOutcome.Stale
        // Do not write disabled/type: preserve those fields; never activate the edited rule.
        val words = listOf("/ip/hotspot/ip-binding/set","=.id=${row.id}","=address=${action.address}",
            "=mac-address=${action.mac.uppercase()}","=server=${action.server}","=to-address=${action.translated}")
        if (!write(words)) return AuxiliaryOutcome.Unknown
        val rows = read(ReadCommand.HOTSPOT_BINDINGS) ?: return AuxiliaryOutcome.Unknown
        val after = rows.singleOrNull { it[".id"] == row.id } ?: return AuxiliaryOutcome.Unknown
        val matches = after["address"]?.removeSuffix("/32") == action.address &&
            after["mac-address"].equals(action.mac,ignoreCase=true) && after["server"] == action.server &&
            AuxiliaryValidation.translation(after["to-address"]) == action.translated &&
            after["type"] == "regular" && AuxiliaryValidation.disabled(after["disabled"]) == true &&
            AuxiliaryValidation.disabled(after["dynamic"]) == false
        return if (matches && !conflicts(rows,action.address,action.mac,action.server,row.id,action.translated)) AuxiliaryOutcome.Verified else AuxiliaryOutcome.Unknown
    }

    private fun changeBindingEnabled(row: CatalogRow, enabled: Boolean): AuxiliaryOutcome {
        if (!AuxiliaryValidation.binding(row) || AuxiliaryValidation.disabled(row.fields["disabled"]) == !enabled) return AuxiliaryOutcome.Invalid
        val before = read(ReadCommand.HOTSPOT_BINDINGS) ?: return AuxiliaryOutcome.Unavailable
        val actual = before.singleOrNull { it[".id"]==row.id } ?: return AuxiliaryOutcome.Stale
        if (bindingFields.any { actual[it]!=row.fields[it] }) return AuxiliaryOutcome.Stale
        if (enabled) {
            val address = row.fields.getValue("address").removeSuffix("/32")
            val mac = row.fields.getValue("mac-address")
            val server = row.fields.getValue("server")
            val destination = AuxiliaryValidation.translation(row.fields["to-address"]) ?: return AuxiliaryOutcome.Invalid
            if (!AuxiliaryValidation.addBinding(address,mac,server)) return AuxiliaryOutcome.Invalid
            if (destination.isNotEmpty() && row.fields["type"] != "regular") return AuxiliaryOutcome.Invalid
            if (!serverAvailable(server)) return AuxiliaryOutcome.Unavailable
            if (conflicts(before,address,mac,server,row.id,destination)) return AuxiliaryOutcome.Stale
        }
        if (!write(listOf("/ip/hotspot/ip-binding/set","=.id=${row.id}","=disabled=${if(enabled) "no" else "yes"}"))) return AuxiliaryOutcome.Unknown
        val rows = read(ReadCommand.HOTSPOT_BINDINGS) ?: return AuxiliaryOutcome.Unknown
        val after = rows.singleOrNull { it[".id"]==row.id } ?: return AuxiliaryOutcome.Unknown
        val verified = AuxiliaryValidation.disabled(after["disabled"])==!enabled && bindingFields.filter { it!="disabled" }.all { after[it]==actual[it] }
        if (!verified) return AuxiliaryOutcome.Unknown
        if (enabled && conflicts(rows,row.fields.getValue("address"),row.fields.getValue("mac-address"),row.fields.getValue("server"),row.id,
            AuxiliaryValidation.translation(row.fields["to-address"]) ?: return AuxiliaryOutcome.Unknown)) return AuxiliaryOutcome.Unknown
        return AuxiliaryOutcome.Verified
    }

    private fun removeBinding(row: CatalogRow): AuxiliaryOutcome {
        // Deletion allowed only after a separate disabling operation and reload.
        if (!AuxiliaryValidation.binding(row) || AuxiliaryValidation.disabled(row.fields["disabled"])!=true) return AuxiliaryOutcome.Invalid
        val before = read(ReadCommand.HOTSPOT_BINDINGS) ?: return AuxiliaryOutcome.Unavailable
        val actual = before.singleOrNull { it[".id"]==row.id } ?: return AuxiliaryOutcome.Stale
        if (bindingFields.any { actual[it]!=row.fields[it] }) return AuxiliaryOutcome.Stale
        if (!write(listOf("/ip/hotspot/ip-binding/remove","=.id=${row.id}"))) return AuxiliaryOutcome.Unknown
        val after = read(ReadCommand.HOTSPOT_BINDINGS) ?: return AuxiliaryOutcome.Unknown
        return if (after.none { it[".id"]==row.id }) AuxiliaryOutcome.Verified else AuxiliaryOutcome.Unknown
    }

    private data class FileState(val contents: String, val size: Int)
    private fun file(row: CatalogRow, maxBytes: Int): FileState? {
        val dirs = read(ReadCommand.PORTAL_PROFILES)?.flatMap { listOfNotNull(it["html-directory"],it["html-directory-override"]) }
            ?.mapNotNull(PortalPath::directory)?.toSet() ?: return null
        if (!PortalPath.inDirectories(row.title,dirs)) return null
        val entries = read(ReadCommand.PORTAL_FILES) ?: return null
        if (entries.count { it[".id"] == row.id } != 1 || entries.count { it["name"] == row.title } != 1) return null
        val entry = entries.singleOrNull { it[".id"] == row.id && it["name"] == row.title } ?: return null
        if (entry["type"]?.equals("directory",true)==true) return null
        val size = entry["size"]?.toIntOrNull()?.takeIf { it in 1..maxBytes } ?: return null
        val data = rows(listOf("/file/print","=.proplist=.id,name,size,contents","?name=${row.title}"))?.singleOrNull() ?: return null
        if (data[".id"] != row.id || data["name"] != row.title || data["size"]?.toIntOrNull() != size) return null
        val text = data["contents"] ?: return null
        if (!AuxiliaryValidation.text(text,maxBytes) || text.toByteArray(Charsets.UTF_8).size != size) return null
        return FileState(text,size)
    }
    private fun downloadLegacy(row: CatalogRow, limit: Int): AuxiliaryOutcome {
        if (!PortalDownload.eligibleForVersion(row,limit)) return AuxiliaryOutcome.Invalid
        val first=file(row,limit) ?: return AuxiliaryOutcome.Unavailable
        if (first.size != row.fields["size"]?.toIntOrNull()) return AuxiliaryOutcome.Stale
        val second=file(row,limit) ?: return AuxiliaryOutcome.Unavailable
        if (first!=second) return AuxiliaryOutcome.Stale
        return AuxiliaryOutcome.Downloaded(row.title,first.contents.toByteArray(Charsets.UTF_8))
    }
    private fun customDirectory(path: String): Boolean {
        val dirs = read(ReadCommand.PORTAL_PROFILES)?.flatMap { listOfNotNull(it["html-directory"],it["html-directory-override"]) }
            ?.mapNotNull(PortalPath::directory)?.toSet() ?: return false
        // Only direct children of a directory explicitly reported by a Hotspot profile.
        return path.substringBeforeLast('/') in dirs
    }

    private fun createFile(path: String, text: String?, backupId: String?, limit: Int): AuxiliaryOutcome {
        if (limit != PortalText.MODERN_LIMIT || !AuxiliaryValidation.customPath(path) ||
            backupId?.let { !AuxiliaryValidation.backupId(it) } == true) return AuxiliaryOutcome.Invalid
        val desired = if (backupId != null) backups.load(path,backupId) ?: return AuxiliaryOutcome.BackupFailed else text
        if (desired == null || !AuxiliaryValidation.text(desired,limit)) return AuxiliaryOutcome.Invalid
        if (!customDirectory(path)) return AuxiliaryOutcome.Unavailable
        val before = read(ReadCommand.PORTAL_FILES) ?: return AuxiliaryOutcome.Unavailable
        // Refuse existing names, including case variants, and nested paths under target.
        if (before.any { r -> val name=r["name"] ?: return AuxiliaryOutcome.Unavailable
            name.equals(path,true) || name.startsWith("$path/",true) }) return AuxiliaryOutcome.Stale
        if (!write(listOf("/file/add","=name=$path","=type=file","=contents=$desired"))) return AuxiliaryOutcome.Unknown
        val after = read(ReadCommand.PORTAL_FILES) ?: return AuxiliaryOutcome.Unknown
        val created = after.singleOrNull { it["name"]==path } ?: return AuxiliaryOutcome.Unknown
        val id = created[".id"]?.takeIf(HotspotValidation::id) ?: return AuxiliaryOutcome.Unknown
        if (before.any { it[".id"]==id }) return AuxiliaryOutcome.Unknown
        val actual = file(CatalogRow(id,path,emptyMap()),limit) ?: return AuxiliaryOutcome.Unknown
        return if (actual.contents==desired) AuxiliaryOutcome.Verified else AuxiliaryOutcome.Unknown
    }

    private fun removeFile(row: CatalogRow, expectedDigest: String, limit: Int): AuxiliaryOutcome {
        if (limit != PortalText.MODERN_LIMIT || !AuxiliaryValidation.customPath(row.title) ||
            !AuxiliaryValidation.file(row) || !AuxiliaryValidation.validDigest(expectedDigest)) return AuxiliaryOutcome.Invalid
        if (!customDirectory(row.title)) return AuxiliaryOutcome.Unavailable
        val before = file(row,limit) ?: return AuxiliaryOutcome.Unavailable
        if (AuxiliaryValidation.digest(before.contents)!=expectedDigest) return AuxiliaryOutcome.Stale
        val backup = backups.save(row.title,before.contents) ?: return AuxiliaryOutcome.BackupFailed
        if (!customDirectory(row.title) || file(row,limit)!=before) return AuxiliaryOutcome.Stale
        if (!write(listOf("/file/remove","=.id=${row.id}"))) return AuxiliaryOutcome.Unknown
        val after = read(ReadCommand.PORTAL_FILES) ?: return AuxiliaryOutcome.Unknown
        return if (after.all { it["name"]!=null && it[".id"]!=row.id && !it["name"].equals(row.title,true) })
            AuxiliaryOutcome.RemovedFile(backup) else AuxiliaryOutcome.Unknown
    }

    private fun preview(row: CatalogRow, maxBytes: Int): AuxiliaryOutcome {
        if (!AuxiliaryValidation.file(row)) return AuxiliaryOutcome.Invalid
        val current = file(row,maxBytes) ?: return AuxiliaryOutcome.Unavailable
        return AuxiliaryOutcome.Previewed(row, current.contents, AuxiliaryValidation.digest(current.contents),
            backups.list(row.title).filter(AuxiliaryValidation::backupId).take(256),maxBytes)
    }
    private fun portal(row: CatalogRow, replacement: String?, restoreId: String?, change: Boolean, expectedDigest: String?, maxBytes: Int): AuxiliaryOutcome {
        if (!AuxiliaryValidation.file(row) || replacement?.let { !AuxiliaryValidation.text(it,maxBytes) } == true ||
            restoreId?.let { !AuxiliaryValidation.backupId(it) } == true ||
            (change && (expectedDigest == null || !AuxiliaryValidation.validDigest(expectedDigest)))) return AuxiliaryOutcome.Invalid
        val before = file(row,maxBytes) ?: return AuxiliaryOutcome.Unavailable
        if (change && AuxiliaryValidation.digest(before.contents) != expectedDigest) return AuxiliaryOutcome.Stale
        val desired = if (restoreId != null) backups.load(row.title,restoreId) ?: return AuxiliaryOutcome.BackupFailed else replacement
        if (change && (desired == null || !AuxiliaryValidation.text(desired,maxBytes))) return AuxiliaryOutcome.Invalid
        if (change && desired == before.contents) return AuxiliaryOutcome.Invalid
        val backup = backups.save(row.title,before.contents) ?: return AuxiliaryOutcome.BackupFailed
        if (!change) return AuxiliaryOutcome.BackedUp(backup)
        // Re-read after durable backup; no write if another admin changed the content.
        if (file(row,maxBytes) != before) return AuxiliaryOutcome.Stale
        if (!write(listOf("/file/set","=.id=${row.id}","=contents=$desired"))) return AuxiliaryOutcome.Unknown
        val after = file(row,maxBytes) ?: return AuxiliaryOutcome.Unknown
        return if (after.contents == desired) AuxiliaryOutcome.FileVerified(backup) else AuxiliaryOutcome.Unknown
    }
}
