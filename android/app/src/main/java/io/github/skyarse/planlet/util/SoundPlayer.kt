package io.github.skyarse.planlet.util

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import io.github.skyarse.planlet.R

/**
 * Lightweight sonification player for the task-completion chime.
 * Uses SoundPool without taking media audio focus so it never sticks a system media indicator.
 */
class SoundPlayer(context: Context) {
    private val soundPool: SoundPool
    private var completeSoundId: Int = 0
    @Volatile
    private var loaded: Boolean = false
    @Volatile
    private var pendingPlay: Boolean = false

    init {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        soundPool = SoundPool.Builder()
            .setMaxStreams(2)
            .setAudioAttributes(attrs)
            .build()
        soundPool.setOnLoadCompleteListener { pool, sampleId, status ->
            if (status == 0 && sampleId == completeSoundId) {
                loaded = true
                if (pendingPlay) {
                    pendingPlay = false
                    pool.play(completeSoundId, 0.7f, 0.7f, 1, 0, 1.0f)
                }
            }
        }
        completeSoundId = soundPool.load(context.applicationContext, R.raw.success, 1)
    }

    fun playCompleteSound() {
        if (completeSoundId == 0) return
        if (loaded) {
            soundPool.play(completeSoundId, 0.7f, 0.7f, 1, 0, 1.0f)
        } else {
            pendingPlay = true
        }
    }
}
