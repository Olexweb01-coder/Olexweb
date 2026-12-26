package com.olexweb.meet.app.call

import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * SFrame (RFC 9605), cipher suite AES_128_GCM_SHA256_128, exactly as Meet's browsers do it (p2p/sframe.js and
 * e2ee.worker.js): every piece of sound and picture is sealed on this phone, so only people holding the meeting key
 * can open it. Each person seals with their own key made from the meeting key and their id.
 */
object SFrame {
    private const val SUITE = 0x0004; private const val NK = 16; private const val NN = 12

    class Key(val key: SecretKeySpec, val salt: ByteArray)

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key.takeIf { it.isNotEmpty() } ?: ByteArray(32), "HmacSHA256")); doFinal(data) }
    /** HKDF-SHA256 with an empty salt (Web Crypto's deriveBits with salt = new Uint8Array(0)) */
    fun hkdf(base: ByteArray, info: ByteArray, len: Int): ByteArray {
        val prk = hmac(ByteArray(32), base)
        val out = java.io.ByteArrayOutputStream(); var t = ByteArray(0); var i = 1
        while (out.size() < len) { t = hmac(prk, t + info + byteArrayOf(i.toByte())); out.write(t); i++ }
        return out.toByteArray().copyOf(len)
    }
    private fun u64(n: Long) = ByteArray(8) { i -> (n ushr (8 * (7 - i))).toByte() }
    fun deriveKey(base: ByteArray, kid: Long): Key {
        val tail = u64(kid) + byteArrayOf((SUITE shr 8).toByte(), (SUITE and 0xff).toByte())
        val key = hkdf(base, "SFrame 1.0 Secret key ".toByteArray() + tail, NK)
        val salt = hkdf(base, "SFrame 1.0 Secret salt ".toByteArray() + tail, NN)
        return Key(SecretKeySpec(key, "AES"), salt)
    }
    private fun minBytes(n: Long): ByteArray { val out = ArrayList<Byte>(); var v = n; do { out.add(0, (v and 0xff).toByte()); v = v ushr 8 } while (v != 0L); return out.toByteArray() }
    fun encodeHeader(kid: Long, ctr: Long): ByteArray {
        var first = 0; var extra = ByteArray(0)
        if (kid in 0..7) first = first or (kid.toInt() shl 4) else { val b = minBytes(kid); first = first or 0x80 or ((b.size - 1) shl 4); extra += b }
        if (ctr in 0..7) first = first or ctr.toInt() else { val b = minBytes(ctr); first = first or 0x08 or (b.size - 1); extra += b }
        return byteArrayOf(first.toByte()) + extra
    }
    class Header(val kid: Long, val ctr: Long, val len: Int)
    fun decodeHeader(buf: ByteArray, at: Int = 0): Header? {
        if (buf.size <= at) return null
        val f = buf[at].toInt() and 0xff; var o = at + 1
        fun read(n: Int): Long? { if (o + n > buf.size) return null; var v = 0L; for (i in 0 until n) v = (v shl 8) or (buf[o + i].toLong() and 0xff); o += n; return v }
        val kid = if (f and 0x80 != 0) read(((f shr 4) and 7) + 1) ?: return null else ((f shr 4) and 7).toLong()
        val ctr = if (f and 0x08 != 0) read((f and 7) + 1) ?: return null else (f and 7).toLong()
        return Header(kid, ctr, o - at)
    }
    private fun nonce(salt: ByteArray, ctr: Long): ByteArray { val n = salt.copyOf(); val c = u64(ctr); for (i in 0 until 8) n[NN - 8 + i] = (n[NN - 8 + i].toInt() xor c[i].toInt()).toByte(); return n }

    fun seal(k: Key, kid: Long, ctr: Long, plain: ByteArray, meta: ByteArray = ByteArray(0)): ByteArray {
        val header = encodeHeader(kid, ctr)
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, k.key, GCMParameterSpec(128, nonce(k.salt, ctr))); c.updateAAD(header + meta)
        return header + c.doFinal(plain)
    }
    fun open(getKey: (Long) -> Key?, data: ByteArray, meta: ByteArray = ByteArray(0)): ByteArray? {
        val h = decodeHeader(data) ?: return null
        val k = getKey(h.kid) ?: return null
        return runCatching { val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, k.key, GCMParameterSpec(128, nonce(k.salt, h.ctr))); c.updateAAD(data.copyOfRange(0, h.len) + meta); c.doFinal(data, h.len, data.size - h.len) }.getOrNull()
    }
}

/** e2ee.worker.js: the meeting keys, who I am, which key I seal with, and sealing/opening each frame. */
class Sealer {
    @Volatile var me: String? = null
    @Volatile var sendKid: Long? = null
    private val meeting = ConcurrentHashMap<Long, ByteArray>()
    private val derived = ConcurrentHashMap<String, SFrame.Key>()
    private var ctr = (Math.random() * (1L shl 24)).toLong() * (1L shl 24)   // never repeats for this person and key
    val stats = longArrayOf(0, 0, 0, 0)                                    // sealed, opened, dropped, no key
    /** when something last arrived (and could be opened) on each receiving lane: the engine's guard reads it */
    val arrived = ConcurrentHashMap<Int, Long>()
    /** people whose sound came sealed with a key this device doesn't have (the engine asks them for it) */
    val miss: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun key(kid: Long, raw: ByteArray) { meeting[kid] = raw }
    fun forget(kid: Long) { meeting.remove(kid); derived.keys.removeAll { it.startsWith("$kid:") } }
    fun personKey(kid: Long, who: String): SFrame.Key? {
        val raw = meeting[kid] ?: return null
        return derived.getOrPut("$kid:$who") { SFrame.deriveKey(SFrame.hkdf(raw, "olexweb-meet sender $who".toByteArray(), 16), kid) }
    }
    /** VP8 needs its first bytes readable for the packets to be made (10 on a key frame, 3 otherwise); sound needs none */
    private fun clear(video: Boolean, vp8: Boolean, key: Boolean) = if (!video || !vp8) 0 else if (key) 10 else 3

    /** null = send nothing (no key yet: never anything readable) */
    fun seal(data: ByteArray, video: Boolean, vp8: Boolean, keyFrame: Boolean): ByteArray? {
        val kid = sendKid; val who = me
        val k = if (kid != null && who != null) personKey(kid, who) else null
        if (k == null || kid == null) { stats[3]++; return null }
        val n = minOf(clear(video, vp8, keyFrame), data.size)
        val c = synchronized(this) { ctr++ }
        val sealed = SFrame.seal(k, kid, c, data.copyOfRange(n, data.size), data.copyOfRange(0, n))
        stats[0]++
        return data.copyOfRange(0, n) + sealed
    }
    /** null = drop it (never played as noise) */
    fun open(data: ByteArray, peer: String, video: Boolean, vp8: Boolean, keyFrame: Boolean): ByteArray? {
        fun read(n: Int): ByteArray? = if (data.size <= n + 17) null else SFrame.open({ kid -> if (!meeting.containsKey(kid)) miss += peer; personKey(kid, peer) }, data.copyOfRange(n, data.size), data.copyOfRange(0, n))?.let { data.copyOfRange(0, n) + it }
        var plain = read(minOf(clear(video, vp8, keyFrame), data.size))
        // some browsers don't say which format a picture is in, so the other side may have left a different start readable
        if (plain == null && video) for (n in listOf(0, if (keyFrame) 10 else 3)) { plain = read(minOf(n, data.size)); if (plain != null) break }
        if (plain == null) { stats[2]++; return null }
        stats[1]++; return plain
    }
}
