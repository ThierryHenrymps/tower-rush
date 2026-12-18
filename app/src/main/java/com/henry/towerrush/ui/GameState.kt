package com.henry.towerrush.ui

enum class GameState {
    START,
    PLAYING,
    PAUSED,
    WIZARD_SELECTION,
    STORE,
    BOT_RANKING,
    WIZARD_SKIN,
    SETTINGS,
    NEW_RECORD,
    GAME_OVER,
    /** Modo 1v1: escolha de dificuldade. */
    VERSUS_SETUP,
    /** Modo 1v1: escolha da arena (mapa). */
    VERSUS_MAP,
    /** Modo 1v1: partida (e tela de resultado) contra o bot. */
    VERSUS,
    /** Passe de Batalha (gratuito): trilha, missões diárias e resgate de magos. */
    BATTLE_PASS
}
