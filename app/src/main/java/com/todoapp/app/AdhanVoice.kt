package com.todoapp.app

import android.content.BroadcastReceiver
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** Says "الله أكبر، الله أكبر" with the phone's own voice when a prayer time comes. */
object AdhanVoice {
    private const val TEXT = "اللّهُ أكبر... اللّهُ أكبر"

    fun play(context: Context, pending: BroadcastReceiver.PendingResult?) {
        val ctx = context.applicationContext
        val main = Handler(Looper.getMainLooper())
        var tts: TextToSpeech? = null
        var finished = false

        fun finish() {
            if (finished) return
            finished = true
            try { tts?.shutdown() } catch (e: Exception) { }
            try { pending?.finish() } catch (e: Exception) { }
        }

        fun fallbackBeep() {
            try {
                RingtoneManager.getRingtone(ctx, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))?.play()
            } catch (e: Exception) { }
            finish()
        }

        // Never hold the receiver for too long.
        main.postDelayed({ finish() }, 9_000)

        tts = TextToSpeech(ctx) { status ->
            val engine = tts
            if (status != TextToSpeech.SUCCESS || engine == null) { fallbackBeep(); return@TextToSpeech }
            val lang = engine.setLanguage(Locale("ar"))
            if (lang == TextToSpeech.LANG_MISSING_DATA || lang == TextToSpeech.LANG_NOT_SUPPORTED) { fallbackBeep(); return@TextToSpeech }
            engine.setSpeechRate(0.6f)
            engine.setPitch(0.9f)
            engine.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { main.post { finish() } }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { main.post { fallbackBeep() } }
            })
            if (engine.speak(TEXT, TextToSpeech.QUEUE_FLUSH, null, "adhan") != TextToSpeech.SUCCESS) fallbackBeep()
        }
    }
}
