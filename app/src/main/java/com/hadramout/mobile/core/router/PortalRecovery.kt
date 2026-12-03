package com.hadramout.mobile.core.router

/** Local recovery even if a remote file no longer exists. No router commands.
 * Only existing scoped backup IDs that decrypt successfully are offered.
 */
internal object PortalRecovery {
    fun find(backups: PortalBackups,path: String): AuxiliaryOutcome {
        if (!AuxiliaryValidation.customPath(path)) return AuxiliaryOutcome.Invalid
        val candidates=backups.list(path).distinct().take(256)
        val valid=candidates.filter { id ->
            AuxiliaryValidation.backupId(id) &&
                backups.load(path,id)?.let { AuxiliaryValidation.text(it,PortalText.MODERN_LIMIT) }==true
        }
        return AuxiliaryOutcome.RecoveryList(path,valid,candidates.size-valid.size)
    }
}
