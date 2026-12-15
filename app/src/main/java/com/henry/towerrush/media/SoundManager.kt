package com.henry.towerrush.media

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.SystemClock
import com.henry.towerrush.R
import kotlin.random.Random

/** Efeitos mágicos do mago (não vocais), gerados por tools/generate_wizard_sfx.py. */
enum class WizardSfx(val resId: Int, val volume: Float, val cooldownMs: Long) {
    MOVE(R.raw.wiz_move, 0.35f, 5000L),
    TWINKLE(R.raw.wiz_twinkle, 0.45f, 2500L),
    POP(R.raw.wiz_pop, 0.45f, 2500L),
    SPELL(R.raw.wiz_spell, 0.6f, 800L),
    GRANT(R.raw.wiz_grant, 0.7f, 800L)
}

/**
 * Vocalizações dos magos (sem palavras): gritinhos, risadas, grunhidos e exclamações.
 * Arquivos originais gerados por tools/generate_wizard_voices.py, um timbre por mago
 * (`vox_<skin>_<key>_<n>`), com [VARIANTS] variações cada.
 *
 * [cooldownMs]: intervalo mínimo para repetir a MESMA vocalização do mesmo mago.
 * [important]: reações a eventos da partida furam o intervalo global entre falas.
 */
enum class Voice(val key: String, val volume: Float, val cooldownMs: Long, val important: Boolean) {
    INTRO("intro", 0.75f, 4000L, true),
    OFFER("offer", 0.8f, 1500L, true),
    APPROVE("approve", 0.75f, 1200L, true),
    CAST("cast", 0.85f, 900L, true),
    LAUGH("laugh", 0.8f, 2500L, true),
    GIGGLE("giggle", 0.55f, 9000L, false),
    HURT("hurt", 0.85f, 1200L, true),
    SURPRISE("surprise", 0.7f, 1800L, true),
    TENSION("tension", 0.75f, 5000L, true),
    CHEER("cheer", 0.85f, 2500L, true),
    LOSE("lose", 0.8f, 3000L, true),
    GRUMBLE("grumble", 0.7f, 3000L, true),
    EFFORT("effort", 0.55f, 1500L, false),
    TAUNT("taunt", 0.8f, 3500L, true);

    companion object {
        const val VARIANTS = 2
        val SKINS = arrayOf("red", "blue", "purple")
    }
}

class SoundManager(context: Context) {
    private val appContext = context.applicationContext
    private var bgPlayer: MediaPlayer? = null
    private var newRecordPlayer: MediaPlayer? = null

    // Efeitos curtos: SoundPool (baixa latência). Até 6 sons simultâneos: dois magos no
    // modo 1v1 + blocos + magia, sem sobreposição excessiva.
    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(6)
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

    /** voiceIds[skin][voice][variante] (0 = arquivo ausente). */
    private val voiceIds: Array<Array<IntArray>> = Array(Voice.SKINS.size) { s ->
        Array(Voice.values().size) { v ->
            IntArray(Voice.VARIANTS) { n ->
                val name = "vox_${Voice.SKINS[s]}_${Voice.values()[v].key}_$n"
                val res = appContext.resources.getIdentifier(name, "raw", appContext.packageName)
                if (res != 0) pool.load(appContext, res, 1) else 0
            }
        }
    }

    /** Controle de repetição das vozes por canal (0 = jogador/mascote, 1 = rival). */
    private val voiceLast = Array(2) { LongArray(Voice.values().size) }
    private val voiceLastVariant = Array(2) { IntArray(Voice.values().size) { -1 } }
    private val channelLast = LongArray(2)
    private val channelStream = IntArray(2)

    /** Volume dos efeitos (0..1); 0 ou [sfxEnabled] = false silencia todos os efeitos. */
    @Volatile var sfxVolume: Float = 0.8f
    @Volatile var sfxEnabled: Boolean = true

    init {
        pool.setOnLoadCompleteListener { _, id, status -> if (status == 0) synchronized(loaded) { loaded.add(id) } }
    }

    private val effectiveSfx: Float get() = if (sfxEnabled) sfxVolume.coerceIn(0f, 1f) else 0f

    private fun play(id: Int, volume: Float, rate: Float = 1f, pan: Float = 0f): Int {
        val v = volume * effectiveSfx
        if (v <= 0.001f || id == 0) return 0
        if (!synchronized(loaded) { loaded.contains(id) }) return 0
        // panorâmica suave (-1 esquerda .. 1 direita), sem zerar nenhum lado
        val p = pan.coerceIn(-1f, 1f) * 0.45f
        return pool.play(id, v * (1f - p.coerceAtLeast(0f)), v * (1f + p.coerceAtMost(0f)), 1, 0, rate.coerceIn(0.5f, 2f))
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
     * Efeitos mágicos do mago com controle de repetição: cada som tem seu próprio intervalo
     * mínimo e há um intervalo global entre sons do personagem.
     */
    fun playWizard(sfx: WizardSfx, pan: Float = 0f, volumeScale: Float = 1f) {
        val now = SystemClock.uptimeMillis()
        val i = sfx.ordinal
        if (now - lastPlayed[i] < sfx.cooldownMs) return
        val important = sfx == WizardSfx.SPELL || sfx == WizardSfx.GRANT
        if (!important && now - lastWizardSound < 900L) return
        val rate = 0.95f + (now % 11) * 0.01f
        if (play(wizardIds[i], sfx.volume * volumeScale, rate, pan) != 0) {
            lastPlayed[i] = now
            lastWizardSound = now
        }
    }

    /**
     * Vocalização de um mago. [skin] escolhe o timbre; [channel] separa o controle de
     * repetição dos dois magos do 1v1; [pan] posiciona a voz no lado do mago.
     *
     * Regras anti-repetição: a mesma vocalização respeita seu intervalo; entre vocalizações
     * do mesmo mago há um respiro mínimo (as importantes furam esse respiro, mas cortam a fala
     * anterior em vez de empilhar); a variação nunca repete a última; a altura varia um pouco.
     */
    fun playVoice(skin: String, voice: Voice, channel: Int = 0, pan: Float = 0f, volumeScale: Float = 1f) {
        val now = SystemClock.uptimeMillis()
        val ch = channel.coerceIn(0, 1)
        val v = voice.ordinal
        if (now - voiceLast[ch][v] < voice.cooldownMs) return
        val gap = now - channelLast[ch]
        if (!voice.important && gap < 2500L) return
        if (voice.important && gap < 350L) return
        val s = Voice.SKINS.indexOf(skin).coerceAtLeast(0)
        val ids = voiceIds[s][v]
        var n = Random.nextInt(ids.size)
        if (n == voiceLastVariant[ch][v] && ids.size > 1) n = (n + 1) % ids.size
        val rate = 0.94f + Random.nextFloat() * 0.12f
        if (channelStream[ch] != 0 && gap < 1500L) pool.stop(channelStream[ch])
        val stream = play(ids[n], voice.volume * volumeScale, rate, pan)
        if (stream != 0) {
            channelStream[ch] = stream
            voiceLast[ch][v] = now
            voiceLastVariant[ch][v] = n
            channelLast[ch] = now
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
