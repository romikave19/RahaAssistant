import os

files = {}

files[".github/workflows/build_apk.yml"] = """name: Build Raha APK
on:
  push:
    branches: [ main ]
  workflow_dispatch:
permissions:
  contents: write
jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with:
          java-version: '17'
          distribution: 'temurin'
      - name: Download Offline Persian Vosk Model
        run: |
          mkdir -p app/src/main/assets
          wget -q https://alphacephei.com/vosk/models/vosk-model-small-fa-0.42.zip
          unzip -q vosk-model-small-fa-0.42.zip
          mv vosk-model-small-fa-0.42 app/src/main/assets/model-fa
          rm vosk-model-small-fa-0.42.zip
      - name: Generate Complete Natural Female Persian Voice Assets
        run: |
          pip install -q edge-tts
          mkdir -p app/src/main/res/raw
          python3 -c '
          import asyncio, edge_tts
          VOICE = "fa-IR-DilaraNeural"
          phrases = {
              "janam": "جانم، بفرمایید",
              "torch_on": "چراغ قوه روشن شد",
              "torch_off": "چراغ قوه خاموش شد",
              "selfie": "لبخند بزنید، الان عکس سلفی می‌گیرم",
              "camera": "دوربین آماده است، الان عکس می‌گیرم",
              "call_ans": "تماس وصل شد و بلندگو روشن است",
              "call_end": "تماس قطع شد",
              "speaker_on": "بلندگو روشن شد",
              "calling": "در حال برقراری تماس هستم",
              "not_found": "مخاطب مورد نظر پیدا نشد",
              "contact_form": "فرم ذخیره مخاطب باز شد",
              "blocked": "آخرین شماره تماس مسدود شد",
              "incoming": "تماس ورودی دارید، بگو جواب بده یا رد کن",
              "sms_new": "پیامک جدید دارید، بگو بخوان یا نه",
              "sms_empty": "پیامک جدیدی وجود ندارد",
              "sms_skip": "باشه، پیامک خوانده نشد",
              "battery_is": "شارژ باتری گوشی",
              "percent_is": "درصد است",
              "unknown": "متوجه نشدم، لطفاً واضح‌تر بگویید",
              "saat_alan": "ساعت الان",
              "daghighe": "دقیقه است",
              "emrooz": "امروز",
              "ast": "است",
              "d1": "یکشنبه", "d2": "دوشنبه", "d3": "سه‌شنبه",
              "d4": "چهارشنبه", "d5": "پنج‌شنبه", "d6": "جمعه", "d7": "شنبه"
          }
          for i in range(24):
              phrases[f"h{i}"] = f"{i} و"
          for i in range(101):
              phrases[f"n{i}"] = "صفر" if i == 0 else str(i)
          async def main():
              for k, text in phrases.items():
                  await edge_tts.Communicate(text, VOICE).save(f"app/src/main/res/raw/{k}.mp3")
          asyncio.run(main())
          '
      - uses: gradle/actions/setup-gradle@v3
        with:
          gradle-version: '8.4'
      - run: gradle assembleDebug
      - name: Upload to Release
        uses: softprops/action-gh-release@v2
        with:
          tag_name: latest-build
          name: Raha Assistant Latest APK
          files: app/build/outputs/apk/debug/app-debug.apk
"""

files["app/src/main/AndroidManifest.xml"] = """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">

    <uses-permission android:name="android.permission.RECORD_AUDIO" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_MICROPHONE" />
    <uses-permission android:name="android.permission.WAKE_LOCK" />
    <uses-permission android:name="android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" />
    <uses-permission android:name="android.permission.CAMERA" />
    <uses-permission android:name="android.permission.FLASHLIGHT" />
    <uses-permission android:name="android.permission.READ_PHONE_STATE" />
    <uses-permission android:name="android.permission.ANSWER_PHONE_CALLS" />
    <uses-permission android:name="android.permission.CALL_PHONE" />
    <uses-permission android:name="android.permission.READ_CONTACTS" />
    <uses-permission android:name="android.permission.WRITE_CONTACTS" />
    <uses-permission android:name="android.permission.READ_CALL_LOG" />
    <uses-permission android:name="android.permission.MODIFY_AUDIO_SETTINGS" />
    <uses-permission android:name="android.permission.RECEIVE_SMS" />
    <uses-permission android:name="android.permission.READ_SMS" />

    <application
        android:extractNativeLibs="true"
        android:allowBackup="true"
        android:icon="@drawable/raha_avatar"
        android:roundIcon="@drawable/raha_avatar"
        android:label="دستیار صوتی رها"
        android:supportsRtl="true"
        android:theme="@style/Theme.MaterialComponents.DayNight.NoActionBar">

        <activity
            android:name=".MainActivity"
            android:exported="true"
            android:showWhenLocked="true"
            android:turnScreenOn="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>

        <service
            android:name=".RahaVoiceService"
            android:enabled="true"
            android:exported="false"
            android:foregroundServiceType="microphone" />

        <service
            android:name=".RahaAccessibilityService"
            android:label="شاتر سلفی و کنترل لمس رها"
            android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE"
            android:exported="true">
            <intent-filter>
                <action android:name="android.accessibilityservice.AccessibilityService" />
            </intent-filter>
            <meta-data
                android:name="android.accessibilityservice"
                android:resource="@xml/accessibility_service_config" />
        </service>

        <receiver android:name=".CallReceiver" android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.PHONE_STATE" />
            </intent-filter>
        </receiver>

        <receiver android:name=".SmsReceiver" android:exported="true" android:permission="android.permission.BROADCAST_SMS">
            <intent-filter android:priority="999">
                <action android:name="android.provider.Telephony.SMS_RECEIVED" />
            </intent-filter>
        </receiver>
    </application>
</manifest>
"""

files["app/src/main/java/com/raha/assistant/SmsReceiver.kt"] = """package com.raha.assistant

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.provider.Telephony

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Telephony.Sms.Intents.SMS_RECEIVED_ACTION) {
            val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
            if (messages.isNullOrEmpty()) return

            val senderNumber = messages[0].originatingAddress ?: "شماره ناشناس"
            val fullBody = StringBuilder()
            for (msg in messages) {
                fullBody.append(msg.messageBody)
            }
            val senderName = getContactName(context, senderNumber)
            RahaVoiceService.onIncomingSms?.invoke(senderName, fullBody.toString())
        }
    }

    private fun getContactName(context: Context, phoneNumber: String): String {
        return try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(phoneNumber))
            context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else phoneNumber
            } ?: phoneNumber
        } catch (e: Exception) {
            phoneNumber
        }
    }
}
"""

for path, content in files.items():
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        f.write(content)
print("Part 1 updated successfully!")
