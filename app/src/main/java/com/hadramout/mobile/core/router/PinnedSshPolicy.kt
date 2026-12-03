package com.hadramout.mobile.core.router

import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session

/** Shared negotiation and host trust policy. Authentication is deliberately
 * chosen by the caller (production password, isolated lab ephemeral public key). */
internal object PinnedSshPolicy {
    fun session(ssh: JSch,username: String,host: String,port: Int,pin: String,authentication: String): Session {
        require(SftpPolicy.validPin(pin) && port in 1..65535 && authentication in setOf("password","publickey"))
        ssh.setHostKeyRepository(PinnedHostKey(host,port,pin))
        return ssh.getSession(username,host,port).also { session ->
            session.setConfig("StrictHostKeyChecking","yes")
            session.setConfig("PreferredAuthentications",authentication)
            session.setConfig("MaxAuthTries","1")
            session.setConfig("kex","curve25519-sha256,ecdh-sha2-nistp256,diffie-hellman-group14-sha256")
            session.setConfig("server_host_key","ssh-ed25519,ecdsa-sha2-nistp256,rsa-sha2-512,rsa-sha2-256")
            session.setConfig("cipher.c2s","aes256-ctr,aes128-ctr")
            session.setConfig("cipher.s2c","aes256-ctr,aes128-ctr")
            session.setConfig("mac.c2s","hmac-sha2-256,hmac-sha2-512")
            session.setConfig("mac.s2c","hmac-sha2-256,hmac-sha2-512")
            session.setConfig("compression.c2s","none")
            session.setConfig("compression.s2c","none")

        }
    }
}
