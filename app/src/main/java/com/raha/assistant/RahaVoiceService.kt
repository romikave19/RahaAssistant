package com.raha.assistant

import android.app.*
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.*
import androidx.core.app.NotificationCompat
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File
import java.io.FileOutputStream

class RahaVoiceService : Service(), RecognitionListener {
    private var model: Model? = null
    private var speechService: SpeechService? = null
    private var voicePlayer: RahaVoicePlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private lateinit var processor: CommandProcessor
    private var isAwake = false
    private var isSpeaking = false

    companion object {
        var onLogUpdate: ((String) -> Unit)? = null
        var onIncomingCall: ((String, String) -> Unit)? = null
        var onCallEnded: (() -> Unit)? = null
    }

    override fun onCreate() {
        super.onCreate()
        voicePlayer = RahaVoicePlayer(this)
        processor = CommandProcessor(this) { logText, clips -> speakClips(logText, clips) }

        onIncomingCall = { name, _ ->
            isAwake = true
            speakClips("تماس از طرف $name", listOf("incoming"))
        }
        onCallEnded = {
            isAwake = false
        }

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

        onLogUpdate?.invoke("در حال بارگذاری مدل صوتی فارسی...")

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
                        onLogUpdate?.invoke("✅ رها با صدای طبیعی آماده است! بگویید: «رها»")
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
        val files = assets.list(assetPath) ?: return
        if (files.isEmpty()) {
            destDir.parentFile?.mkdirs()
            assets.open(assetPath).use { input ->
                FileOutputStream(destDir).use { output -> input.copyTo(output) }
            }
        } else {
            for (file in files) {
                copyAssetFolder("$assetPath/$file", File(destDir, file))
            }
        }
    }

    private fun beep() {
        try { ToneGenerator(AudioManager.STREAM_ALARM, 100).startTone(ToneGenerator.TONE_PROP_BEEP, 180) } catch (e: Exception) {}
    }

    private fun speakClips(logText: String, clips: List<String>) {
        onLogUpdate?.invoke("👩🏻‍💼 رها: $logText")
        isSpeaking = true
        speechService?.setPause(true)
        voicePlayer?.playSequence(clips) {
            Handler(Looper.getMainLooper()).postDelayed({
                isSpeaking = false
                speechService?.setPause(false)
            }, 250)
        }
    }

    override fun onPartialResult(h: String?) {
        if (isSpeaking) return
        val text = h?.let { JSONObject(it).optString("partial", "") } ?: ""
        if (text.isNotEmpty()) {
            onLogUpdate?.invoke("🎙️ در حال شنیدن: $text")
            if (!isAwake && text.contains("رها")) {
                isAwake = true
                beep()
                speakClips("جانم، در خدمتم", listOf("janam"))
            }
        }
    }

    override fun onResult(h: String?) {
        if (isSpeaking) return
        val text = h?.let { JSONObject(it).optString("text", "") } ?: ""
        if (text.isNotEmpty()) {
            onLogUpdate?.invoke("📝 فرمان دریافتی: $text")
            if (!isAwake && text.contains("رها")) {
                beep()
                val cmd = text.substringAfter("رها").trim()
                if (cmd.isNotEmpty()) processor.process(cmd) else {
                    isAwake = true
                    speakClips("جانم، در خدمتم", listOf("janam"))
                }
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
    override fun onError(e: Exception?) {}
    override fun onTimeout() {}
    override fun onBind(i: Intent?): IBinder? = null

    override fun onDestroy() {
        onIncomingCall = null
        onCallEnded = null
        speechService?.stop(); speechService?.shutdown()
        voicePlayer?.stop()
        if (wakeLock?.isHeld == true) wakeLock?.release()
        super.onDestroy()
    }
}
