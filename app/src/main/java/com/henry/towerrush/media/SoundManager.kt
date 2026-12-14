package com.henry.towerrush.media

import android.content.Context
import android.media.MediaPlayer
import com.henry.towerrush.R

class SoundManager(context: Context) {
    private val appContext = context.applicationContext
    private var bgPlayer: MediaPlayer? = null
    private var newRecordPlayer: MediaPlayer? = null
    private var magicPlayer: MediaPlayer? = null

    fun startBackgroundMusic(initialVolume: Float = 0.4f) {
        try {
            val v = initialVolume.coerceIn(0f, 1f)
            if (bgPlayer == null) {
                bgPlayer = MediaPlayer.create(appContext, R.raw.background_music).apply {
                    isLooping = true
                    setVolume(v, v)
                    start()
                }
            } else if (!bgPlayer!!.isPlaying) {
                bgPlayer?.setVolume(v, v)
                bgPlayer?.start()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun setMusicVolume(vol: Float) {
        val v = vol.coerceIn(0f, 1f)
        try {
            bgPlayer?.setVolume(v, v)
            newRecordPlayer?.setVolume(v, v)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun stopBackgroundMusic() {
        try {
            bgPlayer?.pause()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun playBlockPlace() {
        playSfx(R.raw.block_place)
    }

    fun playWaterSplash() {
        playSfx(R.raw.water_splash)
    }

    fun playMagicEvent() {
        try {
            magicPlayer?.release()
            magicPlayer = MediaPlayer.create(appContext, R.raw.magic_event).apply {
                setVolume(0.7f, 0.7f)
                setOnCompletionListener { it.release(); magicPlayer = null }
                start()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun stopMagicEvent() {
        try {
            magicPlayer?.stop()
            magicPlayer?.release()
            magicPlayer = null
        } catch (e: Exception) {}
    }

    fun playNewRecord(initialVolume: Float = 0.7f) {
        stopBackgroundMusic()
        try {
            val v = initialVolume.coerceIn(0f, 1f)
            newRecordPlayer?.release()
            newRecordPlayer = MediaPlayer.create(appContext, R.raw.new_record).apply {
                isLooping = true
                setVolume(v, v)
                start()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun stopNewRecord() {
        try {
            newRecordPlayer?.stop()
            newRecordPlayer?.release()
            newRecordPlayer = null
        } catch (e: Exception) {}
    }

    private fun playSfx(resId: Int) {
        try {
            val mp = MediaPlayer.create(appContext, resId)
            mp.setOnCompletionListener { it.release() }
            mp.setVolume(0.6f, 0.6f)
            mp.start()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun release() {
        try {
            bgPlayer?.release()
            bgPlayer = null
            newRecordPlayer?.release()
            newRecordPlayer = null
            magicPlayer?.release()
            magicPlayer = null
        } catch (e: Exception) {}
    }
}
