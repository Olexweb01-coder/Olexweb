package com.olexweb.meet.app.look

import android.content.res.AssetManager
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight

/**
 * Meet's own fonts: the same variable font files the website serves (Mona Sans for text, Hubot Sans for headings),
 * set to the exact weight and width each element asks for, like the browser does.
 */
object Fonts {
    /** Mona Sans and Hubot Sans share one set of line metrics (hhea and OS/2: 1090 up, 320 down, per 1000). */
    const val ASC = 1.09f; const val DESC = 0.32f; const val CONTENT = ASC + DESC
    /** the height of a small x (Hubot and Mona: 515 and 517 of 1000), for vertical-align: middle */
    const val XH = 0.515f
    private var assets: AssetManager? = null
    private val families = HashMap<String, FontFamily>()
    fun init(a: AssetManager) { assets = a; families.clear() }

    /** One family per font and width; inside it, one entry per weight the style sheet can ask for. */
    @OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
    private fun family(file: String, stretch: Float): FontFamily = families.getOrPut("$file@$stretch") {
        val a = assets ?: return@getOrPut FontFamily.Default
        // Android 7 can't set a font's weight and width itself: it gets ready-made copies (widths 100 and 110, weights 400 to 900), the nearest to what the style asks
        if (android.os.Build.VERSION.SDK_INT < 26) return@getOrPut FontFamily((100..900 step 10).map { w ->
            Font("fonts/old/$file-${if (stretch < 105f) 100 else 110}-${(((w + 50) / 100) * 100).coerceIn(400, 900)}.ttf", a, FontWeight(w))
        })
        FontFamily((100..900 step 10).map { w ->
            Font("fonts/$file.ttf", a, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w.coerceIn(200, 900)), FontVariation.width(stretch.coerceIn(75f, 125f))))
        })
    }

    /** line-height: normal, as the font's own metrics give it (Roboto for the system font). */
    fun normal(st: Style): Float = if (isSystem(st)) 1.172f else CONTENT
    private fun isSystem(st: Style) = st["font-family"]?.let { f -> !f.contains("mona", true) && !f.contains("hubot", true) } ?: false
    fun stretch(st: Style): Float = when (val v = st["font-stretch"] ?: "normal") {
        "normal" -> 100f; "condensed" -> 75f; "semi-condensed" -> 87.5f; "semi-expanded" -> 112.5f; "expanded" -> 125f
        else -> v.removeSuffix("%").toFloatOrNull() ?: 100f
    }
    fun family(st: Style): FontFamily {
        if (isSystem(st)) return FontFamily.Default
        val f = st["font-family"] ?: return family("mona", stretch(st))
        // the first of Meet's two fonts named in the list
        val hub = f.indexOf("hubot", ignoreCase = true); val mon = f.indexOf("mona", ignoreCase = true)
        val file = if (hub >= 0 && (mon < 0 || hub < mon)) "hubot" else "mona"
        return family(file, stretch(st))
    }
}
