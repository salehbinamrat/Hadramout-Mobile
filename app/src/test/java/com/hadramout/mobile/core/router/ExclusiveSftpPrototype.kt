package com.hadramout.mobile.core.router

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Test-only SFTP v3 experiment, intentionally absent from APK/AAB. SSH transport,
 * portal scope, durable recovery, and real RouterOS integration are separate gates.
 * Acknowledged is NOT verified content; Verified means exact read-back, not power-loss durability.
 */
internal object ExclusiveSftpPrototype {
    enum class Result { Invalid, Refused, Unknown, Acknowledged, Verified }
    private const val MAX_PACKET = 32768
    private const val CHUNK = 16384
    private const val OPEN_EXCLUSIVE = 0x02 or 0x08 or 0x20 // WRITE | CREAT | EXCL; never TRUNC
    private class BadPacket: IOException("Unexpected SFTP response")

    fun eligible(path: String, size: Int): Boolean = PortalBinaryPolicy.eligible(path,size)

    fun create(input: InputStream,output: OutputStream,path: String,bytes: ByteArray): Result =
        transfer(input,output,path,bytes,false,false)

    fun createVerified(input: InputStream,output: OutputStream,path: String,bytes: ByteArray): Result =
        transfer(input,output,path,bytes,true,false)

    // Test the same absolute root mapping used by the production read transport.
    fun createVerifiedAbsolute(input:InputStream,output:OutputStream,path:String,bytes:ByteArray):Result =
        transfer(input,output,path,bytes,true,true)

    private fun transfer(input: InputStream,output: OutputStream,path: String,bytes: ByteArray,verify: Boolean,absolute:Boolean): Result {
        if(!eligible(path,bytes.size)) return Result.Invalid
        val wirePath=if(absolute) "/$path" else path
        val data=bytes.copyOf()
        val reader=DataInputStream(input)
        val writer=DataOutputStream(output)
        var id=0
        var opening=false
        fun packet(type: Int,body: DataOutputStream.()->Unit) {
            val buffer=ByteArrayOutputStream()
            DataOutputStream(buffer).apply { writeByte(type);body();flush() }
            val p=buffer.toByteArray()
            if(p.size !in 1..MAX_PACKET) throw BadPacket()
            writer.writeInt(p.size);writer.write(p);writer.flush()
        }
        fun receive(): DataInputStream {
            val length=reader.readInt()
            if(length !in 1..MAX_PACKET) throw BadPacket()
            val payload=ByteArray(length)
            reader.readFully(payload)
            return DataInputStream(ByteArrayInputStream(payload))
        }
        fun request(type: Int,body: DataOutputStream.()->Unit): Pair<Int,DataInputStream> {
            val next=++id
            packet(type){writeInt(next);body()}
            val p=receive()
            val response=p.readUnsignedByte()
            if(p.readInt()!=next) throw BadPacket()
            return response to p
        }
        fun status(reply: Pair<Int,DataInputStream>): Int {
            val (type,p)=reply
            if(type!=101) throw BadPacket()
            val code=p.readInt()
            // SFTP v3 status includes message and language. Consume without logging.
            p.blob(MAX_PACKET)
            p.blob(MAX_PACKET)
            if(p.available()!=0) throw BadPacket()
            return code
        }
        return try {
            packet(1){writeInt(3)}
            val version=receive()
            if(version.readUnsignedByte()!=2 || version.readInt()!=3) return Result.Refused
            var extensions=0
            while(version.available()>0) {
                if(++extensions>64) throw BadPacket()
                version.blob(MAX_PACKET);version.blob(MAX_PACKET)
            }
            opening=true
            val open=request(3){blob(wirePath.toByteArray(Charsets.UTF_8));writeInt(OPEN_EXCLUSIVE);writeInt(0)}
            if(open.first==101) return if(status(open)!=0) Result.Refused else Result.Unknown
            if(open.first!=102) return Result.Unknown
            val handle=open.second.blob(256)
            if(handle.isEmpty() || open.second.available()!=0) return Result.Unknown
            var offset=0
            while(offset<data.size) {
                val count=minOf(CHUNK,data.size-offset)
                if(status(request(6){blob(handle);writeLong(offset.toLong());writeInt(count);write(data,offset,count)})!=0)
                    return Result.Unknown
                offset+=count
            }
            if(status(request(4){blob(handle)})!=0) return Result.Unknown
            if(!verify) return Result.Acknowledged
            // Reopen READ only. Never create, truncate or repair on verification failure.
            val reopened=request(3){blob(wirePath.toByteArray(Charsets.UTF_8));writeInt(1);writeInt(0)}
            if(reopened.first!=102) return Result.Unknown
            val readHandle=reopened.second.blob(256)
            if(readHandle.isEmpty() || reopened.second.available()!=0) return Result.Unknown
            offset=0
            // Accept short positive reads; cap requests to prevent a pathological peer
            // from stretching verification indefinitely. Outer caller owns deadline.
            var reads=0
            while(offset<data.size) {
                if(++reads>256) return Result.Unknown
                val count=minOf(CHUNK,data.size-offset)
                val response=request(5){blob(readHandle);writeLong(offset.toLong());writeInt(count)}
                if(response.first!=103) return Result.Unknown
                val part=response.second.blob(count)
                if(part.isEmpty() || response.second.available()!=0) return Result.Unknown
                val equal=part.indices.all { part[it]==data[offset+it] }
                part.fill(0)
                if(!equal) return Result.Unknown
                offset+=part.size
            }
            // Require explicit EOF at exactly the expected length.
            val eof=request(5){blob(readHandle);writeLong(data.size.toLong());writeInt(1)}
            if(eof.first!=101 || status(eof)!=1) return Result.Unknown
            if(status(request(4){blob(readHandle)})!=0) Result.Unknown else Result.Verified
        } catch(_: IOException) { if(opening) Result.Unknown else Result.Refused }
        finally { data.fill(0) }
    }
    private fun DataOutputStream.blob(data: ByteArray) { writeInt(data.size);write(data) }
    private fun DataInputStream.blob(max: Int): ByteArray {
        val size=readInt()
        if(size !in 0..max || size>available()) throw BadPacket()
        return ByteArray(size).also { readFully(it) }
    }
}
