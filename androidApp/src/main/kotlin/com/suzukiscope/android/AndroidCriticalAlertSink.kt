package com.suzukiscope.android

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import com.suzukiscope.ui.CriticalAlertSink
import kotlin.math.PI
import kotlin.math.sin

/**
 * Vibration plus a chime and/or spoken words, meant to be noticeable without looking at the screen. Sound plays as
 * a navigation prompt, so Android Auto sends it to the car's speakers and lowers any music while it lasts.
 */
class AndroidCriticalAlertSink(context: Context) : CriticalAlertSink {
    private val vibrator: Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes)
        .build()
    private val handler = Handler(Looper.getMainLooper())
    private val chimeTrack: AudioTrack? = runCatching { buildChime() }.getOrNull()

    @Volatile private var speechReady = false
    private val speaker: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        speechReady = status == TextToSpeech.SUCCESS
    }

    // Hands the audio back once the chime and any speech have finished.
    private val release = object : Runnable {
        override fun run() {
            if (speaker.isSpeaking) handler.postDelayed(this, RELEASE_CHECK_MS) else audioManager?.abandonAudioFocusRequest(focus)
        }
    }

    override fun alert(chime: Boolean, speech: String?) {
        vibrator?.vibrate(VibrationEffect.createOneShot(300, VibrationEffect.DEFAULT_AMPLITUDE))
        // Without a speech engine a spoken-only alert still chimes rather than staying silent.
        val playChime = chime || (speech != null && !speechReady)
        if (!playChime && speech == null) return
        handler.post {
            audioManager?.requestAudioFocus(focus)
            if (playChime) chimeTrack?.run {
                runCatching { stop(); reloadStaticData(); play() }
            }
            if (speech != null && speechReady) {
                handler.postDelayed({
                    speaker.setAudioAttributes(attributes)
                    speaker.speak(speech, TextToSpeech.QUEUE_ADD, null, speech)
                }, if (playChime) CHIME_MS else 0L)
            }
            handler.removeCallbacks(release)
            handler.postDelayed(release, CHIME_MS + RELEASE_CHECK_MS)
        }
    }

    /** Two short falling notes. */
    private fun buildChime(): AudioTrack {
        val perNote = (SAMPLE_RATE * CHIME_MS / 2 / 1000).toInt()
        val samples = ShortArray(perNote * 2) { i ->
            val at = i % perNote
            val frequency = if (i < perNote) 1175.0 else 880.0
            // Fade each note in and out so it doesn't click.
            val envelope = minOf(1.0, at / 200.0, (perNote - at) / 1500.0)
            (sin(2 * PI * frequency * at / SAMPLE_RATE) * envelope * Short.MAX_VALUE * 0.7).toInt().toShort()
        }
        return AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * 2)
            .build()
            .apply { write(samples, 0, samples.size) }
    }

    private companion object {
        const val SAMPLE_RATE = 44_100
        const val CHIME_MS = 500L
        const val RELEASE_CHECK_MS = 500L
    }
}
