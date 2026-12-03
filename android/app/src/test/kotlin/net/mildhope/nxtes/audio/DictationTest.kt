package net.mildhope.nxtes.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class DictationTest {
    @Test
    fun startsSentencesWithACapital() {
        assertEquals("Olá mundo", Dictation.append("", "olá mundo"))
        assertEquals("Olá. Tudo bem", Dictation.append("Olá.", "tudo bem"))
        assertEquals("Olá tudo bem", Dictation.append("Olá", "tudo bem"))
    }

    @Test
    fun turnsSpokenPunctuationIntoMarks() {
        assertEquals("A média, a moda. A mediana?", Dictation.append("", "a média vírgula a moda ponto final a mediana ponto de interrogação"))
        assertEquals("Exemplo:\nUm", Dictation.append("", "exemplo dois pontos nova linha um"))
    }

    @Test
    fun gluesAMarkToThePreviousWord() {
        assertEquals("Olá, mundo", Dictation.append("Olá", "vírgula mundo"))
    }
}
