package com.olexweb.meet.app.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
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

/** Photos: loaded once and kept; Meet's own photos come signed in (a private photo shows only to its owner). */
object Photos {
    val cache = android.util.LruCache<String, Bitmap>(40)
    var base = "https://meet.olexweb.com"
    var cookie: () -> String? = { null }
    fun load(url: String): Bitmap? {
        cache.get(url)?.let { return it }
        val full = if (url.startsWith("/")) base + url else url
        return runCatching {
            val c = URL(full).openConnection() as HttpURLConnection
            c.connectTimeout = 8000; c.readTimeout = 10000
            if (full.startsWith("$base/")) cookie()?.let { c.setRequestProperty("Cookie", "__Host-meet_sess=$it"); c.setRequestProperty("x-olexweb-app", "1") }
            c.inputStream.use { BitmapFactory.decodeStream(it) }
        }.onFailure { System.err.println("photo: $full $it") }.getOrNull()?.also { cache.put(url, it) }
    }
}

@Composable
fun Photo(url: String, m: Modifier) {
    var bmp by remember(url) { mutableStateOf(Photos.cache.get(url)) }
    if (bmp == null) LaunchedEffect(url) { bmp = withContext(Dispatchers.IO) { Photos.load(url) } }
    bmp?.let { Image(it.asImageBitmap(), null, m.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop) }
}

@Composable
fun Logo(m: Modifier) {
    val ctx = LocalContext.current
    val bmp = remember { ctx.assets.open("img/logo-96.png").use { BitmapFactory.decodeStream(it) } }
    Image(bmp.asImageBitmap(), null, m.fillMaxSize(), contentScale = ContentScale.Fit)
}
