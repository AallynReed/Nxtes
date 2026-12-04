package net.mildhope.nxtes.ai

import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMarkdownTest {
    @Test
    fun stripsMarkersAndStylesText() {
        val s = chatMarkdown("## Título\n- **O que é:** o eixo *não* começa em 0\n1) `x = 2`\n\nfim")
        assertEquals("Título\n• O que é: o eixo não começa em 0\n1. x = 2\n\nfim", s.text)
        assertTrue(s.spanStyles.any { s.text.substring(it.start, it.end) == "O que é:" && it.item.fontWeight == FontWeight.Bold })
        assertTrue(s.spanStyles.any { s.text.substring(it.start, it.end) == "não" && it.item.fontStyle == FontStyle.Italic })
    }

    @Test
    fun leavesLoneMarkersAndProductsAlone() {
        assertEquals("2 * 3 = 6 e a_b", chatMarkdown("2 * 3 = 6 e a_b").text)
        assertEquals("**aberto", chatMarkdown("**aberto").text)
    }
}
