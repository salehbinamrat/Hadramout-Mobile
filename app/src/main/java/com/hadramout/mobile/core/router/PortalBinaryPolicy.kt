package com.hadramout.mobile.core.router

/** Restrict candidate binary creates to new, prefixed portal assets.
 * This policy alone does not establish a live portal directory or server support.
 */
internal object PortalBinaryPolicy {
    fun path(path:String):Boolean = SftpPolicy.path(path) &&
        Regex("hadramout-[a-z0-9][a-z0-9_-]{0,63}\\.(?:png|jpg|jpeg|gif|webp|ico|woff|woff2|ttf)").matches(path.substringAfterLast('/'))
    fun eligible(path:String,size:Int):Boolean = path(path) && size in 1..PortalDownload.MAX_BYTES
}
