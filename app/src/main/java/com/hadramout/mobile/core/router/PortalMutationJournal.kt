package com.hadramout.mobile.core.router

import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class PortalOperation { Create, Recreate, Replace, Restore, Remove, BinaryCreate }
internal enum class PortalMutationState { Pending, Uncertain, Verified, Refused, Reviewed }
internal data class PortalMutationEntry(val id:String,val operation:PortalOperation,val state:PortalMutationState,val startedAt:Long,val intent:PortalBinaryIntent?=null)
internal sealed interface JournalRead {
    data object Missing:JournalRead
    data object Failed:JournalRead
    data class Present(val entry:PortalMutationEntry):JournalRead
}
internal interface PortalJournalStore {
    fun read(key:String):JournalRead
    fun write(key:String,entry:PortalMutationEntry):Boolean
}
internal sealed interface JournalStart {
    data class Ready(val entry:PortalMutationEntry):JournalStart
    data class Blocked(val entry:PortalMutationEntry):JournalStart
    data object Failed:JournalStart
}

/** One latest record per endpoint/path. Pending survives cancellation and process death.
 * No automatic retry or claim that a manual review proves the mutation succeeded.
 */
internal class PortalMutationJournal(private val store:PortalJournalStore,private val clock:()->Long=System::currentTimeMillis) {
    companion object {
        private val lock=Any()
        private val active=mutableSetOf<String>()
        private fun textPath(path:String)=path.length in 1..512 && PortalPath.directory(path)==path &&
            path.contains('/') && path.substringAfterLast('.').lowercase() in setOf("html","htm","css","js","json","txt")
        fun pathValid(path:String)=textPath(path) || PortalBinaryPolicy.path(path)
        fun key(endpoint:RouterEndpoint,path:String)=PortalDownload.sha((endpoint.binding()+"\n"+path.lowercase(java.util.Locale.ROOT)).toByteArray(Charsets.UTF_8))
        fun blocked(entry:PortalMutationEntry)=entry.state in setOf(PortalMutationState.Pending,PortalMutationState.Uncertain)
    }
    fun inspect(key:String):JournalRead=synchronized(lock){store.read(key)}
    fun begin(key:String,operation:PortalOperation,intent:PortalBinaryIntent?=null):JournalStart=synchronized(lock) {
        if((operation==PortalOperation.BinaryCreate && intent?.valid()!=true) ||
            (operation!=PortalOperation.BinaryCreate && intent!=null)) return@synchronized JournalStart.Failed
        when(val current=store.read(key)) {
            JournalRead.Failed -> return@synchronized JournalStart.Failed
            is JournalRead.Present -> if(blocked(current.entry)) return@synchronized JournalStart.Blocked(current.entry)
            JournalRead.Missing -> Unit
        }
        val entry=PortalMutationEntry(UUID.randomUUID().toString(),operation,PortalMutationState.Pending,clock(),intent)
        if(store.write(key,entry)) JournalStart.Ready(entry) else JournalStart.Failed
    }
    fun finish(key:String,expected:PortalMutationEntry,outcome:AuxiliaryOutcome):Boolean=synchronized(lock) {
        if(store.read(key)!=JournalRead.Present(expected) || expected.state!=PortalMutationState.Pending) return@synchronized false
        val state=when(outcome) {
            AuxiliaryOutcome.Verified,is AuxiliaryOutcome.FileVerified,is AuxiliaryOutcome.RemovedFile -> PortalMutationState.Verified
            AuxiliaryOutcome.Invalid,AuxiliaryOutcome.Stale,AuxiliaryOutcome.Unavailable,AuxiliaryOutcome.BackupFailed -> PortalMutationState.Refused
            else -> PortalMutationState.Uncertain
        }
        store.write(key,expected.copy(state=state))
    }
    /** Bind the journal intent to the exact prepared bytes supplied to the writer.
     * The writer is still responsible for verified readback and must not substitute data.
     */
    suspend fun guardedBinary(endpoint:RouterEndpoint,path:String,payload:PreparedPortalBinary,
                              execute:suspend (ByteArray)->AuxiliaryOutcome):AuxiliaryOutcome =
        guarded(endpoint,path,PortalOperation.BinaryCreate,payload.intent) {
            val bytes=payload.copyBytes()
            try { execute(bytes) } finally { bytes.fill(0) }
        }

    /** Shared guard for existing text mutations and the test-only binary transport.
     * Keep active ownership until the operation exits, even during cancellation.
     * A manual review cannot clear an actively executing operation.
     */
    suspend fun guarded(endpoint:RouterEndpoint,path:String,operation:PortalOperation,
                        intent:PortalBinaryIntent?=null,execute:suspend ()->AuxiliaryOutcome):AuxiliaryOutcome=withContext(Dispatchers.IO) {
        if(!(if(operation==PortalOperation.BinaryCreate) PortalBinaryPolicy.path(path) && intent?.valid()==true else textPath(path) && intent==null))
            return@withContext AuxiliaryOutcome.Invalid
        val key=key(endpoint,path)
        val entry=synchronized(lock) {
            if(key in active) return@withContext AuxiliaryOutcome.JournalFailed
            when(val started=begin(key,operation,intent)) {
                JournalStart.Failed -> return@withContext AuxiliaryOutcome.JournalFailed
                is JournalStart.Blocked -> return@withContext AuxiliaryOutcome.JournalBlocked(path,started.entry)
                is JournalStart.Ready -> {
                    active.add(key)
                    started.entry
                }
            }
        }
        try {
            val outcome=execute()
            if(finish(key,entry,outcome)) outcome else AuxiliaryOutcome.JournalFailed
        } finally {
            synchronized(lock){active.remove(key)}
        }
    }

    fun review(key:String,id:String):Boolean=synchronized(lock) {
        val entry=(store.read(key) as? JournalRead.Present)?.entry ?: return@synchronized false
        if(key in active || entry.id!=id || !blocked(entry)) return@synchronized false
        store.write(key,entry.copy(state=PortalMutationState.Reviewed))
    }
}
internal fun AuxiliaryAction.portalMutation():Pair<String,PortalOperation>?=when(this) {
    is AuxiliaryAction.CreateFile -> path to PortalOperation.Create
    is AuxiliaryAction.RecreateFile -> path to PortalOperation.Recreate
    is AuxiliaryAction.Replace -> row.title to PortalOperation.Replace
    is AuxiliaryAction.Restore -> row.title to PortalOperation.Restore
    is AuxiliaryAction.RemoveFile -> row.title to PortalOperation.Remove
    else -> null
}
