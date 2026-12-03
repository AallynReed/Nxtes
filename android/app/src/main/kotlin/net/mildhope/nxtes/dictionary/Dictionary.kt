package net.mildhope.nxtes.dictionary

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.text.Normalizer
import java.util.zip.Inflater

/** One meaning group of a word: its part of speech and its first definitions. */
class Sense(val kind: String, val definitions: List<String>)

/** A dictionary word, and the base words an inflected form points to ("casas" → "casa"). */
class Entry(val word: String, val senses: List<Sense>, val lemmas: List<String>)

/**
 * The offline dictionary built by tools/dictionary: sorted lines in deflated blocks, each block
 * found by its first key, so a look-up inflates a single block.
 */
class Dictionary(private val data: ByteArray) {
    private val keys: List<String>
    private val offsets: IntArray
    private val lengths: IntArray

    init {
        val buffer = ByteBuffer.wrap(data)
        require(String(data, 0, 4, Charsets.US_ASCII) == "DCT1")
        buffer.position(4)
        val count = buffer.int
        keys = List(count) {
            val bytes = ByteArray(buffer.short.toInt() and 0xFFFF)
            buffer.get(bytes)
            String(bytes, Charsets.UTF_8)
        }
        offsets = IntArray(count)
        lengths = IntArray(count)
        for (i in 0 until count) {
            offsets[i] = buffer.int
            lengths[i] = buffer.int
        }
    }

    /** The entries for [word], then those of the base words it is a form of. */
    fun lookUp(word: String): List<Entry> {
        val clean = word.trim().trim { !it.isLetterOrDigit() && it != '-' }
        if (clean.isEmpty()) return emptyList()
        val found = find(clean)
        val seen = found.map { it.word }.toMutableSet()
        val bases = found.flatMap { it.lemmas }.distinct().filter { seen.add(it) }.flatMap { base -> find(base).filter { it.word == base } }
        return found + bases
    }

    private fun find(word: String): List<Entry> {
        val key = key(word)
        var block = keys.binarySearch(key).let { if (it >= 0) it else -it - 2 }
        if (block < 0) return emptyList()
        while (block > 0 && keys[block] == key) block--
        val entries = mutableListOf<Entry>()
        while (block < keys.size && keys[block] <= key) {
            block(block).lineSequence().filter { it.startsWith("$key\t") }.mapTo(entries, ::entry)
            block++
        }
        return entries.sortedByDescending { it.word == word }.sortedByDescending { it.word.equals(word, ignoreCase = true) }
    }

    private fun block(index: Int): String {
        val inflater = Inflater(true)
        inflater.setInput(data, offsets[index], lengths[index])
        val out = ByteArrayOutputStream(BLOCK_GUESS)
        val chunk = ByteArray(BLOCK_GUESS)
        while (!inflater.finished()) {
            val n = inflater.inflate(chunk)
            if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
            out.write(chunk, 0, n)
        }
        inflater.end()
        return out.toString(Charsets.UTF_8.name())
    }

    private fun entry(line: String): Entry {
        val (_, word, body, lemmas) = line.split('\t').let { it + List(4 - it.size.coerceAtMost(4)) { "" } }
        val senses = body.split(GROUP).map { group ->
            val parts = group.split(FIELD)
            Sense(parts.first(), parts.drop(1))
        }
        return Entry(word, senses, lemmas.split(FIELD).filter { it.isNotEmpty() })
    }

    companion object {
        private const val GROUP = '\u001e'
        private const val FIELD = '\u001f'
        private const val BLOCK_GUESS = 48 * 1024

        /** Lower case without accents, the order the file is sorted in. */
        fun key(word: String) = Normalizer.normalize(word.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
    }
}
