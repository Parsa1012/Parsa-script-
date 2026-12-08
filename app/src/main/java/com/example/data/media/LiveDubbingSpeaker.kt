package com.example.data.media

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Speaks translated live-dubbing cues aloud in sync with video playback using Android TextToSpeech.
 * Gracefully degrades to subtitle-only display if a device lacks the target TTS voice pack.
 */
class LiveDubbingSpeaker(
    context: Context,
    private val onSpeakingStateChanged: (Boolean) -> Unit
) {
    private var tts: TextToSpeech? = null
    private var isReady = false
    private var lastSpokenCueIndex: Int = -1

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val faLocale = Locale("fa", "IR")
                val res = tts?.setLanguage(faLocale)
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts?.setLanguage(Locale.getDefault())
                }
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

    fun speakCueIfNew(cueIndex: Int, text: String) {
        if (!isReady || text.isBlank() || cueIndex == lastSpokenCueIndex) return
        lastSpokenCueIndex = cueIndex
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "dub_cue_$cueIndex")
    }

    fun stop() {
        lastSpokenCueIndex = -1
        tts?.stop()
        onSpeakingStateChanged(false)
    }

    fun resetLastCue() {
        lastSpokenCueIndex = -1
    }

    fun release() {
        stop()
        tts?.shutdown()
        tts = null
        isReady = false
    }
}
