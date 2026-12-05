package com.raha.assistant

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.BlockedNumberContract
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.MediaStore
import android.telecom.TelecomManager
import java.util.*

class CommandProcessor(
    private val context: Context,
    private val onSpeakClips: (textLog: String, clips: List<String>) -> Unit
) {

    fun process(rawText: String) {
        val cmd = normalizePersianDigits(rawText.replace("رها", "").trim())
        if (cmd.isEmpty()) return

        when {
            // 1. پاسخ به تماس ورودی + بلندگو
            cmd.contains("جواب") || cmd.contains("پاسخ") || cmd.contains("وصل کن") -> {
                answerCall()
            }

            // 2. رد تماس یا قطع مکالمه
            cmd.contains("رد کن") || cmd.contains("قطع") || cmd.contains("جواب نده") -> {
                endCall()
            }

            // 3. بلندگو
            cmd.contains("بلندگو") || cmd.contains("اسپیکر") || cmd.contains("آیفون") -> {
                setSpeakerphone(true)
                onSpeakClips("بلندگو روشن شد", listOf("speaker_on"))
            }

            // 4. بلاک کردن شماره
            cmd.contains("بلاک") || cmd.contains("مسدود") -> {
                blockLastNumber()
            }

            // 5. ذخیره مخاطب
            cmd.contains("ذخیره") || cmd.contains("مخاطب") -> {
                saveContactFromVoice(cmd)
            }

            // 6. تماس با مخاطب یا شماره
            cmd.contains("زنگ") || cmd.contains("تماس") -> {
                makeCallFromVoice(cmd)
            }

            // 7. چراغ قوه روشن
            (cmd.contains("چراغ") || cmd.contains("قوه") || cmd.contains("نور") || cmd.contains("فلش")) &&
            (cmd.contains("روشن") || cmd.contains("بده") || cmd.contains("باز")) -> {
                toggleFlash(true)
            }

            // 8. چراغ قوه خاموش
            (cmd.contains("چراغ") || cmd.contains("قوه") || cmd.contains("نور") || cmd.contains("فلش")) &&
            (cmd.contains("خاموش") || cmd.contains("ببند") || cmd.contains("قطع")) -> {
                toggleFlash(false)
            }

            // 9. سلفی واقعی
            cmd.contains("سلفی") -> {
                takePhoto(isFront = true)
            }

            // 10. عکس با دوربین اصلی
            cmd.contains("عکس") || cmd.contains("دوربین") -> {
                takePhoto(isFront = false)
            }

            // 11. ساعت با صدای واقعی دلارا
            cmd.contains("ساعت") || cmd.contains("زمان") || cmd.contains("چنده") -> {
                val cal = Calendar.getInstance()
                val h = cal.get(Calendar.HOUR_OF_DAY)
                val m = cal.get(Calendar.MINUTE)
                onSpeakClips(
                    "ساعت الان $h و $m دقیقه است",
                    listOf("saat_alan", "h$h", "m$m", "daghighe")
                )
            }

            // 12. روز هفته با صدای واقعی دلارا
            cmd.contains("تاریخ") || cmd.contains("امروز") || cmd.contains("چندمه") || cmd.contains("شنبه") -> {
                val dow = Calendar.getInstance().get(Calendar.DAY_OF_WEEK) // 1=Sun .. 7=Sat
                val dayNames = mapOf(1 to "یکشنبه", 2 to "دوشنبه", 3 to "سه‌شنبه", 4 to "چهارشنبه", 5 to "پنج‌شنبه", 6 to "جمعه", 7 to "شنبه")
                onSpeakClips(
                    "امروز ${dayNames[dow]} است",
                    listOf("emrooz", "d$dow", "ast")
                )
            }

            else -> {
                onSpeakClips("متوجه نشدم، لطفاً دوباره بگویید", listOf("unknown"))
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun answerCall() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val tm = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
                tm.acceptRingingCall()
                onSpeakClips("تماس وصل شد", listOf("call_ans"))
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
        val name = cmd.replace("زنگ بزن به", "")
            .replace("زنگ بزن", "")
            .replace("تماس بگیر با", "")
            .replace("تماس با", "")
            .replace("تماس", "")
            .trim()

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
        val intent = Intent(Intent.ACTION_CALL, Uri.parse("tel:$number")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun findContactNumber(nameQuery: String): String? {
        return try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
                arrayOf("%$nameQuery%"),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(1) else null
            }
        } catch (e: Exception) { null }
    }

    private fun saveContactFromVoice(cmd: String) {
        val number = cmd.filter { it.isDigit() }
        val name = cmd.replace(Regex("[0-9]"), "")
            .replace("شماره", "")
            .replace("رو به اسم", "")
            .replace("به اسم", "")
            .replace("به نام", "")
            .replace("ذخیره کن", "")
            .replace("ذخیره", "")
            .replace("مخاطب", "")
            .trim()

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
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER),
                null, null, "${CallLog.Calls.DATE} DESC"
            )?.use { c -> if (c.moveToFirst()) lastNum = c.getString(0) }

            if (!lastNum.isNullOrEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val values = ContentValues().apply {
                    put(BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER, lastNum)
                }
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
            onSpeakClips(
                if (enable) "چراغ قوه روشن شد" else "چراغ قوه خاموش شد",
                listOf(if (enable) "torch_on" else "torch_off")
            )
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
            onSpeakClips(
                if (isFront) "لبخند بزنید، الان سلفی می‌گیرم" else "الان عکس می‌گیرم",
                listOf(if (isFront) "selfie" else "camera")
            )
            RahaAccessibilityService.instance?.clickShutterButton()
        } catch (e: Exception) {
            onSpeakClips("خطا در باز کردن دوربین", listOf("unknown"))
        }
    }

    private fun normalizePersianDigits(str: String): String {
        return str.replace('۰', '0').replace('۱', '1').replace('۲', '2')
            .replace('۳', '3').replace('۴', '4').replace('۵', '5')
            .replace('۶', '6').replace('۷', '7').replace('۸', '8').replace('۹', '9')
    }
}
