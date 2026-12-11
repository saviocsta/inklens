package com.saviocsta.inklens.service

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.saviocsta.inklens.MainActivity
import com.saviocsta.inklens.data.PreferencesRepository

/**
 * Atalho rápido nas Configurações Rápidas (Quick Settings) para ligar/desligar
 * a bolha flutuante do InkLens de qualquer aplicativo.
 */
class InkLensTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        val prefsRepo = PreferencesRepository.getInstance(this)
        val serviceConnected = InkLensAccessibilityService.isConnected.value

        if (!serviceConnected) {
            // Se o serviço de acessibilidade ainda não foi ativado, abre o app para orientar o usuário
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pending = PendingIntent.getActivity(
                    this,
                    1001,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pending)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
            return
        }

        val nextEnabled = !prefsRepo.current.floatingEnabled
        prefsRepo.update { it.copy(floatingEnabled = nextEnabled) }
        updateTileState()
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        val prefs = PreferencesRepository.getInstance(this).current
        val connected = InkLensAccessibilityService.isConnected.value

        tile.state = when {
            !connected -> Tile.STATE_INACTIVE
            prefs.floatingEnabled -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.label = "InkLens"
        tile.subtitle = when {
            !connected -> "Ativar serviço"
            prefs.floatingEnabled -> "${prefs.sourceLanguage.shortLabel} → PT"
            else -> "Desligado"
        }
        tile.updateTile()
    }

    companion object {
        fun requestSync(context: Context) {
            runCatching {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, InkLensTileService::class.java)
                )
            }
        }
    }
}
