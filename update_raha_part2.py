import os

files = {}

files["app/src/main/java/com/raha/assistant/CommandProcessor.kt"] = """package com.raha.assistant

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.BlockedNumberContract
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Telephony
import android.telecom.TelecomManager
import java.util.*

class CommandProcessor(
    private val context: Context,
    private val onSpeakClips: (textLog: String, clips: List<String>) -> Unit,
    private val onReadSmsText: (fullText: String) -> Unit
) {
    var pendingSmsSender: String? = null
    var pendingSmsBody: String? = null
    var waitingForSmsConfirm: Boolean = false

    fun process(rawText: String) {
        val cmd = normalizeText(rawText)
        if (cmd.isEmpty()) return

        if (waitingForSmsConfirm) {
            if (hasAny(cmd, "بخوان", "بخون", "بله", "آره", "اره", "حتما", "باشه")) {
                waitingForSmsConfirm = false
                val msg = "پیام از طرف ${pendingSmsSender ?: "ناشناس"}: ${pendingSmsBody ?: ""}"
                onReadSmsText(msg)
                return
            } else if (hasAny(cmd, "نخون", "نه", "خیر", "ولش", "نمیخواد", "رد")) {
                waitingForSmsConfirm = false
                onSpeakClips("پیامک خوانده نشد", listOf("sms_skip"))
                return
            }
        }

        when {
            hasAny(cmd, "پیام", "پیامک", "اس ام اس", "بخوان", "بخون") -> readLatestSmsFromInbox()
            hasAny(cmd, "جواب", "پاسخ", "وصل کن", "بردار") -> answerCall()
            hasAny(cmd, "رد کن", "رد بده", "قطع", "جواب نده", "ببند تماس") -> endCall()
            hasAny(cmd, "بلندگو", "اسپیکر", "آیفون") -> {
                setSpeakerphone(true)
                onSpeakClips("بلندگو روشن شد", listOf("speaker_on"))
            }
            hasAny(cmd, "بلاک", "پلاک", "مسدود", "مزاحم") -> blockLastNumber()
            hasAny(cmd, "ذخیره", "مخاطب", "ثبت شماره") -> saveContactFromVoice(cmd)
            hasAny(cmd, "زنگ", "تماس", "بگیر به", "شماره بگیر") -> makeCallFromVoice(cmd)
            hasAny(cmd, "چراغ", "قوه", "نور", "فلش") && hasAny(cmd, "خاموش", "ببند", "قطع", "بکش") -> toggleFlash(false)
            hasAny(cmd, "چراغ", "قوه", "نور", "فلش", "تاریک") -> toggleFlash(true)
            hasAny(cmd, "سلفی", "سلف", "سلبی", "خودم") -> takePhoto(isFront = true)
            hasAny(cmd, "عکس", "دوربین", "عکاسی") -> takePhoto(isFront = false)
            hasAny(cmd, "باتری", "شارژ") -> announceBattery()
            hasAny(cmd, "ساعت", "زمان", "چنده") -> {
                val cal = Calendar.getInstance()
                val h = cal.get(Calendar.HOUR_OF_DAY)
                val m = cal.get(Calendar.MINUTE)
                onSpeakClips("ساعت الان $h و $m دقیقه است", listOf("saat_alan", "h$h", "n$m", "daghighe"))
            }
            hasAny(cmd, "تاریخ", "امروز", "چندمه", "شنبه") -> {
                val dow = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
                val dayNames = mapOf(1 to "یکشنبه", 2 to "دوشنبه", 3 to "سه‌شنبه", 4 to "چهارشنبه", 5 to "پنج‌شنبه", 6 to "جمعه", 7 to "شنبه")
                onSpeakClips("امروز ${dayNames[dow]} است", listOf("emrooz", "d$dow", "ast"))
            }
            else -> onSpeakClips("متوجه نشدم، لطفاً واضح‌تر بگویید", listOf("unknown"))
        }
    }

    private fun hasAny(text: String, vararg keywords: String): Boolean = keywords.any { text.contains(it) }

    private fun normalizeText(raw: String): String {
        return raw.replace("رها", "").replace("رو", "").replace("را", "")
            .replace("لطفا", "").replace("لطفاً", "").replace("یه", "").replace("یک", "")
            .replace('۰', '0').replace('۱', '1').replace('۲', '2').replace('۳', '3').replace('۴', '4')
            .replace('۵', '5').replace('۶', '6').replace('۷', '7').replace('۸', '8').replace('۹', '9').trim()
    }

    private fun announceBattery() {
        try {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
            onSpeakClips("شارژ باتری گوشی $level درصد است", listOf("battery_is", "n$level", "percent_is"))
        } catch (e: Exception) {
            onSpeakClips("خطا در خواندن باتری", listOf("unknown"))
        }
    }

    @SuppressLint("MissingPermission")
    private fun readLatestSmsFromInbox() {
        try {
            context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY),
                null, null, "${Telephony.Sms.DATE} DESC"
            )?.use { c ->
                if (c.moveToFirst()) {
                    val addr = c.getString(0) ?: "ناشناس"
                    val body = c.getString(1) ?: ""
                    onReadSmsText("آخرین پیام از $addr: $body")
                } else {
                    onSpeakClips("پیامک جدیدی وجود ندارد", listOf("sms_empty"))
                }
            }
        } catch (e: Exception) {
            onSpeakClips("دسترسی به پیامک‌ها تایید نشده است", listOf("unknown"))
        }
    }

    @SuppressLint("MissingPermission")
    private fun answerCall() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val tm = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
                tm.acceptRingingCall()
                onSpeakClips("تماس وصل شد و بلندگو روشن است", listOf("call_ans"))
                Handler(Looper.getMainLooper()).postDelayed({ setSpeakerphone(true) }, 1200)
            }
        } catch (e: Exception) {
            onSpeakClips("خطا در وصل تماس", listOf("unknown"))
        }
    }

    @SuppressLint("MissingPermission")
    private fun endCall() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val tm = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
                tm.endCall()
                onSpeakClips("تماس قطع شد", listOf("call_end"))
            }
        } catch (e: Exception) {
            onSpeakClips("خطا در قطع تماس", listOf("unknown"))
        }
    }

    private fun setSpeakerphone(on: Boolean) {
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.mode = AudioManager.MODE_IN_CALL
            am.isSpeakerphoneOn = on
        } catch (e: Exception) {}
    }

    @SuppressLint("MissingPermission")
    private fun makeCallFromVoice(cmd: String) {
        val digits = cmd.filter { it.isDigit() }
        if (digits.length >= 4) {
            startCallIntent(digits)
            onSpeakClips("در حال تماس با $digits", listOf("calling"))
            return
        }
        val name = cmd.replace("زنگ بزن به", "").replace("زنگ بزن", "")
            .replace("تماس بگیر با", "").replace("تماس با", "").replace("تماس", "").replace("بگیر به", "").trim()
        if (name.isEmpty()) {
            onSpeakClips("نام مخاطب را بگویید", listOf("unknown"))
            return
        }
        val number = findContactNumber(name)
        if (number != null) {
            startCallIntent(number)
            onSpeakClips("در حال تماس با $name", listOf("calling"))
        } else {
            onSpeakClips("مخاطبی به نام $name پیدا نشد", listOf("not_found"))
        }
    }

    private fun startCallIntent(number: String) {
        val intent = Intent(Intent.ACTION_CALL, Uri.parse("tel:$number")).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        context.startActivity(intent)
    }

    private fun findContactNumber(nameQuery: String): String? {
        return try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
                arrayOf("%$nameQuery%"), null
            )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(1) else null }
        } catch (e: Exception) { null }
    }

    private fun saveContactFromVoice(cmd: String) {
        val number = cmd.filter { it.isDigit() }
        val name = cmd.replace(Regex("[0-9]"), "").replace("شماره", "").replace("به اسم", "")
            .replace("به نام", "").replace("ذخیره کن", "").replace("ذخیره", "").replace("مخاطب", "").trim()
        val intent = Intent(Intent.ACTION_INSERT).apply {
            type = ContactsContract.Contacts.CONTENT_TYPE
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (name.isNotEmpty()) putExtra(ContactsContract.Intents.Insert.NAME, name)
            if (number.isNotEmpty()) putExtra(ContactsContract.Intents.Insert.PHONE, number)
        }
        context.startActivity(intent)
        onSpeakClips("فرم ذخیره مخاطب باز شد", listOf("contact_form"))
    }

    @SuppressLint("MissingPermission")
    private fun blockLastNumber() {
        try {
            var lastNum: String? = null
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.NUMBER),
                null, null, "${CallLog.Calls.DATE} DESC"
            )?.use { c -> if (c.moveToFirst()) lastNum = c.getString(0) }
            if (!lastNum.isNullOrEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val values = ContentValues().apply { put(BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER, lastNum) }
                context.contentResolver.insert(BlockedNumberContract.BlockedNumbers.CONTENT_URI, values)
                onSpeakClips("آخرین شماره مسدود شد", listOf("blocked"))
            } else {
                onSpeakClips("شماره‌ای پیدا نشد", listOf("not_found"))
            }
        } catch (e: Exception) {
            onSpeakClips("خطا در مسدودسازی", listOf("unknown"))
        }
    }

    private fun toggleFlash(enable: Boolean) {
        try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            cm.setTorchMode(cm.cameraIdList[0], enable)
            onSpeakClips(if (enable) "چراغ قوه روشن شد" else "چراغ قوه خاموش شد", listOf(if (enable) "torch_on" else "torch_off"))
        } catch (e: Exception) {
            onSpeakClips("خطا در چراغ قوه", listOf("unknown"))
        }
    }

    private fun takePhoto(isFront: Boolean) {
        try {
            val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (isFront) {
                    putExtra("android.intent.extras.CAMERA_FACING", 1)
                    putExtra("android.intent.extras.LENS_FACING_FRONT", 1)
                    putExtra("android.intent.extra.USE_FRONT_CAMERA", true)
                }
            }
            context.startActivity(intent)
            onSpeakClips(if (isFront) "لبخند بزنید، الان سلفی می‌گیرم" else "الان عکس می‌گیرم", listOf(if (isFront) "selfie" else "camera"))
            RahaAccessibilityService.instance?.clickShutterButton()
        } catch (e: Exception) {
            onSpeakClips("خطا در باز کردن دوربین", listOf("unknown"))
        }
    }
}
"""

files["app/src/main/java/com/raha/assistant/RahaVoiceService.kt"] = """package com.raha.assistant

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
    private var voicePlayer: RahaVoicePlayer? = null
    private var fallbackTts: TextToSpeech? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private lateinit var processor: CommandProcessor
    private var isAwake = false
    private var isSpeaking = false

    companion object {
        var onLogUpdate: ((String) -> Unit)? = null
        var onIncomingCall: ((String, String) -> Unit)? = null
        var onCallEnded: (() -> Unit)? = null
        var onIncomingSms: ((String, String) -> Unit)? = null
    }

    override fun onCreate() {
        super.onCreate()
        voicePlayer = RahaVoicePlayer(this)
        fallbackTts = TextToSpeech(this, this)
        processor = CommandProcessor(
            this,
            onSpeakClips = { logText, clips -> speakClips(logText, clips) },
            onReadSmsText = { fullText -> speakDynamicText(fullText) }
        )

        onIncomingCall = { name, _ ->
            isAwake = true
            speakClips("تماس از طرف $name", listOf("incoming"))
        }
        onCallEnded = { isAwake = false }
        onIncomingSms = { sender, body ->
            processor.pendingSmsSender = sender
            processor.pendingSmsBody = body
            processor.waitingForSmsConfirm = true
            isAwake = true
            speakClips("پیامک جدید از طرف $sender. بخوانم یا نه؟", listOf("sms_new"))
        }

        val chId = "RahaVoiceChannel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(chId, "Raha", NotificationManager.IMPORTANCE_LOW)
            )
        }
        startForeground(1, NotificationCompat.Builder(this, chId)
            .setContentTitle("دستیار صوتی رها فعال است")
            .setContentText("در حالت صفحه خاموش و قفل هم گوش می‌دهد")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now).build())

        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Raha::WakeLock").apply { acquire() }

        onLogUpdate?.invoke("⏳ در حال آماده‌سازی هوش مصنوعی رها...")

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
                Handler(Looper.getMainLooper()).post { onLogUpdate?.invoke("❌ خطا در مدل: ${e.message}") }
            }
        }.start()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val res = fallbackTts?.setLanguage(Locale("fa", "IR"))
            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                fallbackTts?.setLanguage(Locale("fa"))
            }
            fallbackTts?.setPitch(1.15f)
        }
    }

    private fun copyAssetFolder(assetPath: String, destDir: File) {
        val files = assets.list(assetPath) ?: return
        if (files.isEmpty()) {
            destDir.parentFile?.mkdirs()
            assets.open(assetPath).use { input -> FileOutputStream(destDir).use { output -> input.copyTo(output) } }
        } else {
            for (file in files) copyAssetFolder("$assetPath/$file", File(destDir, file))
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

    private fun speakDynamicText(fullText: String) {
        onLogUpdate?.invoke("📩 متن پیام: $fullText")
        isSpeaking = true
        speechService?.setPause(true)
        fallbackTts?.speak(fullText, TextToSpeech.QUEUE_FLUSH, null, "SMS_READ")
        Handler(Looper.getMainLooper()).postDelayed({
            isSpeaking = false
            speechService?.setPause(false)
        }, 4500)
    }

    override fun onPartialResult(h: String?) {
        if (isSpeaking) return
        val text = h?.let { JSONObject(it).optString("partial", "") } ?: ""
        if (text.isNotEmpty()) onLogUpdate?.invoke("🎙️ در حال شنیدن: $text")
    }

    override fun onResult(h: String?) {
        if (isSpeaking) return
        val text = h?.let { JSONObject(it).optString("text", "") } ?: ""
        if (text.isNotEmpty()) {
            onLogUpdate?.invoke("📝 فرمان: $text")
            if (text.contains("رها")) {
                beep()
                val cmd = text.substringAfter("رها").trim()
                if (cmd.isNotEmpty()) {
                    processor.process(cmd)
                    isAwake = false
                } else {
                    isAwake = true
                    speakClips("جانم، بفرمایید", listOf("janam"))
                }
            } else if (isAwake) {
                processor.process(text)
                isAwake = false
            }
        }
    }

    override fun onFinalResult(h: String?) {}
    override fun onError(e: Exception?) {}
    override fun onTimeout() {}
    override fun onBind(i: Intent?): IBinder? = null

    override fun onDestroy() {
        onIncomingCall = null; onCallEnded = null; onIncomingSms = null
        speechService?.stop(); speechService?.shutdown()
        voicePlayer?.stop()
        fallbackTts?.stop(); fallbackTts?.shutdown()
        if (wakeLock?.isHeld == true) wakeLock?.release()
        super.onDestroy()
    }
}
"""

files["app/src/main/java/com/raha/assistant/MainActivity.kt"] = """package com.raha.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {
    private lateinit var logView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scroll = ScrollView(this).apply { setBackgroundColor(Color.parseColor("#0F172A")) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(40, 48, 40, 48)
        }

        val avatar = ImageView(this).apply {
            setImageResource(R.drawable.raha_avatar)
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = LinearLayout.LayoutParams(260, 260).apply { bottomMargin = 20 }
        }

        val title = TextView(this).apply {
            text = "دستیار هوشمند و صوتی رها"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F8FAFC"))
            gravity = Gravity.CENTER
        }

        val subtitle = TextView(this).apply {
            text = "طراحی شده برای دسترسی آسان، نابینایان و کم‌سوادان\\nفعال حتی در حالت صفحه قفل و خاموش"
            textSize = 13f
            setTextColor(Color.parseColor("#94A3B8"))
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 28)
        }

        logView = TextView(this).apply {
            text = "🎙️ برای شروع دکمه «فعال‌سازی رها» را لمس کنید"
            textSize = 15f
            setTextColor(Color.parseColor("#38BDF8"))
            gravity = Gravity.CENTER
            setPadding(28, 28, 28, 28)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1E293B"))
                cornerRadius = 28f
                setStroke(3, Color.parseColor("#38BDF8"))
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 28 }
        }

        val btnStart = createStyledButton("🎙️ فعال‌سازی و تایید مجوزهای رها", "#0284C7")
        val btnBattery = createStyledButton("🔋 مجوز کارکرد در صفحه خاموش و قفل", "#0D9488")
        val btnAcc = createStyledButton("📸 فعال‌سازی شاتر سلفی خودکار", "#7C3AED")
        val btnGuide = createStyledButton("📖 راهنمای کامل دستورات صوتی", "#334155")
        val btnErrors = createStyledButton("⚠️ خطاهای احتمالی و راه‌حل آن‌ها", "#334155")
        val btnContact = createStyledButton("📞 تماس با ما و پشتیبانی", "#D97706")

        root.addView(avatar); root.addView(title); root.addView(subtitle); root.addView(logView)
        root.addView(btnStart); root.addView(btnBattery); root.addView(btnAcc)
        root.addView(btnGuide); root.addView(btnErrors); root.addView(btnContact)

        scroll.addView(root)
        setContentView(scroll)

        RahaVoiceService.onLogUpdate = { msg -> runOnUiThread { logView.text = msg } }

        btnStart.setOnClickListener { checkAllPermissionsAndStart() }
        btnBattery.setOnClickListener { requestIgnoreBatteryOptimization() }
        btnAcc.setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        btnGuide.setOnClickListener { showGuideDialog() }
        btnErrors.setOnClickListener { showErrorsDialog() }
        btnContact.setOnClickListener { showContactDialog() }
    }

    private fun createStyledButton(label: String, bgHex: String): Button {
        return Button(this).apply {
            text = label
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply { setColor(Color.parseColor(bgHex)); cornerRadius = 24f }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 18 }
            setPadding(24, 28, 24, 28)
        }
    }

    private fun checkAllPermissionsAndStart() {
        val perms = mutableListOf(
            Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA, Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.CALL_PHONE, Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS,
            Manifest.permission.READ_CALL_LOG, Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) perms.add(Manifest.permission.ANSWER_PHONE_CALLS)
        val missing = perms.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) ActivityCompat.requestPermissions(this, missing.toTypedArray(), 101) else startRahaService()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        startRahaService()
    }

    private fun startRahaService() {
        val intent = Intent(this, RahaVoiceService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
    }

    private fun requestIgnoreBatteryOptimization() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val pm = getSystemService(POWER_SERVICE) as PowerManager
                if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                    startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                } else {
                    Toast.makeText(this, "✅ مجوز فعالیت در صفحه خاموش از قبل فعال است", Toast.LENGTH_SHORT).show()
                }
            }
        } catch (e: Exception) {}
    }

    private fun showGuideDialog() {
        val guideText = \"\"\"
            برای اجرای هر دستور، کافی است کلمه «رها» را همراه دستور بگویید:
            
            🔦 چراغ قوه:
            • رها چراغ قوه روشن (یا نور بده)
            • رها چراغ قوه خاموش
            
            📸 دوربین و سلفی:
            • رها سلفی بگیر
            • رها عکس بگیر
            
            📞 مدیریت تماس‌ها:
            • رها زنگ بزن به [نام مخاطب یا شماره]
            • رها جواب بده (وصل تماس + بلندگو)
            • رها رد کن / قطع کن
            • رها بلندگو روشن
            • رها آخرین شماره رو بلاک کن
            • رها شماره [عدد] رو به اسم [نام] ذخیره کن
            
            📩 پیامک‌ها:
            • هنگام دریافت پیامک، رها اعلام می‌کند؛ بگویید «بخوان» یا «نه».
            • رها پیامک رو بخوان (خواندن آخرین پیام)
            
            🕒 زمان و باتری:
            • رها ساعت چنده / ساعت
            • رها امروز چند شنبه‌ست / تاریخ
            • رها شارژ باتری چقدره
        \"\"\".trimIndent()
        AlertDialog.Builder(this).setTitle("📖 راهنمای دستورات صوتی رها").setMessage(guideText).setPositiveButton("متوجه شدم", null).show()
    }

    private fun showErrorsDialog() {
        val errText = \"\"\"
            ۱. رها با صفحه خاموش جواب نمی‌دهد:
            • دکمه «مجوز کارکرد در صفحه خاموش» را بزنید و گزینه Allow (مجاز) را انتخاب کنید.
            
            ۲. هنگام گفتن «سلفی بگیر» فقط دوربین باز می‌شود:
            • دکمه «فعال‌سازی شاتر سلفی خودکار» را بزنید، وارد «سرویس‌های نصب‌شده» شوید و «شاتر سلفی رها» را روشن کنید.
            
            ۳. رها دستور را متوجه نمی‌شود:
            • در محیط شلوغ، کلمه «رها» را با مکث کوتاه قبل از دستور بگویید (مثلاً: رها... نور بده).
            
            ۴. پیامک‌ها یا تماس‌ها خوانده نمی‌شوند:
            • دکمه «فعال‌سازی و تایید مجوزهای رها» را بزنید و تمام دسترسی‌ها را Allow کنید.
        \"\"\".trimIndent()
        AlertDialog.Builder(this).setTitle("⚠️ خطاهای احتمالی و راه‌حل").setMessage(errText).setPositiveButton("بستن", null).show()
    }

    private fun showContactDialog() {
        AlertDialog.Builder(this)
            .setTitle("📞 تماس با ما و پشتیبانی")
            .setMessage("برای ارسال پیشنهاد، انتقاد یا پشتیبانی فنی دستیار صوتی رها می‌توانید با ما در ارتباط باشید:\\n\\n📱 شماره تماس: 09107500643\\n📧 جیمیل: sj807002@gmail.com")
            .setPositiveButton("📞 تماس تلفنی") { _, _ -> startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:09107500643"))) }
            .setNeutralButton("📧 ارسال ایمیل") { _, _ -> startActivity(Intent.createChooser(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:sj807002@gmail.com")), "ارسال ایمیل به پشتیبانی")) }
            .setNegativeButton("بستن", null)
            .show()
    }
}
"""

for path, content in files.items():
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        f.write(content)
print("Part 2 updated successfully!")
