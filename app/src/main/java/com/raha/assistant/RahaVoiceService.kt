package com.raha.assistant

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService
import java.util.Locale

class RahaVoiceService : Service(), RecognitionListener, TextToSpeech.OnInitListener {
    private var model: Model? = null
    private var speechService: SpeechService? = null
    private var tts: TextToSpeech? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var isAwake = false

    override fun onCreate() {
        super.onCreate()
        val chId = "RahaVoiceChannel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(chId, "Raha", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
        val notif = NotificationCompat.Builder(this, chId)
            .setContentTitle("دستیار صوتی رها")
            .setContentText("در حال گوش دادن...")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .build()
        startForeground(1, notif)

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Raha::WakeLock")
        wakeLock?.acquire()

        tts = TextToSpeech(this, this)
        StorageService.unpack(this, "model-fa", "model", { m ->
            model = m
            val rec = Recognizer(m, 16000.0f)
            speechService = SpeechService(rec, 16000.0f)
            speechService?.startListening(this)
        }, {})
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.setLanguage(Locale("fa", "IR"))
        }
    }

    private fun speak(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "RAHA")
    }

    override fun onPartialResult(h: String?) {
        val text = h?.let { JSONObject(it).optString("partial", "") } ?: ""
        if (!isAwake && text.contains("رها")) {
            isAwake = true
            speak("بله، در خدمتم")
        }
    }

    override fun onResult(h: String?) {
        val text = h?.let { JSONObject(it).optString("text", "") } ?: ""
        if (text.isNotEmpty()) {
            if (!isAwake && text.contains("رها")) {
                speak("بله، در خدمتم")
            } else if (isAwake) {
                speak("شنیدم: $text")
                isAwake = false
            }
        }
    }

    override fun onFinalResult(h: String?) {}
    override fun onError(e: Exception?) {}
    override fun onTimeout() {}
    override fun onBind(i: Intent?): IBinder? = null

    override fun onDestroy() {
        speechService?.stop()
        speechService?.shutdown()
        tts?.stop()
        tts?.shutdown()
        if (wakeLock?.isHeld == true) wakeLock?.release()
        super.onDestroy()
    }
}
