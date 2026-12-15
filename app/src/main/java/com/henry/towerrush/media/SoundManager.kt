package com.henry.towerrush.media

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.SystemClock
import com.henry.towerrush.R

/** Efeitos sonoros do mago (arquivos originais gerados por tools/generate_wizard_sfx.py). */
enum class WizardSfx(val resId: Int, val volume: Float, val cooldownMs: Long) {
    MOVE(R.raw.wiz_move, 0.35f, 5000L),
    TWINKLE(R.raw.wiz_twinkle, 0.45f, 2500L),
    GIGGLE(R.raw.wiz_giggle, 0.55f, 3000L),
    POP(R.raw.wiz_pop, 0.45f, 2500L),
    SURPRISE(R.raw.wiz_surprise, 0.55f, 1500L),
    SPELL(R.raw.wiz_spell, 0.6f, 800L),
    GRANT(R.raw.wiz_grant, 0.7f, 800L),
    CHEER(R.raw.wiz_cheer, 0.55f, 1500L),
    YAWN(R.raw.wiz_yawn, 0.45f, 6000L),
    SAD(R.raw.wiz_sad, 0.55f, 3000L)
}

class SoundManager(context: Context) {
    private val appContext = context.applicationContext
    private var bgPlayer: MediaPlayer? = null
    private var newRecordPlayer: MediaPlayer? = null

    // Efeitos curtos: SoundPool (baixa latência, sem criar MediaPlayer a cada som) e
    // no máximo 4 sons simultâneos para evitar sobreposição excessiva.
    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()
    private val loaded = HashSet<Int>()
    private val blockPlaceId = pool.load(appContext, R.raw.block_place, 1)
    private val waterSplashId = pool.load(appContext, R.raw.water_splash, 1)
    private val magicEventId = pool.load(appContext, R.raw.magic_event, 1)
    private val wizardIds = IntArray(WizardSfx.values().size) { pool.load(appContext, WizardSfx.values()[it].resId, 1) }
    private val lastPlayed = LongArray(WizardSfx.values().size)
    private var lastWizardSound = 0L
    private var magicStream = 0

    /** Volume dos efeitos (0..1); 0 ou [sfxEnabled] = false silencia todos os efeitos. */
    @Volatile var sfxVolume: Float = 0.8f
    @Volatile var sfxEnabled: Boolean = true

    init {
        pool.setOnLoadCompleteListener { _, id, status -> if (status == 0) synchronized(loaded) { loaded.add(id) } }
    }

    private val effectiveSfx: Float get() = if (sfxEnabled) sfxVolume.coerceIn(0f, 1f) else 0f

    private fun play(id: Int, volume: Float, rate: Float = 1f): Int {
        val v = volume * effectiveSfx
        if (v <= 0.001f) return 0
        if (!synchronized(loaded) { loaded.contains(id) }) return 0
        return pool.play(id, v, v, 1, 0, rate)
    }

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

    fun playBlockPlace(volume: Float = 0.6f, rate: Float = 1f) {
        play(blockPlaceId, volume, rate)
    }

    fun playWaterSplash() {
        play(waterSplashId, 0.6f)
    }

    /** Som especial da apresentação dos poderes. */
    fun playMagicEvent() {
        if (magicStream != 0) pool.stop(magicStream)
        magicStream = play(magicEventId, 0.7f)
    }

    fun stopMagicEvent() {
        if (magicStream != 0) pool.stop(magicStream)
        magicStream = 0
    }

    /**
     * Sons do mago com controle de repetição: cada som tem seu próprio intervalo mínimo e há
     * um intervalo global entre sons do personagem (reações importantes furam a fila global).
     */
    fun playWizard(sfx: WizardSfx) {
        val now = SystemClock.uptimeMillis()
        val i = sfx.ordinal
        if (now - lastPlayed[i] < sfx.cooldownMs) return
        val important = sfx == WizardSfx.SPELL || sfx == WizardSfx.GRANT || sfx == WizardSfx.SURPRISE ||
            sfx == WizardSfx.SAD || sfx == WizardSfx.CHEER
        if (!important && now - lastWizardSound < 900L) return
        // leve variação de altura para não soar repetitivo
        val rate = 0.95f + (now % 11) * 0.01f
        if (play(wizardIds[i], sfx.volume, rate) != 0) {
            lastPlayed[i] = now
            lastWizardSound = now
        }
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

    /**
     * Libera os players de música (chamado quando a superfície some). O SoundPool dos efeitos
     * continua carregado: ao voltar ao jogo os sons funcionam sem recarregar.
     */
    fun release() {
        stopMagicEvent()
        try {
            bgPlayer?.release()
            bgPlayer = null
            newRecordPlayer?.release()
            newRecordPlayer = null
        } catch (e: Exception) {}
    }
}
