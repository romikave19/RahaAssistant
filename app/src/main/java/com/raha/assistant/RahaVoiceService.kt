package com.raha.assistant

import android.app.*
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.*
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

class RahaVoiceService : Service(), RecognitionListener, TextToSpeech.OnInitListener {
    private var model: Model? = null
    private var speechService: SpeechService? = null
    private var tts: TextToSpeech? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private lateinit var processor: CommandProcessor
    private var isAwake = false

    companion object {
        var onLogUpdate: ((String) -> Unit)? = null
        var isRunning = false
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        processor = CommandProcessor(this) { msg -> speak(msg) }

        val chId = "RahaVoiceChannel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(chId, "Raha", NotificationManager.IMPORTANCE_LOW)
            )
        }
        startForeground(1, NotificationCompat.Builder(this, chId)
            .setContentTitle("دستیار صوتی رها فعال است")
            .setContentText("در حال گوش دادن...")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now).build())

        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Raha::WakeLock").apply { acquire() }

        tts = TextToSpeech(this, this)
        onLogUpdate?.invoke("در حال استخراج مدل صوتی فارسی...")

        Thread {
            try {
                val modelDir = File(filesDir, "model-fa")
                if (!modelDir.exists() || (modelDir.listFiles()?.size ?: 0) < 2) {
                    copyAssetFolder("model-fa", modelDir)
                }
                val m = Model(modelDir.absolutePath)
                model = m
                Handler(Looper.getMainLooper()).post {
                    try {
                        speechService = SpeechService(Recognizer(m, 16000.0f), 16000.0f)
                        speechService?.startListening(this@RahaVoiceService)
                        onLogUpdate?.invoke("✅ مدل آماده است! بگویید: «رها»")
                        beep()
                    } catch (e: Exception) {
                        onLogUpdate?.invoke("❌ خطای میکروفون: ${e.message}")
                    }
                }
            } catch (e: Exception) {
                Handler(Looper.getMainLooper()).post {
                    onLogUpdate?.invoke("❌ خطا در مدل: ${e.message}")
                }
            }
        }.start()
    }
    private fun copyAssetFolder(assetPath: String, destDir: File) {
        if (!destDir.exists()) destDir.mkdirs()
        val files = assets.list(assetPath) ?: return
        if (files.isEmpty()) {
            assets.open(assetPath).use { input ->
                FileOutputStream(destDir).use { output -> input.copyTo(output) }
            }
        } else {
            for (file in files) {
                copyAssetFolder("$assetPath/$file", File(destDir, file))
            }
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) { tts?.setLanguage(Locale("fa", "IR")) }
    }

    private fun beep() {
        try { ToneGenerator(AudioManager.STREAM_ALARM, 100).startTone(ToneGenerator.TONE_PROP_BEEP, 200) } catch (e: Exception) {}
    }

    private fun speak(text: String) {
        onLogUpdate?.invoke("🤖 رها: $text")
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "RAHA")
    }

    override fun onPartialResult(h: String?) {
        val text = h?.let { JSONObject(it).optString("partial", "") } ?: ""
        if (text.isNotEmpty()) {
            onLogUpdate?.invoke("🎙️ در حال شنیدن: $text")
            if (!isAwake && text.contains("رها")) {
                isAwake = true
                beep()
                speak("بله، در خدمتم")
            }
        }
    }

    override fun onResult(h: String?) {
        val text = h?.let { JSONObject(it).optString("text", "") } ?: ""
        if (text.isNotEmpty()) {
            onLogUpdate?.invoke("📝 متن کامل: $text")
            if (!isAwake && text.contains("رها")) {
                beep()
                val cmd = text.substringAfter("رها").trim()
                if (cmd.isNotEmpty()) processor.process(cmd) else { isAwake = true; speak("بله، در خدمتم") }
            } else if (isAwake) {
                val cmd = text.replace("رها", "").trim()
                if (cmd.isNotEmpty()) {
                    processor.process(cmd)
                    isAwake = false
                }
            }
        }
    }

    override fun onFinalResult(h: String?) {}
    override fun onError(e: Exception?) { onLogUpdate?.invoke("⚠️ خطا: ${e?.message}") }
    override fun onTimeout() {}
    override fun onBind(i: Intent?): IBinder? = null

    override fun onDestroy() {
        isRunning = false
        speechService?.stop(); speechService?.shutdown()
        tts?.stop(); tts?.shutdown()
        if (wakeLock?.isHeld == true) wakeLock?.release()
        super.onDestroy()
    }
}
