package com.henry.towerrush.data

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

data class Competitor(
    val name: String,
    var score: Int,
    val isPlayer: Boolean
)

class BotRankingManager(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("bot_ranking_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_LAST_DATE = "last_date"
        private const val KEY_DAILY_BEST_SCORE = "daily_best_score"
        private const val KEY_PROTECTION_COUNT = "protection_count"
        private const val KEY_LAST_MATCH_ID = "last_match_id"
    }

    private val botTemplates = listOf(
        Pair("CyberMaster", 1.05f),
        Pair("TowerLegend", 0.95f),
        Pair("DeepStack", 0.85f),
        Pair("PixelKing", 0.75f),
        Pair("ShadowKnight", 0.65f),
        Pair("QuickStack", 0.55f)
    )

    var protectionMatchesRemaining: Int
        get() = prefs.getInt(KEY_PROTECTION_COUNT, 0)
        set(value) = prefs.edit().putInt(KEY_PROTECTION_COUNT, max(0, value)).apply()

    private var lastMatchId: Long
        get() = prefs.getLong(KEY_LAST_MATCH_ID, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_MATCH_ID, value).apply()

    private fun getCurrentDateString(): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }

    fun checkDailyReset() {
        val today = getCurrentDateString()
        val lastDate = prefs.getString(KEY_LAST_DATE, "") ?: ""
        if (today != lastDate) {
            prefs.edit()
                .putString(KEY_LAST_DATE, today)
                .putInt(KEY_DAILY_BEST_SCORE, 0)
                .apply()
            protectionMatchesRemaining = 0
        }
    }

    var dailyBestScore: Int
        get() {
            checkDailyReset()
            return prefs.getInt(KEY_DAILY_BEST_SCORE, 0)
        }
        set(value) {
            checkDailyReset()
            val currentBest = prefs.getInt(KEY_DAILY_BEST_SCORE, 0)
            if (value > currentBest) {
                prefs.edit().putInt(KEY_DAILY_BEST_SCORE, value).apply()
            }
        }

    fun recordMatch(playerScore: Int, matchId: Long) {
        if (matchId == lastMatchId || matchId == 0L) return
        lastMatchId = matchId

        checkDailyReset()

        // Atualiza apenas se a pontuação da partida for maior que o melhor resultado de hoje
        if (playerScore > dailyBestScore) {
            dailyBestScore = playerScore
        }

        val competitors = getCompetitors()
        if (competitors.first().isPlayer) {
            protectionMatchesRemaining = 3
        } else {
            if (protectionMatchesRemaining > 0) {
                protectionMatchesRemaining--
            }
        }
    }

    fun getCompetitors(playerHighScoreHint: Int = 0): List<Competitor> {
        checkDailyReset()

        // Utiliza ESTRITAMENTE o melhor resultado do dia do jogador
        val playerBestToday = dailyBestScore
        val baseForBots = if (playerBestToday > 0) playerBestToday else 45
        val list = mutableListOf<Competitor>()

        botTemplates.forEachIndexed { index, template ->
            val variance = 0.9f + (index * 0.025f)
            val botScore = (baseForBots * template.second * variance).toInt().coerceAtLeast(20)
            list.add(Competitor(template.first, botScore, false))
        }

        list.add(Competitor("Você", playerBestToday, true))

        list.sortByDescending { it.score }

        if (protectionMatchesRemaining > 0) {
            val playerIndex = list.indexOfFirst { it.isPlayer }
            if (playerIndex > 0) {
                val firstBot = list[0]
                val playerScore = list.find { it.isPlayer }!!.score
                firstBot.score = max(10, playerScore - (4..12).random())
                list.sortByDescending { it.score }
            }
        }

        return list
    }
}
