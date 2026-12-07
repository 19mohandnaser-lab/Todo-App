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

/** The three adhan sounds that come with the app (assets/audio), and how a prayer alert plays. */
object Adhan {
    class Sound(val file: String, val ar: String, val en: String)

    val sounds = listOf(
        Sound("adhan_mishary", "أذان مشاري", "Mishary"),
        Sound("adhan_makkah", "أذان مكة", "Makkah"),
        Sound("adhan_egypt", "أذان مصر", "Egypt")
    )
    const val DEFAULT = "adhan_mishary"

    const val MODE_SOUND = 0   // sound + notification
    const val MODE_TEXT = 1    // notification only, no sound
    const val MODE_OFF = 2     // nothing at all

    fun current(ctx: Context): String =
        AppSettings.adhanAsset(ctx).takeIf { c -> sounds.any { it.file == c } } ?: DEFAULT

    fun modeFor(ctx: Context, key: String): Int =
        if (key == "fajr") AppSettings.fajrMode(ctx) else AppSettings.adhanMode(ctx)

    /** The phone is on silent or vibrate: no sound, notification only. */
    fun phoneIsSilent(ctx: Context): Boolean =
        (ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager).ringerMode != android.media.AudioManager.RINGER_MODE_NORMAL

    fun open(ctx: Context, name: String) = ctx.assets.openFd("audio/$name.mp3")

    /**
     * A prayer time arrived. Notification only, sound with notification, or nothing, by the settings
     * (Fajr has its own). Returns without a sound if the phone is on silent.
     */
    fun onPrayerTime(ctx: Context, taskId: String, key: String) {
        when (modeFor(ctx, key)) {
            MODE_OFF -> return
            MODE_TEXT -> Reminders.notifyPrayer(ctx, taskId, key)
            else -> {
                if (phoneIsSilent(ctx)) { Reminders.notifyPrayer(ctx, taskId, key); return }
                val i = Intent(ctx, AdhanService::class.java)
                    .putExtra("asset", current(ctx)).putExtra("prayerKey", key).putExtra("nid", taskId)
                try {
                    if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
                } catch (e: Exception) {
                    Reminders.notifyPrayer(ctx, taskId, key)
                }
            }
        }
    }

    fun stop(ctx: Context) {
        ctx.stopService(Intent(ctx, AdhanService::class.java))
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
        val asset = intent?.getStringExtra("asset")
        prayerKey = intent?.getStringExtra("prayerKey") ?: prayerKey
        prayerId = intent?.getStringExtra("nid") ?: prayerId
        startAsForeground(if (say != null) "🔊 " + Lang.t("ذكّرني", "Reminder") else "🕌 " + Lang.t("الأذان شغال", "Adhan playing"))
        if (say != null) { speak(say); return START_NOT_STICKY }
        if (asset != null) { playAsset(asset); return START_NOT_STICKY }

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
            else -> 35_000L
        }
        handler.postDelayed({ fadeOutAndStop() }, limit)
        return START_NOT_STICKY
    }

    private var tts: android.speech.tts.TextToSpeech? = null
    private var prayerKey: String? = null
    private var prayerId: String? = null

    /** The adhan that comes with the app: plays to the end, or until "Stop" in the notification. */
    private fun playAsset(name: String) {
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        try {
            val afd = Adhan.open(this, name)
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
                )
                setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
                setOnCompletionListener { stopSelf() }
                setOnErrorListener { _, _, _ -> stopSelf(); true }
                prepare()
                start()
            }
            if (AppSettings.adhanLen(this) == 1) handler.postDelayed({ fadeOutAndStop() }, 10_000L)
        } catch (e: Exception) {
            stopSelf()
        }
    }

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
            val female = AppSettings.voiceGender(this) == 1
            // Some phones name their voices by gender; use that when it is there, and always shift the pitch so the two sound different.
            try {
                val lang = if (arabic) "ar" else "en"
                val pick = e.voices?.filter { it.locale.language == lang && !it.isNetworkConnectionRequired }?.firstOrNull { v ->
                    val n = (v.name + " " + v.features.joinToString(" ")).lowercase()
                    if (female) n.contains("female") else n.contains("male") && !n.contains("female")
                }
                if (pick != null) e.voice = pick
            } catch (ex: Exception) { }
            e.setPitch(if (female) 1.2f else 0.75f)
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
        val key = prayerKey
        val pName = key?.let { k -> Lang.t(
            when (k) { "fajr" -> "الفجر"; "dhuhr" -> "الظهر"; "asr" -> "العصر"; "maghrib" -> "المغرب"; else -> "العشاء" }, Prayer.name(k)) }
        val chan = if (key != null) Reminders.PRAYER_CHANNEL else CHANNEL
        if (key != null) Reminders.ensureChannel(this)
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, chan) else Notification.Builder(this)
        val n = b.setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
            .setContentTitle(if (key != null) "🕌 " + Lang.t("صلاة $pName", "$pName prayer") else title)
            .setContentText(if (key != null) Lang.t("حان الآن وقت أذان $pName", "It's time for $pName prayer")
                            else Lang.t("دوس إيقاف لو عايز توقفه", "Tap stop to end it"))
            .setContentIntent(stop)
            .addAction(Notification.Action.Builder(android.R.drawable.ic_media_pause,
                if (key != null) Lang.t("إيقاف الأذان", "Stop adhan") else Lang.t("إيقاف", "Stop"), stop).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(NOTE_ID, n)
    }

    override fun onDestroy() {
        // After the adhan: leave the normal prayer notification behind, so it stays in the list.
        val k = prayerKey; val id = prayerId
        if (k != null && id != null) try { Reminders.notifyPrayer(this, id, k) } catch (e: Exception) { }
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
