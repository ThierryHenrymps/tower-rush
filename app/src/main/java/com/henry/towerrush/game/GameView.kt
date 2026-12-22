package com.henry.towerrush.game

import com.henry.towerrush.entities.WizardMagicFx
import com.henry.towerrush.entities.WizardSprites

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.Choreographer
import android.view.Surface
import android.os.Looper
import android.os.Process
import android.view.WindowInsets
import com.henry.towerrush.ads.AdMobManager
import com.henry.towerrush.BuildConfig
import com.henry.towerrush.arena.Arena
import com.henry.towerrush.cosmetics.CosmeticCatalog
import com.henry.towerrush.cosmetics.CosmeticItem
import com.henry.towerrush.cosmetics.CosmeticTier
import com.henry.towerrush.cosmetics.CosmeticsManager
import com.henry.towerrush.cosmetics.EntitlementStore
import com.henry.towerrush.cosmetics.Offer
import com.henry.towerrush.cosmetics.PlayBillingGateway
import com.henry.towerrush.cosmetics.PlayStoreClient
import com.henry.towerrush.cosmetics.PurchaseEvent
import com.henry.towerrush.cosmetics.ReceiptVerifier
import com.henry.towerrush.media.aquatic.WaterBuildFx
import com.henry.towerrush.arena.ArenaRenderer
import com.henry.towerrush.data.BotRankingManager
import com.henry.towerrush.data.GamePreferences
import com.henry.towerrush.entities.Block
import com.henry.towerrush.entities.IsoProjection
import com.henry.towerrush.entities.Tower
import com.henry.towerrush.entities.Wizard
import com.henry.towerrush.entities.AuraStyle
import com.henry.towerrush.entities.CloudStyle
import com.henry.towerrush.entities.WizardSkin
import com.henry.towerrush.media.SoundManager
import com.henry.towerrush.media.WizardSfx
import com.henry.towerrush.media.aquatic.icon.MenuWaterTower
import com.henry.towerrush.pass.BattlePassManager
import com.henry.towerrush.pass.MatchMode
import com.henry.towerrush.pass.MatchResult
import com.henry.towerrush.pass.PassRules
import com.henry.towerrush.ui.BattlePassScreen
import com.henry.towerrush.store.StoreManager
import com.henry.towerrush.ui.BackgroundRenderer
import com.henry.towerrush.ui.EffectsRenderer
import com.henry.towerrush.ui.GameState
import com.henry.towerrush.ui.ScreenLayout
import com.henry.towerrush.ui.UIRenderer
import com.henry.towerrush.ui.WizardSkinScreen
import com.henry.towerrush.versus.ArenaSelectRenderer
import com.henry.towerrush.versus.Builder
import com.henry.towerrush.versus.Difficulty
import com.henry.towerrush.versus.VersusEngine
import com.henry.towerrush.versus.VersusRenderer
import com.henry.towerrush.versus.WorldMetrics
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Tempo entre o toque num botão da tela inicial e a ação (para o botão afundar). */
private const val HOME_PRESS_MS = 130L

class GameView(context: Context) : SurfaceView(context), SurfaceHolder.Callback, Runnable {

    private var gameThread: Thread? = null
    @Volatile private var isRunning = false
    private val prefs = GamePreferences(context)
    /** Cosméticos: catálogo + posse comprovada por recibo + loja do Google Play. */
    private val entitlements = EntitlementStore(context, ReceiptVerifier(BuildConfig.PLAY_LICENSE_KEY, context.packageName))
    private val cosmetics = CosmeticsManager(
        prefs, entitlements,
        PlayBillingGateway(PlayStoreClient(context), entitlements, CosmeticCatalog.productIds).also { it.listener = ::onPurchaseEvent },
        BuildConfig.PREMIUM_PREVIEW_UNLOCK
    )
    /** Compra aprovada fora da tela de magos: a animação espera o jogador abri-la. */
    private var unlockToShow = false
    private val storeManager = StoreManager(prefs, cosmetics)
    /** Passe de Batalha 100% gratuito (XP de partidas + missões diárias). */
    private val battlePass = BattlePassManager(prefs, cosmetics)
    private val passScreen = BattlePassScreen(battlePass, cosmetics) { prefs.coins }
    /** Última partida clássica já contada no Passe (cada partida conta uma única vez). */
    private var passCountedGameId = 0

    /** Construção com água da skin Aquática (só visual; a física é a do encaixe normal). */
    private val waterFx = WaterBuildFx()
    private val wfxTop = FloatArray(8)
    /** Clássico: topo do bloco (mundo) → tela, com a câmera atual. */
    private val classicMapper = WaterBuildFx.ScreenMapper { b, out ->
        b.topVertices(wfxTop)
        out[0] = (wfxTop[0] + wfxTop[4]) * 0.5f
        out[1] = (wfxTop[1] + wfxTop[5]) * 0.5f + cameraY
        out[2] = 1f
    }
    /** 1v1: lado do jogador (0) no layout dividido. */
    private val versusMapper = WaterBuildFx.ScreenMapper { b, out ->
        b.topVertices(wfxTop)
        val wx = (wfxTop[0] + wfxTop[4]) * 0.5f
        out[0] = versus.layout.worldToScreenX(0, wx)
        out[1] = versus.layout.worldToScreenY(0, (wfxTop[1] + wfxTop[5]) * 0.5f)
        out[2] = versus.layout.worldToScreenX(0, wx + 100f) / 100f - out[0] / 100f
    }
    private val engine = GameEngine(prefs, storeManager)
    private val uiRenderer = UIRenderer(storeManager)
    private val backgroundRenderer = BackgroundRenderer(context)
    private val effects = EffectsRenderer()
    private val soundManager = SoundManager(context)
    private val botRankingManager = BotRankingManager(context)
    private val adMobManager = AdMobManager(context)
    private val menuWaterTower = MenuWaterTower()
    private val layout = ScreenLayout()
    // Modo 1v1 (Duelo de Magos): motor e desenho próprios, independentes do modo clássico.
    private val versus = VersusEngine(prefs, storeManager)
    private val arenaRenderer = ArenaRenderer(context)
    private val versusRenderer = VersusRenderer(arenaRenderer)
    private val arenaSelect = ArenaSelectRenderer(arenaRenderer)
    private val skinScreen = WizardSkinScreen()
    private var versusArena = Arena.of(prefs.versusArena)
    private var versusDifficulty = runCatching { Difficulty.valueOf(prefs.versusDifficulty) }.getOrDefault(Difficulty.NORMAL)
    private val topFace = FloatArray(8)
    /** Base da nuvem do mago na partida (px de tela) — a câmera mantém os blocos abaixo dela. */
    private var wizardBottomY = 0f
    private val goAnchor = FloatArray(2)
    private var gameOverAtMs = 0L
    /** Qual controle deslizante está sendo arrastado nas configurações (0 = nenhum, 1 = música, 2 = efeitos). */
    private var activeSlider = 0

    private var pulseAlpha = 255
    private var pulseAscending = false
    private var frameTime = 0L
    private var startTimeMs = 0L
    private var lastState = GameState.START
    private var matchRecorded = false

    // Câmera suave: segue a altura da torre com easing.
    private var cameraY = 0f
    private var gameBlend = 0f
    private var storeMessage: String? = null
    private var storeMessageUntil = 0L
    private var seenPlacements = 0
    /** Toque da partida clássica: aplicado na thread do jogo (sem corrida com o desenho). */
    @Volatile private var pendingTap = false
    private var homePressPending = false

    // Torre decorativa da loja (não participa da lógica do jogo).
    private val showcaseTower = Tower()
    private var showcaseKey = ""
    private var showcaseTopBaseX = 0f

    init {
        WizardSprites.init(context)
        holder.addCallback(this)
        isFocusable = true
        soundManager.sfxVolume = prefs.sfxVolume
        soundManager.sfxEnabled = prefs.sfxEnabled
        // Sons do mago só tocam nas telas em que ele aparece (respeitando volume/ativação dos efeitos)
        engine.wizard.soundListener = { w, sfx -> if (wizardAudible()) soundManager.playWizard(sfx, pan(w)) }
        engine.wizard.voiceListener = { w, v -> if (wizardAudible()) soundManager.playVoice(w.skinColor, v, 0, pan(w)) }
        // 1v1: cada mago tem canal próprio (controle de repetição independente) e a voz sai do seu lado
        versus.playerWizard.soundListener = { w, sfx -> if (versusAudible()) soundManager.playWizard(sfx, pan(w)) }
        versus.botWizard.soundListener = { w, sfx -> if (versusAudible()) soundManager.playWizard(sfx, pan(w), 0.8f) }
        versus.playerWizard.voiceListener = { w, v -> if (versusAudible()) soundManager.playVoice(w.skinColor, v, 0, pan(w)) }
        versus.botWizard.voiceListener = { w, v -> if (versusAudible()) soundManager.playVoice(w.skinColor, v, 1, pan(w), 0.85f) }
        versus.onMagicEvent = { soundManager.playMagicEvent() }
        // maldições: o som sai do lado de quem foi atingido
        versus.onCurseApplied = { b, c -> if (versusAudible()) soundManager.playCurse(c.name, sidePan(b)) }
        versus.onCurseEnded = { b, _ -> if (versusAudible()) soundManager.playCurseEnd(sidePan(b)) }
        versus.onFlip = { b -> if (versusAudible()) soundManager.playFlip(sidePan(b)) }
        versus.onFinaleEvent = { ev ->
            if (ev == VersusEngine.FinaleEvent.RESULT) {
                if (versusAudible()) soundManager.playJingle(versus.playerWon)
                // partida 1v1 terminada (abandono nunca chega aqui): conta no Passe
                val xp = battlePass.onMatchFinished(
                    MatchResult(
                        MatchMode.VERSUS, versus.playerWon, versus.player.height, versus.player.perfects,
                        versus.matchTime, versus.playerCursesCast, versus.arena.id
                    )
                )
                versusRenderer.passXpLabel = when {
                    xp.xp > 0 -> "+${xp.xp} XP do Passe"
                    xp.capped -> "Limite diário de XP"
                    else -> "Partida curta: sem XP"
                }
            }
        }
        passScreen.onClose = { engine.state = GameState.START }
        passScreen.onEquipped = { engine.wizard.skinColor = cosmetics.equippedWizardId }
        passScreen.onSfx = { fx ->
            when (fx) {
                BattlePassScreen.Sfx.TAP -> soundManager.playWizard(WizardSfx.POP)
                BattlePassScreen.Sfx.CLAIM -> soundManager.playWizard(WizardSfx.TWINKLE)
                BattlePassScreen.Sfx.SPECIAL -> soundManager.playWizard(WizardSfx.GRANT)
                BattlePassScreen.Sfx.EQUIP -> soundManager.playWizard(WizardSfx.GRANT)
                BattlePassScreen.Sfx.ERROR -> soundManager.playWizard(WizardSfx.POP)
            }
        }
        versus.onPlaced = { b, outcome ->
            if (outcome != Builder.Outcome.MISS) {
                val placed = b.lastPlaced
                val perfect = outcome == Builder.Outcome.PERFECT
                // skin Aquática: o mago conjura a água que vira o bloco (som próprio). Sequência
                // única: só começa para um bloco em molde; se não der, o bloco fica sólido na hora.
                val water = b.isPlayer && placed != null && placed.waterPhase == Block.WaterPhase.MOLD &&
                    versus.playerWizard.isVisible &&
                    waterFx.start(versus.playerWizard, placed, versusMapper) {
                        if (perfect) b.effects.spawnPerfect(placed)
                        versus.playerWizard.waterBuildFinished(perfect, outcome == Builder.Outcome.CUT)
                    }
                if (!water && placed != null && placed.isWaterBuilding) {
                    placed.finishWaterBuild()
                    if (perfect) b.effects.spawnPerfect(placed)
                }
                if (water) {
                    // som e efeitos ficam por conta da sequência de água
                } else if (b.isPlayer) {
                    soundManager.playBlockPlace()
                    versus.playerWizard.flourish()
                } else {
                    versus.botWizard.flourish()
                    // o bloco do rival soa mais baixo e um pouco mais grave
                    soundManager.playBlockPlace(0.28f, 0.9f)
                }
            }
        }
        versusRenderer.beforePlayerWizard = { c -> waterFx.draw(c) }
        waterFx.onSfx = { sfx ->
            if (wizardAudible() || versusAudible()) soundManager.playWizard(sfx, 0f)
        }
        // o mago equipado vem sempre validado (premium bloqueado volta a um gratuito)
        engine.equippedWizard = { cosmetics.equippedWizardId }
        engine.waterBuild = { cosmetics.waterBuildEquipped }
        versus.waterBuild = { cosmetics.waterBuildEquipped }
        versus.equippedWizard = { cosmetics.equippedWizardId }
        // Áreas seguras (notch, câmera, barras do sistema): o cenário ocupa a tela toda,
        // mas HUD e botões ficam fora dessas regiões.
        setOnApplyWindowInsetsListener { _, insets ->
            applySafeInsets(insets)
            insets
        }
    }

    private fun versusAudible(): Boolean = isRunning &&
        (engine.state == GameState.VERSUS || engine.state == GameState.VERSUS_SETUP || engine.state == GameState.VERSUS_MAP)

    private fun sidePan(b: Builder): Float = if (b.isPlayer) -0.6f else 0.6f

    /**
     * Trilha de cada tela: a arena escolhida no duelo (e na escolha de arena, como prévia) e a
     * trilha principal no resto do jogo. O SoundManager só troca quando muda (com crossfade).
     */
    private fun updateMusic() {
        val st = engine.state
        val track = if (st == GameState.VERSUS || st == GameState.VERSUS_MAP) "music_" + versusArena.id else SoundManager.MAIN_TRACK
        soundManager.setMusicTrack(track)
        // finalização do duelo: música abaixa para o golpe e para a fanfarra do resultado
        val dim = when {
            st != GameState.VERSUS -> 1f
            versus.phase == VersusEngine.Phase.FINALE -> 0.3f
            versus.phase == VersusEngine.Phase.FINISHED && versus.phaseT < 3f -> 0.45f
            else -> 1f
        }
        soundManager.setMusicDim(dim)
    }

    /** Panorâmica da voz conforme a posição do mago na tela (-1 esquerda .. 1 direita). */
    private fun pan(w: Wizard): Float = if (width > 0) (w.x / width) * 2f - 1f else 0f

    /** Telas em que a construção com água pode estar acontecendo. */
    private fun inBuildState(): Boolean = when (engine.state) {
        GameState.PLAYING, GameState.WIZARD_SELECTION, GameState.GAME_OVER, GameState.NEW_RECORD,
        GameState.VERSUS, GameState.WIZARD_SKIN -> true
        else -> false
    }

    private fun wizardAudible(): Boolean = isRunning && when (engine.state) {
        GameState.START, GameState.PLAYING, GameState.WIZARD_SELECTION, GameState.WIZARD_SKIN,
        GameState.GAME_OVER, GameState.NEW_RECORD -> true
        else -> false
    }

    @Suppress("DEPRECATION")
    private fun applySafeInsets(insets: WindowInsets) {
        var l = 0; var t = 0; var r = 0; var b = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val types = WindowInsets.Type.displayCutout() or WindowInsets.Type.systemBars()
            val i = insets.getInsetsIgnoringVisibility(types)
            l = i.left; t = i.top; r = i.right; b = i.bottom
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                insets.displayCutout?.let {
                    l = it.safeInsetLeft; t = it.safeInsetTop; r = it.safeInsetRight; b = it.safeInsetBottom
                }
            }
            l = max(l, insets.stableInsetLeft); t = max(t, insets.stableInsetTop)
            r = max(r, insets.stableInsetRight); b = max(b, insets.stableInsetBottom)
        }
        layout.setInsets(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layout.update(w.toFloat(), h.toFloat())
        requestApplyInsets()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        layout.update(width.toFloat(), height.toFloat())
        engine.setup(width.toFloat(), height.toFloat())
        startTimeMs = SystemClock.uptimeMillis()
        soundManager.startBackgroundMusic(prefs.musicVolume)
        engine.wizard.skinColor = cosmetics.equippedWizardId
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // o jogo anda a 60 quadros: telas de 90 Hz podem se ajustar a isso
            holder.surface.setFrameRate(60f, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
        }
        gameLooper = null
        isRunning = true
        gameThread = Thread(this)
        gameThread?.start()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
        layout.update(w.toFloat(), h.toFloat())
        engine.setup(w.toFloat(), h.toFloat())
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        isRunning = false
        gameLooper?.quit()   // sem isto, com a tela apagada (sem vsync) o join() esperaria para sempre
        // app saiu na tela de derrota: a partida clássica já terminou, então conta no Passe
        if (engine.state == GameState.GAME_OVER || engine.state == GameState.NEW_RECORD) countClassicForPass()
        soundManager.release()
        soundManager.stopNewRecord()
        try {
            gameThread?.join()
        } catch (e: InterruptedException) {
            // ignora
        }
    }

    private val frameClock = FrameClock()
    @Volatile private var gameLooper: Looper? = null

    /** A thread do jogo desenha no ritmo da tela (vsync), sem esperas próprias. */
    override fun run() {
        Looper.prepare()
        gameLooper = Looper.myLooper()
        if (!isRunning) return   // a superfície já se foi
        // o jogo passa na frente de tarefas de fundo (ex.: anúncios carregando)
        Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
        frameClock.reset()
        val choreographer = Choreographer.getInstance()
        val callback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (!isRunning) return
                choreographer.postFrameCallback(this)
                val steps = frameClock.steps(frameTimeNanos)
                if (steps > 0) drawFrame(steps)
            }
        }
        choreographer.postFrameCallback(callback)
        Looper.loop()
        choreographer.removeFrameCallback(callback)
    }

    private fun drawFrame(steps: Int) {
        val canvas: Canvas = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) holder.lockHardwareCanvas()
            else holder.lockCanvas()
        } catch (e: Exception) {
            null
        } ?: return
        try {
            repeat(steps) { update() }
            render(canvas)
        } finally {
            holder.unlockCanvasAndPost(canvas)
        }
    }

    /** Medidas do mundo 1v1 = as mesmas do modo clássico (mesma física e mesmos blocos). */
    private fun syncVersusLayout() {
        if (width <= 0 || height <= 0) return
        val m = WorldMetrics(
            engine.unit, engine.speedUnit, engine.blockHeight, engine.defaultWidth,
            IsoProjection.xRef, height * 0.755f
        )
        versus.setMetrics(m)
        versus.layout.update(
            width.toFloat(), height.toFloat(), layout.u, layout.safeTop, layout.safeBottom,
            layout.safeLeft, layout.safeRight, layout.worldScale, m
        )
    }


    private fun update() {
        updateMusic()
        passScreen.tick()
        passScreen.layout(width.toFloat(), height.toFloat(), layout.contentLeft, layout.contentTop, layout.contentWidth, layout.contentHeight)
        if (engine.state == GameState.BATTLE_PASS) passScreen.update()
        if (engine.state != GameState.VERSUS || versus.phase != VersusEngine.Phase.FINISHED) versusRenderer.passXpLabel = null
        // cosméticos do passe (nuvem e aura) no mago do jogador, em todos os modos
        val cloud = cosmetics.equippedCloud
        val aura = cosmetics.equippedAura
        // (nas abas Nuvens e Cometas, o mago grande mostra o item em prévia, sem equipar)
        val tab = if (engine.state == GameState.WIZARD_SKIN) skinScreen.tab else null
        // (no Mago Maré à venda, mostra o pacote inteiro funcionando junto)
        val pack = tab == WizardSkinScreen.Tab.WIZARDS && skinPreviewId == CosmeticCatalog.WIZARD_AQUA.id &&
            !cosmetics.isUnlocked(CosmeticCatalog.WIZARD_AQUA)
        engine.wizard.cloudStyle = if (pack) CloudStyle.TIDAL else if (tab == WizardSkinScreen.Tab.CLOUDS) CloudStyle.of(cloudPreview.styleId) else cloud
        engine.wizard.auraStyle = if (pack) AuraStyle.TIDAL else if (tab == WizardSkinScreen.Tab.EFFECTS) AuraStyle.of(effectPreview.styleId) else aura
        versus.playerWizard.cloudStyle = cloud; versus.playerWizard.auraStyle = aura
        soundManager.update()
        waterFx.update()
        if (waterFx.isBusy && !inBuildState()) waterFx.clear()
        if (pendingTap) {
            pendingTap = false
            engine.onScreenTapped(0f, 0f)
        }
        engine.update()
        adMobManager.inMatch = engine.state == GameState.PLAYING || engine.state == GameState.WIZARD_SELECTION ||
            (engine.state == GameState.VERSUS && versus.phase != VersusEngine.Phase.FINISHED)
        if (engine.state == GameState.VERSUS || engine.state == GameState.VERSUS_SETUP || engine.state == GameState.VERSUS_MAP) {
            syncVersusLayout()
            when (engine.state) {
                GameState.VERSUS -> versus.update(1f / 60f)
                GameState.VERSUS_MAP -> {
                    // os dois magos sobre as plataformas da prévia da arena
                    arenaSelect.layout(versus.layout)
                    val s = min(min(layout.worldScale * 0.5f, arenaSelect.previewPlatformW / 330f),
                        (arenaSelect.previewY - arenaSelect.previewTop) / 500f).coerceAtLeast(0.1f)
                    val feet = arenaSelect.previewY - 62f * s
                    versus.updatePreview(arenaSelect.previewLeftX, arenaSelect.previewRightX, feet, s)
                }
                else -> {
                    val ws = layout.worldScale
                    val feet = versusRenderer.setupPanelTop(versus.layout) - 10f * layout.u
                    versus.updatePreview(width * 0.27f, width * 0.73f, feet, ws * 0.55f)
                }
            }
        }
        if (engine.state == GameState.WIZARD_SKIN) {
            skinScreen.layout(width.toFloat(), height.toFloat(), layout.contentLeft, layout.contentTop, layout.contentWidth, layout.contentHeight)
            skinScreen.update()
        }
        frameTime = SystemClock.uptimeMillis() - startTimeMs

        if (engine.state == GameState.PLAYING) {
            matchRecorded = false
        } else if ((engine.state == GameState.GAME_OVER || engine.state == GameState.NEW_RECORD) && !matchRecorded) {
            matchRecorded = true
            botRankingManager.recordMatch(engine.score, startTimeMs + frameTime)
        }

        if (engine.state != lastState) {
            if (engine.state == GameState.NEW_RECORD) {
                soundManager.playNewRecord()
            } else if (engine.state == GameState.WIZARD_SELECTION && lastState != GameState.WIZARD_SELECTION) {
                soundManager.playMagicEvent()
            } else if (engine.state == GameState.START) {
                soundManager.stopNewRecord()
                soundManager.startBackgroundMusic()
            }
            if (engine.state == GameState.GAME_OVER || engine.state == GameState.NEW_RECORD) {
                gameOverAtMs = SystemClock.uptimeMillis()
            }
            if ((engine.state == GameState.GAME_OVER || engine.state == GameState.NEW_RECORD) &&
                lastState == GameState.PLAYING
            ) {
                if (engine.state == GameState.NEW_RECORD) engine.wizard.celebrate() else engine.wizard.expressSad()
            }
            lastState = engine.state
        }

        if (pulseAscending) {
            pulseAlpha += 5
            if (pulseAlpha >= 255) pulseAscending = false
        } else {
            pulseAlpha -= 5
            if (pulseAlpha <= 120) pulseAscending = true
        }

        val count = engine.placementCount
        if (count < seenPlacements) {
            // novo jogo
            seenPlacements = count
            effects.clear()
            waterFx.clear()
            cameraY = 0f
        } else if (count != seenPlacements) {
            seenPlacements = count
            onBlockPlaced()
        }
        effects.update()
        // na vitrine mostra o mago em prévia; no resto, o equipado (premium bloqueado → gratuito)
        engine.wizard.skinColor = if (engine.state == GameState.WIZARD_SKIN) skinPreviewId else cosmetics.equippedWizardId
        if (width > 0 && height > 0) placeWizard()
        engine.wizard.update()

        // transição suave entre o mundo roxo do menu e o degradê da partida
        val blendTarget = if (engine.state == GameState.START || engine.state == GameState.STORE || engine.state == GameState.BOT_RANKING || engine.state == GameState.SETTINGS || engine.state == GameState.WIZARD_SKIN || engine.state == GameState.NEW_RECORD || engine.state == GameState.VERSUS_SETUP || engine.state == GameState.VERSUS_MAP) 0f else 1f
        gameBlend += (blendTarget - gameBlend) * 0.07f
        if (abs(blendTarget - gameBlend) < 0.002f) gameBlend = blendTarget

        val top = engine.tower.getTopBlock()
        val following = engine.state == GameState.PLAYING ||
                engine.state == GameState.WIZARD_SELECTION || engine.state == GameState.GAME_OVER
        var target = if (following && top != null) (height * 0.43f - top.y).coerceAtLeast(0f) else 0f
        // Em telas mais baixas, desce o enquadramento o suficiente para que o ponto mais alto
        // do bloco em movimento (no extremo direito do trajeto) passe abaixo do mago e do HUD.
        if (following && top != null && wizardBottomY > 0f) {
            // bloco em movimento (ou o próximo, enquanto o mago apresenta os poderes)
            val mv = engine.movingBlock
            val mvW = mv?.width ?: top.width
            val mvY = mv?.y ?: (top.y - top.height)
            val xMax = width - mvW - top.height * 0.5f
            val highest = mvY - (xMax - IsoProjection.xRef) * IsoProjection.uy - mvW * IsoProjection.uy
            val needed = wizardBottomY + 12f * layout.worldScale - highest
            if (needed > target) target = needed
        }
        cameraY += (target - cameraY) * 0.10f
        if (abs(target - cameraY) < 0.1f) cameraY = target
    }

    /**
     * Posições adaptativas do mago (casa no menu, casa na partida e palco dos poderes),
     * calculadas a partir das áreas seguras e da escala do mundo, sem distorcer o personagem.
     */
    private fun placeWizard() {
        val wz = engine.wizard
        val w = width.toFloat()
        val h = height.toFloat()
        val ws = layout.worldScale
        val u = layout.u
        val onSkinScreen = engine.state == GameState.WIZARD_SKIN
        wz.showcase = onSkinScreen
        wz.auraBoost += ((if (onSkinScreen) 1f else 0f) - wz.auraBoost) * 0.08f
        when (engine.state) {
            GameState.WIZARD_SKIN -> {
                // vitrine: grande, centralizado, sem passear
                wz.setHome(skinScreen.wizardX, skinScreen.wizardFeet, skinScreen.wizardScale, 0f, 0f)
                wz.clearLookTarget()
            }
            GameState.START -> {
                // cabe inteiro entre o logo e a ilha: o chapéu nunca passa por trás do logo
                val room = h * 0.6f - layout.contentTop - uiRenderer.logoBottom(u)
                val s = min(ws * 1.4f * ((h / w) / 2.15f).coerceIn(0.72f, 1f), max(room / (WizardSprites.BODY_H + 12f), ws * 0.7f))
                wz.setHome(w / 2f, h * 0.6f, s, 30f * s, 30f * s)
                wz.clearLookTarget()
            }
            GameState.STORE, GameState.BOT_RANKING, GameState.SETTINGS -> {
                // mago da tela inicial ~30% maior que antes (0.85 -> 1.1)
                val s = ws * (if (engine.state == GameState.START) 1.1f else 0.85f)
                val cx = min(w * 0.80f, w - layout.safeRight - WizardMagicFx.HALF_WIDTH * s)
                wz.setHome(cx, h * 0.58f, s, 70f * s, max(0f, w - layout.safeRight - WizardMagicFx.HALF_WIDTH * s - cx))
                wz.clearLookTarget()
            }
            GameState.GAME_OVER, GameState.NEW_RECORD -> {
                // sentado no canto do card de pontuação da tela de derrota
                uiRenderer.gameOverWizardAnchor(layout.contentWidth, layout.contentHeight, goAnchor)
                val s = u * 0.46f
                wz.setHome(min(layout.contentLeft + goAnchor[0], w - layout.safeRight - WizardMagicFx.HALF_WIDTH * s), layout.contentTop + goAnchor[1], s, 0f, 0f)
                wz.clearLookTarget()
            }
            else -> {
                // Faixa de patrulha: toda a largura útil, abaixo do placar e acima dos blocos.
                // A meia-largura visual (mago + magia) é WizardMagicFx.HALF_WIDTH.
                // mago da partida ~25% maior; o topo do chapéu fica onde ficava (cresce para baixo)
                val s = ws * 0.85f
                val lo = layout.safeLeft + WizardMagicFx.HALF_WIDTH * s
                val hi = w - layout.safeRight - WizardMagicFx.HALF_WIDTH * s
                val feet = layout.contentTop + 245f * u + 372f * s + 78f * (s - ws * 0.68f)   // abaixo do placar
                wz.setHome(hi, feet, s, max(0f, hi - lo), 0f)
                wizardBottomY = feet + 55f * s
                val mv = engine.movingBlock
                if (engine.state == GameState.PLAYING && mv != null) {
                    mv.topVertices(topFace)
                    wz.setLookTarget((topFace[0] + topFace[4]) * 0.5f, (topFace[1] + topFace[5]) * 0.5f + cameraY)
                } else {
                    wz.clearLookTarget()
                }
            }
        }
        // palco da apresentação: centralizado, logo acima do banner de escolha
        val bannerTop = layout.contentTop + layout.contentHeight * 0.22f
        val stageScale = min(ws * 1.0f, (bannerTop - layout.safeTop - 24f * u) / 400f).coerceAtLeast(ws * 0.4f)
        wz.setStage(w / 2f, bannerTop - 22f * u, stageScale)
    }

    /** Centro da face superior do bloco do topo, em coordenadas de tela. */
    private fun towerTopScreen(out: FloatArray): Boolean {
        val top = engine.tower.getTopBlock() ?: return false
        top.topVertices(topFace)
        out[0] = (topFace[0] + topFace[4]) * 0.5f
        out[1] = (topFace[1] + topFace[5]) * 0.5f + cameraY
        return true
    }

    private val spellTarget = FloatArray(2)

    private fun onBlockPlaced() {
        val placed = engine.lastPlacedBlock ?: return
        val perfect = engine.lastWasPerfect
        val cut = !perfect && engine.lastCutWidth > 1f
        if (placed.waterPhase == Block.WaterPhase.MOLD) {
            // skin Aquática: UMA sequência — o Maré conjura a água que vira o bloco. O bloco nunca
            // aparece sólido antes da água chegar (é um molde desde que surgiu).
            val started = engine.wizard.isVisible && waterFx.start(engine.wizard, placed, classicMapper) {
                if (perfect) effects.spawnPerfect(placed)
                engine.wizard.waterBuildFinished(perfect, cut)
            }
            if (started) {
                // o pedaço cortado do molde cai na hora (é água escorrendo)
                if (cut) effects.spawnDebris(engine.lastCutX, engine.lastCutWidth, placed)
                return
            }
            placed.finishWaterBuild()   // mago fora de cena: bloco sólido, encaixe normal
        }
        placed.landedAtMs = SystemClock.uptimeMillis()
        if (placed.isAquatic) {
            soundManager.playWaterSplash()
            effects.spawnWaterSplash(placed)
        } else {
            soundManager.playBlockPlace()
            engine.wizard.flourish()
            if (engine.lastWasPerfect) {
                effects.spawnPerfect(placed)
                engine.wizard.celebrate()
            } else if (engine.lastCutWidth > 1f) {
                effects.spawnDebris(engine.lastCutX, engine.lastCutWidth, placed)
                engine.wizard.expressSurprise()
            }
        }
    }

    private fun render(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val wizard = engine.wizard

        // o duelo tem fundo próprio (desenhado pelo VersusRenderer)
        // o duelo, a escolha de arena e a vitrine de magos têm fundos próprios
        if (engine.state != GameState.VERSUS && engine.state != GameState.VERSUS_MAP && engine.state != GameState.WIZARD_SKIN &&
            engine.state != GameState.BATTLE_PASS) {
            backgroundRenderer.draw(canvas, w, h, frameTime, cameraY, gameBlend)
        }

        when (engine.state) {
            GameState.START -> {
                // o mago no centro, sobre a ilha principal
                backgroundRenderer.drawMainIsland(canvas, frameTime, w / 2f, wizard.homeY + 62f * wizard.homeScale, 1.0f)
                wizard.draw(canvas)   // a magia em volta é do próprio mago (WizardMagicFx)
                backgroundRenderer.drawForeground(canvas, frameTime, cameraY, gameBlend)
                ui(canvas) { cw, ch ->
                    uiRenderer.drawStartScreen(
                        canvas, cw, ch, pulseAlpha, prefs.highScore, frameTime, WizardSkin.of(cosmetics.equippedWizardId),
                        battlePass.level.trackLevel, battlePass.hasAlert
                    )
                }
            }
            GameState.STORE -> {
                // na loja a torre continua: ela mostra o tema de blocos equipado
                backgroundRenderer.drawMainIsland(canvas, frameTime, w / 2f, h * 0.93f, 1.3f)
                if (storeManager.getCurrentTheme().id == "aquatic") {
                    menuWaterTower.draw(canvas, w, h, frameTime)
                } else {
                    drawShowcase(canvas, w, h)
                }
                backgroundRenderer.drawForeground(canvas, frameTime, cameraY, gameBlend)
                val msg = if (SystemClock.uptimeMillis() < storeMessageUntil) storeMessage else null
                ui(canvas) { cw, ch -> uiRenderer.drawStore(canvas, cw, ch, msg, battlePass.state.pieces) }
            }
            GameState.BOT_RANKING -> {
                backgroundRenderer.drawMainIsland(canvas, frameTime, w / 2f, h * 0.70f, 1.0f)
                backgroundRenderer.drawForeground(canvas, frameTime, cameraY, gameBlend)
                ui(canvas) { cw, ch -> uiRenderer.drawBotRanking(canvas, cw, ch, botRankingManager.dailyBestScore, botRankingManager) }
            }
            GameState.SETTINGS -> {
                backgroundRenderer.drawMainIsland(canvas, frameTime, w / 2f, h * 0.70f, 1.0f)
                backgroundRenderer.drawForeground(canvas, frameTime, cameraY, gameBlend)
                ui(canvas) { cw, ch -> uiRenderer.drawSettings(canvas, cw, ch, prefs.musicVolume, prefs.sfxVolume, prefs.sfxEnabled) }
            }
            GameState.WIZARD_SKIN -> {
                val t = frameTime / 1000f
                val skin = WizardSkin.of(skinPreviewId)
                skinScreen.drawBackdrop(canvas, skin, when (skinScreen.tab) {
                    WizardSkinScreen.Tab.CLOUDS -> cloudPreview
                    WizardSkinScreen.Tab.EFFECTS -> effectPreview
                    WizardSkinScreen.Tab.WIZARDS -> null
                }, t)
                drawSkinDemo(canvas)
                waterFx.draw(canvas)
                wizard.draw(canvas)
                skinScreen.drawForeground(canvas, skin, WizardSkin.of(cosmetics.equippedWizardId), t, ::skinStatus, cloudPreview, effectPreview, ::itemState)
            }
            GameState.VERSUS_MAP -> {
                val t = (SystemClock.uptimeMillis() % 3_600_000L) / 1000f
                arenaSelect.drawBack(canvas, versus.layout, versusArena, t)
                versus.playerWizard.draw(canvas)
                versus.botWizard.draw(canvas)
                arenaSelect.drawFront(canvas, versus.layout, versusArena, t)
            }
            GameState.VERSUS_SETUP -> {
                backgroundRenderer.drawMainIsland(canvas, frameTime, w / 2f, h * 0.70f, 1.0f)
                backgroundRenderer.drawForeground(canvas, frameTime, cameraY, gameBlend)
                versusRenderer.drawSetup(canvas, versus.layout, versusDifficulty, frameTime / 1000f)
                versus.playerWizard.draw(canvas)
                versus.botWizard.draw(canvas)
            }
            GameState.VERSUS -> {
                versusRenderer.draw(canvas, versus, SystemClock.uptimeMillis())
            }
            GameState.BATTLE_PASS -> passScreen.draw(canvas)
            GameState.PLAYING -> {
                drawTower(canvas, h, engine.movingBlock)
                backgroundRenderer.drawForeground(canvas, frameTime, cameraY, gameBlend)
                waterFx.draw(canvas)
                wizard.draw(canvas)
                ui(canvas) { cw, _ -> uiRenderer.drawHUD(canvas, cw, engine.score, prefs.coins) }
            }
            GameState.WIZARD_SELECTION -> {
                drawTower(canvas, h, null)
                waterFx.draw(canvas)
                ui(canvas) { cw, ch ->
                    uiRenderer.drawWizardSelection(canvas, cw, ch, wizard.currentCards, wizard.cardsAlpha, engine.activeDebuffMessage)
                }
                wizard.draw(canvas)
            }
            GameState.GAME_OVER, GameState.NEW_RECORD -> {
                drawTower(canvas, h, null)
                backgroundRenderer.drawForeground(canvas, frameTime, cameraY, gameBlend)
                ui(canvas) { cw, ch ->
                    uiRenderer.drawGameOver(
                        canvas, cw, ch, engine.score, prefs.highScore, engine.state == GameState.NEW_RECORD,
                        engine.hasRevivedThisGame, adMobManager.isRewardedLoaded(), adMobManager.isRewardedLoading(),
                        frameTime, SystemClock.uptimeMillis() - gameOverAtMs
                    )
                }
                wizard.draw(canvas) // por cima do card, integrado à composição
                drawClassicPassPreview(canvas)
            }
            else -> {}
        }
        // LEVEL UP do Passe: só em telas de menu/resultado (nunca por cima da partida)
        val st = engine.state
        val calm = st == GameState.START || st == GameState.BATTLE_PASS || st == GameState.GAME_OVER || st == GameState.NEW_RECORD ||
            (st == GameState.VERSUS && versus.phase == VersusEngine.Phase.FINISHED && versus.phaseT > 1.6f)
        if (calm) passScreen.drawLevelUp(canvas, w, h, layout.u)
    }

    /** Selo na tela de derrota: quanto XP do Passe esta partida vai render ao sair. */
    private fun drawClassicPassPreview(canvas: Canvas) {
        if (passCountedGameId == engine.gameId) return
        val r = classicResult()
        val raw = PassRules.matchXp(r)
        val room = (PassRules.DAILY_MATCH_XP_CAP - battlePass.state.matchXpToday).coerceAtLeast(0)
        val label = when {
            raw == 0 -> "Partida curta: sem XP do Passe"
            room == 0 -> "Limite diário de XP atingido"
            else -> "+${minOf(raw, room)} XP do Passe"
        }
        passScreen.drawPill(canvas, width / 2f, layout.contentTop + 70f * layout.u, label, layout.u)
    }

    private fun classicResult() = MatchResult(
        MatchMode.CLASSIC, engine.blocksPlaced >= PassRules.CLASSIC_WIN_BLOCKS, engine.blocksPlaced, engine.perfects,
        (SystemClock.uptimeMillis() - engine.startedAtMs) / 1000f
    )

    /** A partida clássica terminou de vez (saiu da derrota): conta no Passe uma única vez. */
    private fun countClassicForPass() {
        if (engine.gameId == 0 || passCountedGameId == engine.gameId) return
        passCountedGameId = engine.gameId
        battlePass.onMatchFinished(classicResult())
    }

    private fun openBattlePass(tab: Int = 0, focus: Int? = null) {
        passScreen.open(tab, focus)
        engine.state = GameState.BATTLE_PASS
        soundManager.playWizard(WizardSfx.TWINKLE)
    }

    /** Desenha a interface dentro da área de conteúdo segura (sem distorção). */
    private inline fun ui(canvas: Canvas, block: (Float, Float) -> Unit) {
        uiRenderer.setBleed(
            layout.contentLeft, layout.contentTop,
            width - layout.contentLeft - layout.contentWidth,
            height - layout.contentTop - layout.contentHeight
        )
        canvas.save()
        canvas.translate(layout.contentLeft, layout.contentTop)
        block(layout.contentWidth, layout.contentHeight)
        canvas.restore()
    }

    private fun drawTower(canvas: Canvas, h: Float, moving: Block?) {
        canvas.save()
        canvas.translate(0f, cameraY)
        engine.tower.drawWithMoving(canvas, moving, -cameraY, h - cameraY)
        effects.draw(canvas)
        canvas.restore()
    }

    // ------------------------------------------------------------------ torre da loja (tema equipado)

    private fun buildShowcase(w: Float, h: Float) {
        val theme = storeManager.getCurrentTheme()
        val key = "${theme.id}_${w.toInt()}_${h.toInt()}_${IsoProjection.version}"
        if (key == showcaseKey) return
        showcaseKey = key
        showcaseTower.clear()

        val ux = IsoProjection.ux
        val uy = IsoProjection.uy
        val n = 7
        val bh = h * 0.0767f
        val baseCy = h * 0.86f
        val offsets = floatArrayOf(0f, 0.03f, -0.025f, 0.04f, -0.03f, 0.05f, -0.04f)
        for (i in 0 until n) {
            val extent = w * (0.90f - 0.10f * i)            // largura horizontal na tela
            val bw = extent / (ux * 1.68f)                   // comprimento (unidades do motor)
            val dd = bw * 0.68f                              // profundidade
            val cx = w * 0.5f + offsets[i] * w
            val cy = baseCy - i * bh
            val axs = cx - (bw * ux + dd * ux) / 2f
            val ays = cy - (dd * uy - bw * uy) / 2f
            val bx = (axs - IsoProjection.ox) / ux
            val by = ays + (bx - IsoProjection.xRef) * uy
            showcaseTower.addBlock(Block(bx, by, bw, bh, theme.colors[i % theme.colors.size], dd))
        }
        showcaseTopBaseX = showcaseTower.getTopBlock()?.x ?: 0f
    }

    private fun drawShowcase(canvas: Canvas, w: Float, h: Float) {
        buildShowcase(w, h)
        showcaseTower.getTopBlock()?.let {
            it.x = showcaseTopBaseX + sin(frameTime / 900.0).toFloat() * w * 0.05f / IsoProjection.ux
        }
        val bob = sin(frameTime / 1200.0).toFloat() * w * 0.004f
        canvas.save()
        canvas.translate(0f, bob)
        showcaseTower.drawWithMoving(canvas, null, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY)
        canvas.restore()
    }

    // ------------------------------------------------------------------ toque

    /** Sai da tela de derrota (contagem de partidas + interstitial preservados) e executa [then]. */
    private fun leaveGameOver(then: () -> Unit) {
        // saiu da derrota do Single Player: a partida acabou de vez (o reviver já não é possível)
        if (engine.state == GameState.GAME_OVER || engine.state == GameState.NEW_RECORD) countClassicForPass()
        soundManager.stopNewRecord()
        soundManager.startBackgroundMusic()
        prefs.completedMatchesCount++
        if (prefs.completedMatchesCount >= 4 && adMobManager.isInterstitialLoaded()) {
            adMobManager.showInterstitialAd(context as Activity) {
                prefs.completedMatchesCount = 0
                then()
            }
        } else {
            then()
        }
    }

    fun handleBackPress(): Boolean {
        if (engine.state == GameState.WIZARD_SKIN && skinScreen.isUnlocking) { skinScreen.closeUnlock(); return true }
        if (engine.state == GameState.BATTLE_PASS) {
            if (!passScreen.back()) engine.state = GameState.START
            return true
        }
        if (engine.state == GameState.GAME_OVER || engine.state == GameState.NEW_RECORD) countClassicForPass()
        if (engine.state == GameState.VERSUS_MAP) {
            engine.state = GameState.VERSUS_SETUP
            return true
        }
        if (engine.state != GameState.START && engine.state != GameState.PLAYING) {
            if (engine.state == GameState.VERSUS) versus.abort()
            engine.state = GameState.START
            return true
        }
        return false
    }

    /** Toques do modo 1v1 (coordenadas de tela). */
    private fun handleVersusTouch(x: Float, y: Float) {
        val r = versusRenderer
        if (engine.state == GameState.VERSUS_SETUP) {
            when {
                r.closeBounds.contains(x, y) -> engine.state = GameState.START
                r.startBounds.contains(x, y) -> {
                    // próximo passo: escolher a arena
                    prefs.versusDifficulty = versusDifficulty.name
                    engine.state = GameState.VERSUS_MAP
                    soundManager.playWizard(WizardSfx.TWINKLE)
                }
                else -> r.difficultyBounds.forEachIndexed { i, b ->
                    if (b.contains(x, y)) {
                        versusDifficulty = Difficulty.values()[i]
                        soundManager.playWizard(WizardSfx.POP)
                    }
                }
            }
            return
        }
        if (engine.state == GameState.VERSUS_MAP) {
            val a = arenaSelect
            when {
                a.backBounds.contains(x, y) -> engine.state = GameState.VERSUS_SETUP
                a.battleBounds.contains(x, y) -> {
                    prefs.versusArena = versusArena.id
                    syncVersusLayout()
                    versus.arena = versusArena
                    versus.start(versusDifficulty)
                    engine.state = GameState.VERSUS
                }
                else -> a.cardBounds.forEachIndexed { i, b ->
                    if (b.contains(x, y)) {
                        val chosen = Arena.values()[i]
                        if (chosen != versusArena) {
                            versusArena = chosen
                            prefs.versusArena = chosen.id
                            soundManager.playWizard(WizardSfx.POP)
                        }
                    }
                }
            }
            return
        }
        // finalização: nenhum toque conta até a tela de resultado (o resultado já está decidido)
        if (versus.phase == VersusEngine.Phase.FINALE) return
        if (versus.phase == VersusEngine.Phase.FINISHED) {
            if (!r.resultActive()) return
            when {
                r.playAgainBounds.contains(x, y) -> leaveGameOver { syncVersusLayout(); versus.start(versusDifficulty) }
                r.menuBounds.contains(x, y) -> leaveGameOver { versus.abort(); engine.state = GameState.START }
            }
            return
        }
        if (r.quitBounds.contains(x, y)) {
            versus.abort()
            engine.state = GameState.START
            return
        }
        if (versus.playerEvent != null) {
            if (r.cardsActive()) {
                r.cardBounds.forEachIndexed { i, b ->
                    if (b.contains(x, y)) {
                        soundManager.stopMagicEvent()
                        versus.choosePlayerCard(i)
                        return
                    }
                }
            }
            return
        }
        versus.onPlayerTap()
    }

    /**
     * Seleção de magos (coordenadas de tela): o card salva a skin na hora, aplica no mago
     * (o mesmo usado no clássico e no 1v1) e dispara a reação de apresentação.
     */
    /** Mago mostrado na vitrine (prévia); só vira o equipado ao tocar em EQUIPAR. */
    private var skinPreviewId = "purple"
    /** Nuvem mostrada na aba Nuvens (prévia); só vira a equipada ao tocar em EQUIPAR. */
    @Volatile private var cloudPreview = CosmeticCatalog.CLOUD_CLASSIC

    /** Efeito mostrado na aba Cometas (prévia). */
    @Volatile private var effectPreview = CosmeticCatalog.auras.first()

    private fun itemState(item: CosmeticItem): WizardSkinScreen.ItemState = when {
        !cosmetics.isUnlocked(item) -> WizardSkinScreen.ItemState.LOCKED
        cosmetics.isEquipped(item) -> WizardSkinScreen.ItemState.EQUIPPED
        else -> WizardSkinScreen.ItemState.AVAILABLE
    }

    /** Toques nas abas Cometas e Nuvens: card = prévia; botão principal = equipar. */
    private fun handleItemTouch(x: Float, y: Float, t: Float) {
        val sc = skinScreen
        val effects = sc.tab == WizardSkinScreen.Tab.EFFECTS
        val item = if (effects) effectPreview else cloudPreview
        if (sc.doneBounds.contains(x, y)) {
            when (sc.itemAction(item, itemState(item))) {
                WizardSkinScreen.MainAction.DONE -> engine.state = GameState.START
                WizardSkinScreen.MainAction.EQUIP -> if (cosmetics.toggleEquip(item)) {
                    engine.wizard.mountFx()
                    engine.wizard.celebrate()
                    soundManager.playWizard(WizardSfx.GRANT)
                    sc.onSelected(t)
                }
                WizardSkinScreen.MainAction.REMOVE -> if (cosmetics.toggleEquip(item)) soundManager.playWizard(WizardSfx.POP)
                else -> if (item.isPremium) openMarePack() else openBattlePass(0, item.passLevel)
            }
            return
        }
        val shelf = if (effects) sc.effectShelf else sc.cloudShelf
        val i = shelf.bounds.indexOfFirst { it.contains(x, y) }
        if (i >= 0 && shelf.items[i] != item) {
            if (effects) effectPreview = shelf.items[i] else cloudPreview = shelf.items[i]
            soundManager.playWizard(WizardSfx.POP)
            sc.onSelected(t)
        }
    }

    private fun skinStatus(skin: WizardSkin): WizardSkinScreen.Status {
        val item = CosmeticCatalog.wizard(skin.id) ?: return WizardSkinScreen.Status(true, false, false, null)
        val note = when {
            item.tier == CosmeticTier.PASS -> "★ Passe de Batalha · nível ${item.passLevel} (grátis)"
            item.piecePrice > 0 -> "Loja: ${item.piecePrice} peças (você tem ${battlePass.state.pieces})"
            else -> null
        }
        return WizardSkinScreen.Status(
            unlocked = cosmetics.isUnlocked(item),
            premium = item.isPremium,
            previewOnly = cosmetics.isPreviewOnly(item),
            offer = cosmetics.offer(item),
            lockNote = note,
            inShop = item.tier == CosmeticTier.PIECES
        )
    }

    private fun openSkinScreen() {
        skinPreviewId = cosmetics.equippedWizardId
        cloudPreview = cosmetics.equippedCloudItem
        effectPreview = CosmeticCatalog.auras.let { l -> l.firstOrNull { cosmetics.isEquipped(it) } ?: l.first() }
        skinScreen.open()
        skinDemo = null
        engine.state = GameState.WIZARD_SKIN
        if (unlockToShow) celebrateUnlock()
    }

    // ------------------------------------------------ pacote premium do Mago Maré

    /** Leva à oferta do pacote (a partir da nuvem ou do cometa bloqueados). */
    private fun openMarePack() {
        skinPreviewId = CosmeticCatalog.WIZARD_AQUA.id
        skinScreen.select(WizardSkinScreen.Tab.WIZARDS)
        soundManager.playWizard(WizardSfx.POP)
        skinScreen.onSelected(frameTime / 1000f)
    }

    private fun celebrateUnlock() {
        unlockToShow = false
        skinPreviewId = CosmeticCatalog.WIZARD_AQUA.id
        skinScreen.select(WizardSkinScreen.Tab.WIZARDS)
        skinScreen.startUnlock(frameTime / 1000f)
        soundManager.playWizard(WizardSfx.AQUA_FORM)
        soundManager.playWizard(WizardSfx.GRANT)
    }

    /** Desfecho vindo do Google Play (thread principal). */
    private fun onPurchaseEvent(e: PurchaseEvent) {
        val onScreen = engine.state == GameState.WIZARD_SKIN
        when (e) {
            is PurchaseEvent.Purchased -> when {
                !e.restored -> if (onScreen) celebrateUnlock() else unlockToShow = true
                onScreen -> sayOnSkins("Pacote do Mago Maré recuperado!")
            }
            PurchaseEvent.Cancelled -> sayOnSkins("Compra cancelada. Nada foi cobrado")
            PurchaseEvent.Pending -> sayOnSkins("Pagamento em análise. O pacote chega ao ser aprovado")
            is PurchaseEvent.Failed -> sayOnSkins(e.reason)
        }
    }

    private fun sayOnSkins(msg: String) = skinScreen.say(msg, frameTime / 1000f)

    private fun restorePack() {
        sayOnSkins("Consultando sua conta Google Play…")
        cosmetics.billing.restorePurchases { owned ->
            sayOnSkins(when {
                owned == null -> (cosmetics.offer(CosmeticCatalog.WIZARD_AQUA) as? Offer.Unavailable)?.reason ?: "Google Play não respondeu. Tente de novo"
                cosmetics.isUnlocked(CosmeticCatalog.WIZARD_AQUA) -> "Pacote do Mago Maré recuperado!"
                else -> "Nenhuma compra encontrada nesta conta"
            })
        }
    }

    /** Ao abrir ou voltar ao jogo: confere preços e compras da conta. */
    fun onAppResumed() = cosmetics.billing.refresh()

    fun onAppDestroyed() = cosmetics.billing.close()

    /**
     * Vitrine de magos (coordenadas de tela): card = prévia (o mago grande troca na hora e
     * reage); EQUIPAR salva e aplica o mago no clássico e no 1v1; X fecha sem trocar.
     */
    private fun handleSkinTouch(x: Float, y: Float) {
        val sc = skinScreen
        val t = frameTime / 1000f
        val preview = WizardSkin.of(skinPreviewId)
        val tabHit = sc.tabBounds.indexOfFirst { it.contains(x, y) }
        val forSale = sc.tab == WizardSkinScreen.Tab.WIZARDS && preview.id == CosmeticCatalog.WIZARD_AQUA.id &&
            !cosmetics.isUnlocked(CosmeticCatalog.WIZARD_AQUA)
        val packHit = if (forSale) sc.packBounds.indexOfFirst { it.contains(x, y) } else -1
        when {
            sc.isUnlocking -> if (sc.unlockReady(t)) {
                if (sc.unlockEquipBounds.contains(x, y)) {
                    if (cosmetics.equipMarePack()) {
                        engine.wizard.skinColor = CosmeticCatalog.WIZARD_AQUA.id
                        engine.wizard.celebrate()
                        soundManager.playWizard(WizardSfx.GRANT)
                        cloudPreview = CosmeticCatalog.CLOUD_TIDAL
                        effectPreview = CosmeticCatalog.AURA_TIDAL
                    }
                    sc.closeUnlock()
                } else if (sc.unlockLaterBounds.contains(x, y)) sc.closeUnlock()
            }
            sc.closeBounds.contains(x, y) -> engine.state = GameState.START
            // itens do pacote: mago = magia; nuvem e cometa = prévia na aba de cada um
            packHit == 0 -> if (preview.buildsWithWater) { startSkinDemo(); sc.onMagic(t) }
            packHit > 0 -> {
                if (packHit == 1) cloudPreview = CosmeticCatalog.CLOUD_TIDAL else effectPreview = CosmeticCatalog.AURA_TIDAL
                sc.select(if (packHit == 1) WizardSkinScreen.Tab.CLOUDS else WizardSkinScreen.Tab.EFFECTS)
                soundManager.playWizard(WizardSfx.POP)
                sc.onSelected(t)
            }
            forSale && sc.restoreBounds.contains(x, y) -> restorePack()
            tabHit >= 0 -> {
                val next = WizardSkinScreen.Tab.values()[tabHit]
                if (next != sc.tab) {
                    sc.select(next)
                    soundManager.playWizard(WizardSfx.POP)
                }
            }
            sc.tab != WizardSkinScreen.Tab.WIZARDS && !sc.magicBounds.contains(x, y) -> handleItemTouch(x, y, t)
            sc.doneBounds.contains(x, y) -> {
                when (sc.mainAction(preview, WizardSkin.of(cosmetics.equippedWizardId), skinStatus(preview))) {
                    WizardSkinScreen.MainAction.DONE -> engine.state = GameState.START
                    WizardSkinScreen.MainAction.EQUIP -> {
                        if (cosmetics.equipWizard(preview.id)) {
                            engine.wizard.skinColor = preview.id
                            engine.wizard.celebrate()
                            soundManager.playWizard(WizardSfx.GRANT)
                            sc.onSelected(t)
                        }
                    }
                    WizardSkinScreen.MainAction.BUY ->
                        cosmetics.billing.launchPurchase(context as Activity, CosmeticCatalog.PRODUCT_MARE_PACK)
                    // sem preço ou pagamento em andamento: explica e tenta falar com a loja de novo
                    WizardSkinScreen.MainAction.LOCKED -> {
                        when (val o = cosmetics.offer(CosmeticCatalog.WIZARD_AQUA)) {
                            is Offer.Unavailable -> { sayOnSkins(o.reason); cosmetics.billing.refresh() }
                            Offer.Pending -> { sayOnSkins("O Google ainda está confirmando o pagamento"); cosmetics.billing.refresh() }
                            else -> sayOnSkins("Falando com o Google Play…")
                        }
                        soundManager.playWizard(WizardSfx.POP)
                    }
                    WizardSkinScreen.MainAction.REMOVE -> {}
                    // mago do Passe / resgatável: leva ao lugar certo do Passe
                    WizardSkinScreen.MainAction.GET -> {
                        val item = CosmeticCatalog.wizard(preview.id)
                        if (item?.tier == CosmeticTier.PASS) openBattlePass(0, item.passLevel) else openBattlePass(2)
                    }
                }
            }
            sc.magicBounds.contains(x, y) -> {
                if (preview.buildsWithWater) startSkinDemo() else engine.wizard.showOff()
                sc.onMagic(t)
            }
            else -> sc.cardBounds.forEachIndexed { i, b ->
                if (b.contains(x, y)) {
                    val skin = WizardSkin.values()[i]
                    if (skin.id != skinPreviewId) {
                        skinPreviewId = skin.id
                        engine.wizard.skinColor = skin.id
                        skinDemo = null
                        waterFx.clear()
                        sc.onSelected(t)
                    }
                    engine.wizard.presentSkin()
                }
            }
        }
    }

    // ------------------------------------------------ demonstração da construção com água

    private var skinDemo: Block? = null
    private var skinDemoAt = 0L
    private val screenMapper = WaterBuildFx.ScreenMapper { b, out ->
        b.topVertices(wfxTop)
        out[0] = (wfxTop[0] + wfxTop[4]) * 0.5f
        out[1] = (wfxTop[1] + wfxTop[5]) * 0.5f
        out[2] = 1f
    }

    /** Cria um bloco de exemplo ao lado do mago e conjura água nele (só na vitrine). */
    private fun startSkinDemo() {
        val sc = skinScreen
        val w = engine.defaultWidth * 0.6f
        val d = w * 0.62f
        val hgt = engine.blockHeight * 0.6f
        val ux = IsoProjection.ux
        val uy = IsoProjection.uy
        val cx = sc.wizardX + 250f * layout.u
        val cy = sc.wizardFeet - 30f * layout.u
        val ax = cx - (w * ux + d * ux) / 2f
        val ay = cy - (d * uy - w * uy) / 2f
        val bx = (ax - IsoProjection.ox) / ux
        val by = ay + (bx - IsoProjection.xRef) * uy
        val colors = storeManager.getCurrentTheme().colors
        val block = Block(bx, by, w, hgt, colors[(skinDemoCount++) % colors.size], d, isAquatic = true)
        block.beginWaterMold()
        skinDemo = block
        skinDemoAt = SystemClock.uptimeMillis()
        waterFx.start(engine.wizard, block, screenMapper)
    }
    private var skinDemoCount = 1

    private fun drawSkinDemo(canvas: Canvas) {
        val b = skinDemo ?: return
        val age = SystemClock.uptimeMillis() - skinDemoAt
        if (age > 3200L) { skinDemo = null; return }
        b.alpha = if (age > 2600L) (255 * (1f - (age - 2600L) / 600f)).toInt().coerceIn(0, 255) else 255
        b.draw(canvas)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (engine.state == GameState.VERSUS || engine.state == GameState.VERSUS_SETUP || engine.state == GameState.VERSUS_MAP) {
            if (event.action == MotionEvent.ACTION_DOWN) handleVersusTouch(event.x, event.y)
            return true
        }
        if (engine.state == GameState.WIZARD_SKIN) {
            if (event.action == MotionEvent.ACTION_DOWN) handleSkinTouch(event.x, event.y)
            return true
        }
        if (engine.state == GameState.BATTLE_PASS) return passScreen.onTouch(event)
        if (event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_MOVE) {
            // botões e cartas vivem na área de conteúdo da UI
            val x = layout.toUiX(event.x)
            val y = layout.toUiY(event.y)

            if (engine.state == GameState.SETTINGS) {
                if (event.action == MotionEvent.ACTION_DOWN && uiRenderer.settingsCloseBounds.contains(x, y)) {
                    engine.state = GameState.START
                    return true
                }
                val music = uiRenderer.volumeSliderBounds
                val sfx = uiRenderer.sfxSliderBounds
                val grab = 40f * layout.u // área de toque maior que a barra
                if (event.action == MotionEvent.ACTION_DOWN) {
                    if (uiRenderer.sfxToggleBounds.contains(x, y)) {
                        prefs.sfxEnabled = !prefs.sfxEnabled
                        soundManager.sfxEnabled = prefs.sfxEnabled
                        soundManager.playWizard(WizardSfx.TWINKLE)
                        activeSlider = 0
                        return true
                    }
                    activeSlider = when {
                        y in music.top - grab..music.bottom + grab && x in music.left - grab..music.right + grab -> 1
                        y in sfx.top - grab..sfx.bottom + grab && x in sfx.left - grab..sfx.right + grab -> 2
                        else -> 0
                    }
                }
                when (activeSlider) {
                    1 -> {
                        val vol = ((x - music.left) / music.width()).coerceIn(0f, 1f)
                        prefs.musicVolume = vol
                        soundManager.setMusicVolume(vol)
                    }
                    2 -> {
                        val vol = ((x - sfx.left) / sfx.width()).coerceIn(0f, 1f)
                        prefs.sfxVolume = vol
                        soundManager.sfxVolume = vol
                        if (!prefs.sfxEnabled && vol > 0f) {
                            prefs.sfxEnabled = true
                            soundManager.sfxEnabled = true
                        }
                        if (event.action == MotionEvent.ACTION_DOWN) soundManager.playBlockPlace() // prévia
                    }
                }
                return true
            }

            if (event.action != MotionEvent.ACTION_DOWN) return true

            if (engine.state == GameState.START) {
                // o botão afunda e a ação vem logo depois (dá para ver o toque)
                if (homePressPending) return true
                val b = when {
                    uiRenderer.passButtonBounds.contains(x, y) -> uiRenderer.passButtonBounds
                    uiRenderer.versusButtonBounds.contains(x, y) -> uiRenderer.versusButtonBounds
                    uiRenderer.storeButtonBounds.contains(x, y) -> uiRenderer.storeButtonBounds
                    uiRenderer.botRankingButtonBounds.contains(x, y) -> uiRenderer.botRankingButtonBounds
                    uiRenderer.settingsButtonBounds.contains(x, y) -> uiRenderer.settingsButtonBounds
                    uiRenderer.wizardSkinButtonBounds.contains(x, y) -> uiRenderer.wizardSkinButtonBounds
                    else -> uiRenderer.playButtonBounds // tocar em qualquer outro lugar também joga
                }
                uiRenderer.press(b)
                soundManager.playWizard(WizardSfx.POP)
                homePressPending = true
                postDelayed({
                    homePressPending = false
                    if (engine.state != GameState.START) return@postDelayed
                    when (b) {
                        uiRenderer.passButtonBounds -> openBattlePass()
                        uiRenderer.versusButtonBounds -> {
                            engine.state = GameState.VERSUS_SETUP
                            soundManager.playWizard(WizardSfx.TWINKLE)
                        }
                        uiRenderer.storeButtonBounds -> engine.state = GameState.STORE
                        uiRenderer.botRankingButtonBounds -> engine.state = GameState.BOT_RANKING
                        uiRenderer.settingsButtonBounds -> engine.state = GameState.SETTINGS
                        uiRenderer.wizardSkinButtonBounds -> openSkinScreen()
                        else -> pendingTap = true
                    }
                }, HOME_PRESS_MS)
                return true
            }

            if (engine.state == GameState.STORE) {
                if (uiRenderer.storeCloseBounds.contains(x, y)) {
                    engine.state = GameState.START
                    return true
                }
                if (uiRenderer.storeWizardsBounds.contains(x, y)) {
                    openBattlePass(2)
                    return true
                }
                for (pair in uiRenderer.storeCardBounds) {
                    if (pair.first.contains(x, y)) {
                        val theme = pair.second
                        if (storeManager.isPremium(theme) && !storeManager.isUnlocked(theme)) {
                            // tema Aquático: ainda não é vendido (não faz parte do pacote do Maré)
                            storeMessage = "Tema premium: em breve"
                            storeMessageUntil = SystemClock.uptimeMillis() + 1600L
                            return true
                        }
                        if (!storeManager.purchaseAndEquip(theme)) {
                            storeMessage = "Moedas insuficientes"
                            storeMessageUntil = SystemClock.uptimeMillis() + 1600L
                        }
                        return true
                    }
                }
                return true
            }

            if (engine.state == GameState.BOT_RANKING) {
                if (uiRenderer.botRankingCloseBounds.contains(x, y)) {
                    engine.state = GameState.START
                    return true
                }
                return true
            }

            if (engine.state == GameState.START && uiRenderer.settingsButtonBounds.contains(x, y)) {
                return true
            }

            if (engine.state == GameState.GAME_OVER || engine.state == GameState.NEW_RECORD) {
                if (!engine.hasRevivedThisGame && uiRenderer.reviveButtonBounds.contains(x, y)) {
                    if (adMobManager.isRewardedLoaded()) {
                        adMobManager.showRewardedAd(context as Activity, onRewarded = {
                            engine.reviveGame()
                            soundManager.startBackgroundMusic()
                        }, onFailedOrClosed = {
                            storeMessage = "Anúncio fechado sem recompensa"
                            storeMessageUntil = SystemClock.uptimeMillis() + 1600L
                        })
                    } else {
                        adMobManager.loadRewardedAd()
                        storeMessage = "Carregando anúncio, tente novamente"
                        storeMessageUntil = SystemClock.uptimeMillis() + 1600L
                    }
                    return true
                }
                // evita que toques rápidos da partida acionem um botão sem querer
                if (SystemClock.uptimeMillis() - gameOverAtMs < 650L) return true
                when {
                    uiRenderer.playAgainButtonBounds.contains(x, y) -> leaveGameOver { engine.startNewGame() }
                    uiRenderer.gameOverMenuButtonBounds.contains(x, y) -> leaveGameOver { engine.state = GameState.START }
                }
                return true
            }

            if (engine.state == GameState.WIZARD_SELECTION) {
                if (!engine.wizard.acceptingChoice) return true
                for (pair in uiRenderer.powerUpCardBounds) {
                    if (pair.first.contains(x, y)) {
                        soundManager.stopMagicEvent()
                        if (!towerTopScreen(spellTarget)) {
                            spellTarget[0] = width / 2f
                            spellTarget[1] = height * 0.6f
                        }
                        engine.selectPowerUp(pair.second, spellTarget[0], spellTarget[1])
                        return true
                    }
                }
                return true
            }

            // só o toque inicial encaixa (ACTION_MOVE colocava blocos extras ao arrastar o dedo)
            if (event.action == MotionEvent.ACTION_DOWN) pendingTap = true
        }
        return true
    }
}
