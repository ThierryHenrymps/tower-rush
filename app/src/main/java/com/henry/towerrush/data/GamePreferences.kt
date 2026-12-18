package com.henry.towerrush.data

import android.content.Context
import android.content.SharedPreferences

class GamePreferences(context: Context) {
    /** Mesmo arquivo para moedas, coleção e Passe: um resgate grava tudo numa única escrita. */
    val raw: SharedPreferences get() = prefs
    private val prefs: SharedPreferences =
        context.getSharedPreferences("tower_rush_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_HIGH_SCORE = "high_score"
        const val KEY_COINS = "coins"
        private const val KEY_SELECTED_THEME = "selected_theme"
        private const val KEY_UNLOCKED_THEMES = "unlocked_themes"
        private const val KEY_COMPLETED_MATCHES = "completed_matches"
        private const val KEY_MUSIC_VOLUME = "music_volume"
        private const val KEY_WIZARD_COLOR = "wizard_color"
        private const val KEY_SFX_VOLUME = "sfx_volume"
        private const val KEY_SFX_ENABLED = "sfx_enabled"
        private const val KEY_VERSUS_DIFFICULTY = "versus_difficulty"
        private const val KEY_VERSUS_ARENA = "versus_arena"
        const val KEY_OWNED_COSMETICS = "owned_cosmetics"
        private const val KEY_EQUIPPED_CLOUD = "equipped_cloud"
        private const val KEY_EQUIPPED_AURA = "equipped_aura"
    }

    var highScore: Int
        get() = prefs.getInt(KEY_HIGH_SCORE, 0)
        set(value) {
            if (value > highScore) prefs.edit().putInt(KEY_HIGH_SCORE, value).apply()
        }

    var coins: Int
        get() = prefs.getInt(KEY_COINS, 0)
        set(value) = prefs.edit().putInt(KEY_COINS, value).apply()

    var selectedThemeId: String
        get() = prefs.getString(KEY_SELECTED_THEME, "aurora") ?: "aurora"
        set(value) = prefs.edit().putString(KEY_SELECTED_THEME, value).apply()

    var completedMatchesCount: Int
        get() = prefs.getInt(KEY_COMPLETED_MATCHES, 0)
        set(value) = prefs.edit().putInt(KEY_COMPLETED_MATCHES, value).apply()

    var musicVolume: Float
        get() = prefs.getFloat(KEY_MUSIC_VOLUME, 0.4f)
        set(value) = prefs.edit().putFloat(KEY_MUSIC_VOLUME, value.coerceIn(0f, 1f)).apply()

    /** Volume dos efeitos sonoros (blocos, mago, magia), independente da música. */
    var sfxVolume: Float
        get() = prefs.getFloat(KEY_SFX_VOLUME, 0.8f)
        set(value) = prefs.edit().putFloat(KEY_SFX_VOLUME, value.coerceIn(0f, 1f)).apply()

    var sfxEnabled: Boolean
        get() = prefs.getBoolean(KEY_SFX_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_SFX_ENABLED, value).apply()

    /** Última dificuldade escolhida no modo 1v1 (nome do enum). */
    var versusDifficulty: String
        get() = prefs.getString(KEY_VERSUS_DIFFICULTY, "NORMAL") ?: "NORMAL"
        set(value) = prefs.edit().putString(KEY_VERSUS_DIFFICULTY, value).apply()

    /** Última arena escolhida no modo 1v1 (id de [com.henry.towerrush.arena.Arena]). */
    var versusArena: String
        get() = prefs.getString(KEY_VERSUS_ARENA, "clouds") ?: "clouds"
        set(value) = prefs.edit().putString(KEY_VERSUS_ARENA, value).apply()

    var wizardColor: String
        get() = prefs.getString(KEY_WIZARD_COLOR, "red") ?: "red"
        set(value) = prefs.edit().putString(KEY_WIZARD_COLOR, value).apply()

    /** Nuvem equipada (id do CosmeticCatalog). */
    var equippedCloud: String
        get() = prefs.getString(KEY_EQUIPPED_CLOUD, "cloud_classic") ?: "cloud_classic"
        set(value) = prefs.edit().putString(KEY_EQUIPPED_CLOUD, value).apply()

    /** Efeito cosmético equipado (id do CosmeticCatalog, ou "" = nenhum). */
    var equippedAura: String
        get() = prefs.getString(KEY_EQUIPPED_AURA, "") ?: ""
        set(value) = prefs.edit().putString(KEY_EQUIPPED_AURA, value).apply()

    /** Cosméticos conquistados (passe, moedas, peças). Ids do CosmeticCatalog. */
    val ownedCosmetics: Set<String>
        get() = prefs.getStringSet(KEY_OWNED_COSMETICS, emptySet())!!.toSet()

    /**
     * Várias alterações numa ÚNICA gravação atômica (ex.: marcar um nível como resgatado e
     * somar as moedas): ou tudo é salvo, ou nada — sem recompensa duplicada ou perdida.
     */
    fun transaction(block: (SharedPreferences.Editor) -> Unit) {
        val ed = prefs.edit()
        block(ed)
        ed.apply()
    }

    fun getUnlockedThemes(): Set<String> {
        return prefs.getStringSet(KEY_UNLOCKED_THEMES, setOf("candy", "aurora")) ?: setOf("candy", "aurora")
    }

    fun unlockTheme(themeId: String) {
        val updated = getUnlockedThemes().toMutableSet()
        updated.add(themeId)
        prefs.edit().putStringSet(KEY_UNLOCKED_THEMES, updated).apply()
    }
}
