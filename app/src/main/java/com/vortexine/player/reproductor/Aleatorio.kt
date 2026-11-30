package com.vortexine.player.reproductor

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import com.vortexine.player.VortexApp
import com.vortexine.player.motor.Cancion
import com.vortexine.player.motor.YtMusic
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

/** 4: el aleatorio tiene tres estados: apagado → aleatorio → inteligente (con chispa) → apagado. */
enum class ModoAleatorio(val clave: String) {
    NO("no"), SI("si"), INTELIGENTE("inteligente");

    /** El que sigue al tocar el botón. */
    fun siguiente() = when (this) { NO -> SI; SI -> INTELIGENTE; INTELIGENTE -> NO }

    companion object {
        fun deClave(texto: String?) = entries.firstOrNull { it.clave == texto }
    }
}

/**
 * 4: el estado del aleatorio, lo que se guarda y la mezcla pura de «tuyas» y «recomendadas».
 * El estado viejo (un booleano `aleatorio`) se entiende: true = aleatorio normal, false = apagado.
 */
object Aleatorio {
    private const val LLAVE = "aleatorio_modo"

    /** El modo actual (para pintar el botón). Lo mueve [aplicar]. */
    private val _modo = MutableStateFlow(ModoAleatorio.NO)
    val modo: StateFlow<ModoAleatorio> = _modo

    /** Lo guardado (texto nuevo) o, si no hay, el booleano viejo. */
    fun modoDeGuardado(texto: String?, viejo: Boolean?): ModoAleatorio =
        ModoAleatorio.deClave(texto) ?: if (viejo == true) ModoAleatorio.SI else ModoAleatorio.NO

    private fun prefs(ctx: Context): SharedPreferences = ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE)

    /** Lee el modo guardado de `ajustes` (y, si `viejo` es el booleano de la sesión guardada, lo respeta). */
    fun leer(ctx: Context, viejo: Boolean? = null): ModoAleatorio =
        modoDeGuardado(runCatching { prefs(ctx).getString(LLAVE, null) }.getOrNull(), viejo)

    /** Al arrancar el servicio. */
    fun cargar(ctx: Context) { _modo.value = leer(ctx) }

    /**
     * Cambia el modo: lo guarda, mueve [modo] y prende o apaga el aleatorio del reproductor
     * (`jugador` puede ser el MediaController de la interfaz). Al salir de inteligente, las recomendadas que
     * faltan por sonar se quitan de la cola.
     */
    fun aplicar(ctx: Context, nuevo: ModoAleatorio, jugador: Player? = null) {
        val antes = _modo.value
        _modo.value = nuevo
        prefs(ctx).edit().putString(LLAVE, nuevo.clave).apply()
        jugador?.shuffleModeEnabled = nuevo != ModoAleatorio.NO
        if (antes == ModoAleatorio.INTELIGENTE && nuevo != ModoAleatorio.INTELIGENTE) escuchador?.quitarRecomendadas()
        if (nuevo == ModoAleatorio.INTELIGENTE) escuchador?.revisarYa()
    }

    /** El botón de aleatorio: pasa al siguiente estado (solo desde contextos que lo permiten, ver [permitidoEn]). */
    fun alternar(ctx: Context, jugador: Player? = null): ModoAleatorio =
        _modo.value.siguiente().also { aplicar(ctx, it, jugador) }

    /** «Solo al tocar desde una playlist, artista, álbum o “Tus me gusta”» (los `tipo` de [com.vortexine.player.motor.Recientes]). */
    fun permitidoEn(tipo: String) = tipo in setOf("playlist", "artista", "album", "megusta")

    @Volatile internal var escuchador: AleatorioInteligente? = null

    // --- la cola ---------------------------------------------------------------------------------------

    const val EXTRA_RECO = "reco"

    /** ¿Es una recomendada (✨)? Se marca en los extras del MediaItem. */
    fun esReco(item: MediaItem): Boolean = item.mediaMetadata.extras?.getBoolean(EXTRA_RECO, false) == true

    /** Una recomendada para la cola: suena sin bajarla, como la radio sin fin («ytradio://id»), marcada con `reco`. */
    fun itemReco(c: Cancion): MediaItem = MediaItem.Builder().setMediaId(Radio.uriDe(c.id)).setUri(Radio.uriDe(c.id))
        .setMediaMetadata(MediaMetadata.Builder().setTitle(c.titulo).setArtist(c.artistas).setAlbumTitle(c.album)
            .setArtworkUri(c.portada.takeIf { it.isNotEmpty() }?.let(Uri::parse)).setDurationMs(c.duracion * 1000L)
            .setExtras(Bundle().apply { putString("id", c.id); putBoolean(EXTRA_RECO, true) }).build()).build()

    // --- lógica pura (con pruebas) --------------------------------------------------------------------

    /** Un lugar de la cola: su índice en el reproductor y si es recomendada. */
    data class Hueco(val id: Int, val reco: Boolean)

    /**
     * Mete las `nuevas` (índices ya agregados al reproductor) entre lo que falta por sonar (`restante`, en orden)
     * para que haya 1 recomendada por cada `cada` tuyas. `tuyasSeguidas`: cuántas tuyas van desde la última
     * recomendada hasta la que suena ahora. Las que no caben (la cola es corta) van al final.
     */
    fun intercalar(restante: List<Hueco>, nuevas: List<Int>, tuyasSeguidas: Int, cada: Int = 3): List<Hueco> {
        val pendientes = ArrayDeque(nuevas)
        val salida = mutableListOf<Hueco>()
        var seguidas = tuyasSeguidas
        for (h in restante) {
            if (h.reco) { seguidas = 0; salida += h; continue }
            if (seguidas >= cada && pendientes.isNotEmpty()) { salida += Hueco(pendientes.removeFirst(), true); seguidas = 0 }
            salida += h
            seguidas++
        }
        while (pendientes.isNotEmpty()) salida += Hueco(pendientes.removeFirst(), true)
        return salida
    }

    /** ¿Hay que pedir más? Cuando quedan 2 recomendadas por sonar o menos. */
    fun faltanRecomendadas(porSonar: Int, umbral: Int = 2) = porSonar <= umbral

    /** Cuántas tuyas van seguidas hasta el lugar `aqui` del orden (contando la que suena), sin pasar de una recomendada. */
    fun tuyasHasta(orden: List<Hueco>, aqui: Int): Int {
        var n = 0
        var i = aqui
        while (i >= 0 && !orden[i].reco) { n++; i-- }
        return n
    }
}

/**
 * 4: el aleatorio inteligente en el servicio. Mientras el modo es «inteligente», cuando quedan 2 recomendadas por
 * sonar o menos, pide la radio de YouTube Music de lo que suena (sin lo que ya tienes bajado, por `clave()` de
 * título limpio) y las mete a la cola: 1 recomendada por cada 3 tuyas. Sin internet no hace nada (queda como
 * aleatorio normal) y lo vuelve a intentar un minuto después.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class AleatorioInteligente(private val ctx: Context, private val j: ExoPlayer) : Player.Listener {
    private val h = Handler(Looper.getMainLooper())
    private var pidiendo = false
    private var noAntes = 0L
    private var vuelta = 0

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_TIMELINE_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED))
            revisar()
    }

    /** Si se apaga el aleatorio por otro lado (notificación, otra pantalla), el modo vuelve a «no». */
    override fun onShuffleModeEnabledChanged(activado: Boolean) {
        if (!activado && Aleatorio.modo.value != ModoAleatorio.NO) Aleatorio.aplicar(ctx, ModoAleatorio.NO)
    }

    /** En el orden en que suenan (con aleatorio, el revuelto). */
    private fun orden(): List<Int> {
        val t = j.currentTimeline
        val salida = mutableListOf<Int>()
        var i = t.getFirstWindowIndex(j.shuffleModeEnabled)
        while (i != C.INDEX_UNSET) { salida += i; i = t.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, j.shuffleModeEnabled) }
        return salida
    }

    private fun huecos(orden: List<Int>) = orden.map { Aleatorio.Hueco(it, Aleatorio.esReco(j.getMediaItemAt(it))) }

    private fun semilla(i: Int): YtMusic.Semilla {
        val it = j.getMediaItemAt(i)
        val md = it.mediaMetadata
        return YtMusic.Semilla(md.extras?.getString("id") ?: Radio.idDe(it.mediaId).orEmpty(), md.title?.toString().orEmpty(), md.artist?.toString().orEmpty())
    }

    fun revisarYa() { h.post { noAntes = 0; revisar() } }

    fun revisar() {
        if (Aleatorio.modo.value != ModoAleatorio.INTELIGENTE || !j.shuffleModeEnabled || j.mediaItemCount == 0 || pidiendo) return
        if (System.currentTimeMillis() < noAntes) return
        val orden = huecos(orden())
        val aqui = orden.indexOfFirst { it.id == j.currentMediaItemIndex }.coerceAtLeast(0)
        val porSonar = orden.drop(aqui + 1).count { it.reco }
        if (!Aleatorio.faltanRecomendadas(porSonar)) return
        // Semillas: lo que suena y hasta dos tuyas de lo que sigue (la radio de cada una)
        val tuyas = (listOf(orden[aqui]) + orden.drop(aqui + 1)).filter { !it.reco }.take(3).map { semilla(it.id) }
        if (tuyas.isEmpty()) return
        val enCola = (0 until j.mediaItemCount).map(::semilla)
        pidiendo = true
        val v = ++vuelta
        val app = ctx.applicationContext as VortexApp
        app.alcance.launch {
            val r = runCatching {
                val tienes = app.biblioteca.pistas().map { YtMusic.Semilla(it.videoId, it.titulo, it.artista) } + enCola
                YtMusic.recomendar(tuyas, tienes, 8)
            }
            withContext(Dispatchers.Main) { fin(v, r.getOrNull().orEmpty(), r.isFailure) }
        }
    }

    private fun fin(v: Int, canciones: List<Cancion>, fallo: Boolean) {
        pidiendo = false
        if (v != vuelta) return
        if (fallo || canciones.isEmpty()) { noAntes = System.currentTimeMillis() + 60_000; return }   // sin internet: aleatorio normal
        if (Aleatorio.modo.value != ModoAleatorio.INTELIGENTE || !j.shuffleModeEnabled || j.mediaItemCount == 0) return
        val orden = huecos(orden())   // fresca: la cola pudo cambiar mientras se esperaba
        val aqui = orden.indexOfFirst { it.id == j.currentMediaItemIndex }.coerceAtLeast(0)
        val desde = j.mediaItemCount
        j.addMediaItems(canciones.map(Aleatorio::itemReco))
        val nuevas = (desde until j.mediaItemCount).toList()
        val mezcladas = Aleatorio.intercalar(orden.drop(aqui + 1), nuevas, Aleatorio.tuyasHasta(orden, aqui))
        val nuevoOrden = orden.take(aqui + 1).map { it.id } + mezcladas.map { it.id }
        j.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(nuevoOrden.toIntArray(), System.nanoTime()))
    }

    /** Al salir de inteligente: las recomendadas que faltan por sonar se van de la cola. */
    fun quitarRecomendadas() {
        h.post {
            vuelta++
            val actual = j.currentMediaItemIndex
            val sonaron = yaSonaron()
            for (i in (0 until j.mediaItemCount).reversed()) {
                if (i != actual && i !in sonaron && Aleatorio.esReco(j.getMediaItemAt(i))) j.removeMediaItem(i)
            }
        }
    }

    /** Los índices que ya sonaron (antes de la actual en el orden en que suenan). */
    private fun yaSonaron(): Set<Int> {
        val o = orden()
        return o.take(o.indexOf(j.currentMediaItemIndex).coerceAtLeast(0)).toSet()
    }
}
