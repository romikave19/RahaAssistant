package com.raha.assistant

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.provider.MediaStore
import java.text.SimpleDateFormat
import java.util.*

class CommandProcessor(private val context: Context, private val onSpeak: (String) -> Unit) {
    private var isTorchOn = false

    fun process(rawText: String) {
        val cmd = rawText.replace("رها", "").trim()
        if (cmd.isEmpty()) return

        when {
            // 1. چراغ قوه روشن
            (cmd.contains("چراغ") || cmd.contains("قوه") || cmd.contains("نور") || cmd.contains("فلش")) &&
            (cmd.contains("روشن") || cmd.contains("بده") || cmd.contains("باز")) -> {
                toggleFlash(true)
            }

            // 2. چراغ قوه خاموش
            (cmd.contains("چراغ") || cmd.contains("قوه") || cmd.contains("نور") || cmd.contains("فلش")) &&
            (cmd.contains("خاموش") || cmd.contains("ببند") || cmd.contains("قطع")) -> {
                toggleFlash(false)
            }

            // 3. سلفی
            cmd.contains("سلفی") -> {
                openCamera(isFront = true)
            }

            // 4. دوربین و عکس عادی
            cmd.contains("عکس") || cmd.contains("دوربین") -> {
                openCamera(isFront = false)
            }

            // 5. ساعت (با هر فرمتی)
            cmd.contains("ساعت") || cmd.contains("زمان") || cmd.contains("چنده") -> {
                val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
                onSpeak("ساعت الان ${sdf.format(Date())} است")
            }

            // 6. تاریخ
            cmd.contains("تاریخ") || cmd.contains("امروز") || cmd.contains("چندمه") || cmd.contains("شنبه") -> {
                val sdf = SimpleDateFormat("EEEE d MMMM", Locale("fa", "IR"))
                onSpeak("امروز ${sdf.format(Date())} است")
            }

            else -> {
                onSpeak("متوجه نشدم، لطفاً دوباره بگویید")
            }
        }
    }

    private fun toggleFlash(enable: Boolean) {
        try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val camId = cm.cameraIdList[0]
            cm.setTorchMode(camId, enable)
            isTorchOn = enable
            onSpeak(if (enable) "چراغ قوه روشن شد" else "چراغ قوه خاموش شد")
        } catch (e: Exception) {
            onSpeak("خطا در دسترسی به چراغ قوه")
        }
    }

    private fun openCamera(isFront: Boolean) {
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
            onSpeak(if (isFront) "دوربین سلفی آماده است" else "دوربین باز شد")
        } catch (e: Exception) {
            onSpeak("نتوانستم دوربین را باز کنم")
        }
    }
}
