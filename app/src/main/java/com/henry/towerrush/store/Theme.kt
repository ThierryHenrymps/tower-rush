package com.henry.towerrush.store

import android.graphics.Color
import com.henry.towerrush.cosmetics.CosmeticCatalog
import com.henry.towerrush.cosmetics.CosmeticType
import com.henry.towerrush.cosmetics.CosmeticsManager
import com.henry.towerrush.data.GamePreferences

data class Theme(
    val id: String,
    val name: String,
    val price: Int,
    val colors: List<Int>
)

class StoreManager(private val prefs: GamePreferences, private val cosmetics: CosmeticsManager) {
    val themes = listOf(
        Theme("aurora", "Aurora", 0, listOf(
            Color.parseColor("#B7A6F6"), Color.parseColor("#A4B2FA"),
            Color.parseColor("#9AC6F7"), Color.parseColor("#C6A8F2"),
            Color.parseColor("#E3A9E6"), Color.parseColor("#F2A9CF")
        )),
        Theme("candy", "Candy", 0, listOf(
            Color.parseColor("#FF6B6B"), Color.parseColor("#4ECDC4"),
            Color.parseColor("#FFE66D"), Color.parseColor("#FF8E72")
        )),
        Theme("ocean", "Ocean", 300, listOf(
            Color.parseColor("#0077B6"), Color.parseColor("#00B4D8"),
            Color.parseColor("#90E0EF"), Color.parseColor("#03045E")
        )),
        Theme("sunset", "Sunset", 750, listOf(
            Color.parseColor("#F72585"), Color.parseColor("#7209B7"),
            Color.parseColor("#3A0CA3"), Color.parseColor("#4361EE")
        )),
        Theme("aquatic", "Aquático", 1200, listOf(
            Color.parseColor("#79C8F5"), Color.parseColor("#3FA2E5"),
            Color.parseColor("#1E75C4"), Color.parseColor("#0F4C8A")
        )),
        Theme("galaxy", "Galaxy", 1500, listOf(
            Color.parseColor("#240046"), Color.parseColor("#5A189A"),
            Color.parseColor("#9D4EDD"), Color.parseColor("#E0AAFF")
        )),
        Theme("neon", "Neon", 3000, listOf(
            Color.parseColor("#39FF14"), Color.parseColor("#FF073A"),
            Color.parseColor("#0FF0FC"), Color.parseColor("#CCFF00")
        )),
        Theme("rainbow", "Rainbow", 6000, listOf(
            Color.parseColor("#FF0000"), Color.parseColor("#FF7F00"),
            Color.parseColor("#FFFF00"), Color.parseColor("#00FF00"),
            Color.parseColor("#0000FF"), Color.parseColor("#8B00FF")
        ))
    )

    /** Item premium correspondente (temas pagos com dinheiro real), ou null para temas comuns. */
    fun premiumItem(theme: Theme) = CosmeticCatalog.find(theme.id, CosmeticType.BLOCK_THEME)

    fun isPremium(theme: Theme): Boolean = premiumItem(theme) != null

    /** Tema premium liberado só pela flag de teste (para a loja sinalizar isso). */
    fun isPreviewOnly(theme: Theme): Boolean = premiumItem(theme)?.let { cosmetics.isPreviewOnly(it) } ?: false

    fun priceLabel(theme: Theme): String? = premiumItem(theme)?.let { cosmetics.priceLabel(it) }

    /** Tema equipado; se for premium e não estiver mais liberado, volta ao padrão. */
    fun getCurrentTheme(): Theme {
        val t = themes.find { it.id == prefs.selectedThemeId } ?: themes.first()
        return if (isUnlocked(t)) t else themes.first()
    }

    val coins: Int get() = prefs.coins

    fun isUnlocked(theme: Theme): Boolean {
        premiumItem(theme)?.let { return cosmetics.isUnlocked(it) }
        return theme.price == 0 || prefs.getUnlockedThemes().contains(theme.id)
    }

    /** Temas premium nunca são comprados com moedas. */
    fun canPurchase(theme: Theme): Boolean {
        if (isPremium(theme)) return false
        return prefs.coins >= theme.price
    }

    /** Equipa (temas liberados) ou compra com moedas. Premium bloqueado: false, sem cobrança. */
    fun purchaseAndEquip(theme: Theme): Boolean {
        if (isPremium(theme)) {
            if (!isUnlocked(theme)) return false
            prefs.selectedThemeId = theme.id
            return true
        }
        val unlocked = prefs.getUnlockedThemes()
        if (unlocked.contains(theme.id) || theme.price == 0) {
            prefs.selectedThemeId = theme.id
            return true
        }
        if (canPurchase(theme)) {
            prefs.coins -= theme.price
            prefs.unlockTheme(theme.id)
            prefs.selectedThemeId = theme.id
            return true
        }
        return false
    }
}
