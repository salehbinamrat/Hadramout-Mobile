package com.hadramout.mobile.core.router

import com.hadramout.mobile.core.RouterOsFamily
import com.hadramout.mobile.core.RouterOsVersion

/** Test-only acceptance harness. No callable application write path.
 * The simulated API snapshots and real SSH lab are separate trust domains.
 * Any failure after invoking the writer is uncertain; never retry or roll back.
 */
internal object ScopedSftpCreateLab {
    private data class Snapshot(val version:String,val profiles:List<Map<String,String>>,val files:List<Map<String,String>>) {
        fun read(command:ReadCommand):List<Map<String,String>>?=when(command) {
            ReadCommand.PORTAL_PROFILES -> profiles
            ReadCommand.PORTAL_FILES -> files
            else -> null
        }
    }
    private suspend fun snapshot(read:suspend (ReadCommand)->List<Map<String,String>>?):Snapshot? {
        val version=read(ReadCommand.SYSTEM)?.singleOrNull()?.get("version") ?: return null
        if(RouterOsVersion.classify(version) !in setOf(RouterOsFamily.MODERN_V6,RouterOsFamily.V7))return null
        val profiles=read(ReadCommand.PORTAL_PROFILES)?.map{it.toMap()} ?: return null
        val files=read(ReadCommand.PORTAL_FILES)?.map{it.toMap()} ?: return null
        return Snapshot(version,profiles,files)
    }
    suspend fun create(endpoint:RouterEndpoint,path:String,payload:PreparedPortalBinary,journal:PortalMutationJournal,
                       read:suspend (ReadCommand)->List<Map<String,String>>?,
                       absentOnSsh:suspend ()->Boolean,
                       write:suspend (ByteArray)->AuxiliaryOutcome,
                       download:suspend (CatalogRow)->AuxiliaryOutcome):AuxiliaryOutcome {
        if(!PortalBinaryPolicy.eligible(path,payload.intent.size)) return AuxiliaryOutcome.Invalid
        val initial=snapshot(read) ?: return AuxiliaryOutcome.Unavailable
        val preliminary=PortalBinaryPreflight.check(path,payload,initial::read)
        if(preliminary !is AuxiliaryOutcome.BinaryPreflightReady) return preliminary
        return journal.guardedBinary(endpoint,path,payload){bytes ->
            val fresh=snapshot(read) ?: return@guardedBinary AuxiliaryOutcome.Unavailable
            if(fresh!=initial) return@guardedBinary AuxiliaryOutcome.Stale
            if(!absentOnSsh()) return@guardedBinary AuxiliaryOutcome.Stale
            // Only here can a mutating packet be sent. No replay on any subsequent failure.
            if(write(bytes)!=AuxiliaryOutcome.Verified) return@guardedBinary AuxiliaryOutcome.Unknown
            val after=snapshot(read) ?: return@guardedBinary AuxiliaryOutcome.Unknown
            if(after.version!=initial.version || after.profiles!=initial.profiles) return@guardedBinary AuxiliaryOutcome.Unknown
            val created=after.files.singleOrNull{it["name"]==path} ?: return@guardedBinary AuxiliaryOutcome.Unknown
            if(initial.files.any{it[".id"]==created[".id"]} ||
                after.files.filter{it!==created}!=initial.files) return@guardedBinary AuxiliaryOutcome.Unknown
            val key=PortalMutationJournal.key(endpoint,path)
            val entry=(journal.inspect(key) as? JournalRead.Present)?.entry ?: return@guardedBinary AuxiliaryOutcome.Unknown
            val evidence=PortalBinaryReconciliation.inspect(path,entry,read,download,{journal.inspect(key)==JournalRead.Present(entry)})
            // Require exact bytes as observed independently by the regular SFTP reader.
            if(evidence is AuxiliaryOutcome.BinaryReconciled && evidence.comparison==PortalBinaryIntent.Comparison.Exact &&
                snapshot(read)==after) AuxiliaryOutcome.Verified else AuxiliaryOutcome.Unknown
        }
    }
}
