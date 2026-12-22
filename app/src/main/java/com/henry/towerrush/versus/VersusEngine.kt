package com.henry.towerrush.versus

import android.os.SystemClock
import com.henry.towerrush.entities.WizardMagicFx
import com.henry.towerrush.arena.Arena
import com.henry.towerrush.data.GamePreferences
import com.henry.towerrush.entities.Wizard
import com.henry.towerrush.entities.WizardLook
import com.henry.towerrush.entities.WizardSkin
import com.henry.towerrush.media.WizardSfx
import com.henry.towerrush.powerups.PowerUpType
import com.henry.towerrush.store.StoreManager
import kotlin.math.min
import kotlin.random.Random

/**
 * Wizard Battle — 1v1 (jogador × bot). Independente do modo clássico: tem seus próprios
 * participantes, magos e máquina de estados. Reaproveita a física/encaixe, os poderes,
 * as maldições e o personagem do mago.
 */
class VersusEngine(private val prefs: GamePreferences, private val store: StoreManager) {
    /**
     * [FINALE]: alguém venceu. O resultado já está decidido (e a recompensa já foi paga); só a
     * cinemática está rodando: o vencedor carrega e dispara o golpe final, o derrotado cai para
     * fora do mapa. Nada da partida é processado nessa fase. Depois vem [FINISHED] (resultado).
     */
    enum class Phase { COUNTDOWN, PLAYING, FINALE, FINISHED }

    /** Momentos da finalização (sons e música na View). */
    enum class FinaleEvent { START, IMPACT, RESULT }

    /** Evento do mago de um participante (cartas na mesa). */
    class WizardEvent(val kind: EventKind, val powers: List<PowerUpType>, val curses: List<VersusCurse>) {
        var chosen = -1
        var t = 0f
        /** Valor de [t] no momento da escolha (animação do card escolhido). */
        var chosenT = 0f
        val size: Int get() = if (kind == EventKind.CURSE) curses.size else powers.size
    }

    val player = Builder(isPlayer = true)
    val bot = Builder(isPlayer = false)
    val playerWizard = Wizard()
    val botWizard = Wizard()
    val layout = VersusLayout()
    private val brain = BotBrain()

    var difficulty = Difficulty.NORMAL
    /** Cenário da partida (só visual). */
    var arena = Arena.CLOUDS

    /** Mago equipado pelo jogador (validado pelo CosmeticsManager; ver GameView). */
    var equippedWizard: () -> String = { prefs.wizardColor }
    /** O mago do jogador constrói com água? (definido pelo GameView a partir dos cosméticos) */
    var waterBuild: () -> Boolean = { false }
    var phase = Phase.COUNTDOWN; private set
    var phaseT = 0f; private set
    var playerEvent: WizardEvent? = null; private set
    var botEvent: WizardEvent? = null; private set
    /** true = jogador venceu (válido em [Phase.FINISHED]). */
    var playerWon = false; private set
    var reward = 0; private set
    var finishedAtMs = 0L; private set

    /** Disparado quando um participante perde uma chance / encaixa / recebe maldição (sons na View). */
    var onPlaced: ((Builder, Builder.Outcome) -> Unit)? = null
    var onMagicEvent: (() -> Unit)? = null
    /** Uma maldição atingiu / deixou de valer para [Builder]; e o toque que só virou o bloco. */
    var onCurseApplied: ((Builder, VersusCurse) -> Unit)? = null
    var onCurseEnded: ((Builder, VersusCurse) -> Unit)? = null
    var onFlip: ((Builder) -> Unit)? = null
    var onFinaleEvent: ((FinaleEvent) -> Unit)? = null

    /** Duração da partida (s), mostrada no resultado. */
    var matchTime = 0f; private set
    /** Maldições que o jogador lançou no rival nesta partida (missões do Passe). */
    var playerCursesCast = 0; private set
    /** Instante (em [phaseT] da finalização) em que o golpe acertou: clarão e tremor na tela. */
    var finaleImpactT = -1f; private set
    /** Vencedor e derrotado (válidos a partir de [Phase.FINALE]). */
    val winnerWizard: Wizard get() = if (playerWon) playerWizard else botWizard
    val loserWizard: Wizard get() = if (playerWon) botWizard else playerWizard
    private var pendingReappear = false
    /** Escala visual de cada mago (Pequeno Feiticeiro encolhe o mago atingido). */
    private val tinyScale = floatArrayOf(1f, 1f)

    var metrics: WorldMetrics? = null; private set
    /** Toques chegam pela thread de UI; são aplicados na thread do jogo em [update]. */
    @Volatile private var pendingTaps = 0
    @Volatile private var pendingCard = -1
    private val pts = FloatArray(2)
    private val reactions = ArrayList<Pair<Float, () -> Unit>>()
    private var lookSwapT = 0f
    private var lookAtRival = true
    private val seenEvents = IntArray(2)
    /** Tempo (s) desde que cada lado começou a queda; trava de segurança caso o mago não volte. */
    private val recoveryT = FloatArray(2)

    fun setMetrics(m: WorldMetrics) { metrics = m }

    init {
        for (b in arrayOf(player, bot)) {
            b.onCurseEnded = { c -> onCurseEnded?.invoke(b, c) }
            b.onFlip = { onFlip?.invoke(b) }
        }
    }

    /** Skin do rival: sempre diferente da do jogador (Brasa × Arteiro, Cobalto × Arteiro...). */
    fun skinFor(color: String): String = when (WizardSkin.of(color).look) {
        WizardLook.PURPLE, WizardLook.RAINBOW -> "red"
        WizardLook.RED -> "blue"
        else -> "purple"
    }

    fun start(d: Difficulty) {
        val m = metrics ?: return
        difficulty = d
        val theme = store.getCurrentTheme()
        val water = waterBuild()   // o Maré constrói com blocos de água viva
        player.reset(m, theme.colors, theme.id == "aquatic" || water)
        player.waterBuild = water
        bot.waterBuild = false
        bot.reset(m, RIVAL_COLORS, false)
        brain.reset()
        playerWizard.skinColor = equippedWizard()
        botWizard.skinColor = skinFor(equippedWizard())
        playerWizard.onNewGame(); botWizard.onNewGame()
        playerEvent = null; botEvent = null
        reactions.clear()
        seenEvents[0] = 0; seenEvents[1] = 0
        recoveryT[0] = 0f; recoveryT[1] = 0f
        playerWon = false; reward = 0
        matchTime = 0f
        playerCursesCast = 0
        finaleImpactT = -1f
        pendingReappear = false
        tinyScale[0] = 1f; tinyScale[1] = 1f
        phase = Phase.COUNTDOWN
        phaseT = 0f
        layout.resetCameras(m.baseY)
        later(0.4f) { playerWizard.taunt() }
        later(1.1f) { botWizard.expressAngry(1.6f) }
    }

    // ================================================================ atualização

    fun update(dt: Float) {
        phaseT += dt
        if (pendingTaps > 0) { pendingTaps = 0; doPlayerTap() }
        if (pendingCard >= 0) { val c = pendingCard; pendingCard = -1; doChooseCard(c) }
        val running = phase == Phase.PLAYING
        player.update(dt, running)
        bot.update(dt, running)

        when (phase) {
            Phase.COUNTDOWN -> if (phaseT >= COUNTDOWN_SECONDS) {
                phase = Phase.PLAYING; phaseT = 0f
                player.spawn(); bot.spawn()
            }
            Phase.PLAYING -> {
                matchTime += dt
                updateBot(dt)
                updateEvents(dt)
                updateRecovery(player, 0, dt)
                updateRecovery(bot, 1, dt)
                checkReactions(player, bot, 0)
                checkReactions(bot, player, 1)
                if (player.isOut || bot.isOut) finish()
            }
            Phase.FINALE -> {
                val loser = loserWizard
                winnerWizard.retargetFinale(loser.x, loser.y - 170f * loser.scale)
                // trava de segurança: o resultado aparece mesmo que algum efeito não termine
                if (phaseT > FINALE_TIMEOUT) completeFinale()
            }
            Phase.FINISHED -> {}
        }

        // reações agendadas
        var i = reactions.size - 1
        while (i >= 0) {
            val (t, f) = reactions[i]
            val nt = t - dt
            if (nt <= 0f) { reactions.removeAt(i); f() } else reactions[i] = nt to f
            i--
        }

        placeWizards(dt)
        playerWizard.update()
        botWizard.update()
        player.tower.getTopBlock()?.let { layout.followCamera(0, it.y) }
        bot.tower.getTopBlock()?.let { layout.followCamera(1, it.y) }
    }

    private fun later(t: Float, f: () -> Unit) { reactions.add(t to f) }

    private fun updateBot(dt: Float) {
        val m = metrics ?: return
        if (brain.update(bot, difficulty, m.unit, dt)) {
            bot.place()?.let { afterPlacement(bot, it) }
        }
    }

    fun onPlayerTap() { pendingTaps++ }

    private fun doPlayerTap() {
        if (phase != Phase.PLAYING || playerEvent != null) return
        player.place()?.let { afterPlacement(player, it) }
    }

    private fun afterPlacement(b: Builder, o: Builder.Outcome) {
        onPlaced?.invoke(b, o)
        if (o == Builder.Outcome.MISS) {
            // perdeu uma chance (o escudo/segunda chance viram SAVED e não chegam aqui);
            // a última chance encerra a partida em finish(), sem sequência de volta
            if (!b.isOut) startRecovery(b)
            return
        }
        if (VersusRules.shouldSummon(b.height)) summon(b) else b.continueAfterPlacement()
    }

    // ================================================================ perdeu uma vida: queda e volta

    /**
     * O mago cai da nuvem, pousa no topo da própria torre, invoca uma nova nuvem e volta.
     * Enquanto isso o Builder segura o próximo bloco (corações e regras não mudam).
     * Cada lado tem a sua sequência, independente do outro.
     */
    private fun startRecovery(b: Builder) {
        if (b.recovering) return
        b.beginRecovery()
        recoveryT[sideOf(b)] = 0f
        topScreen(b, pts)
        wizardOf(b).fallAndRecover(pts[0], pts[1]) { endRecovery(b) }
    }

    private fun endRecovery(b: Builder) {
        if (!b.recovering) return
        b.endRecovery(phase == Phase.PLAYING)
        // última chance: depois do alívio, a tensão
        if (b.hearts == 1 && phase == Phase.PLAYING) later(1.3f) { wizardOf(b).expressWorried(2.6f) }
    }

    private fun updateRecovery(b: Builder, side: Int, dt: Float) {
        if (!b.recovering) return
        recoveryT[side] += dt
        if (recoveryT[side] > RECOVERY_TIMEOUT) endRecovery(b)
    }

    private fun sideOf(b: Builder) = if (b === player) 0 else 1

    /** Reações dos magos aos acontecimentos de cada torre. */
    private fun checkReactions(me: Builder, rival: Builder, idx: Int) {
        if (me.events == seenEvents[idx]) return
        seenEvents[idx] = me.events
        val mine = wizardOf(me)
        val theirs = wizardOf(rival)
        when (me.lastOutcome) {
            Builder.Outcome.PERFECT -> {
                mine.celebrate()
                if (me.perfectStreak >= 3) later(0.3f) { theirs.expressAngry(1.8f) }
            }
            Builder.Outcome.CUT -> if (me.lastCutRatio > 0.35f) {
                // a torre quase caiu: o dono fica tenso, o rival se assusta e depois provoca
                mine.expressWorried(2f)
                later(0.4f) { theirs.expressSurprise() }
                later(1.4f) { theirs.taunt(1.6f) }
            }
            Builder.Outcome.SAVED -> mine.celebrate()
            Builder.Outcome.MISS -> {
                if (me.isOut) return
                // o mago de quem errou está caindo (ver startRecovery); o rival tira sarro
                later(0.35f) { theirs.taunt() }
            }
            null -> {}
        }
    }

    private fun wizardOf(b: Builder) = if (b === player) playerWizard else botWizard

    // ================================================================ magos e cartas

    private fun summon(b: Builder) {
        b.pauseForWizard()
        b.appearances++
        val kind = VersusRules.eventKind(b.appearances)
        val rival = if (b === player) bot else player
        val ev = if (kind == EventKind.CURSE) {
            // sem repetir o que já pesa sobre o rival, nem o que acabou de acabar, nem forte sobre forte
            val excluded = VersusCurse.values().filter { rival.hasCurse(it) || rival.onCooldown(it) }.toSet()
            WizardEvent(kind, emptyList(), VersusRules.curseOffer(Random, excluded, rival.hasStrongCurse))
        } else WizardEvent(kind, VersusRules.powerOffer(), emptyList())
        val wz = wizardOf(b)
        wz.summon(ev.powers)
        if (b === player) {
            playerEvent = ev
            onMagicEvent?.invoke()
        } else {
            botEvent = ev
        }
    }

    private fun updateEvents(dt: Float) {
        playerEvent?.let { ev ->
            ev.t += dt
            // sem resposta: o mago escolhe sozinho (a partida não pode travar)
            if (ev.chosen < 0 && ev.t > VersusRules.CHOICE_SECONDS && playerWizard.acceptingChoice) {
                doChooseCard(Random.nextInt(ev.size))
            }
        }
        botEvent?.let { ev ->
            ev.t += dt
            if (ev.chosen < 0 && botWizard.acceptingChoice) {
                val think = difficulty.thinkMin + (difficulty.thinkMax - difficulty.thinkMin) * thinkJitter
                if (ev.t >= think) {
                    val idx = if (ev.kind == EventKind.CURSE) {
                        VersusRules.botPickCurse(ev.curses, difficulty, rivalView(player))
                    } else {
                        VersusRules.botPickPower(ev.powers, difficulty, bot.hearts, bot.widthRatio)
                    }
                    resolveChoice(bot, ev, idx)
                }
            }
        }
    }

    private var thinkJitter = 0.5f

    private fun rivalView(b: Builder) = RivalView(b.hearts, b.widthRatio, b.speedRatio, b.perfectStreak, b.activeCurses)

    /** Toque do jogador numa carta (índice 0..2). */
    fun choosePlayerCard(index: Int) { pendingCard = index }

    private fun doChooseCard(index: Int) {
        val ev = playerEvent ?: return
        if (ev.chosen >= 0 || !playerWizard.acceptingChoice || index !in 0 until ev.size) return
        resolveChoice(player, ev, index)
    }

    private fun resolveChoice(me: Builder, ev: WizardEvent, index: Int) {
        ev.chosen = index
        ev.chosenT = ev.t
        val rival = if (me === player) bot else player
        val wz = wizardOf(me)
        val rivalWz = wizardOf(rival)
        if (ev.kind == EventKind.POWER_UP) {
            val type = ev.powers[index]
            topScreen(me, pts)
            wz.castSpell(type, pts[0], pts[1]) {
                me.powerUps.applyPowerUp(type)
                endEvent(me)
            }
        } else {
            val curse = ev.curses[index]
            if (me === player) playerCursesCast++
            topScreen(rival, pts)
            rivalWz.expressSurprise()
            wz.castCurse(curse.title, curse.color, pts[0], pts[1]) {
                if (phase == Phase.PLAYING) {
                    rival.applyCurse(curse)
                    onCurseApplied?.invoke(rival, curse)
                }
                rivalWz.expressHurt()
                later(0.9f) { rivalWz.expressAngry() }
                endEvent(me)
            }
        }
    }

    private fun endEvent(me: Builder) {
        if (me === player) playerEvent = null else {
            botEvent = null
            thinkJitter = Random.nextFloat()
        }
        if (phase == Phase.PLAYING) me.resume()
    }

    /** Centro da face superior do topo da torre de [b], em coordenadas de tela. */
    fun topScreen(b: Builder, out: FloatArray) {
        val side = if (b === player) 0 else 1
        val top = b.tower.getTopBlock()
        if (top == null) { out[0] = layout.sideCenterX(side); out[1] = layout.height * 0.6f; return }
        val v = FloatArray(8)
        top.topVertices(v)
        out[0] = layout.worldToScreenX(side, (v[0] + v[4]) * 0.5f)
        out[1] = layout.worldToScreenY(side, (v[1] + v[5]) * 0.5f)
    }

    /**
     * Alguém ficou sem chances. O resultado é decidido AQUI, uma única vez (e a recompensa é
     * paga na hora): a cinemática que vem depois não muda nada. Daqui em diante nenhuma ação
     * da partida é processada (sem blocos, toques, cartas ou maldições).
     */
    private fun finish() {
        if (phase != Phase.PLAYING) return
        phase = Phase.FINALE
        phaseT = 0f
        finishedAtMs = SystemClock.uptimeMillis()
        playerWon = bot.isOut && !player.isOut
        if (playerWon) {
            reward = VersusRules.WIN_REWARD
            prefs.coins += reward
        }
        player.pauseForWizard(); bot.pauseForWizard()
        playerEvent = null; botEvent = null
        reactions.clear()
        finaleImpactT = -1f
        val winner = winnerWizard
        val loser = loserWizard
        loser.braceForFinale()
        winner.finaleAttack(loser.x, loser.y - 170f * loser.scale) {
            if (phase != Phase.FINALE) return@finaleAttack
            finaleImpactT = phaseT
            onFinaleEvent?.invoke(FinaleEvent.IMPACT)
            loser.knockOut(winner.x, layout.height) {
                if (phase == Phase.FINALE) later(0.45f) { completeFinale() }
            }
        }
        onFinaleEvent?.invoke(FinaleEvent.START)
    }

    /** Fim da cinemática: tela de resultado (chamado uma vez; a trava de tempo também chama). */
    private fun completeFinale() {
        if (phase != Phase.FINALE) return
        phase = Phase.FINISHED
        phaseT = 0f
        val winner = winnerWizard
        val loser = loserWizard
        if (winner.inFinale) winner.onNewGame()
        // o derrotado volta para a faixa do resultado (depois que as posições forem atualizadas)
        pendingReappear = true
        later(0.3f) { winner.celebrateLong(4.5f); loser.expressSad() }
        later(5f) { winner.taunt(2.5f); loser.expressAngry(2.5f) }
        onFinaleEvent?.invoke(FinaleEvent.RESULT)
    }

    /** Sai da partida (menu/voltar): cancela tudo. */
    fun abort() {
        playerEvent = null; botEvent = null
        reactions.clear()
        pendingReappear = false
        playerWizard.onNewGame(); botWizard.onNewGame()
        phase = Phase.FINISHED
    }

    /** Tela de escolha de dificuldade: os dois magos se encarando no topo do painel. */
    fun updatePreview(cxL: Float, cxR: Float, feet: Float, s: Float) {
        playerWizard.skinColor = equippedWizard()
        botWizard.skinColor = skinFor(equippedWizard())
        playerWizard.setHome(cxL, feet, s, 0f, 0f)
        botWizard.setHome(cxR, feet, s, 0f, 0f)
        playerWizard.setLookTarget(botWizard.x, botWizard.y - 240f * s)
        botWizard.setLookTarget(playerWizard.x, playerWizard.y - 240f * s)
        previewT += 1f / 60f
        if (previewT > 3.2f) {
            previewT = 0f
            previewTurn = !previewTurn
            if (previewTurn) { playerWizard.taunt(1.8f); later(0.6f) { botWizard.expressAngry(1.8f) } }
            else { botWizard.taunt(1.8f); later(0.6f) { playerWizard.expressSurprise() } }
        }
        var i = reactions.size - 1
        while (i >= 0) {
            val (t, f) = reactions[i]
            val nt = t - 1f / 60f
            if (nt <= 0f) { reactions.removeAt(i); f() } else reactions[i] = nt to f
            i--
        }
        playerWizard.update()
        botWizard.update()
    }

    private var previewT = 2.5f
    private var previewTurn = false

    // ================================================================ posição dos magos

    private fun placeWizards(dt: Float) {
        val l = layout
        if (l.width <= 0f) return
        if (phase == Phase.FINISHED) {
            // resultado: os dois voltam para a faixa abaixo do HUD, cada um na sua metade
            val s = l.stripScale
            val feet = l.wizardFeetY
            val pLo = l.safeLeft + WizardMagicFx.HALF_WIDTH * s
            val pHi = l.width / 2f - 175f * s
            playerWizard.setHome(pHi, feet, s, (pHi - pLo).coerceAtLeast(0f), 0f)
            val bLo = l.width / 2f + 175f * s
            val bHi = l.width - l.safeRight - WizardMagicFx.HALF_WIDTH * s
            botWizard.setHome(bLo, feet, s, 0f, (bHi - bLo).coerceAtLeast(0f))
        } else {
            // batalha: cada mago flutua sobre a própria torre, perto do centro, encarando o rival,
            // e sobe junto com ela (a câmera reserva esse espaço acima do trajeto do bloco)
            val s = l.wizardScale
            val inner = l.width / 2f - 22f * l.u - 170f * s
            // espaço para passear sem a magia em volta sair da tela
            val room = min(110f * s, inner - l.safeLeft - WizardMagicFx.HALF_WIDTH * s).coerceAtLeast(0f)
            // Pequeno Feiticeiro: o mago atingido encolhe (e volta ao normal) aos poucos
            tinyScale[0] += ((if (player.hasCurse(VersusCurse.TINY)) TINY_WIZARD else 1f) - tinyScale[0]) * 0.08f
            tinyScale[1] += ((if (bot.hasCurse(VersusCurse.TINY)) TINY_WIZARD else 1f) - tinyScale[1]) * 0.08f
            playerWizard.setHome(inner, feetOver(player, 0), s * tinyScale[0], room, 0f)
            botWizard.setHome(l.width - inner, feetOver(bot, 1), s * tinyScale[1], 0f, room)
        }
        if (pendingReappear && phase == Phase.FINISHED) {
            pendingReappear = false
            loserWizard.reappear()
        }

        // palcos das cartas: mesmas posições e tamanhos de antes
        val ss = l.stripScale
        playerWizard.setStage(l.width * 0.27f, cardsTop() - 18f * l.u, ss * 1.35f)
        botWizard.setStage(l.width * 0.75f, l.wizardFeetY + 40f * ss, ss * 1.2f)

        // quem está caindo acompanha o topo da própria torre (a câmera pode se mover)
        if (playerWizard.isRecovering) { topScreen(player, pts); playerWizard.updateLanding(pts[0], pts[1]) }
        if (botWizard.isRecovering) { topScreen(bot, pts); botWizard.updateLanding(pts[0], pts[1]) }

        // olhares: alternam entre o rival e o próprio bloco
        lookSwapT -= dt
        if (lookSwapT <= 0f) {
            lookAtRival = !lookAtRival
            lookSwapT = if (lookAtRival) 1.5f + Random.nextFloat() * 2f else 2.5f + Random.nextFloat() * 3f
        }
        aim(playerWizard, botWizard, player, 0)
        aim(botWizard, playerWizard, bot, 1)
    }

    /** Pés do mago do lado [side]: acima do trajeto do bloco da torre de [b]. */
    private fun feetOver(b: Builder, side: Int): Float {
        val top = b.tower.getTopBlock() ?: return layout.wizardFeetAbove(side, metrics?.baseY ?: 0f)
        return layout.wizardFeetAbove(side, top.y)
    }

    private fun aim(me: Wizard, rival: Wizard, b: Builder, side: Int) {
        val mv = b.moving
        if (lookAtRival || mv == null || phase != Phase.PLAYING) {
            me.setLookTarget(rival.x, rival.y - 240f * rival.scale)
        } else {
            me.setLookTarget(layout.worldToScreenX(side, mv.ax + mv.width * 0.3f), layout.worldToScreenY(side, mv.ay))
        }
    }

    /** Topo do painel de cartas do jogador (tela). */
    fun cardsTop(): Float = layout.panelTop + (layout.areaBottom - layout.panelTop) * 0.22f


    companion object {
        const val COUNTDOWN_SECONDS = 2.6f
        /** Segurança: se a sequência de volta não terminar nesse tempo, o jogo segue mesmo assim. */
        const val RECOVERY_TIMEOUT = 4.5f
        /** Segurança: a finalização nunca passa disso (o resultado aparece de qualquer jeito). */
        const val FINALE_TIMEOUT = 6.5f
        /** Escala do mago sob o Pequeno Feiticeiro. */
        const val TINY_WIZARD = 0.62f
        /** Paleta do rival: magenta/coral, para as torres nunca se confundirem. */
        val RIVAL_COLORS = listOf(
            0xFFE0457B.toInt(), 0xFFFF7A59.toInt(), 0xFFB23A9A.toInt(), 0xFFFF9EC4.toInt(), 0xFF7E3FD0.toInt()
        )
    }
}
