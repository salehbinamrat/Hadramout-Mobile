package com.hadramout.mobile.core.router

import com.hadramout.mobile.core.RouterOsFamily
import com.hadramout.mobile.core.RouterOsVersion

/** Read-only evidence from a fresh, scoped, independently pinned SFTP read.
 * No write, delete, replay, or automatic journal resolution. */
internal object PortalBinaryReconciliation {
    private data class Snapshot(val version:String,val directoryId:String,val row:CatalogRow)
    private suspend fun snapshot(path:String,read:suspend (ReadCommand)->List<Map<String,String>>?):Snapshot? {
        val version=read(ReadCommand.SYSTEM)?.singleOrNull()?.get("version") ?: return null
        if(RouterOsVersion.classify(version) !in setOf(RouterOsFamily.MODERN_V6,RouterOsFamily.V7)) return null
        val parent=path.substringBeforeLast('/')
        val profiles=read(ReadCommand.PORTAL_PROFILES) ?: return null
        val dirs=profiles.flatMap{listOfNotNull(it["html-directory"],it["html-directory-override"])}
            .mapNotNull(PortalPath::directory).toSet()
        if(parent !in dirs) return null
        val entries=read(ReadCommand.PORTAL_FILES) ?: return null
        val ids=mutableSetOf<String>()
        val names=mutableSetOf<String>()
        for(row in entries) {
            val id=row[".id"]?.takeIf(HotspotValidation::id) ?: return null
            val name=row["name"]?.takeIf{it.isNotBlank()} ?: return null
            if(!ids.add(id) || !names.add(name.lowercase(java.util.Locale.ROOT))) return null
            if(name.startsWith("$path/",true)) return null
        }
        val directory=entries.singleOrNull{it["name"]==parent && it["type"].equals("directory",true)} ?: return null
        val item=entries.singleOrNull{it["name"]==path} ?: return null
        val row=CatalogRow(item.getValue(".id"),path,item.filterKeys{it in setOf("size","type")})
        if(row.fields["type"].isNullOrBlank() || !PortalDownload.eligible(row)) return null
        return Snapshot(version,directory.getValue(".id"),row)
    }

    suspend fun inspect(path:String,entry:PortalMutationEntry,
                        read:suspend (ReadCommand)->List<Map<String,String>>?,
                        download:suspend (CatalogRow)->AuxiliaryOutcome,
                        current:suspend ()->Boolean):AuxiliaryOutcome {
        val expected=entry.intent ?: return AuxiliaryOutcome.Invalid
        if(entry.operation!=PortalOperation.BinaryCreate || !PortalMutationJournal.blocked(entry) ||
            !PortalBinaryPolicy.path(path) || !expected.valid()) return AuxiliaryOutcome.Invalid
        if(!current()) return AuxiliaryOutcome.Stale
        val before=snapshot(path,read) ?: return AuxiliaryOutcome.Unavailable
        val received=download(before.row)
        val file=received as? AuxiliaryOutcome.Downloaded ?: return when(received) {
            AuxiliaryOutcome.Stale -> AuxiliaryOutcome.Stale
            else -> AuxiliaryOutcome.Unavailable
        }
        if(file.path!=path || file.size!=before.row.fields["size"]?.toIntOrNull()) return AuxiliaryOutcome.Stale
        if(snapshot(path,read)!=before || !current()) return AuxiliaryOutcome.Stale
        val comparison=when {
            file.size<expected.size -> PortalBinaryIntent.Comparison.Shorter
            file.size>expected.size -> PortalBinaryIntent.Comparison.Longer
            file.digest==expected.digest -> PortalBinaryIntent.Comparison.Exact
            else -> PortalBinaryIntent.Comparison.Different
        }
        return AuxiliaryOutcome.BinaryReconciled(path,entry,PortalBinaryIntent(file.size,file.digest),comparison)
    }
}
