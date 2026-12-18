package com.henry.towerrush.media

import com.henry.towerrush.entities.WizardSkin
import com.henry.towerrush.versus.VersusCurse
import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.Executors
import com.henry.towerrush.BuildConfig
import com.henry.towerrush.R
import kotlin.math.abs
import kotlin.random.Random

/**
 * Efeitos do mago (não vocais). Os genéricos vêm de tools/generate_wizard_sfx.py; os
 * exclusivos da skin Aquática (AQUA_*), de tools/generate_aqua_sfx.py.
 * [important]: toca mesmo logo depois de outro efeito do mago (faz parte de uma sequência).
 */
enum class WizardSfx(val resId: Int, val volume: Float, val cooldownMs: Long, val important: Boolean = false) {
    MOVE(R.raw.wiz_move, 0.35f, 5000L),
    TWINKLE(R.raw.wiz_twinkle, 0.45f, 2500L),
    POP(R.raw.wiz_pop, 0.45f, 2500L),
    SPELL(R.raw.wiz_spell, 0.6f, 800L, true),
    GRANT(R.raw.wiz_grant, 0.7f, 800L, true),

    /** Construção com água: conjurar → fluxo → materializar → gotas. */
    AQUA_CONJURE(R.raw.aqua_conjure, 0.55f, 120L, true),
    AQUA_FLOW(R.raw.aqua_flow, 0.45f, 120L, true),
    AQUA_FORM(R.raw.aqua_form, 0.6f, 120L, true),
    AQUA_DROPS(R.raw.aqua_drops, 0.4f, 120L, true),

    /** Duelo 1v1, perdeu uma vida: nuvem se desfaz → queda → pouso → nova nuvem. */
    CLOUD_BREAK(R.raw.wiz_cloud_break, 0.55f, 250L, true),
    FALL(R.raw.wiz_fall, 0.45f, 250L, true),
    LAND(R.raw.wiz_land, 0.7f, 250L, true),
    CLOUD_FORM(R.raw.wiz_cloud_form, 0.6f, 250L, true),

    /** Duelo 1v1, finalização: carga → disparo → impacto (onda na skin Maré) → queda do derrotado. */
    FINALE_CHARGE(R.raw.fin_charge, 0.7f, 500L, true),
    FINALE_LAUNCH(R.raw.fin_launch, 0.8f, 500L, true),
    FINALE_IMPACT(R.raw.fin_impact, 0.9f, 500L, true),
    FINALE_WAVE(R.raw.fin_wave, 0.9f, 500L, true),
    KO_FALL(R.raw.fin_ko_fall, 0.6f, 500L, true)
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
        /** Timbres disponíveis (sufixo dos arquivos vox_<skin>_...); igual a WizardSkin.id. */
        val SKINS = arrayOf("red", "blue", "purple", "aqua")
    }
}

class SoundManager(context: Context) {
    companion object {
        private const val TAG = "TRAudio"
        /** Prioridade no SoundPool: com todos os canais ocupados, efeitos cedem lugar às vozes. */
        private const val PRIORITY_SFX = 1
        private const val PRIORITY_VOICE = 2
        /** Ganho extra das vozes: precisam se destacar da música e dos blocos. */
        private const val VOICE_GAIN = 1.15f
        /** Quanto a música abaixa (multiplicador) enquanto um mago fala. */
        private const val DUCK_LEVEL = 0.55f
        /** Trilha dos menus e do modo clássico (as arenas do 1v1 usam music_<arena>). */
        const val MAIN_TRACK = "background_music"
        /** Passo por quadro (60 fps) dos fades: entra em ~1,2 s, sai em ~0,8 s. */
        private const val FADE_IN_STEP = 1f / 72f
        private const val FADE_OUT_STEP = 1f / 48f
    }

    private fun log(msg: String) { if (BuildConfig.DEBUG) Log.d(TAG, msg) }

    private val appContext = context.applicationContext
    private var newRecordPlayer: MediaPlayer? = null

    // Efeitos curtos: SoundPool (baixa latência). Até 8 sons simultâneos: dois magos no
    // modo 1v1 + blocos + magia + a sequência de construção com água.
    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(8)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()
    private val loaded = HashSet<Int>()

    // O ouvinte precisa existir ANTES do primeiro load(): avisos de carregamento que chegam
    // sem ouvinte se perdem, e o som ficaria para sempre "ainda carregando" (mudo).
    init {
        pool.setOnLoadCompleteListener { _, id, status ->
            if (status == 0) synchronized(loaded) { loaded.add(id) }
            if (status != 0) Log.w(TAG, "falha ao carregar som id=$id status=$status")
            else log("load id=$id total=${loaded.size}")
        }
    }
    private val blockPlaceId = pool.load(appContext, R.raw.block_place, 1)
    private val waterSplashId = pool.load(appContext, R.raw.water_splash, 1)
    private val magicEventId = pool.load(appContext, R.raw.magic_event, 1)
    private val wizardIds = IntArray(WizardSfx.values().size) { pool.load(appContext, WizardSfx.values()[it].resId, 1) }

    private fun loadRaw(name: String): Int {
        val res = appContext.resources.getIdentifier(name, "raw", appContext.packageName)
        return if (res != 0) pool.load(appContext, res, 1) else 0
    }
    /**
     * Sons das maldições do 1v1 (curse_<nome>.wav), pré-carregados já na criação: o SoundPool
     * carrega em segundo plano, então carregar só no 1º uso deixava a 1ª ativação muda.
     */
    private val curseIds: Map<String, Int> =
        VersusCurse.values().associate { it.name to loadRaw("curse_" + it.name.lowercase()) }
    private val curseEndId = loadRaw("curse_end")
    private val curseFlipId = loadRaw("curse_flip")
    private val victoryId = loadRaw("jingle_victory")
    private val defeatId = loadRaw("jingle_defeat")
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
    private val channelImportant = BooleanArray(2)

    /** Volume dos efeitos (0..1); 0 ou [sfxEnabled] = false silencia todos os efeitos. */
    @Volatile var sfxVolume: Float = 0.8f
    @Volatile var sfxEnabled: Boolean = true


    private val effectiveSfx: Float get() = if (sfxEnabled) sfxVolume.coerceIn(0f, 1f) else 0f

    private fun play(id: Int, volume: Float, rate: Float = 1f, pan: Float = 0f, priority: Int = PRIORITY_SFX): Int {
        val v = (volume * effectiveSfx).coerceAtMost(1f)
        if (v <= 0.001f || id == 0) { log("skip id=$id vol=$v"); return 0 }
        if (!synchronized(loaded) { loaded.contains(id) }) { log("skip id=$id (ainda carregando)"); return 0 }
        // panorâmica suave (-1 esquerda .. 1 direita), sem zerar nenhum lado
        val p = pan.coerceIn(-1f, 1f) * 0.45f
        val stream = pool.play(id, v * (1f - p.coerceAtLeast(0f)), v * (1f + p.coerceAtMost(0f)), priority, 0, rate.coerceIn(0.5f, 2f))
        log("play id=$id vol=$v stream=$stream")
        return stream
    }

    // ================================================================ música

    /**
     * Uma trilha tocando (ou entrando/saindo em fade). No máximo duas existem ao mesmo tempo:
     * a que está saindo e a que está entrando. Cada uma é carregada só quando é pedida (nunca
     * todas juntas) e liberada assim que o fade-out termina.
     */
    private class MusicChannel(val track: String, val player: MediaPlayer) {
        var gain = 0f
        var target = 1f
        var applied = -1f
    }

    private val channels = ArrayList<MusicChannel>()
    /** Carregamento das trilhas fora da thread do jogo (sem travar quadros ao trocar de mapa). */
    private val musicLoader = Executors.newSingleThreadExecutor()
    /** Trilha que deveria estar tocando (nome do arquivo em res/raw). */
    @Volatile private var currentTrack = MAIN_TRACK
    /** Música pausada pelo jogo (novo recorde, anúncio, saída do app). */
    @Volatile private var musicStopped = true

    /** Volume da música escolhido pelo jogador (0..1). */
    @Volatile private var musicVolume = 0.4f
    @Volatile private var duckUntil = 0L
    /** Abaixa a música (multiplicador 0..1) em momentos especiais, como a finalização do duelo. */
    @Volatile private var musicDim = 1f
    private var dimApplied = 1f

    /**
     * Inicia/retoma a música da trilha atual. Sem argumento, usa o volume que o jogador
     * configurou (antes, as chamadas sem argumento voltavam a música para 0,4 e ignoravam o ajuste).
     */
    fun startBackgroundMusic(initialVolume: Float? = null) {
        if (initialVolume != null) musicVolume = initialVolume.coerceIn(0f, 1f)
        musicStopped = false
        val track = currentTrack
        val existing = synchronized(channels) { channels.lastOrNull { it.track == track } }
        if (existing == null) {
            loadTrack(track)
        } else {
            existing.target = 1f
            try { if (!existing.player.isPlaying) existing.player.start() } catch (e: Exception) {}
        }
    }

    /**
     * Troca a trilha com transição suave: a atual sai em fade-out e a nova entra em fade-in.
     * Pedir a mesma trilha não faz nada; voltar para uma que ainda está saindo só a traz de volta.
     */
    fun setMusicTrack(track: String) {
        if (track == currentTrack) return
        currentTrack = track
        var revived = false
        synchronized(channels) {
            for (ch in channels) {
                if (ch.track == track) { ch.target = 1f; revived = true } else ch.target = 0f
            }
        }
        if (!revived && !musicStopped) loadTrack(track)
    }

    private fun loadTrack(track: String) {
        val res = appContext.resources.getIdentifier(track, "raw", appContext.packageName)
        if (res == 0) { Log.w(TAG, "trilha ausente: $track"); return }
        musicLoader.execute {
            val mp = try { MediaPlayer.create(appContext, res) } catch (e: Exception) { null } ?: return@execute
            synchronized(channels) {
                val stillWanted = currentTrack == track && !musicStopped && channels.none { it.track == track && it.target > 0f }
                if (!stillWanted) { mp.release(); return@execute }
                // nunca mais que duas trilhas vivas: a mais antiga (já saindo) é liberada
                while (channels.size >= 2) {
                    val old = channels.removeAt(0)
                    try { old.player.release() } catch (e: Exception) {}
                }
                try {
                    mp.isLooping = true
                    mp.setVolume(0f, 0f)
                    mp.start()
                    channels.add(MusicChannel(track, mp))
                    log("música: $track")
                } catch (e: Exception) {
                    mp.release()
                }
            }
        }
    }

    private fun currentMusicLevel(): Float =
        musicVolume * dimApplied * if (SystemClock.uptimeMillis() < duckUntil) DUCK_LEVEL else 1f

    fun setMusicDim(level: Float) { musicDim = level.coerceIn(0f, 1f) }

    /**
     * Chamado a cada quadro: fades de entrada/saída das trilhas, "ducking" (a música abaixa
     * enquanto um mago fala) e o escurecimento da finalização, sempre sem cortes bruscos.
     */
    fun update() {
        dimApplied += (musicDim - dimApplied) * 0.06f
        val level = currentMusicLevel()
        synchronized(channels) {
            val it = channels.iterator()
            while (it.hasNext()) {
                val ch = it.next()
                ch.gain = if (ch.target > ch.gain) (ch.gain + FADE_IN_STEP).coerceAtMost(ch.target)
                else (ch.gain - FADE_OUT_STEP).coerceAtLeast(ch.target)
                if (ch.target <= 0f && ch.gain <= 0f) {
                    try { ch.player.stop(); ch.player.release() } catch (e: Exception) {}
                    it.remove()
                    continue
                }
                // curva quadrática: o fade soa linear ao ouvido
                val v = level * ch.gain * ch.gain
                if (abs(v - ch.applied) > 0.003f) {
                    ch.applied = v
                    try { ch.player.setVolume(v, v) } catch (e: Exception) {}
                }
            }
        }
    }

    fun setMusicVolume(vol: Float) {
        musicVolume = vol.coerceIn(0f, 1f)
        try {
            newRecordPlayer?.setVolume(musicVolume, musicVolume)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun stopBackgroundMusic() {
        musicStopped = true
        synchronized(channels) {
            for (ch in channels) try { if (ch.player.isPlaying) ch.player.pause() } catch (e: Exception) {}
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
        if (!sfx.important && now - lastWizardSound < 900L) return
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
        // skins novas usam o timbre do mago de desenho parecido (WizardSkin.voiceId)
        val s = Voice.SKINS.indexOf(WizardSkin.of(skin).voiceId).coerceAtLeast(0)
        val ids = voiceIds[s][v]
        var n = Random.nextInt(ids.size)
        if (n == voiceLastVariant[ch][v] && ids.size > 1) n = (n + 1) % ids.size
        val rate = 0.94f + Random.nextFloat() * 0.12f
        // Uma fala nova corta a anterior do MESMO mago (nunca empilha duas vozes dele), mas
        // uma fala secundária jamais interrompe uma reação importante ainda tocando.
        if (channelStream[ch] != 0 && gap < 1500L) {
            if (!voice.important && channelImportant[ch]) return
            pool.stop(channelStream[ch])
        }
        val stream = play(ids[n], voice.volume * volumeScale * VOICE_GAIN, rate, pan, PRIORITY_VOICE)
        log("voice $skin/${voice.key}#$n ch=$ch stream=$stream")
        if (stream != 0) {
            channelImportant[ch] = voice.important
            duckUntil = now + 900L
            channelStream[ch] = stream
            voiceLast[ch][v] = now
            voiceLastVariant[ch][v] = n
            channelLast[ch] = now
        }
    }

    // ================================================================ duelo 1v1

    /** Ativação de uma maldição ([name] = VersusCurse.name), do lado de quem foi atingido. */
    fun playCurse(name: String, pan: Float = 0f) {
        val id = curseIds[name] ?: 0
        play(id, 0.75f, 1f, pan)
    }

    /** Uma maldição acabou (sininho curto). */
    fun playCurseEnd(pan: Float = 0f) = play(curseEndId, 0.5f, 1f, pan)

    /** Controles Invertidos: o toque só virou o bloco. */
    fun playFlip(pan: Float = 0f) = play(curseFlipId, 0.6f, 1f, pan)

    /** Fanfarra da tela de resultado (vitória ou derrota). */
    fun playJingle(victory: Boolean) = play(if (victory) victoryId else defeatId, 0.85f)

    fun playNewRecord() {
        stopBackgroundMusic()
        try {
            val v = musicVolume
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
        musicStopped = true
        synchronized(channels) {
            for (ch in channels) try { ch.player.release() } catch (e: Exception) {}
            channels.clear()
        }
        try {
            newRecordPlayer?.release()
            newRecordPlayer = null
        } catch (e: Exception) {}
    }
}
