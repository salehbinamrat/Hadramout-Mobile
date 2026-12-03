package com.hadramout.mobile.core.router

import org.junit.Assert.*
import org.junit.Test

class PortalBinaryPreflightTest {
    private val dir="flash/hotspot"
    private val path="$dir/hadramout-logo.png"
    private val payload=PreparedPortalBinary.from(byteArrayOf(1,2,3))!!
    private val directory=mapOf(".id" to "*1","name" to dir,"type" to "directory")
    private val profiles=listOf(mapOf("html-directory" to dir))
    private fun check(target:String=path,entries:List<Map<String,String>>?=listOf(directory),
                      reported:List<Map<String,String>>?=profiles):AuxiliaryOutcome =
        PortalBinaryPreflight.check(target,payload){command ->
            when(command) {
                ReadCommand.PORTAL_PROFILES -> reported
                ReadCommand.PORTAL_FILES -> entries
                else -> error("unexpected command")
            }
        }
    @Test fun requiresExplicitExistingPortalDirectoryAndReturnsOnlyMetadata() {
        assertEquals(AuxiliaryOutcome.BinaryPreflightReady(path,payload.intent),check())
        assertEquals(AuxiliaryOutcome.Invalid,check("$dir/nested/hadramout-logo.png"))
        assertEquals(AuxiliaryOutcome.Invalid,check(reported=emptyList()))
        assertEquals(AuxiliaryOutcome.Unavailable,check(entries=emptyList()))
        assertEquals(AuxiliaryOutcome.Unavailable,check(entries=listOf(directory+("type" to "file"))))
    }
    @Test fun blocksExistingNamesIncludingCaseVariantsAndChildren() {
        for(name in listOf(path,path.uppercase(),"$path/child")){
            assertEquals(AuxiliaryOutcome.Stale,check(entries=listOf(directory,mapOf(".id" to "*2","name" to name))))
        }
    }
    @Test fun refusesIncompleteOrAmbiguousCatalog() {
        assertEquals(AuxiliaryOutcome.Unavailable,check(entries=null))
        assertEquals(AuxiliaryOutcome.Unavailable,check(reported=null))
        assertEquals(AuxiliaryOutcome.Unavailable,check(entries=listOf(directory,directory+("name" to "other"))))
        assertEquals(AuxiliaryOutcome.Unavailable,check(entries=listOf(directory,directory+(".id" to "*2"))))
        assertEquals(AuxiliaryOutcome.Unavailable,check(entries=listOf(directory,mapOf(".id" to "*2"))))
    }
    @Test fun unsafePathNeverQueriesRouter() {
        for(target in listOf("$dir/logo.png","$dir/hadramout-run.auto.rsc","$dir/../hadramout-logo.png")) {
            assertEquals(AuxiliaryOutcome.Invalid,PortalBinaryPreflight.check(target,payload){error("no query")})
        }
    }
}
