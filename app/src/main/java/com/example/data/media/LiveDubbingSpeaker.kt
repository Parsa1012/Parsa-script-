package com.example.data.media

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.example.model.SubtitleCue
import java.util.Locale

/**
 * Speaks translated live-dubbing cues aloud in sync with video playback using Android TextToSpeech.
 * Deduplicates by stable cue timestamp/text key (not list index) so chunk merges never repeat speech,
 * and maps target languages to matching TTS locales.
 */
class LiveDubbingSpeaker(
    context: Context,
    private val onSpeakingStateChanged: (Boolean) -> Unit
) {
    private var tts: TextToSpeech? = null
    private var isReady = false
    private var lastSpokenCueKey: String? = null
    private var currentLocale: Locale = Locale.forLanguageTag("fa-IR")

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                applyLocale(currentLocale)
                tts?.setSpeechRate(1.08f)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        onSpeakingStateChanged(true)
                    }

                    override fun onDone(utteranceId: String?) {
                        onSpeakingStateChanged(false)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        onSpeakingStateChanged(false)
                    }
                })
                isReady = true
            }
        }
    }

    fun updateLanguage(targetLanguage: String) {
        val lower = targetLanguage.lowercase(Locale.US)
        val locale = when {
            "عربی" in targetLanguage || "arabic" in lower -> Locale.forLanguageTag("ar")
            "ترکی" in targetLanguage || "turkish" in lower -> Locale.forLanguageTag("tr-TR")
            "فرانسوی" in targetLanguage || "french" in lower -> Locale.FRENCH
            "اسپانیایی" in targetLanguage || "spanish" in lower -> Locale.forLanguageTag("es-ES")
            "آلمانی" in targetLanguage || "german" in lower -> Locale.GERMAN
            "انگلیسی" in targetLanguage || "english" in lower -> Locale.US
            else -> Locale.forLanguageTag("fa-IR")
        }
        currentLocale = locale
        if (isReady) {
            applyLocale(locale)
        }
    }

    fun updateSpeechRate(rate: Float) {
        val clamped = rate.coerceIn(0.8f, 1.5f)
        if (isReady) {
            tts?.setSpeechRate(clamped)
        }
    }

    private fun applyLocale(locale: Locale) {
        val res = tts?.setLanguage(locale)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts?.setLanguage(Locale.getDefault())
        }
    }

    fun speakCueIfNew(cue: SubtitleCue) {
        val text = cue.persianText.trim()
        if (!isReady || text.isBlank()) return
        val cueKey = "${cue.startTimeMs}_${text.hashCode()}"
        if (cueKey == lastSpokenCueKey) return
        lastSpokenCueKey = cueKey
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "dub_cue_$cueKey")
    }

    fun stop() {
        lastSpokenCueKey = null
        tts?.stop()
        onSpeakingStateChanged(false)
    }

    fun resetLastCue() {
        lastSpokenCueKey = null
    }

    fun release() {
        stop()
        tts?.shutdown()
        tts = null
        isReady = false
    }
}
