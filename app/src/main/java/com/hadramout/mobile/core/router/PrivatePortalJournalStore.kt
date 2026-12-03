package com.hadramout.mobile.core.router

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException

/** Private no-backup metadata only: hashed path/endpoint filename, UUID, operation,
 * state and timestamp. No file contents, credentials, host or path in record body.
 */
internal class PrivatePortalJournalStore(context:Context):PortalJournalStore {
    private val root=File(context.applicationContext.noBackupFilesDir,"portal-mutation-journal-v1")
    private fun valid(key:String)=Regex("[0-9a-f]{64}").matches(key)
    override fun read(key:String):JournalRead {
        if(!valid(key)) return JournalRead.Failed
        val file=File(root,key)
        if(!root.exists()) return JournalRead.Missing
        if(!root.isDirectory) return JournalRead.Failed
        // Do not interpret an orphaned in-progress record as a fresh path.
        if(!file.exists() && File(root,"$key.new").exists() && !File(root,"$key.bak").exists()) return JournalRead.Failed
        return try {
            val text=AtomicFile(file).openRead().use { stream ->
                val data=ByteArray(513)
                var used=0
                while(used<data.size) {
                    val n=stream.read(data,used,data.size-used)
                    if(n<0) break
                    if(n==0) return JournalRead.Failed
                    used+=n
                }
                if(used>512) return JournalRead.Failed
                String(data,0,used,Charsets.UTF_8)
            }
            val parts=text.split('|')
            if(parts.size !in setOf(5,7) || !AuxiliaryValidation.backupId(parts[1])) return JournalRead.Failed
            val operation=PortalOperation.valueOf(parts[2])
            val intent=when(parts[0]) {
                "1" -> { if(parts.size!=5) return JournalRead.Failed; null }
                "2" -> {
                    if(parts.size!=7 || operation!=PortalOperation.BinaryCreate) return JournalRead.Failed
                    PortalBinaryIntent(parts[5].toIntOrNull() ?: return JournalRead.Failed,parts[6]).takeIf{it.valid()} ?: return JournalRead.Failed
                }
                else -> return JournalRead.Failed
            }
            val started=parts[4].toLongOrNull()?.takeIf{it>0} ?: return JournalRead.Failed
            JournalRead.Present(PortalMutationEntry(parts[1],operation,PortalMutationState.valueOf(parts[3]),started,intent))
        } catch(_:FileNotFoundException) {
            // A missing record is safe only when neither the base nor recovery files exist.
            if(file.exists() || File(root,"$key.bak").exists() || File(root,"$key.new").exists() || root.list()==null) JournalRead.Failed else JournalRead.Missing
        } catch(_:Exception) { JournalRead.Failed }
    }
    override fun write(key:String,entry:PortalMutationEntry):Boolean {
        if(!valid(key) || !AuxiliaryValidation.backupId(entry.id) || entry.startedAt<=0 ||
            (entry.intent!=null && (entry.operation!=PortalOperation.BinaryCreate || !entry.intent.valid()))) return false
        return try {
            if(!root.isDirectory && !root.mkdirs()) return false
            val file=File(root,key)
            // Bounded storage, no silent pruning of unresolved records.
            if(!file.exists() && (root.list()?.size ?: 1024)>=1024) return false
            val atomic=AtomicFile(file)
            val output=atomic.startWrite()
            try {
                val suffix=entry.intent?.let{"|${it.size}|${it.digest}"}.orEmpty()
                val version=if(entry.intent==null) 1 else 2
                output.write("$version|${entry.id}|${entry.operation.name}|${entry.state.name}|${entry.startedAt}$suffix".toByteArray(Charsets.UTF_8))
                output.fd.sync()
                atomic.finishWrite(output)
            } catch(e:Exception) { atomic.failWrite(output);throw e }
            read(key)==JournalRead.Present(entry)
        } catch(_:Exception) { false }
    }
}
