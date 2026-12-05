package com.raha.assistant

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import java.util.LinkedList
import java.util.Queue

class RahaVoicePlayer(private val context: Context) {
    private var mediaPlayer: MediaPlayer? = null
    private val queue: Queue<Int> = LinkedList()
    private var onCompleteCallback: (() -> Unit)? = null
    private val handler = Handler(Looper.getMainLooper())

    fun playSequence(resNames: List<String>, onAllFinished: () -> Unit) {
        stop()
        onCompleteCallback = onAllFinished
        for (name in resNames) {
            val resId = context.resources.getIdentifier(name, "raw", context.packageName)
            if (resId != 0) queue.add(resId)
        }
        if (queue.isEmpty()) {
            onAllFinished()
            return
        }
        // تایمر ایمنی: حداکثر بعد از ۴ ثانیه میکروفون حتما باز شود
        handler.postDelayed({ finishAll() }, 4500)
        playNext()
    }

    private fun playNext() {
        val nextRes = queue.poll()
        if (nextRes == null) {
            finishAll()
            return
        }
        try {
            mediaPlayer?.release()
            mediaPlayer = MediaPlayer.create(context, nextRes)?.apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setOnCompletionListener { playNext() }
                setOnErrorListener { _, _, _ -> playNext(); true }
                start()
            }; if (mediaPlayer == null) playNext()
        } catch (e: Exception) {
            playNext()
        }
    }

    private fun finishAll() {
        handler.removeCallbacksAndMessages(null)
        val cb = onCompleteCallback
        onCompleteCallback = null
        cb?.invoke()
    }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        queue.clear()
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        } catch (e: Exception) {}
        mediaPlayer = null
    }
}
