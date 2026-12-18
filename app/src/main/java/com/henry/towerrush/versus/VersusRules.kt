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

/**
 * Intensidade de uma maldição (balanceamento): define a raridade nas ofertas e quantas podem
 * pesar sobre o mesmo rival ao mesmo tempo (ver [VersusRules.curseOffer]).
 */
enum class CurseTier(val label: String, val pips: Int, val weight: Float) {
    LIGHT("Leve", 1, 1f),
    MEDIUM("Média", 2, 0.8f),
    STRONG("Forte", 3, 0.45f)
}

/**
 * Maldições ofensivas do modo 1v1. Todas mudam a jogabilidade do rival de verdade (nenhuma é
 * só visual) e todas têm fim: por tempo ou por número de blocos.
 */
enum class VersusCurse(val title: String, val description: String, val icon: String, val color: Int, val tier: CurseTier) {
    /** Clássico "Bloco Encolhido": usa [com.henry.towerrush.powerups.CurseRules.shrunkWidth]. */
    SHRINK("Encolhimento", "Os próximos 3 blocos do rival chegam 25% menores", "🔻", 0xFFFF4FC8.toInt(), CurseTier.STRONG),
    /** Clássico "Velocidade Turbinada", com duração definida. */
    TURBO("Turbo Caótico", "O bloco do rival fica 40% mais rápido por 7 s", "⚡", 0xFFFFC23D.toInt(), CurseTier.MEDIUM),
    /** Clássico "Direção Invertida", repetida em intervalos irregulares. */
    WOBBLE("Instabilidade", "O bloco do rival muda de direção sozinho por 7 s", "🌀", 0xFF3DE7FF.toInt(), CurseTier.MEDIUM),
    /** Neblina: esconde parte da torre (nunca o bloco em movimento nem o topo por completo). */
    FOG("Neblina Mágica", "Uma névoa cobre a área de construção do rival por 6 s", "🌫️", 0xFFB17EFF.toInt(), CurseTier.LIGHT),
    /** Os blocos "despencam" pelo meio do trajeto: lentos nas pontas, rápidos sobre a torre. */
    HEAVY("Gravidade Pesada", "Blocos pesados: despencam rápido sobre a torre por 7 s", "⚓", 0xFF9A8CFF.toInt(), CurseTier.MEDIUM),
    /** O primeiro toque em cada bloco só faz ele virar; o segundo encaixa. */
    INVERT("Controles Invertidos", "Por 4 s, o 1º toque vira o bloco; só o 2º encaixa", "🔄", 0xFFFF7A3D.toInt(), CurseTier.LIGHT),
    /** O bloco desliza um pouco depois do toque, na direção em que vinha. */
    SLIPPERY("Blocos Escorregadios", "Por 7 s, o bloco desliza um pouco depois do toque", "⛸️", 0xFF8FF3FF.toInt(), CurseTier.MEDIUM),
    /** Vento constante: o bloco acelera a favor, freia contra e é empurrado ao encaixar. */
    WIND("Vento Forte", "Uma rajada contínua empurra o bloco do rival por 7 s", "🌬️", 0xFFB8F5C8.toInt(), CurseTier.LIGHT),
    /** O mago rival encolhe e o bloco pulsa de tamanho; vale a largura do momento do toque. */
    TINY("Pequeno Feiticeiro", "Por 6 s, o bloco do rival encolhe e cresce sem parar", "🐜", 0xFFFFE27A.toInt(), CurseTier.MEDIUM),
    /** Sem encaixe "perfeito" automático e um leve desvio na hora do toque. */
    SHADOW("Sombra Mágica", "Por 6 s, a sombra tira a precisão do rival (sem perfeitos)", "🌑", 0xFF8A5CC8.toInt(), CurseTier.MEDIUM),
    /** Rajadas fortes e imprevisíveis (com raios) mexem na velocidade do bloco. */
    STORM("Tempestade", "Por 6 s, rajadas de vento sacodem o bloco do rival", "⛈️", 0xFF5C8BFF.toInt(), CurseTier.STRONG)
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
    const val HEAVY_SECONDS = 7f
    const val INVERT_SECONDS = 4f
    const val SLIPPERY_SECONDS = 7f
    const val WIND_SECONDS = 7f
    const val TINY_SECONDS = 6f
    const val SHADOW_SECONDS = 6f
    const val STORM_SECONDS = 6f
    /** Depois que uma maldição acaba, ela fica fora das ofertas contra o mesmo rival por este tempo. */
    const val CURSE_COOLDOWN = 10f
    /** Duração de uma maldição forte lançada sobre quem já sofre outra forte. */
    const val STRONG_STACK_FACTOR = 0.6f
    /** Limites do multiplicador de velocidade somando todas as maldições (nunca injogável). */
    const val CURSE_SPEED_MIN = 0.45f
    const val CURSE_SPEED_MAX = 1.9f
    /** Tempo para o jogador escolher uma carta (depois, o mago escolhe sozinho). */
    const val CHOICE_SECONDS = 7f
    const val WIN_REWARD = 15

    /** Duração (s) de cada maldição por tempo; 0 = maldição por número de blocos. */
    fun curseSeconds(c: VersusCurse): Float = when (c) {
        VersusCurse.SHRINK -> 0f
        VersusCurse.TURBO -> TURBO_SECONDS
        VersusCurse.WOBBLE -> WOBBLE_SECONDS
        VersusCurse.FOG -> FOG_SECONDS
        VersusCurse.HEAVY -> HEAVY_SECONDS
        VersusCurse.INVERT -> INVERT_SECONDS
        VersusCurse.SLIPPERY -> SLIPPERY_SECONDS
        VersusCurse.WIND -> WIND_SECONDS
        VersusCurse.TINY -> TINY_SECONDS
        VersusCurse.SHADOW -> SHADOW_SECONDS
        VersusCurse.STORM -> STORM_SECONDS
    }

    /** Poderes que fazem sentido numa disputa (sem moedas/pontos, sem blocos maiores que o topo). */
    val POWER_POOL = listOf(
        PowerUpType.SECOND_CHANCE, PowerUpType.FREEZE, PowerUpType.AUTO_PERFECT, PowerUpType.EXTRA_LIFE
    )

    /** 1ª aparição = poderes; 2ª = maldições; depois alterna. */
    fun eventKind(appearance: Int): EventKind =
        if (appearance % 2 == 0) EventKind.CURSE else EventKind.POWER_UP

    fun shouldSummon(placedBlocks: Int): Boolean = placedBlocks > 0 && placedBlocks % EVENT_EVERY == 0

    /**
     * Três maldições diferentes, sorteadas pela raridade de cada intensidade ([CurseTier.weight]).
     *
     * Balanceamento:
     * - [excluded]: maldições já ativas no rival ou em recarga contra ele ficam de fora
     *   (se sobrarem menos de 3, elas voltam ao sorteio para a oferta nunca ficar vazia);
     * - no máximo UMA maldição forte por oferta;
     * - [strongBlocked]: o rival já sofre uma maldição forte → nenhuma forte é oferecida.
     */
    fun curseOffer(
        rng: Random = Random,
        excluded: Set<VersusCurse> = emptySet(),
        strongBlocked: Boolean = false
    ): List<VersusCurse> {
        val all = VersusCurse.values().toList()
        var pool = all.filter { it !in excluded && !(strongBlocked && it.tier == CurseTier.STRONG) }
        if (pool.size < 3) pool = all.filter { !(strongBlocked && it.tier == CurseTier.STRONG) }
        val bag = pool.toMutableList()
        val out = ArrayList<VersusCurse>(3)
        while (out.size < 3 && bag.isNotEmpty()) {
            val total = bag.sumOf { it.tier.weight.toDouble() }.toFloat()
            var r = rng.nextFloat() * total
            var pick = bag.last()
            for (c in bag) {
                r -= c.tier.weight
                if (r <= 0f) { pick = c; break }
            }
            out.add(pick)
            bag.remove(pick)
            if (pick.tier == CurseTier.STRONG) bag.removeAll { it.tier == CurseTier.STRONG }
        }
        return out
    }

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
            // gravidade: pune quem já está rápido (o meio do trajeto fica ainda mais veloz)
            VersusCurse.HEAVY -> 0.5f + 0.5f * r.speedRatio.coerceIn(1f, 2f)
            // inversão é curta: mais útil contra quem está numa sequência
            VersusCurse.INVERT -> 0.5f + 0.18f * r.perfectStreak.coerceAtMost(4)
            // escorregadio pesa mais com torre estreita (pouca margem para o deslize)
            VersusCurse.SLIPPERY -> 0.5f + 0.8f * (1f - r.widthRatio)
            VersusCurse.WIND -> 0.55f + 0.3f * (1f - r.widthRatio)
            // pulsar a largura dói mais com torre larga (a largura do toque vira a nova torre)
            VersusCurse.TINY -> 0.4f + 0.8f * r.widthRatio
            // sombra tira os perfeitos: forte contra quem acerta muito
            VersusCurse.SHADOW -> 0.6f + 0.3f * r.perfectStreak.coerceAtMost(4)
            VersusCurse.STORM -> 0.8f + 0.4f * r.speedRatio.coerceIn(1f, 2f) - 0.4f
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
