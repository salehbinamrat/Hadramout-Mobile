package com.hadramout.mobile.core.router

import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/** Read-only, bounded export of portal assets. No arbitrary path or remote write.
 * Two complete reads reduce (not eliminate) concurrent modification risk.
 */
internal object PortalDownload {
    const val MAX_BYTES = 256 * 1024
    const val CHUNK_BYTES = 16 * 1024
    private val extensions=setOf("html","htm","css","js","json","txt","svg","png","jpg","jpeg","gif","webp","ico","woff","woff2","ttf")
    fun validPath(path: String) = PortalPath.directory(path)==path && path.contains('/') &&
        path.substringAfterLast('.').lowercase() in extensions
    fun eligible(row: CatalogRow): Boolean = HotspotValidation.id(row.id) && validPath(row.title) &&
        row.fields["size"]?.toIntOrNull()?.let { it in 1..MAX_BYTES }==true &&
        row.fields["type"]?.equals("directory",true)!=true
    fun eligibleForVersion(row: CatalogRow, textLimit: Int): Boolean =
        eligible(row) && (textLimit==PortalText.MODERN_LIMIT ||
            (textLimit==PortalText.LEGACY_LIMIT && AuxiliaryValidation.file(row) &&
                row.fields["size"]?.toIntOrNull()?.let { it in 1..textLimit }==true))
    fun sha(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 255) }

    fun read(row: CatalogRow, version: String, query: (ReadCommand)->List<Map<String,String>>?,
             chunk: (String,Int,Int)->ByteArray?): AuxiliaryOutcome {
        if (PortalText.limit(version)!=PortalText.MODERN_LIMIT || !eligible(row)) return AuxiliaryOutcome.Invalid
        fun scope(): Boolean {
            val dirs=query(ReadCommand.PORTAL_PROFILES)?.flatMap { listOfNotNull(it["html-directory"],it["html-directory-override"]) }
                ?.mapNotNull(PortalPath::directory)?.toSet() ?: return false
            return PortalPath.inDirectories(row.title,dirs)
        }
        val size=row.fields.getValue("size").toInt()
        fun metadata(): Map<String,String>? {
            val records=query(ReadCommand.PORTAL_FILES) ?: return null
            if(records.count { it[".id"]==row.id }!=1 || records.count { it["name"]==row.title }!=1) return null
            val actual=records.singleOrNull { it[".id"]==row.id && it["name"]==row.title } ?: return null
            if(actual["size"]?.toIntOrNull()!=size || actual["type"]!=row.fields["type"] ||
                actual["type"]?.equals("directory",true)==true) return null
            return actual.filterKeys { it in setOf(".id","name","size","type") }
        }
        fun pass(): ByteArray? {
            val bytes=ByteArray(size)
            var offset=0
            while(offset<size) {
                val count=minOf(CHUNK_BYTES,size-offset)
                val part=chunk(row.title,offset,count) ?: return null
                if(part.size!=count) return null
                part.copyInto(bytes,offset)
                offset+=count
            }
            return bytes
        }
        if(!scope()) return AuxiliaryOutcome.Unavailable
        val before=metadata() ?: return AuxiliaryOutcome.Stale
        val first=pass() ?: return AuxiliaryOutcome.Unavailable
        if(!scope() || metadata()!=before) return AuxiliaryOutcome.Stale
        val second=pass() ?: return AuxiliaryOutcome.Unavailable
        if(!scope() || metadata()!=before || !first.contentEquals(second)) return AuxiliaryOutcome.Stale
        return AuxiliaryOutcome.Downloaded(row.title,first)
    }

    enum class Comparison { Exact, LocalShorter, LocalLonger, Different, Unavailable }

    /** Compares at most remote length+1 bytes. Length differences are classified
     * as prefixes only if all common bytes match. This cannot prove why a
     * difference arose; a matching prefix is not permission to resume a write. */
    fun compare(input: InputStream, expected: ByteArray): Comparison {
        if(expected.size !in 1..MAX_BYTES) return Comparison.Unavailable
        val buffer=ByteArray(4096)
        var offset=0
        var equal=true
        try {
            while(offset<expected.size) {
                val n=input.read(buffer,0,minOf(buffer.size,expected.size-offset))
                if(n<0) return if(equal) Comparison.LocalShorter else Comparison.Different
                if(n==0) return Comparison.Unavailable
                for(i in 0 until n) if(buffer[i]!=expected[offset+i]) equal=false
                offset+=n
            }
            val extra=input.read()
            return when {
                !equal -> Comparison.Different
                extra!=-1 -> Comparison.LocalLonger
                else -> Comparison.Exact
            }
        } catch(_: java.io.IOException) { return Comparison.Unavailable }
        finally { buffer.fill(0) }
    }
    fun matches(input: InputStream, expected: ByteArray): Boolean = compare(input,expected)==Comparison.Exact
}
