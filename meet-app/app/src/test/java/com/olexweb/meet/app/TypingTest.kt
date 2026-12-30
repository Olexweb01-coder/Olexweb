package com.olexweb.meet.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.olexweb.meet.app.look.Field
import com.olexweb.meet.app.look.Fonts
import com.olexweb.meet.app.look.Screen
import com.olexweb.meet.app.look.h
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Letters show in the box the moment they are typed or deleted, though the app itself hears of them after a short pause. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xhdpi", sdk = [34])
class TypingTest {
    @get:Rule val rule = createComposeRule()
    private fun drawn(t: String) = SemanticsMatcher("drawn \"$t\"") { n -> !n.config.contains(SemanticsProperties.EditableText) && (if (n.config.contains(SemanticsProperties.Text)) n.config[SemanticsProperties.Text].any { it.text == t } else false) }

    private fun check(kind: String, area: Boolean) {
        Fonts.init(org.robolectric.RuntimeEnvironment.getApplication().assets)
        var v by mutableStateOf("")
        rule.mainClock.autoAdvance = false
        rule.setContent { Box(Modifier.fillMaxSize()) { Page(h("div", "ma") { h(if (area) "textarea" else "input", "mt-in", attrs = mapOf("placeholder" to "Type here")).field = Field(v, kind, { v = it }, null, "t-$kind") }, Screen(390f, 844f), Modifier) } }
        rule.mainClock.advanceTimeBy(500)
        val box = rule.onNode(hasSetTextAction())
        box.performTextInput("Hello")
        rule.mainClock.advanceTimeByFrame()
        assertEquals("the app hears after the pause", "", v)
        rule.onNode(drawn(if (kind == "password") "\u2022".repeat(5) else "Hello"), useUnmergedTree = true).assertExists()
        rule.mainClock.advanceTimeBy(400)
        assertEquals("Hello", v)
        // deleting and editing in the middle show at once too, and the app's late echo never brings old letters back
        box.performTextReplacement("Help")
        rule.mainClock.advanceTimeByFrame()
        rule.onNode(drawn(if (kind == "password") "\u2022".repeat(4) else "Help"), useUnmergedTree = true).assertExists()
        box.performTextReplacement("Hel")
        rule.mainClock.advanceTimeByFrame()
        rule.onNode(drawn(if (kind == "password") "\u2022".repeat(3) else "Hel"), useUnmergedTree = true).assertExists()
        rule.mainClock.advanceTimeBy(400)
        assertEquals("Hel", v)
        rule.onNode(drawn(if (kind == "password") "\u2022".repeat(3) else "Hel"), useUnmergedTree = true).assertExists()
        // the app changes the value itself (a sent chat message is cleared): the box follows
        rule.runOnUiThread { v = "" }; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); rule.mainClock.advanceTimeBy(100)
        rule.onNode(drawn("Type here"), useUnmergedTree = true).assertExists()
    }
    @Test fun text() = check("text", false)
    @Test fun password() = check("password", false)
    @Test fun chat() = check("text", true)
}
