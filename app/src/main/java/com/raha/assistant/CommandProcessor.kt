package com.raha.assistant

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
import java.util.Calendar

class CommandProcessor(private val context: Context, private val speak: (String) -> Unit) {

    fun process(rawText: String) {
        val text = rawText.trim()
        when {
            // 1. چراغ قوه
            text.contains("چراغ قوه") || text.contains("فلاش") -> {
                val turnOn = text.contains("روشن") || (!text.contains("خاموش"))
                toggleFlashlight(turnOn)
            }
            // 2. ساعت و تاریخ شمسی
            text.contains("ساعت") && (text.contains("چند") || text.contains("بگو")) -> {
                tellTime()
            }
            text.contains("تاریخ") || text.contains("چندمه") || text.contains("امروز") -> {
                tellPersianDate()
            }
            // 3. دوربین
            text.contains("دوربین") || text.contains("عکس") || text.contains("سلفی") -> {
                openCamera(text.contains("سلفی"))
            }
            // 4. ضبط صدا
            text.contains("ضبط صدا") || text.contains("ضبط کن") -> {
                openVoiceRecorder()
            }
            // 5. هشدار (آلارم)
            text.contains("هشدار") || text.contains("آلارم") || text.contains("بیدارم کن") -> {
                setAlarm(text)
            }
            // 6. تقویم و یادآور
            text.contains("یادآور") || text.contains("یادآوری") -> {
                createReminder(text)
            }
            text.contains("تقویم") -> {
                openCalendar()
            }
            // 7. مرورگر
            text.contains("مرورگر") || text.contains("اینترنت") || text.contains("گوگل") -> {
                openBrowser()
            }
            // 8. مسیریاب
            text.contains("مسیریاب") || text.contains("نقشه") || text.contains("مسیر") -> {
                openNavigation(text)
            }
            else -> {
                speak("دستور $text فعلاً تعریف نشده است")
            }
        }
    }

    private fun toggleFlashlight(enable: Boolean) {
        try {
            val camManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = camManager.cameraIdList[0]
            camManager.setTorchMode(cameraId, enable)
            speak(if (enable) "چراغ قوه روشن شد" else "چراغ قوه خاموش شد")
        } catch (e: Exception) {
            speak("خطا در کنترل چراغ قوه")
        }
    }

    private fun tellTime() {
        val cal = Calendar.getInstance()
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        speak("ساعت $hour و $minute دقیقه است")
    }

    private fun tellPersianDate() {
        val cal = Calendar.getInstance()
        val gy = cal.get(Calendar.YEAR)
        val gm = cal.get(Calendar.MONTH) + 1
        val gd = cal.get(Calendar.DAY_OF_MONTH)
        val (jy, jm, jd) = gregorianToJalali(gy, gm, gd)
        val months = arrayOf("", "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور", "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند")
        speak("امروز $jd ${months[jm]} سال $jy است")
    }

    private fun gregorianToJalali(gy: Int, gm: Int, gd: Int): Triple<Int, Int, Int> {
        val gdm = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
        val gy2 = if (gm > 2) gy + 1 else gy
        var days = 355666 + (365 * gy) + ((gy2 + 3) / 4) - ((gy2 + 99) / 100) + ((gy2 + 399) / 400) + gd + gdm[gm - 1]
        var jy = -1595 + (33 * (days / 12053))
        days %= 12053
        jy += 4 * (days / 1461)
        days %= 1461
        if (days > 365) { jy += (days - 1) / 365; days = (days - 1) % 365 }
        val jm = if (days < 186) 1 + (days / 31) else 7 + ((days - 186) / 30)
        val jd = 1 + if (days < 186) (days % 31) else ((days - 186) % 30)
        return Triple(jy, jm, jd)
    }

    private fun openCamera(front: Boolean) {
        val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (front) putExtra("android.intent.extras.CAMERA_FACING", 1)
        }
        try { context.startActivity(intent); speak("دوربین باز شد") } catch (e: Exception) { speak("دوربین در دسترس نیست") }
    }

    private fun openVoiceRecorder() {
        val intent = Intent(MediaStore.Audio.Media.RECORD_SOUND_ACTION).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        try { context.startActivity(intent); speak("برنامه ضبط صدا باز شد") } catch (e: Exception) { speak("برنامه ضبط صدا پیدا نشد") }
    }

    private fun setAlarm(text: String) {
        val hour = extractPersianNumber(text) ?: 8
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, 0)
            putExtra(AlarmClock.EXTRA_MESSAGE, "هشدار رها")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try { context.startActivity(intent); speak("هشدار برای ساعت $hour تنظیم شد") } catch (e: Exception) { speak("خطا در تنظیم هشدار") }
    }

    private fun createReminder(text: String) {
        val title = text.replace("یادآور", "").replace("یادآوری", "").replace("بذار", "").replace("ثبت کن", "").trim().ifEmpty { "یادآوری رها" }
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try { context.startActivity(intent); speak("صفحه ثبت یادآور باز شد") } catch (e: Exception) { speak("برنامه تقویم پیدا نشد") }
    }

    private fun openCalendar() {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_APP_CALENDAR)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try { context.startActivity(intent); speak("تقویم باز شد") } catch (e: Exception) { speak("تقویم پیدا نشد") }
    }

    private fun openBrowser() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com")).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        try { context.startActivity(intent); speak("مرورگر باز شد") } catch (e: Exception) { speak("مرورگر پیدا نشد") }
    }

    private fun openNavigation(text: String) {
        val dest = text.substringAfter("تا", "").substringAfter("به", "").trim()
        val uri = if (dest.isNotEmpty()) Uri.parse("geo:0,0?q=${Uri.encode(dest)}") else Uri.parse("geo:0,0")
        val intent = Intent(Intent.ACTION_VIEW, uri).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        try {
            context.startActivity(intent)
            speak(if (dest.isNotEmpty()) "در حال مسیریابی به $dest" else "مسیریاب باز شد")
        } catch (e: Exception) { speak("برنامه مسیریاب روی گوشی نصب نیست") }
    }

    private fun extractPersianNumber(text: String): Int? {
        val map = mapOf("یک" to 1, "دو" to 2, "سه" to 3, "چهار" to 4, "پنج" to 5, "شش" to 6, "هفت" to 7, "هشت" to 8, "نه" to 9, "ده" to 10, "یازده" to 11, "دوازده" to 12)
        for ((word, num) in map) { if (text.contains(word)) return num }
        return Regex("\\d+").find(text)?.value?.toIntOrNull()
    }
}
