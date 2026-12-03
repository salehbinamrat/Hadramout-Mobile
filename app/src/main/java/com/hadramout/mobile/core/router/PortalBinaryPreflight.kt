package com.hadramout.mobile.core.router

/** Read-only preliminary scope check. No permission to upload is inferred.
 * Only direct children of an explicitly reported portal directory qualify.
 * Recheck immediately before any eventual mutation; concurrent changes remain possible.
 */
internal object PortalBinaryPreflight {
    fun check(path:String,payload:PreparedPortalBinary,
              read:(ReadCommand)->List<Map<String,String>>?):AuxiliaryOutcome {
        if(!PortalBinaryPolicy.eligible(path,payload.intent.size)) return AuxiliaryOutcome.Invalid
        val parent=path.substringBeforeLast('/')
        val profiles=read(ReadCommand.PORTAL_PROFILES) ?: return AuxiliaryOutcome.Unavailable
        val dirs=profiles.flatMap{listOfNotNull(it["html-directory"],it["html-directory-override"])}
            .mapNotNull(PortalPath::directory).toSet()
        if(parent !in dirs) return AuxiliaryOutcome.Invalid
        val entries=read(ReadCommand.PORTAL_FILES) ?: return AuxiliaryOutcome.Unavailable
        val ids=mutableSetOf<String>()
        val names=mutableSetOf<String>()
        for(row in entries) {
            val id=row[".id"]?.takeIf(HotspotValidation::id) ?: return AuxiliaryOutcome.Unavailable
            val name=row["name"]?.takeIf{it.isNotBlank()} ?: return AuxiliaryOutcome.Unavailable
            if(!ids.add(id) || !names.add(name.lowercase(java.util.Locale.ROOT))) return AuxiliaryOutcome.Unavailable
            if(name.equals(path,true)||name.startsWith("$path/",true)) return AuxiliaryOutcome.Stale
        }
        val directory=entries.singleOrNull{it["name"]==parent} ?: return AuxiliaryOutcome.Unavailable
        if(!directory["type"].equals("directory",true)) return AuxiliaryOutcome.Unavailable
        return AuxiliaryOutcome.BinaryPreflightReady(path,payload.intent)
    }
}
