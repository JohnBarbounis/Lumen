package dev.odinportal.lumen.home.sound

import dev.odinportal.lumen.core.diagnostics.LumenLog
import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock

/**
 * Every [UiSound] decoded once into a [SoundPool] at start (low latency, DESIGN_SYSTEM §16). A sound asked for
 * before its sample finished decoding (Boot on a cold start) plays as soon as it is ready, if that is soon.
 * Must be used on the main thread.
 */
class SoundPoolPlayer(context: Context) : SoundPlayer {
    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(MAX_STREAMS)
        .setAudioAttributes(
            AudioAttributes.Builder()
                // the media volume, like game songs: sonification is the system stream, a second volume the volume
                // buttons don't touch
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()
    private val sampleIds = HashMap<UiSound, Int>()
    private val ready = HashSet<Int>()
    private var pending: PendingSound? = null

    private class PendingSound(val sampleId: Int, val volume: Float, val askedAt: Long)

    init {
        pool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status != 0) {
                LumenLog.e(TAG, "Sound sample $sampleId failed to decode (status $status)")
                return@setOnLoadCompleteListener
            }
            ready += sampleId
            val waiting = pending
            if (waiting != null && waiting.sampleId == sampleId) {
                pending = null
                if (SystemClock.uptimeMillis() - waiting.askedAt <= PENDING_MAX_MILLIS) start(sampleId, waiting.volume)
            }
        }
        UiSound.entries.forEach { sound ->
            context.assets.openFd(sound.assetPath).use { descriptor -> sampleIds[sound] = pool.load(descriptor, 1) }
        }
    }

    override fun play(sound: UiSound, volume: Float) {
        val sampleId = sampleIds.getValue(sound)
        if (sampleId in ready) {
            start(sampleId, volume)
        } else {
            pending = PendingSound(sampleId, volume, SystemClock.uptimeMillis())
        }
    }

    override fun release() {
        pool.release()
        ready.clear()
        pending = null
    }

    private fun start(sampleId: Int, volume: Float) {
        val v = volume.coerceIn(0f, 1f)
        pool.play(sampleId, v, v, 1, 0, 1f)
    }

    companion object {
        private const val TAG = "LumenSounds"
        private const val MAX_STREAMS = 4
        private const val PENDING_MAX_MILLIS = 2_000L
    }
}
