package net.mildhope.nxtes.audio

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Speech to text that keeps listening until [stop], handing each finished phrase to [onText]. */
class Dictation(private val context: Context) {
    var active by mutableStateOf(false)
        private set

    /** What's been heard of the phrase under way. */
    var partial by mutableStateOf("")
        private set

    private var recognizer: SpeechRecognizer? = null
    private var onText: (String) -> Unit = {}
    private var onFail: () -> Unit = {}

    val available get() = SpeechRecognizer.isRecognitionAvailable(context)

    fun start(onText: (String) -> Unit, onFail: () -> Unit) {
        stop()
        this.onText = onText
        this.onFail = onFail
        recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply { setRecognitionListener(listener) }
        active = true
        listen()
    }

    fun stop() {
        active = false
        partial = ""
        recognizer?.destroy()
        recognizer = null
    }

    private fun listen() {
        recognizer?.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, LANGUAGE)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, SILENCE_MS)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, SILENCE_MS),
        )
    }

    private val listener = object : RecognitionListener {
        override fun onPartialResults(results: Bundle) {
            partial = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        }

        override fun onResults(results: Bundle) {
            partial = ""
            results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let(onText)
            if (active) listen()
        }

        override fun onError(error: Int) {
            if (!active) return
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT, SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> listen()
                else -> {
                    Log.w("Dictation", "Recognition failed: $error")
                    stop()
                    onFail()
                }
            }
        }

        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    companion object {
        private const val LANGUAGE = "pt-PT"
        private const val SILENCE_MS = 2500L

        private val SPOKEN = listOf(
            "ponto de interrogação" to "?",
            "ponto de exclamação" to "!",
            "ponto e vírgula" to ";",
            "ponto final" to ".",
            "dois pontos" to ":",
            "vírgula" to ",",
            "nova linha" to "\n",
            "novo parágrafo" to "\n",
        )

        /** Adds [phrase] to [text], turning spoken punctuation into marks and starting sentences with a capital. */
        fun append(text: String, phrase: String): String {
            var said = " $phrase "
            SPOKEN.forEach { (words, mark) -> said = said.replace(Regex("\\s+$words(?=\\s)", RegexOption.IGNORE_CASE), mark) }
            said = said.replace(Regex(" *\n *"), "\n").trim(' ')
            if (said.isEmpty()) return text
            val sentence = text.isBlank() || text.trimEnd(' ').last() in ".?!\n"
            if (sentence) said = said.replaceFirstChar { it.uppercaseChar() }
            said = said.replace(Regex("([.?!\\n]\\s*)(\\p{Ll})")) { it.groupValues[1] + it.groupValues[2].uppercase() }
            val glue = if (text.isEmpty() || text.last() == '\n' || text.last() == ' ' || said.first() in ".,;:?!\n") "" else " "
            return text + glue + said
        }
    }
}
