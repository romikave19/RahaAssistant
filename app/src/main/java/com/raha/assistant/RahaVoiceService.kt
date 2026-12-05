package com.raha.assistant

import android.app.*
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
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
    private var isSpeaking = false
    private var isRinging = false

    companion object {
        var onLogUpdate: ((String) -> Unit)? = null
        var onIncomingCall: ((String, String) -> Unit)? = null
        var onCallEnded: (() -> Unit)? = null
    }

    override fun onCreate() {
        super.onCreate()
        processor = CommandProcessor(this) { msg -> speak(msg) }

        onIncomingCall = { name, _ ->
            isRinging = true
            isAwake = true
            speak("تماس از طرف $name. جواب بدهم یا رد کنم؟")
        }
        onCallEnded = {
            isRinging = false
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

        initBestTts()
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
                        onLogUpdate?.invoke("✅ رها آماده است! بگویید: «رها»")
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

    private fun initBestTts() {
        val tempTts = TextToSpeech(this, null)
        val engines = tempTts.engines
        val rhvoice = engines.firstOrNull { it.name.contains("rhvoice", true) }
        val google = engines.firstOrNull { it.name.contains("google", true) }
        tempTts.shutdown()

        tts = when {
            rhvoice != null -> TextToSpeech(this, this, rhvoice.name)
            google != null -> TextToSpeech(this, this, google.name)
            else -> TextToSpeech(this, this)
        }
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

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val res = tts?.setLanguage(Locale("fa", "IR"))
            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts?.setLanguage(Locale("fa"))
            }
            tts?.setPitch(1.12f)
            tts?.setSpeechRate(0.95f)
            try {
                val femaleVoice = tts?.voices?.firstOrNull {
                    it.locale.language == "fa" && (it.name.contains("farzaneh", true) || it.name.contains("female", true) || it.name.contains("f2", true))
                }
                if (femaleVoice != null) tts?.voice = femaleVoice
            } catch (e: Exception) {}

            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    isSpeaking = true
                    Handler(Looper.getMainLooper()).post { speechService?.setPause(true) }
                }
                override fun onDone(utteranceId: String?) {
                    Handler(Looper.getMainLooper()).postDelayed({
                        isSpeaking = false
                        speechService?.setPause(false)
                    }, 350)
                }
                override fun onError(utteranceId: String?) {
                    isSpeaking = false
                    Handler(Looper.getMainLooper()).post { speechService?.setPause(false) }
                }
            })
        }
    }

    private fun beep() {
        try { ToneGenerator(AudioManager.STREAM_ALARM, 100).startTone(ToneGenerator.TONE_PROP_BEEP, 180) } catch (e: Exception) {}
    }

    private fun speak(text: String) {
        onLogUpdate?.invoke("👩🏻‍💼 رها: $text")
        isSpeaking = true
        speechService?.setPause(true)
        val params = Bundle().apply { putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "RAHA_MSG") }
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, params, "RAHA_MSG")
    }

    override fun onPartialResult(h: String?) {
        if (isSpeaking) return
        val text = h?.let { JSONObject(it).optString("partial", "") } ?: ""
        if (text.isNotEmpty()) {
            onLogUpdate?.invoke("🎙️ در حال شنیدن: $text")
            if (!isAwake && text.contains("رها")) {
                isAwake = true
                beep()
                speak("جانم")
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
                if (cmd.isNotEmpty()) processor.process(cmd) else { isAwake = true; speak("جانم") }
            } else if (isAwake) {
                val cmd = text.replace("رها", "").trim()
                if (cmd.isNotEmpty()) {
                    processor.process(cmd)
                    isAwake = false
                    isRinging = false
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
        tts?.stop(); tts?.shutdown()
        if (wakeLock?.isHeld == true) wakeLock?.release()
        super.onDestroy()
    }
}
