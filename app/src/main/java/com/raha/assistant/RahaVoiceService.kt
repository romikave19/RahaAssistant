package com.raha.assistant

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.*
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.*
import java.util.Locale

class RahaVoiceService : Service(), RecognitionListener, TextToSpeech.OnInitListener {
    private var model: Model? = null
    private var speechService: SpeechService? = null
    private var tts: TextToSpeech? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private lateinit var processor: CommandProcessor
    private var isAwake = false

    override fun onCreate() {
        super.onCreate()
        processor = CommandProcessor(this) { msg -> speak(msg) }
        val chId = "RahaVoiceChannel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(chId, "Raha", NotificationManager.IMPORTANCE_LOW)
            )
        }
        startForeground(1, NotificationCompat.Builder(this, chId)
            .setContentTitle("دستیار صوتی رها فعال است")
            .setContentText("در حال گوش دادن به «رها»...")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now).build())

        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Raha::WakeLock").apply { acquire() }

        tts = TextToSpeech(this, this)
        StorageService.unpack(this, "model-fa", "model", { m ->
            model = m
            speechService = SpeechService(Recognizer(m, 16000.0f), 16000.0f).apply { startListening(this@RahaVoiceService) }
        }, {})
    }

    override fun onInit(status: Int) { if (status == TextToSpeech.SUCCESS) tts?.setLanguage(Locale("fa", "IR")) }
    private fun speak(text: String) { tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "RAHA") }

    override fun onPartialResult(h: String?) {
        val text = h?.let { JSONObject(it).optString("partial", "") } ?: ""
        if (!isAwake && text.contains("رها")) { isAwake = true; speak("بله، در خدمتم") }
    }

    override fun onResult(h: String?) {
        val text = h?.let { JSONObject(it).optString("text", "") } ?: ""
        if (text.isNotEmpty()) {
            if (!isAwake && text.contains("رها")) {
                val cmd = text.substringAfter("رها").trim()
                if (cmd.isNotEmpty()) processor.process(cmd) else speak("بله، در خدمتم")
            } else if (isAwake) {
                val cmd = text.replace("رها", "").trim()
                if (cmd.isNotEmpty()) { processor.process(cmd); isAwake = false }
            }
        }
    }

    override fun onFinalResult(h: String?) {}
    override fun onError(e: Exception?) {}
    override fun onTimeout() {}
    override fun onBind(i: Intent?): IBinder? = null

    override fun onDestroy() {
        speechService?.stop(); speechService?.shutdown()
        tts?.stop(); tts?.shutdown()
        if (wakeLock?.isHeld == true) wakeLock?.release()
        super.onDestroy()
    }
}
