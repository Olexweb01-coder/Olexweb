package com.olexweb.meet.app

import com.olexweb.meet.app.look.Css
import com.olexweb.meet.app.look.Node
import com.olexweb.meet.app.look.Screen
import org.junit.Test

class CssTest {
    @Test fun values() {
        val sc = Screen(390f, 844f)
        val ma = Node("div", setOf("ma"), mapOf("data-theme" to "dark"))
        for (cls in listOf("btn go", "btn sm", "tile t1", "hello", "card", "top")) {
            val n = ma.child("div", cls)
            println(cls + " -> " + Css.of(n, sc).values.filterKeys { !it.startsWith("--") })
        }
        println("tile::after -> " + Css.of(ma.child("button", "tile t1").after(), sc).values.filterKeys { !it.startsWith("--") })
    }
}
