package com.raha.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {
    private lateinit var logView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }

        val btnStart = Button(this).apply { text = "🎙️ فعال‌سازی دستیار رها" }
        val btnAcc = Button(this).apply { text = "📸 فعال‌سازی مجوز شاتر سلفی خودکار" }
        logView = TextView(this).apply {
            text = "وضعیت: آماده\nدستورات نمونه:\n• رها سلفی بگیر\n• رها نور بده / خاموش کن\n• رها زنگ بزن به [نام]\n• رها جواب بده / رد کن\n• رها آخرین شماره رو بلاک کن"
            textSize = 15f
            setPadding(0, 24, 0, 0)
        }

        layout.addView(btnStart)
        layout.addView(btnAcc)
        layout.addView(logView)
        setContentView(layout)

        RahaVoiceService.onLogUpdate = { msg -> runOnUiThread { logView.text = msg } }

        btnStart.setOnClickListener { checkPermissionsAndStart() }
        btnAcc.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
    }

    private fun checkPermissionsAndStart() {
        val perms = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CAMERA,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.WRITE_CONTACTS,
            Manifest.permission.READ_CALL_LOG
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            perms.add(Manifest.permission.ANSWER_PHONE_CALLS)
        }
        val missing = perms.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), 101)
        } else {
            startRahaService()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        startRahaService()
    }

    private fun startRahaService() {
        val intent = Intent(this, RahaVoiceService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
    }
}
