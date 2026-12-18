package com.henry.towerrush.game

import android.app.Activity
import android.graphics.Color
import android.os.Build
import android.media.AudioManager
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager

class MainActivity : Activity() {

    private lateinit var gameView: GameView

    @Suppress("DEPRECATION") // APIs de janela ainda necessárias no Android 11–14
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Desenha em tela cheia (edge-to-edge): o SurfaceView cobre também a área do notch /
        // câmera e das barras do sistema. Antes, a janela aplicava o recuo do recorte da tela
        // e essa faixa aparecia como uma barra vazia (fundo da janela) no topo.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }

        gameView = GameView(this)
        // as teclas de volume controlam o volume de mídia (o canal do jogo), mesmo entre um som e outro
        volumeControlStream = AudioManager.STREAM_MUSIC
        setContentView(gameView)
        hideSystemUI()
    }

    override fun onResume() {
        super.onResume()
        gameView.onAppResumed()
    }

    override fun onDestroy() {
        gameView.onAppDestroyed()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // após anúncios/diálogos as barras podem voltar: esconde de novo
        if (hasFocus) hideSystemUI()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (gameView.handleBackPress()) {
            // handled
        } else {
            super.onBackPressed()
        }
    }

    private fun hideSystemUI() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            or View.SYSTEM_UI_FLAG_FULLSCREEN
                            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    )
        }
    }
}
