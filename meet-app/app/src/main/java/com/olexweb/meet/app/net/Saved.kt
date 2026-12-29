package com.olexweb.meet.app.net

import android.content.Context
import org.json.JSONObject
import java.io.File

/** The last Home, meeting list, account and leaderboard seen, kept on the phone so each page shows at once and is read
 *  again quietly behind it. Only for the account signed in now: cleared at sign-out and whenever the account changes.
 *  Earnings and payout details are never kept. */
object Saved {
    @Volatile private var dir: File? = null
    fun init(c: Context) { if (dir == null) dir = File(c.filesDir, "saved") }
    fun get(key: String): JSONObject? = dir?.let { d -> runCatching { JSONObject(File(d, "$key.json").readText()) }.getOrNull() }
    fun put(key: String, j: JSONObject) {
        val d = dir ?: return
        runCatching { d.mkdirs(); val t = File(d, "$key.part"); t.writeText(j.toString()); t.renameTo(File(d, "$key.json")) }
    }
    fun forget() { runCatching { dir?.listFiles()?.forEach { it.delete() } }; com.olexweb.meet.app.screens.Photos.forget() }
}
