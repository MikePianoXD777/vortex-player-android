package com.vortexine.player.interfaz

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels

class MainActivity : ComponentActivity() {
    private val vm: VistaModelo by viewModels()

    private val permisos = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.recargar() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        // Para ver tu música: Android 13+ pide «audio»; antes, «almacenamiento» (y hasta Android 9, escribir).
        permisos.launch(when {
            Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
            Build.VERSION.SDK_INT >= 29 -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        })
        setContent { TemaVortex { App(vm) } }
        probarWrapped(intent)
        com.vortexine.player.segundo.Trabajo.programar(this)
        com.vortexine.player.segundo.Trabajo.ahora(this)
        com.vortexine.player.reproductor.Despertador.programar(this)   // 1.5: por si se perdió la alarma
    }

    /** Solo en la versión de depuración: `--ez wrapped_prueba true` fuerza «Tu 2026» con datos de ejemplo (para sacar capturas). */
    private fun probarWrapped(i: android.content.Intent?) {
        val depurable = applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
        if (depurable && i?.hasExtra("wrapped_prueba") == true) vm.modoPruebaWrapped(abrir = i.getBooleanExtra("wrapped_prueba", false))
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        probarWrapped(intent)
    }

    override fun onDestroy() {
        if (isFinishing) vm.cerrarRemoto()   // 8: al cerrar la app se desconecta de la PC
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        visible = true
        vm.revisarOtroAparato()   // 1.5: ¿sonaba algo en la PC?
        if (puedeRedLocal(this)) vm.remoto.buscarUnaVez()   // 8: ¿hay PCs a la vista? (con permiso de red local)
    }

    override fun onPause() {
        visible = false
        super.onPause()
    }

    companion object {
        /** Para saber si se puede abrir la ventana de «¿Actualizar?» o hay que avisar con una notificación. */
        @Volatile var visible = false
    }
}
