package com.henry.towerrush.versus

import com.henry.towerrush.powerups.PowerUpType
import kotlin.random.Random

/** Nível do bot. Todos os valores são "humanos": o bot nunca lê o futuro nem ignora a física. */
enum class Difficulty(
    val label: String,
    val icon: String,
    val blurb: String,
    /** Desvio-padrão da mira (unidades de referência; o bloco inicial tem 300). */
    val aimSigma: Float,
    /** Atraso entre "decidir" e "tocar" (quadros a 60 fps) e quanto ele compensa esse atraso (0..1). */
    val latencyFrames: Int,
    val anticipation: Float,
    /** Pausa mínima (s) depois que um bloco aparece, antes de tentar encaixar. */
    val waitMin: Float,
    val waitMax: Float,
    /** Tempo (s) que o mago do bot "pensa" antes de escolher uma carta. */
    val thinkMin: Float,
    val thinkMax: Float,
    /** 0 = escolhas aleatórias, 1 = sempre a melhor escolha estratégica. */
    val strategy: Float
) {
    EASY("Fácil", "🌱", "Mago aprendiz: lento e distraído", 38f, 10, 0.70f, 0.75f, 1.6f, 2.2f, 3.2f, 0f),
    NORMAL("Normal", "⚔️", "Rival equilibrado", 21f, 6, 0.85f, 0.45f, 1.0f, 1.5f, 2.4f, 0.55f),
    HARD("Difícil", "🔥", "Arquimago: rápido e preciso", 11f, 3, 0.96f, 0.22f, 0.55f, 0.9f, 1.5f, 1f)
}

/** Maldições ofensivas do modo 1v1 (adaptadas das maldições do modo clássico). */
enum class VersusCurse(val title: String, val description: String, val icon: String, val color: Int) {
    /** Clássico "Bloco Encolhido": usa [com.henry.towerrush.powerups.CurseRules.shrunkWidth]. */
    SHRINK("Encolhimento", "Os próximos 3 blocos do rival chegam 25% menores", "🔻", 0xFFFF4FC8.toInt()),
    /** Clássico "Velocidade Turbinada", com duração definida. */
    TURBO("Turbo Caótico", "O bloco do rival fica 40% mais rápido por 7 s", "⚡", 0xFFFFC23D.toInt()),
    /** Clássico "Direção Invertida", repetida em intervalos irregulares. */
    WOBBLE("Instabilidade", "O bloco do rival muda de direção sozinho por 7 s", "🌀", 0xFF3DE7FF.toInt()),
    /** Novo: só visual, nunca esconde o bloco em movimento nem o topo da torre. */
    FOG("Névoa Confusa", "Uma névoa mágica cobre a torre do rival por 6 s", "🌫️", 0xFFB17EFF.toInt())
}

enum class EventKind { POWER_UP, CURSE }

/** O que o bot consegue "ver" do adversário para escolher uma maldição (só informação pública). */
class RivalView(
    val hearts: Int,
    /** Largura do topo / largura inicial (0..1). */
    val widthRatio: Float,
    /** Velocidade atual / velocidade inicial. */
    val speedRatio: Float,
    /** Sequência atual de encaixes perfeitos. */
    val perfectStreak: Int,
    val activeCurses: Set<VersusCurse>
)

object VersusRules {
    const val HEARTS = 3
    /** O mago de cada participante aparece a cada N blocos encaixados. */
    const val EVENT_EVERY = 6
    const val SHRINK_BLOCKS = 3
    const val TURBO_SECONDS = 7f
    const val TURBO_FACTOR = 1.4f
    const val WOBBLE_SECONDS = 7f
    const val FOG_SECONDS = 6f
    /** Tempo para o jogador escolher uma carta (depois, o mago escolhe sozinho). */
    const val CHOICE_SECONDS = 7f
    const val WIN_REWARD = 15

    /** Poderes que fazem sentido numa disputa (sem moedas/pontos, sem blocos maiores que o topo). */
    val POWER_POOL = listOf(
        PowerUpType.SECOND_CHANCE, PowerUpType.FREEZE, PowerUpType.AUTO_PERFECT, PowerUpType.EXTRA_LIFE
    )

    /** 1ª aparição = poderes; 2ª = maldições; depois alterna. */
    fun eventKind(appearance: Int): EventKind =
        if (appearance % 2 == 0) EventKind.CURSE else EventKind.POWER_UP

    fun shouldSummon(placedBlocks: Int): Boolean = placedBlocks > 0 && placedBlocks % EVENT_EVERY == 0

    fun curseOffer(rng: Random = Random): List<VersusCurse> = VersusCurse.values().toList().shuffled(rng).take(3)

    fun powerOffer(rng: Random = Random): List<PowerUpType> = POWER_POOL.shuffled(rng).take(3)

    /** Valor estratégico de cada maldição contra o estado atual do rival. */
    fun curseScore(c: VersusCurse, r: RivalView): Float {
        if (c in r.activeCurses) return 0.05f
        return when (c) {
            // encolher só vale a pena com torre ainda larga
            VersusCurse.SHRINK -> 0.3f + 1.2f * r.widthRatio
            // turbo pesa mais quando o rival ainda está lento
            VersusCurse.TURBO -> 0.4f + 0.9f * (1f / r.speedRatio.coerceAtLeast(0.5f))
            // instabilidade é forte contra quem está acertando muito
            VersusCurse.WOBBLE -> 0.7f + 0.25f * r.perfectStreak.coerceAtMost(4)
            // névoa incomoda mais quando o rival está numa boa sequência
            VersusCurse.FOG -> 0.6f + 0.2f * r.perfectStreak.coerceAtMost(4) + (if (r.hearts == 1) 0.4f else 0f)
        }
    }

    fun botPickCurse(offer: List<VersusCurse>, d: Difficulty, rival: RivalView, rng: Random = Random): Int {
        if (offer.isEmpty()) return 0
        if (rng.nextFloat() >= d.strategy) return rng.nextInt(offer.size)
        return offer.indices.maxByOrNull { curseScore(offer[it], rival) } ?: 0
    }

    fun powerScore(p: PowerUpType, hearts: Int, widthRatio: Float): Float = when (p) {
        PowerUpType.EXTRA_LIFE, PowerUpType.SECOND_CHANCE -> 0.6f + (HEARTS - hearts) * 0.6f
        PowerUpType.AUTO_PERFECT -> 0.5f + (1f - widthRatio) * 1.2f
        PowerUpType.FREEZE -> 0.8f
        else -> 0.1f
    }

    fun botPickPower(offer: List<PowerUpType>, d: Difficulty, hearts: Int, widthRatio: Float, rng: Random = Random): Int {
        if (offer.isEmpty()) return 0
        if (rng.nextFloat() >= d.strategy) return rng.nextInt(offer.size)
        return offer.indices.maxByOrNull { powerScore(offer[it], hearts, widthRatio) } ?: 0
    }

    /** Quem está vencendo: mais chances; empate → torre mais alta. -1 = A, 1 = B, 0 = empate. */
    fun leader(heartsA: Int, heightA: Int, heartsB: Int, heightB: Int): Int = when {
        heartsA != heartsB -> if (heartsA > heartsB) -1 else 1
        heightA != heightB -> if (heightA > heightB) -1 else 1
        else -> 0
    }
}
