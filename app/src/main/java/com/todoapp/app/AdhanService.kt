package com.todoapp.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.OpenableColumns
import java.io.File

/** Adhan sounds: files the user added from the phone, the phone's voice, or a plain ring. */
object Adhan {
    const val TTS = "tts"
    const val BEEP = "beep"
    private const val FILE = "file:"

    fun dir(ctx: Context) = File(ctx.filesDir, "adhan").apply { mkdirs() }
    fun files(ctx: Context): List<File> = dir(ctx).listFiles()?.sortedBy { it.lastModified() } ?: emptyList()

    fun fileChoice(f: File) = FILE + f.name
    fun fileOf(ctx: Context, choice: String): File? =
        if (choice.startsWith(FILE)) File(dir(ctx), choice.removePrefix(FILE)).takeIf { it.exists() } else null

    /** What plays now: the chosen file if it still exists, otherwise the phone's voice. */
    fun current(ctx: Context): String {
        val c = AppSettings.adhanSound(ctx)
        return if (c.startsWith(FILE) && fileOf(ctx, c) == null) TTS else c
    }

    fun name(ctx: Context, choice: String): String = when {
        choice == TTS -> Lang.t("الله أكبر بصوت الموبايل", "Phone voice")
        choice == BEEP -> Lang.t("رنة إشعار عادية", "Plain ring")
        else -> fileOf(ctx, choice)?.nameWithoutExtension ?: Lang.t("الله أكبر بصوت الموبايل", "Phone voice")
    }

    /** Copies an audio file the user picked into the app, and returns it. */
    fun add(ctx: Context, uri: Uri): File? {
        var name = "adhan_${System.currentTimeMillis()}.mp3"
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() }?.let { name = it.replace("/", "_") }
        }
        val f = File(dir(ctx), name)
        ctx.contentResolver.openInputStream(uri)?.use { input -> f.outputStream().use { input.copyTo(it) } } ?: return null
        return f
    }

    /** Plays the chosen adhan. preview = only a few seconds, from settings. */
    fun play(ctx: Context, preview: Boolean = false, pending: android.content.BroadcastReceiver.PendingResult? = null) {
        val choice = current(ctx)
        val file = fileOf(ctx, choice)
        when {
            file != null -> {
                pending?.finish()
                val i = Intent(ctx, AdhanService::class.java).putExtra("path", file.path).putExtra("preview", preview)
                try {
                    if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
                } catch (e: Exception) {
                    beep(ctx)
                }
            }
            choice == BEEP -> { beep(ctx); pending?.finish() }
            else -> AdhanVoice.play(ctx, pending)
        }
    }

    fun stop(ctx: Context) {
        ctx.stopService(Intent(ctx, AdhanService::class.java))
    }

    private fun beep(ctx: Context) {
        try { RingtoneManager.getRingtone(ctx, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))?.play() } catch (e: Exception) { }
    }
}

/** Plays an adhan file with a small "stop" notification while it plays. */
class AdhanService : Service() {
    private var player: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Lang.load(this)
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        val say = intent?.getStringExtra("say")
        startAsForeground(if (say != null) "🔊 " + Lang.t("ذكّرني", "Reminder") else "🕌 " + Lang.t("الأذان شغال", "Adhan playing"))
        if (say != null) { speak(say); return START_NOT_STICKY }

        val path = intent?.getStringExtra("path")
        val preview = intent?.getBooleanExtra("preview", false) ?: false
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        if (path == null) { stopSelf(); return START_NOT_STICKY }
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(path)
                setOnCompletionListener { stopSelf() }
                setOnErrorListener { _, _, _ -> stopSelf(); true }
                prepare()
                start()
            }
        } catch (e: Exception) {
            stopSelf(); return START_NOT_STICKY
        }
        val custom = intent?.getLongExtra("limitMs", 0L) ?: 0L
        val limit = when {
            custom > 0 -> custom
            preview -> 12_000L
            AppSettings.adhanFull(this) -> 6 * 60_000L
            else -> 35_000L
        }
        handler.postDelayed({ fadeOutAndStop() }, limit)
        return START_NOT_STICKY
    }

    private var tts: android.speech.tts.TextToSpeech? = null

    /** Reads a reminder out loud with the phone's voice. */
    private fun speak(text: String) {
        handler.removeCallbacksAndMessages(null)
        tts?.shutdown()
        handler.postDelayed({ stopSelf() }, 90_000)
        var engine: android.speech.tts.TextToSpeech? = null
        engine = android.speech.tts.TextToSpeech(applicationContext) { status ->
            val e = engine
            if (status != android.speech.tts.TextToSpeech.SUCCESS || e == null) { stopSelf(); return@TextToSpeech }
            val arabic = text.any { it in '\u0600'..'\u06FF' }
            e.setLanguage(if (arabic) java.util.Locale("ar") else java.util.Locale.ENGLISH)
            e.setSpeechRate(0.85f)
            e.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            e.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { handler.post { stopSelf() } }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { handler.post { stopSelf() } }
            })
            e.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "memo")
        }
        tts = engine
    }

    private fun fadeOutAndStop() {
        var v = 1f
        val step = object : Runnable {
            override fun run() {
                v -= 0.1f
                if (v <= 0f) { stopSelf(); return }
                try { player?.setVolume(v, v) } catch (e: Exception) { }
                handler.postDelayed(this, 150)
            }
        }
        handler.post(step)
    }

    @Suppress("DEPRECATION")
    private fun startAsForeground(title: String) {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            val ch = NotificationChannel(CHANNEL, Lang.t("تشغيل الأذان", "Adhan playing"), NotificationManager.IMPORTANCE_LOW)
            ch.setSound(null, null)
            nm.createNotificationChannel(ch)
        }
        val stop = PendingIntent.getService(
            this, 0, Intent(this, AdhanService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        val n = b.setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
            .setContentTitle(title)
            .setContentText(Lang.t("دوس إيقاف لو عايز توقفه", "Tap stop to end it"))
            .setContentIntent(stop)
            .addAction(Notification.Action.Builder(android.R.drawable.ic_media_pause, Lang.t("إيقاف", "Stop"), stop).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(NOTE_ID, n)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try { tts?.stop(); tts?.shutdown() } catch (e: Exception) { }
        try { player?.stop() } catch (e: Exception) { }
        player?.release()
        player = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.todoapp.app.ADHAN_STOP"
        private const val CHANNEL = "adhan_play"
        private const val NOTE_ID = 770020
    }
}
