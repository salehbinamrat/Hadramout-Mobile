package com.hadramout.mobile.core.router

import java.util.UUID

internal enum class PortalOperation { Create, Recreate, Replace, Restore, Remove }
internal enum class PortalMutationState { Pending, Uncertain, Verified, Refused, Reviewed }
internal data class PortalMutationEntry(val id:String,val operation:PortalOperation,val state:PortalMutationState,val startedAt:Long)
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
        fun pathValid(path:String)=path.length in 1..512 && PortalPath.directory(path)==path &&
            path.contains('/') && path.substringAfterLast('.').lowercase() in setOf("html","htm","css","js","json","txt")
        fun key(endpoint:RouterEndpoint,path:String)=PortalDownload.sha((endpoint.binding()+"\n"+path.lowercase(java.util.Locale.ROOT)).toByteArray(Charsets.UTF_8))
        fun blocked(entry:PortalMutationEntry)=entry.state in setOf(PortalMutationState.Pending,PortalMutationState.Uncertain)
    }
    fun inspect(key:String):JournalRead=synchronized(lock){store.read(key)}
    fun begin(key:String,operation:PortalOperation):JournalStart=synchronized(lock) {
        when(val current=store.read(key)) {
            JournalRead.Failed -> return@synchronized JournalStart.Failed
            is JournalRead.Present -> if(blocked(current.entry)) return@synchronized JournalStart.Blocked(current.entry)
            JournalRead.Missing -> Unit
        }
        val entry=PortalMutationEntry(UUID.randomUUID().toString(),operation,PortalMutationState.Pending,clock())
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
    fun review(key:String,id:String):Boolean=synchronized(lock) {
        val entry=(store.read(key) as? JournalRead.Present)?.entry ?: return@synchronized false
        if(entry.id!=id || !blocked(entry)) return@synchronized false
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
