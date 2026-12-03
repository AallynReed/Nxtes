package net.mildhope.nxtes.dictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DictionaryTest {
    private val dictionary = Dictionary(File("src/main/assets/dictionary/pt.dct").readBytes())

    @Test
    fun findsAWordWithOrWithoutAccents() {
        assertEquals("estatística", dictionary.lookUp("Estatística,").first().word)
        assertEquals("estatística", dictionary.lookUp("estatistica").first().word)
    }

    @Test
    fun followsAnInflectedFormToItsBaseWord() {
        val words = dictionary.lookUp("correram").map { it.word }
        assertEquals(listOf("correram", "correr"), words)
        assertTrue(dictionary.lookUp("correr").first().senses.first().definitions.isNotEmpty())
    }

    @Test
    fun findsNothingForGibberish() {
        assertTrue(dictionary.lookUp("xqzzvw").isEmpty())
        assertTrue(dictionary.lookUp("  ").isEmpty())
    }
}
