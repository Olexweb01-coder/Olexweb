package com.olexweb.meet.app.call

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import com.olexweb.meet.app.net.Api
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom

/**
 * p2p/power.js: how much this phone can do for the others (Hub.kt rules 2). A big call is carried by the people in it:
 * whoever has a good line passes voices and pictures on to people who don't. A phone carries others only when it is
 * surely on Wi-Fi and fast enough; mobile data is protected, and a phone on it only passes on voices when the call needs it.
 */
object Power {
    const val PER_PERSON = 0.4                           // Mbps one carried person takes (voices, and a small picture)
    const val HAND_MB = 60.0                             // a phone on mobile data lets others go first after passing on this much in one call
    const val SAVER_MB = 15.0                            // the same for a phone on Data saver

    /** mobile: always (this app runs on phones); net "wifi", "mobile" or ""; save: the phone's own Data Saver; slow: 2G/3G speeds */
    data class Kind(val mobile: Boolean = true, val net: String = "", val save: Boolean = false, val slow: Boolean = false)
    @Volatile var app: Context? = null

    fun kind(): Kind {
        val c = app ?: return Kind()
        return runCatching {
            val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            val net = when { caps == null -> ""; caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "wifi"; caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"; else -> "" }
            val save = android.os.Build.VERSION.SDK_INT >= 24 && cm.isActiveNetworkMetered && cm.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
            // 2G/3G: what the network itself says it can bring down (a 3G line gives at most a few hundred kbps in practice)
            val slow = net == "mobile" && (caps?.linkDownstreamBandwidthKbps ?: Int.MAX_VALUE) in 1..1500
            Kind(true, net, save, slow)
        }.getOrDefault(Kind())
    }
    /** under 25% and not charging */
    fun low(): Boolean {
        val c = app ?: return false
        return runCatching {
            val b = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return false
            val level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val st = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
            level >= 0 && !charging && level.toDouble() / scale < 0.25
        }.getOrDefault(false)
    }

    class Me(val kind: Kind, val saver: Boolean, val up: Double?, val low: Boolean = false, val hidden: Boolean = false, val ease: Int = 0, val passedMB: Double = 0.0)
    /** up: measured upload in Mbps (null: not measured yet); ease: 0 to 3, how much this device had to slow down (Engine.kt) */
    fun slotsFor(o: Me): Int {
        if (o.saver || o.kind.save || o.low) return 0
        if (o.kind.mobile) return if (o.kind.net == "wifi" && !o.hidden && (o.up ?: 0.0) >= 2 && o.ease < 2) 3 else 0
        val u = if (o.up == null) 3 else minOf(12, Math.floor(o.up * 0.6 / PER_PERSON).toInt())
        return if (o.ease < 2) u else if (o.ease == 2) u shr 1 else u shr 2
    }
    /** 0: can't help now. 1 to 3: may pass on voices to 2 others when the call needs it, 1 asked first (Hub.kt) */
    fun handFor(o: Me): Int {
        if (o.kind.slow || o.low || o.hidden) return 0
        if (o.saver || o.kind.save) return if (o.passedMB < SAVER_MB) 2 else 3
        return if (o.kind.mobile) (if (o.passedMB < HAND_MB) 1 else 2) else 0
    }

    class Busy : Exception("busy")
    private var last: Pair<Long, Double>? = null
    fun forget() { last = null }
    /** the upload test: a few small random packets to Meet's own address, nothing kept there. A slow line stops after 96 KB. */
    fun uploadSpeed(api: Api): Double {
        last?.let { if (System.currentTimeMillis() - it.first < 10 * 60_000) return it.second }
        val rnd = SecureRandom()
        fun send(kb: Int): Double {
            val b = ByteArray(kb * 1024).also { rnd.nextBytes(it) }
            val t = System.nanoTime()
            val c = URL(api.base + "/api/meet/p2p/speed").openConnection() as HttpURLConnection
            c.requestMethod = "POST"; c.connectTimeout = 15_000; c.readTimeout = 15_000; c.doOutput = true; c.setFixedLengthStreamingMode(b.size)
            c.setRequestProperty("Content-Type", "application/octet-stream"); c.setRequestProperty("Origin", api.base); c.setRequestProperty("x-olexweb-app", "1")
            api.token?.let { c.setRequestProperty("Cookie", "__Host-meet_sess=$it") }
            c.outputStream.use { it.write(b) }
            val code = c.responseCode; runCatching { (if (code >= 400) c.errorStream else c.inputStream)?.use { it.readBytes() } }
            if (code == 429) throw Busy()
            if (code !in 200..299) throw IllegalStateException("no answer")
            return (System.nanoTime() - t) / 1e9
        }
        val rtt = send(1)                                // (the connection is already warm from joining)
        fun rate(kb: Int, t: Double) = kb * 8.192 / 1000 / maxOf(0.01, t - rtt)
        var up = rate(96, send(96))
        if (up > 1.2) up = maxOf(up, rate(640, send(640)))
        last = System.currentTimeMillis() to up
        return up
    }
}
