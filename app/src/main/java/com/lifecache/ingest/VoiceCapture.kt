package com.lifecache.ingest

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Dictate a moment note. Uses Android's speech recognizer with the offline preference.
 * Whether recognition is truly offline depends on the phone's installed speech pack;
 * this app itself has no internet permission and never uploads audio.
 */
class VoiceCapture(private val context: Context) {
    private var recognizer: SpeechRecognizer? = null

    fun available() = SpeechRecognizer.isRecognitionAvailable(context)

    /** Must be called on the main thread. */
    fun start(onText: (String, Long) -> Unit, onError: (String) -> Unit) {
        if (!available()) { onError("Speech recognition is not available on this phone"); return }
        stop()
        val began = System.currentTimeMillis()
        val r = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                stop()
                if (text.isNullOrBlank()) onError("Nothing heard, try again") else onText(text, System.currentTimeMillis() - began)
            }
            override fun onError(error: Int) { stop(); onError("Could not transcribe (code $error)") }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        })
    }

    fun stop() { recognizer?.destroy(); recognizer = null }
}
