package com.hadramout.mobile.core.router

import org.junit.Assert.*
import org.junit.Test

class AuxiliaryEngineTest {
    private val version=ReadResult.Success(listOf(mapOf("version" to "6.49.23")))
    private fun ok(vararg rows: Map<String,String>)=ReadResult.Success(rows.toList())
    private class Store(var fails: Boolean=false): PortalBackups {
        val data=linkedMapOf<String,String>()
        override fun save(path:String,contents:String):String? { if(fails)return null; val id=java.util.UUID.randomUUID().toString();data[id]=contents;return id }
        override fun load(path:String,id:String)=data[id]
        override fun list(path:String)=data.keys.toList()
    }
    private fun fixture(store:Store,vararg replies:ReadResult):Pair<AuxiliaryEngine,MutableList<List<String>>> {
        val calls=mutableListOf<List<String>>(); val iterator=replies.iterator()
        return AuxiliaryEngine({calls.add(it);iterator.next()},store) to calls
    }
    private val mac="AA:BB:CC:DD:EE:FF"
    private val cookie=CatalogRow("*1","alice",mapOf("mac-address" to mac,"domain" to "net","expires-in" to "2m"))
    private val cookieRaw=mapOf(".id" to "*1","user" to "alice","mac-address" to mac,"domain" to "net","expires-in" to "1m")
    private val fields=mapOf("address" to "192.168.1.2","to-address" to "","mac-address" to mac,"server" to "hotspot1","type" to "regular","disabled" to "false","dynamic" to "false")
    private val binding=CatalogRow("*2","192.168.1.2",fields)
    private val file=CatalogRow("*3","flash/hotspot/login.html",mapOf("size" to "3"))
    private val dirs=ok(mapOf("html-directory" to "flash/hotspot"))
    private fun metadata(s:String)=ok(mapOf(".id" to "*3","name" to file.title,"size" to s.toByteArray().size.toString()))
    private fun content(s:String)=ok(mapOf(".id" to "*3","name" to file.title,"size" to s.toByteArray().size.toString(),"contents" to s))
    @Test fun cookieExpiryCanChangeButIdentityCannot() {
        val (e,c)=fixture(Store(),version,ok(cookieRaw),ok(),ok())
        assertEquals(AuxiliaryOutcome.Verified,e.run(AuxiliaryAction.RemoveCookie(cookie)))
        assertEquals(listOf("/ip/hotspot/cookie/remove","=.id=*1"),c[2])
        val (stale,calls)=fixture(Store(),version,ok(cookieRaw+("user" to "bob")))
        assertEquals(AuxiliaryOutcome.Stale,stale.run(AuxiliaryAction.RemoveCookie(cookie)))
        assertEquals(2,calls.size)
    }
    @Test fun bindingLimitedToSpecificStaticHost() {
        val raw=fields+mapOf(".id" to "*2","disabled" to "true")
        val (e,c)=fixture(Store(),version,ok(raw),ok(),ok(raw+("type" to "blocked")))
        assertEquals(AuxiliaryOutcome.Verified,e.run(AuxiliaryAction.SetBindingType(binding.copy(fields=fields+("disabled" to "true")),"blocked")))
        assertEquals(listOf("/ip/hotspot/ip-binding/set","=.id=*2","=type=blocked"),c[2])
        val (blocked,reads)=fixture(Store(),version)
        assertEquals(AuxiliaryOutcome.Invalid,blocked.run(AuxiliaryAction.SetBindingType(binding.copy(fields=fields+("address" to "192.168.1.0/24")),"bypassed")))
        assertEquals(1,reads.size)
        assertFalse(AuxiliaryValidation.binding(binding.copy(fields=fields+("dynamic" to "true"))))
    }
    @Test fun staleBindingNeverWrites() {
        val (e,c)=fixture(Store(),version,ok(fields+mapOf(".id" to "*2","server" to "other","disabled" to "true")))
        assertEquals(AuxiliaryOutcome.Stale,e.run(AuxiliaryAction.SetBindingType(binding.copy(fields=fields+("disabled" to "true")),"blocked")))
        assertEquals(2,c.size)
    }
    @Test fun failedBackupBlocksAllFileWrites() {
        val (e,c)=fixture(Store(true),version,dirs,metadata("old"),content("old"))
        assertEquals(AuxiliaryOutcome.BackupFailed,e.run(AuxiliaryAction.Replace(file,"new",AuxiliaryValidation.digest("old"))))
        assertTrue(c.all{it.first().endsWith("/print")})
    }
    @Test fun fileReplacementBacksUpAndVerifiesExactReadback() {
        val store=Store()
        val (e,c)=fixture(store,version,dirs,metadata("old"),content("old"),dirs,metadata("old"),content("old"),ok(),dirs,metadata("new"),content("new"))
        val result=e.run(AuxiliaryAction.Replace(file,"new",AuxiliaryValidation.digest("old"))) as AuxiliaryOutcome.FileVerified
        assertEquals("old",store.data[result.backupId])
        assertEquals(listOf("/file/set","=.id=*3","=contents=new"),c[7])
    }
    @Test fun restorePreservesCurrentVersion() {
        val store=Store();val oldId=store.save(file.title,"old")!!
        val (e,_)=fixture(store,version,dirs,metadata("new"),content("new"),dirs,metadata("new"),content("new"),ok(),dirs,metadata("old"),content("old"))
        val result=e.run(AuxiliaryAction.Restore(file,oldId,AuxiliaryValidation.digest("new"))) as AuxiliaryOutcome.FileVerified
        assertEquals("new",store.data[result.backupId]);assertEquals("old",store.data[oldId])
    }
    @Test fun unsafePathsAndIncompleteContentsBlocked() {
        val (e,c)=fixture(Store(),version)
        assertEquals(AuxiliaryOutcome.Invalid,e.run(AuxiliaryAction.Backup(file.copy(title="flash/hotspot/../secret.html"))))
        assertEquals(1,c.size)
        val (bad,reads)=fixture(Store(),version,dirs,metadata("old"),ok(mapOf(".id" to "*3","name" to file.title,"size" to "3","contents" to "x")))
        assertEquals(AuxiliaryOutcome.Unavailable,bad.run(AuxiliaryAction.Replace(file,"new",AuxiliaryValidation.digest("old"))))
        assertTrue(reads.all{it.first().endsWith("/print")})
        assertFalse(AuxiliaryValidation.text("ع".repeat(2049)))
    }
    @Test fun uncertainWriteNeverRetries() {
        val (e,c)=fixture(Store(),version,dirs,metadata("old"),content("old"),dirs,metadata("old"),content("old"),ReadResult.Failure(ReadFailure.TIMEOUT))
        assertEquals(AuxiliaryOutcome.Unknown,e.run(AuxiliaryAction.Replace(file,"new",AuxiliaryValidation.digest("old"))))
        assertEquals(1,c.count{it.first()=="/file/set"})
    }

    @Test fun previewReturnsExactTextAndRedactsItsString() {
        val store=Store()
        val id=store.save(file.title,"previous")!!
        val (e,c)=fixture(store,version,dirs,metadata("old"),content("old"))
        val preview=e.run(AuxiliaryAction.Preview(file)) as AuxiliaryOutcome.Previewed
        assertEquals("old",preview.text)
        assertEquals(AuxiliaryValidation.digest("old"),preview.digest)
        assertEquals(listOf(id),preview.backupIds)
        assertFalse(preview.toString().contains("old"))
        assertTrue(c.all{it.first().endsWith("/print")})
    }
    @Test fun stalePreviewStopsBeforeBackupOrWrite() {
        val store=Store()
        val (e,c)=fixture(store,version,dirs,metadata("changed"),content("changed"))
        assertEquals(AuxiliaryOutcome.Stale,e.run(AuxiliaryAction.Replace(file,"new",AuxiliaryValidation.digest("old"))))
        assertTrue(store.data.isEmpty())
        assertTrue(c.all{it.first().endsWith("/print")})
    }
    @Test fun unchangedContentDoesNotCreateBackupOrWrite() {
        val store=Store()
        val (e,c)=fixture(store,version,dirs,metadata("old"),content("old"))
        assertEquals(AuxiliaryOutcome.Invalid,e.run(AuxiliaryAction.Replace(file,"old",AuxiliaryValidation.digest("old"))))
        assertTrue(store.data.isEmpty())
        assertTrue(c.all{it.first().endsWith("/print")})
    }
    @Test fun changeAfterBackupStillPreventsWrite() {
        val store=Store()
        val (e,c)=fixture(store,version,dirs,metadata("old"),content("old"),dirs,metadata("other"),content("other"))
        assertEquals(AuxiliaryOutcome.Stale,e.run(AuxiliaryAction.Replace(file,"new",AuxiliaryValidation.digest("old"))))
        assertEquals(listOf("old"),store.data.values.toList())
        assertTrue(c.all{it.first().endsWith("/print")})
    }
    @Test fun staleRestoreCannotOverwriteNewerRemoteFile() {
        val store=Store();val id=store.save(file.title,"original")!!
        val (e,c)=fixture(store,version,dirs,metadata("changed"),content("changed"))
        assertEquals(AuxiliaryOutcome.Stale,e.run(AuxiliaryAction.Restore(file,id,AuxiliaryValidation.digest("old"))))
        assertEquals(1,store.data.size)
        assertTrue(c.all{it.first().endsWith("/print")})
    }

    @Test fun addCreatesOnlyDisabledRegularBinding() {
        val server=ok(mapOf("name" to "hotspot1","disabled" to "false"))
        val created=fields+mapOf(".id" to "*2","disabled" to "true")
        val (e,c)=fixture(Store(),version,server,ok(),ok(),ok(created))
        assertEquals(AuxiliaryOutcome.Verified,e.run(AuxiliaryAction.AddBinding("192.168.1.2",mac,"hotspot1")))
        assertTrue(c[3].contains("=disabled=yes"));assertTrue(c[3].contains("=type=regular"))
    }
    @Test fun overlappingOrUnknownRuleBlocksCreation() {
        val server=ok(mapOf("name" to "hotspot1","disabled" to "false"))
        for(existing in listOf(fields+(".id" to "*2"),fields+mapOf(".id" to "*2","address" to "192.168.0.0/16","server" to "all"))) {
            val (e,c)=fixture(Store(),version,server,ok(existing))
            assertEquals(AuxiliaryOutcome.Stale,e.run(AuxiliaryAction.AddBinding("192.168.1.2",mac,"hotspot1")))
            assertTrue(c.all{it.first().endsWith("/print")})
        }
    }
    @Test fun invalidServerOrMulticastNeverWrites() {
        val (e,c)=fixture(Store(),version)
        assertEquals(AuxiliaryOutcome.Invalid,e.run(AuxiliaryAction.AddBinding("192.168.1.2","01:00:5E:00:00:01","hotspot1")))
        assertEquals(1,c.size)
        val (missing,reads)=fixture(Store(),version,ok())
        assertEquals(AuxiliaryOutcome.Unavailable,missing.run(AuxiliaryAction.AddBinding("192.168.1.2",mac,"hotspot1")))
        assertTrue(reads.all{it.first().endsWith("/print")})
    }
    @Test fun disableAndDeleteRequireReadbackAndExplicitDisabledState() {
        val raw=fields+(".id" to "*2")
        val disabled=raw+("disabled" to "true")
        val (e,c)=fixture(Store(),version,ok(raw),ok(),ok(disabled))
        assertEquals(AuxiliaryOutcome.Verified,e.run(AuxiliaryAction.SetBindingEnabled(binding,false)))
        assertEquals(listOf("/ip/hotspot/ip-binding/set","=.id=*2","=disabled=yes"),c[2])
        val (blocked,reads)=fixture(Store(),version)
        assertEquals(AuxiliaryOutcome.Invalid,blocked.run(AuxiliaryAction.RemoveBinding(binding)))
        assertEquals(1,reads.size)
        val (remove,calls)=fixture(Store(),version,ok(disabled),ok(),ok())
        assertEquals(AuxiliaryOutcome.Verified,remove.run(AuxiliaryAction.RemoveBinding(binding.copy(fields=fields+("disabled" to "true")))))
        assertEquals(listOf("/ip/hotspot/ip-binding/remove","=.id=*2"),calls[2])
    }
    @Test fun enablingChecksOtherRulesAndServer() {
        val disabled=fields+("disabled" to "true")
        val record=binding.copy(fields=disabled)
        val raw=disabled+(".id" to "*2")
        val server=ok(mapOf("name" to "hotspot1","disabled" to "false"))
        val (e,c)=fixture(Store(),version,ok(raw,raw+(".id" to "*3")),server)
        assertEquals(AuxiliaryOutcome.Stale,e.run(AuxiliaryAction.SetBindingEnabled(record,true)))
        assertTrue(c.all{it.first().endsWith("/print")})
        val (good,_)=fixture(Store(),version,ok(raw),server,ok(),ok(raw+("disabled" to "false")))
        assertEquals(AuxiliaryOutcome.Verified,good.run(AuxiliaryAction.SetBindingEnabled(record,true)))
    }
    @Test fun activeBindingTypeChangeRequiresDisableFirst() {
        val (e,c)=fixture(Store(),version)
        assertEquals(AuxiliaryOutcome.Invalid,e.run(AuxiliaryAction.SetBindingType(binding,"blocked")))
        assertEquals(1,c.size)
    }

    private val disabledBinding get() = binding.copy(fields=fields+("disabled" to "true"))
    private val rawDisabled get() = disabledBinding.fields+(".id" to "*2")
    private val enabledServer get() = ok(mapOf("name" to "hotspot1","disabled" to "false"))
    @Test fun editsDisabledRegularBindingAndVerifiesTranslation() {
        val changed=rawDisabled+mapOf("address" to "192.168.1.3","to-address" to "192.168.1.4")
        val (e,c)=fixture(Store(),version,enabledServer,ok(rawDisabled),ok(),ok(changed))
        assertEquals(AuxiliaryOutcome.Verified,e.run(AuxiliaryAction.EditBinding(disabledBinding,"192.168.1.3",mac,"hotspot1","192.168.1.4")))
        assertEquals(listOf("/ip/hotspot/ip-binding/set","=.id=*2","=address=192.168.1.3","=mac-address=$mac","=server=hotspot1","=to-address=192.168.1.4"),c[3])
    }
    @Test fun translationCollisionBlocksEditAndEnable() {
        val other=rawDisabled+mapOf(".id" to "*3","address" to "192.168.1.4","mac-address" to "AA:BB:CC:DD:EE:00")
        val (e,c)=fixture(Store(),version,enabledServer,ok(rawDisabled,other))
        assertEquals(AuxiliaryOutcome.Stale,e.run(AuxiliaryAction.EditBinding(disabledBinding,"192.168.1.2",mac,"hotspot1","192.168.1.4")))
        assertTrue(c.all{it.first().endsWith("/print")})
        val current=disabledBinding.copy(fields=disabledBinding.fields+("to-address" to "192.168.1.4"))
        val (enable,reads)=fixture(Store(),version,ok(current.fields+(".id" to "*2"),other),enabledServer)
        assertEquals(AuxiliaryOutcome.Stale,enable.run(AuxiliaryAction.SetBindingEnabled(current,true)))
        assertTrue(reads.all{it.first().endsWith("/print")})
    }
    @Test fun staleEditorAndActiveRuleNeverWrite() {
        val (active,c)=fixture(Store(),version)
        assertEquals(AuxiliaryOutcome.Invalid,active.run(AuxiliaryAction.EditBinding(binding,"192.168.1.3",mac,"hotspot1","")))
        assertEquals(1,c.size)
        val (stale,reads)=fixture(Store(),version,enabledServer,ok(rawDisabled+("address" to "192.168.1.9")))
        assertEquals(AuxiliaryOutcome.Stale,stale.run(AuxiliaryAction.EditBinding(disabledBinding,"192.168.1.3",mac,"hotspot1","")))
        assertTrue(reads.all{it.first().endsWith("/print")})
    }
    @Test fun rejectsSpecialAddressesAndDuplicateIds() {
        for(ip in listOf("0.1.2.3","127.0.0.1","224.0.0.1","240.0.0.1","10.0.0.1/32")) assertFalse(AuxiliaryValidation.addBinding(ip,mac,"hotspot1"))
        val other=rawDisabled+mapOf(".id" to "*3","address" to "192.168.2.2","mac-address" to "AA:BB:CC:DD:EE:00")
        val (e,c)=fixture(Store(),version,enabledServer,ok(rawDisabled,other,other))
        assertEquals(AuxiliaryOutcome.Stale,e.run(AuxiliaryAction.EditBinding(disabledBinding,"192.168.1.3",mac,"hotspot1","")))
        assertTrue(c.all{it.first().endsWith("/print")})
    }
    @Test fun readbackMismatchNeverReportsSuccessOrRetries() {
        val (e,c)=fixture(Store(),version,enabledServer,ok(rawDisabled),ok(),ok(rawDisabled))
        assertEquals(AuxiliaryOutcome.Unknown,e.run(AuxiliaryAction.EditBinding(disabledBinding,"192.168.1.3",mac,"hotspot1","")))
        assertEquals(1,c.count{it.first().endsWith("/set")})
    }
    @Test fun clearTranslationRequiresVerifiedReadback() {
        val row=disabledBinding.copy(fields=disabledBinding.fields+("to-address" to "192.168.1.4"))
        val (e,c)=fixture(Store(),version,enabledServer,ok(row.fields+(".id" to "*2")),ok(),ok(rawDisabled+("to-address" to "0.0.0.0")))
        assertEquals(AuxiliaryOutcome.Verified,e.run(AuxiliaryAction.EditBinding(row,"192.168.1.2",mac,"hotspot1","")))
        assertTrue(c[3].contains("=to-address="))
    }

    @Test fun modernLargePreviewAndReplacementRemainBackupGated() {
        val modern=ReadResult.Success(listOf(mapOf("version" to "7.26 (stable)")))
        val old="a".repeat(8192)
        val next="ب".repeat(10000)
        val store=Store()
        val (preview,_)=fixture(store,modern,dirs,metadata(old),content(old))
        val shown=preview.run(AuxiliaryAction.Preview(file)) as AuxiliaryOutcome.Previewed
        assertEquals(49152,shown.maxBytes)
        assertEquals(old,shown.text)
        val (replace,calls)=fixture(store,modern,dirs,metadata(old),content(old),dirs,metadata(old),content(old),ok(),dirs,metadata(next),content(next))
        val result=replace.run(AuxiliaryAction.Replace(file,next,shown.digest)) as AuxiliaryOutcome.FileVerified
        assertEquals(old,store.data[result.backupId])
        assertEquals(1,calls.count{it.first()=="/file/set"})
    }
    @Test fun legacyRejectsLargerTextBeforeAnyWriteOrBackup() {
        val store=Store()
        val (e,c)=fixture(store,version)
        assertEquals(AuxiliaryOutcome.Invalid,e.run(AuxiliaryAction.Replace(file,"a".repeat(4097),AuxiliaryValidation.digest("old"))))
        assertTrue(store.data.isEmpty())
        assertEquals(1,c.size)
        val (preview,reads)=fixture(store,version,dirs,metadata("a".repeat(4097)))
        assertEquals(AuxiliaryOutcome.Unavailable,preview.run(AuxiliaryAction.Preview(file)))
        assertTrue(reads.all{it.first().endsWith("/print")})
    }

    private val modernVersion get()=ReadResult.Success(listOf(mapOf("version" to "7.26 (stable)")))
    private val customFile get()=CatalogRow("*4","flash/hotspot/hadramout-extra.txt",mapOf("size" to "3"))
    private fun customMeta(s:String)=ok(mapOf(".id" to "*4","name" to customFile.title,"size" to s.toByteArray().size.toString()))
    private fun customData(s:String)=ok(mapOf(".id" to "*4","name" to customFile.title,"size" to s.toByteArray().size.toString(),"contents" to s))
    @Test fun createsOnlyNewScopedAuxiliaryFileAndReadsBack() {
        val (e,c)=fixture(Store(),modernVersion,dirs,ok(),ok(),customMeta("new"),dirs,customMeta("new"),customData("new"))
        assertEquals(AuxiliaryOutcome.Verified,e.run(AuxiliaryAction.CreateFile(customFile.title,"new")))
        assertEquals(listOf("/file/add","=name=${customFile.title}","=type=file","=contents=new"),c[3])
    }
    @Test fun createRefusesExistingNameAndUnsafeOrLegacyPath() {
        val (e,c)=fixture(Store(),modernVersion,dirs,customMeta("old"))
        assertEquals(AuxiliaryOutcome.Stale,e.run(AuxiliaryAction.CreateFile(customFile.title,"new")))
        assertTrue(c.all{it.first().endsWith("/print")})
        for(path in listOf("flash/hotspot/login.html","flash/hotspot/../hadramout-a.txt","flash/hotspot/hadramout-a.npk")){
            val (blocked,reads)=fixture(Store(),modernVersion)
            assertEquals(AuxiliaryOutcome.Invalid,blocked.run(AuxiliaryAction.CreateFile(path,"new")))
            assertEquals(1,reads.size)
        }
        val (legacy,reads)=fixture(Store(),version)
        assertEquals(AuxiliaryOutcome.Invalid,legacy.run(AuxiliaryAction.CreateFile(customFile.title,"new")))
        assertEquals(1,reads.size)
    }
    @Test fun deletionRequiresBackupAndPreviewAndConfirmsAbsence() {
        val store=Store()
        val (e,c)=fixture(store,modernVersion,dirs,dirs,customMeta("old"),customData("old"),dirs,dirs,customMeta("old"),customData("old"),ok(),ok())
        val result=e.run(AuxiliaryAction.RemoveFile(customFile,AuxiliaryValidation.digest("old"))) as AuxiliaryOutcome.RemovedFile
        assertEquals("old",store.data[result.backupId])
        assertEquals(1,c.count{it.first()=="/file/remove"})
    }
    @Test fun backupFailureAndStaleDeleteNeverRemove() {
        val (e,c)=fixture(Store(true),modernVersion,dirs,dirs,customMeta("old"),customData("old"))
        assertEquals(AuxiliaryOutcome.BackupFailed,e.run(AuxiliaryAction.RemoveFile(customFile,AuxiliaryValidation.digest("old"))))
        assertTrue(c.all{it.first().endsWith("/print")})
        val (stale,reads)=fixture(Store(),modernVersion,dirs,dirs,customMeta("new"),customData("new"))
        assertEquals(AuxiliaryOutcome.Stale,stale.run(AuxiliaryAction.RemoveFile(customFile,AuxiliaryValidation.digest("old"))))
        assertTrue(reads.all{it.first().endsWith("/print")})
    }
    @Test fun recreateUsesSavedTextAndNeverOverwritesExistingFile() {
        val store=Store();val id=store.save(customFile.title,"old")!!
        val (e,c)=fixture(store,modernVersion,dirs,ok(),ok(),customMeta("old"),dirs,customMeta("old"),customData("old"))
        assertEquals(AuxiliaryOutcome.Verified,e.run(AuxiliaryAction.RecreateFile(customFile.title,id)))
        assertTrue(c[3].contains("=contents=old"))
        val (exists,reads)=fixture(store,modernVersion,dirs,customMeta("new"))
        assertEquals(AuxiliaryOutcome.Stale,exists.run(AuxiliaryAction.RecreateFile(customFile.title,id)))
        assertTrue(reads.all{it.first().endsWith("/print")})
    }
    @Test fun ambiguousCreateDoesNotRetryOrRemove() {
        val (e,c)=fixture(Store(),modernVersion,dirs,ok(),ReadResult.Failure(ReadFailure.TIMEOUT))
        assertEquals(AuxiliaryOutcome.Unknown,e.run(AuxiliaryAction.CreateFile(customFile.title,"new")))
        assertEquals(1,c.count{it.first()=="/file/add"})
        assertFalse(c.any{it.first()=="/file/remove"})
    }

    @Test fun legacyDownloadsTextOnlyAfterTwoIdenticalReads() {
        val (e,c)=fixture(Store(),version,dirs,metadata("old"),content("old"),dirs,metadata("old"),content("old"))
        val result=e.run(AuxiliaryAction.Download(file)) as AuxiliaryOutcome.Downloaded
        val out=java.io.ByteArrayOutputStream()
        result.write(out)
        assertArrayEquals("old".toByteArray(),out.toByteArray())
        assertTrue(c.all{it.first().endsWith("/print")})
    }
    @Test fun legacyDownloadRejectsChangesAndBinary() {
        val (e,c)=fixture(Store(),version,dirs,metadata("old"),content("old"),dirs,metadata("new"),content("new"))
        assertEquals(AuxiliaryOutcome.Stale,e.run(AuxiliaryAction.Download(file)))
        assertTrue(c.all{it.first().endsWith("/print")})
        val (binary,reads)=fixture(Store(),version)
        assertEquals(AuxiliaryOutcome.Invalid,binary.run(AuxiliaryAction.Download(file.copy(title="flash/hotspot/a.png"))))
        assertEquals(1,reads.size)
    }
    @Test fun duplicateFileIdentityBlocksBeforeReadingContent() {
        val records=listOf(mapOf(".id" to "*3","name" to file.title,"size" to "3"),
            mapOf(".id" to "*5","name" to file.title,"size" to "3"))
        val (e,c)=fixture(Store(),version,dirs,ReadResult.Success(records))
        assertEquals(AuxiliaryOutcome.Unavailable,e.run(AuxiliaryAction.Preview(file)))
        assertEquals(3,c.size)
    }
    @Test fun findsBackupWithoutRemoteSessionOrExistingFile() {
        val store=Store()
        val path="flash/hotspot/hadramout-extra.txt"
        val id=store.save(path,"original")!!
        val (e,c)=fixture(store)
        val result=e.run(AuxiliaryAction.FindBackups(path)) as AuxiliaryOutcome.RecoveryList
        assertEquals(listOf(id),result.ids)
        assertTrue(c.isEmpty())
    }
    @Test fun recoveryFiltersUnreadableAndInvalidIdsAndPaths() {
        val path="flash/hotspot/hadramout-extra.txt"
        val valid=java.util.UUID.randomUUID().toString()
        val lost=java.util.UUID.randomUUID().toString()
        val store=object: PortalBackups {
            override fun save(path:String,contents:String):String?=null
            override fun load(path:String,id:String)=if(id==valid) "safe" else null
            override fun list(path:String)=listOf(valid,lost,"bad",valid)
        }
        val result=PortalRecovery.find(store,path) as AuxiliaryOutcome.RecoveryList
        assertEquals(listOf(valid),result.ids)
        assertEquals(2,result.unreadable)
        assertEquals(AuxiliaryOutcome.Invalid,PortalRecovery.find(store,"flash/hotspot/../hadramout-extra.txt"))
    }
    @Test fun downloadEligibilityRespectsLegacyLimit() {
        assertTrue(PortalDownload.eligibleForVersion(file,4096))
        assertFalse(PortalDownload.eligibleForVersion(file.copy(fields=mapOf("size" to "4097")),4096))
        assertFalse(PortalDownload.eligibleForVersion(file.copy(title="flash/hotspot/image.png"),4096))
        assertTrue(PortalDownload.eligibleForVersion(file.copy(title="flash/hotspot/image.png"),49152))
    }
}
