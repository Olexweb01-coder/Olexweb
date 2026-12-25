package com.olexweb.meet.app.call

import android.util.Base64
import org.json.JSONObject
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * p2p/keys.js: the meeting key, made and shared by the devices themselves (Olexweb's server never sees it). This phone
 * makes its own key pair when joining; Olexweb signs the public half into the ticket. The key keeper seals the meeting
 * key for each person so only their device can open it.
 */
object Keys {
    fun b64u(b: ByteArray): String = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    fun unb64u(s: String): ByteArray = Base64.decode(s, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

    class Device(val priv: PrivateKey, val pub: String) { internal val pairs = ConcurrentHashMap<String, SecretKeySpec>() }

    /** this device's key pair; `pub` goes to Olexweb with the join (the raw P-256 point, 87 characters) */
    fun deviceKey(): Device {
        val kp = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val w = (kp.public as ECPublicKey).w
        fun b32(n: BigInteger) = n.toByteArray().let { if (it.size > 32) it.copyOfRange(it.size - 32, it.size) else ByteArray(32 - it.size) + it }
        return Device(kp.private, b64u(byteArrayOf(4) + b32(w.affineX) + b32(w.affineY)))
    }
    private fun pubKey(raw: String, params: java.security.spec.ECParameterSpec): ECPublicKey {
        val b = unb64u(raw); require(b.size == 65 && b[0] == 4.toByte())
        val spec = ECPublicKeySpec(ECPoint(BigInteger(1, b.copyOfRange(1, 33)), BigInteger(1, b.copyOfRange(33, 65))), params)
        return KeyFactory.getInstance("EC").generatePublic(spec) as ECPublicKey
    }
    /** Olexweb's signature on a host's command for other cells of a big event (P-256, SHA-256, r||s as WebCrypto gives it) */
    fun verifyCmd(rawPub: String, s: String, sig: String): Boolean = runCatching {
        val rs = unb64u(sig); require(rs.size == 64)
        fun der(x: ByteArray): ByteArray { var i = 0; while (i < x.size - 1 && x[i] == 0.toByte()) i++; val t = x.copyOfRange(i, x.size); return if (t[0] < 0) byteArrayOf(0) + t else t }
        val r = der(rs.copyOfRange(0, 32)); val ss = der(rs.copyOfRange(32, 64))
        val body = byteArrayOf(2, r.size.toByte()) + r + byteArrayOf(2, ss.size.toByte()) + ss
        val d = byteArrayOf(0x30, body.size.toByte()) + body
        java.security.Signature.getInstance("SHA256withECDSA").run { initVerify(pubKey(rawPub, params)); update(s.toByteArray()); verify(d) }
    }.getOrDefault(false)
    private val params by lazy { (KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair().public as ECPublicKey).params }
    private fun pairKey(me: Device, theirPub: String, info: String): SecretKeySpec = me.pairs.getOrPut("$info|$theirPub") {
        if (me.pairs.size > 4000) me.pairs.clear()
        val ka = KeyAgreement.getInstance("ECDH"); ka.init(me.priv); ka.doPhase(pubKey(theirPub, params), true)
        SecretKeySpec(SFrame.hkdf(ka.generateSecret(), info.toByteArray(), 32), "AES")
    }
    private fun info(room: String, from: String, to: String) = "olexweb-meet key $room $from>$to"

    /** seal a meeting key for one person: only their device can open it, and they can tell it came from this device */
    fun sealFor(me: Device, theirPub: String, room: String, from: String, to: String, payload: JSONObject): String {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, pairKey(me, theirPub, info(room, from, to)), GCMParameterSpec(128, iv))
        return b64u(iv) + "." + b64u(c.doFinal(payload.toString().toByteArray()))
    }
    fun openFrom(me: Device, theirPub: String, room: String, from: String, to: String, sealed: String): JSONObject? = runCatching {
        val (iv, ct) = sealed.split(".").let { it[0] to it[1] }
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, pairKey(me, theirPub, info(room, from, to)), GCMParameterSpec(128, unb64u(iv)))
        JSONObject(String(c.doFinal(unb64u(ct))))
    }.getOrNull()

    /** who keeps the key: the person here longest (earliest join time; the id breaks a tie), among people with a key */
    fun keeper(people: List<JSONObject>): JSONObject? = people.filter { it.optString("k").isNotEmpty() }
        .minWithOrNull(compareBy<JSONObject>({ it.optDouble("j") }).thenComparator { a, b -> jsCompare(a.optString("i"), b.optString("i")) })
    /** JavaScript's string < (UTF-16 code units) */
    private fun jsCompare(a: String, b: String) = a.compareTo(b)
    /** a key's number: the round and a little of the keeper's id */
    fun kidFor(epoch: Long, keeperId: String): Long { var h = 0; for (c in keeperId) h = (h * 31 + c.code) and 0xffff; return epoch * 65536 + h }
    fun epochOf(kid: Long) = Math.floorDiv(kid, 65536L)
    fun newMeetingKey(): String = b64u(ByteArray(16).also { SecureRandom().nextBytes(it) })
}
