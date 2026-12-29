package com.olexweb.meet.app.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.shape.CircleShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** Photos: kept on the phone between openings (cleared at sign-out), drawn at screen size, read again quietly once per
 *  opening in case one changed. Meet's own photos come signed in (a private photo shows only to its owner). */
object Photos {
    val cache = android.util.LruCache<String, Bitmap>(60)
    var base = "https://meet.olexweb.com"
    var cookie: () -> String? = { null }
    /** where photos are kept on the phone (set by the app as it starts) */
    @Volatile var dir: java.io.File? = null
    private const val MAX_SIDE = 720          // the widest a photo is ever shown, in pixels
    private const val KEEP = 40L * 1024 * 1024 // at most this much kept on the phone; the oldest go first
    private val fresh = java.util.Collections.synchronizedSet(HashSet<String>())   // read from Meet in this opening
    private fun fileOf(url: String): java.io.File? = dir?.let { d ->
        val h = java.security.MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
        java.io.File(d, h)
    }
    private fun decode(b: ByteArray): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(b, 0, b.size, o)
        var s = 1; while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= MAX_SIDE) s *= 2
        return BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = s })
    }
    private fun fetch(url: String): ByteArray? {
        val full = if (url.startsWith("/")) base + url else url
        return runCatching {
            val c = URL(full).openConnection() as HttpURLConnection
            c.connectTimeout = 8000; c.readTimeout = 10000
            if (full.startsWith("$base/")) cookie()?.let { c.setRequestProperty("Cookie", "__Host-meet_sess=$it"); c.setRequestProperty("x-olexweb-app", "1") }
            if (c.responseCode != 200) { c.disconnect(); null } else c.inputStream.use { it.readBytes() }
        }.onFailure { System.err.println("photo: $full $it") }.getOrNull()
    }
    private fun keep(url: String, b: ByteArray) {
        val f = fileOf(url) ?: return
        runCatching {
            f.parentFile?.mkdirs(); val t = java.io.File(f.path + ".part"); t.writeBytes(b); t.renameTo(f)
            val all = f.parentFile?.listFiles()?.sortedByDescending { it.lastModified() } ?: return
            var sum = 0L; for (x in all) { sum += x.length(); if (sum > KEEP) x.delete() }
        }
    }
    /** what's on the phone at once, else from Meet */
    fun load(url: String): Bitmap? {
        cache.get(url)?.let { return it }
        val f = fileOf(url)
        val kept = f?.takeIf { it.isFile }?.let { runCatching { decode(it.readBytes()) }.getOrNull() }
        if (kept != null) { cache.put(url, kept); f.setLastModified(System.currentTimeMillis()); return kept }
        val b = fetch(url) ?: return null
        fresh.add(url); keep(url, b)
        return decode(b)?.also { cache.put(url, it) }
    }
    /** read a kept photo again from Meet once per opening; the new one shows from then on */
    fun recheck(url: String): Bitmap? {
        if (!fresh.add(url) || fileOf(url)?.isFile != true) return null
        val b = fetch(url) ?: return null
        val old = fileOf(url)?.let { runCatching { it.readBytes() }.getOrNull() }
        if (old != null && old.contentEquals(b)) return null
        keep(url, b); return decode(b)?.also { cache.put(url, it) }
    }
    /** sign-out, another account, or a new photo of one's own */
    fun forget() { cache.evictAll(); fresh.clear(); runCatching { dir?.listFiles()?.forEach { it.delete() } } }
}

@Composable
fun Photo(url: String, m: Modifier) {
    var bmp by remember(url) { mutableStateOf(Photos.cache.get(url)) }
    LaunchedEffect(url) {
        if (bmp == null) bmp = withContext(Dispatchers.IO) { Photos.load(url) }
        withContext(Dispatchers.IO) { Photos.recheck(url) }?.let { bmp = it }
    }
    val b = bmp
    // the photo's place stays the same while it comes: a soft circle, then the photo
    if (b != null) Image(b.asImageBitmap(), null, m.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
    else androidx.compose.foundation.layout.Box(m.fillMaxSize().clip(CircleShape).background(androidx.compose.ui.graphics.Color(0x14FFFFFF)))
}

@Composable
fun Logo(m: Modifier) {
    val ctx = LocalContext.current
    val bmp = remember { ctx.assets.open("img/logo-96.png").use { BitmapFactory.decodeStream(it) } }
    Image(bmp.asImageBitmap(), null, m.fillMaxSize(), contentScale = ContentScale.Fit)
}
