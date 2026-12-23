package com.olexweb.meet.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.olexweb.meet.app.look.Fonts
import com.olexweb.meet.app.look.Screen
import com.olexweb.meet.app.net.Api
import com.olexweb.meet.app.screens.Ctx
import com.olexweb.meet.app.screens.Photos
import com.olexweb.meet.app.screens.SignActions
import com.olexweb.meet.app.screens.SignIn
import com.olexweb.meet.app.screens.objs
import com.olexweb.meet.app.screens.signInScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

class Main : ComponentActivity() {
    private lateinit var api: Api
    private var signedIn by mutableStateOf(false)
    private var home by mutableStateOf<JSONObject?>(null)
    private var list by mutableStateOf<List<JSONObject>>(emptyList())
    private var page by mutableStateOf("home")
    private var drawer by mutableStateOf(false)
    private val sign = SignIn()
    internal val loaded get() = home != null && list.isNotEmpty()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge()
        Fonts.init(assets)
        api = Api(this)
        Photos.base = api.base; Photos.cookie = { api.token }
        signedIn = api.token != null
        handle(intent)
        val actions = SignActions(provider = ::signInOutside, email = ::email, link = { open(it) }, close = { moveTaskToBack(true) })
        setContent {
            LaunchedEffect(signedIn) { if (signedIn) load() else providers() }
            LaunchedEffect(sign.wait) { if (sign.wait > 0) { delay(1000); sign.wait-- } }
            BackHandler(drawer || page != "home") { if (drawer) drawer = false else page = "home" }
            val h = home; val l = list; val pg = page; val dr = drawer; val inside = signedIn
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val sc = Screen(maxWidth.value, maxHeight.value)
                val tree = if (inside) meetApp(Ctx(h, l, "dark", nav = { page = it; drawer = false }), pg, dr) { drawer = it } else signInScreen(sign, actions)
                Page(tree, sc, Modifier.fillMaxSize())
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }

    private suspend fun load() {
        val h = withContext(Dispatchers.IO) { runCatching { api.home() } }
        h.onSuccess { home = it }.onFailure { if (api.token == null) signedIn = false }
        withContext(Dispatchers.IO) { runCatching { api.mine().optJSONArray("meetings").objs() } }.onSuccess { list = it }
    }
    private suspend fun providers() {
        withContext(Dispatchers.IO) { runCatching { api.me().optJSONArray("providers").objs() } }.onSuccess { sign.providers = it }
    }

    private fun email(body: JSONObject, done: (JSONObject) -> Unit) {
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching { api.call("/api/meet/email", body) }.getOrElse { e -> JSONObject().put("error", (e as? Api.Fail)?.body?.optString("error")?.takeIf { it.isNotEmpty() } ?: "That didn\u2019t work. Try again.") }
            }
            val token = r.optString("token")
            if (token.isNotEmpty()) { api.token = token; signedIn = true }
            done(r)
        }
    }

    // Google, LinkedIn and GitHub sign in in the phone's browser and come back with a one-time code (lib/meet/apphandoff.js)
    private fun signInOutside(provider: String) {
        val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val verifier = b64u(raw)
        val challenge = b64u(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        getSharedPreferences("olexweb-meet", MODE_PRIVATE).edit().putString("verifier", verifier).apply()
        open(api.base + "/api/meet/auth/" + provider + "?app=" + challenge)
    }
    private fun handle(intent: Intent?) {
        val u = intent?.data ?: return
        setIntent(Intent(this, Main::class.java))
        if (u.scheme == "olexwebmeet" && u.host == "signin") {
            val prefs = getSharedPreferences("olexweb-meet", MODE_PRIVATE)
            val c = u.getQueryParameter("c"); val v = prefs.getString("verifier", null)
            if (c == null || v == null) return
            prefs.edit().remove("verifier").apply()
            lifecycleScope.launch {
                val token = withContext(Dispatchers.IO) { runCatching { api.call("/api/meet/auth/app?json=1&c=" + Uri.encode(c) + "&v=" + Uri.encode(v)).optString("token") }.getOrNull() }
                if (token.isNullOrEmpty()) say("That sign-in didn\u2019t finish. Try again.") else { api.token = token; signedIn = true }
            }
        }
    }
    private fun open(url: String) = runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.onFailure { say("Couldn\u2019t open the browser.") }
    private fun say(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()
    private fun b64u(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP or Base64.NO_PADDING or Base64.URL_SAFE)
}
