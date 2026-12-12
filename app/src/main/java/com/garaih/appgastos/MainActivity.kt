package com.garaih.appgastos

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.content.IntentCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.garaih.appgastos.captura.Cartera
import com.garaih.appgastos.ui.AppGastos
import com.garaih.appgastos.ui.theme.AppGastosTheme

class MainActivity : ComponentActivity() {

    private var permisoConcedido by mutableStateOf(false)
    private var carteraInstalada by mutableStateOf(false)
    /** Fichero de movimientos compartido con la app (o abierto con ella). */
    private var ficheroCompartido by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) recibirFichero(intent)
        setContent {
            AppGastosTheme {
                AppGastos(
                    permisoConcedido = permisoConcedido,
                    carteraInstalada = carteraInstalada,
                    ficheroCompartido = ficheroCompartido,
                    onFicheroUsado = { ficheroCompartido = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        recibirFichero(intent)
    }

    private fun recibirFichero(intent: Intent?) {
        val uri = when (intent?.action) {
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            Intent.ACTION_VIEW -> intent.data
            else -> null
        }
        if (uri != null) ficheroCompartido = uri
    }

    override fun onResume() {
        super.onResume()
        // Se recalcula al volver de Ajustes.
        permisoConcedido = Cartera.permisoConcedido(this)
        carteraInstalada = Cartera.estaInstalada(this)
    }
}
