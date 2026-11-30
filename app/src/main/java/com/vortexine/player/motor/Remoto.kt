package com.vortexine.player.motor

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.vortexine.player.reproductor.ModoAleatorio
import com.vortexine.player.reproductor.Radio
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.UUID

/** 8: una canción de la cola de la PC (o de la que se le pasa). `portada`: URL https o vacía. */
data class ItemRemoto(val titulo: String, val artista: String, val videoId: String, val portada: String = "")

enum class RepetirRemoto(val clave: String) {
    NO("no"), TODO("todo"), UNA("una");
    companion object { fun deClave(t: String?) = entries.firstOrNull { it.clave == t } ?: NO }
}

/** 8.3: lo que la PC dice que está pasando (el `estado` que manda tras conectar y en cada cambio). */
data class EstadoRemoto(
    val titulo: String = "", val artista: String = "", val album: String = "", val videoId: String = "", val portada: String = "",
    val duracion: Double = 0.0, val posicion: Double = 0.0, val sonando: Boolean = false, val volumen: Int = 100,
    val aleatorio: ModoAleatorio = ModoAleatorio.NO, val repetir: RepetirRemoto = RepetirRemoto.NO,
    val cola: List<ItemRemoto> = emptyList(), val de: String = "",
    /** Cuándo llegó (ms del reloj del cel), para calcular por dónde va [posicionEn]. */
    val recibidoMs: Long = 0,
) {
    /** Por dónde va ahora mismo (la PC manda el estado cada 5 s: en medio, se calcula). */
    fun posicionEn(ahoraMs: Long): Double =
        if (sonando) (posicion + (ahoraMs - recibidoMs) / 1000.0).coerceIn(0.0, if (duracion > 0) duracion else Double.MAX_VALUE) else posicion

    companion object {
        fun deJson(o: JSONObject, recibidoMs: Long = System.currentTimeMillis()): EstadoRemoto {
            val c = o.optJSONArray("cola") ?: JSONArray()
            return EstadoRemoto(o.optString("titulo"), o.optString("artista"), o.optString("album"), o.optString("videoId"),
                o.optString("portada"), o.optDouble("duracion", 0.0), o.optDouble("posicion", 0.0), o.optBoolean("sonando", false),
                o.optInt("volumen", 100).coerceIn(0, 100), ModoAleatorio.deClave(o.optString("aleatorio")) ?: ModoAleatorio.NO,
                RepetirRemoto.deClave(o.optString("repetir")), (0 until c.length()).mapNotNull { i -> c.optJSONObject(i)?.let(::itemDeJson) },
                o.optString("de"), recibidoMs)
        }
        fun itemDeJson(o: JSONObject) = ItemRemoto(o.optString("titulo"), o.optString("artista"), o.optString("videoId"), o.optString("portada"))
    }
}

/** Una PC que contestó al «VORTEX-PLAYER?». `enlazada`: este cel ya tiene su token (no pide código). */
data class PcEncontrada(val id: String, val nombre: String, val host: String, val puerto: Int, val enlazada: Boolean = false)

/** 8.5: la respuesta a `traer`: la cola de la PC para tocarla aquí. */
data class Traido(val cola: List<ItemRemoto>, val indice: Int, val posicion: Double, val de: String)

/** Dónde se guardan el id de este cel y los tokens de cada PC. */
interface AlmacenRemoto {
    /** Un UUID que se crea una sola vez. */
    fun idCel(): String
    fun token(idPc: String): String?
    fun guardarToken(idPc: String, token: String, nombre: String)
    fun olvidar(idPc: String)
}

/** Para el teléfono: preferencias `remoto`. */
class AlmacenRemotoPrefs(ctx: Context) : AlmacenRemoto {
    private val p = ctx.applicationContext.getSharedPreferences("remoto", Context.MODE_PRIVATE)
    @Synchronized override fun idCel(): String = p.getString("id", null) ?: UUID.randomUUID().toString().also { p.edit().putString("id", it).apply() }
    private fun mapa() = runCatching { JSONObject(p.getString("tokens", "{}")) }.getOrDefault(JSONObject())
    @Synchronized override fun token(idPc: String) = mapa().optJSONObject(idPc)?.optString("token")?.takeIf { it.isNotEmpty() }
    @Synchronized override fun guardarToken(idPc: String, token: String, nombre: String) {
        p.edit().putString("tokens", mapa().put(idPc, JSONObject().put("token", token).put("nombre", nombre)).toString()).apply()
    }
    @Synchronized override fun olvidar(idPc: String) { p.edit().putString("tokens", mapa().apply { remove(idPc) }.toString()).apply() }
}

/** En memoria (para las pruebas). */
class AlmacenRemotoMemoria(private val id: String = UUID.randomUUID().toString()) : AlmacenRemoto {
    val tokens = java.util.concurrent.ConcurrentHashMap<String, String>()
    override fun idCel() = id
    override fun token(idPc: String) = tokens[idPc]
    override fun guardarToken(idPc: String, token: String, nombre: String) { tokens[idPc] = token }
    override fun olvidar(idPc: String) { tokens.remove(idPc) }
}

/**
 * 8: el control remoto PC ↔ cel, lado del cel. Todo por la red local con `java.net` (nada pasa por internet):
 *  - descubre PCs con un broadcast UDP (`VORTEX-PLAYER?` al 47821; la PC contesta `aqui`);
 *  - se conecta por TCP (47820, una línea JSON por mensaje), se enlaza con un código de 4 dígitos la primera vez
 *    (`hola` con el token las siguientes), manda `ping` cada 15 s y se reconecta solo si se cae;
 *  - expone todo con `StateFlow`s para que la interfaz solo los observe.
 * Los puertos y los tiempos se pueden cambiar (para las pruebas con una PC falsa en 127.0.0.1).
 */
class Remoto(
    private val almacen: AlmacenRemoto,
    private val nombreCel: String = "Cel",
    private val puertoUdp: Int = PUERTO_UDP,
    private val direcciones: () -> List<InetAddress> = { direccionesBroadcast() },
    private val pingMs: Long = 15_000,
    private val silencioMs: Long = 40_000,
    private val reconexionMs: Long = 3_000,
    private val buscaCadaMs: Long = 2_000,
    private val expiraPcMs: Long = 8_000,
    private val conexionMs: Int = 5_000,
) {
    enum class Fase { DESCONECTADO, CONECTANDO, CONECTADO, RECONECTANDO }

    private val _pcs = MutableStateFlow<List<PcEncontrada>>(emptyList())
    private val _conectadoA = MutableStateFlow<PcEncontrada?>(null)
    private val _estado = MutableStateFlow<EstadoRemoto?>(null)
    private val _pidiendoCodigo = MutableStateFlow(false)
    private val _error = MutableStateFlow<String?>(null)
    private val _fase = MutableStateFlow(Fase.DESCONECTADO)
    private val _traidos = MutableSharedFlow<Traido>(extraBufferCapacity = 4)

    /** Las PCs que contestaron (se actualiza mientras la búsqueda está prendida). */
    val pcs: StateFlow<List<PcEncontrada>> = _pcs
    /** La PC con la que ya se pasó el `ok` (null si no hay conexión). */
    val conectadoA: StateFlow<PcEncontrada?> = _conectadoA
    /** Lo último que dijo la PC; null sin conexión. Con esto la interfaz pinta el «modo remoto». */
    val estado: StateFlow<EstadoRemoto?> = _estado
    /** true cuando la PC espera que escribas el código de 4 dígitos (llama a [enviarCodigo]). */
    val pidiendoCodigo: StateFlow<Boolean> = _pidiendoCodigo
    /** El último error en español claro («Código incorrecto», «Ya no estás enlazado»…); [limpiarError] lo quita. */
    val error: StateFlow<String?> = _error
    val fase: StateFlow<Fase> = _fase
    /** Cada `traido` que llega (respuesta a [traer]). */
    val traidos: SharedFlow<Traido> = _traidos

    private val lock = Any()
    private val escritura = Any()
    @Volatile private var gen = 0
    @Volatile private var objetivo: PcEncontrada? = null
    @Volatile private var socketActual: Socket? = null
    @Volatile private var salida: OutputStream? = null
    @Volatile private var hiloConexion: Thread? = null

    private val vistas = java.util.concurrent.ConcurrentHashMap<String, Pair<PcEncontrada, Long>>()
    @Volatile private var buscando = false
    @Volatile private var socketUdp: DatagramSocket? = null

    fun limpiarError() { _error.value = null }

    // --- descubrir ------------------------------------------------------------------------------------

    /** Empieza a preguntar «VORTEX-PLAYER?» cada 2 s (mientras la hoja «Conectar» está abierta). */
    fun iniciarBusqueda() {
        synchronized(lock) {
            if (buscando) return
            buscando = true
            Thread({ buscar() }, "remoto-busqueda").apply { isDaemon = true }.start()
        }
    }

    fun detenerBusqueda() {
        buscando = false
        socketUdp?.close()
    }

    /** Una vez al abrir la app: pregunta unos segundos y se detiene sola. */
    fun buscarUnaVez(duranteMs: Long = 3_000) {
        iniciarBusqueda()
        Thread({ runCatching { Thread.sleep(duranteMs) }; detenerBusqueda() }, "remoto-busqueda-corta").apply { isDaemon = true }.start()
    }

    private fun publicarPcs() {
        _pcs.value = vistas.values.map { it.first.copy(enlazada = almacen.token(it.first.id) != null) }.sortedBy { it.nombre.lowercase() }
    }

    private fun buscar() {
        val s = try { DatagramSocket().apply { broadcast = true; soTimeout = 200 } } catch (e: Exception) { buscando = false; return }
        socketUdp = s
        try {
            val pregunta = "VORTEX-PLAYER?".toByteArray()
            val buf = ByteArray(4096)
            var proxima = 0L
            while (buscando) {
                val ahora = System.currentTimeMillis()
                if (ahora >= proxima) {
                    proxima = ahora + buscaCadaMs
                    for (d in runCatching(direcciones).getOrDefault(emptyList()))
                        runCatching { s.send(DatagramPacket(pregunta, pregunta.size, d, puertoUdp)) }
                    val vivo = objetivo?.id
                    if (vistas.entries.removeIf { it.value.second < ahora - expiraPcMs && it.key != vivo }) publicarPcs()
                }
                try {
                    val p = DatagramPacket(buf, buf.size)
                    s.receive(p)
                    procesarAqui(String(p.data, 0, p.length, Charsets.UTF_8), p.address.hostAddress ?: continue)
                } catch (_: SocketTimeoutException) { }
            }
        } catch (_: IOException) { } finally { s.close(); socketUdp = null; buscando = false }
    }

    private fun procesarAqui(texto: String, host: String) {
        val o = runCatching { JSONObject(texto.trim()) }.getOrNull() ?: return
        if (o.optString("t") != "aqui") return
        val id = o.optString("id")
        val puerto = o.optInt("puerto", PUERTO_TCP)
        if (id.isEmpty() || id == almacen.idCel()) return
        vistas[id] = PcEncontrada(id, o.optString("nombre").ifEmpty { "PC" }, host, puerto) to System.currentTimeMillis()
        publicarPcs()
    }

    // --- conectar -------------------------------------------------------------------------------------

    /**
     * Se conecta a esa PC. Si ya la enlazaste, entra con su token; si no, la PC muestra un código de 4 dígitos
     * y [pidiendoCodigo] se vuelve true. `reenlazar = true` ignora el token guardado.
     */
    fun conectar(pc: PcEncontrada, reenlazar: Boolean = false) {
        synchronized(lock) {
            cortar()
            val g = ++gen
            objetivo = pc
            _error.value = null
            _estado.value = null
            _pidiendoCodigo.value = false
            _fase.value = Fase.CONECTANDO
            hiloConexion = Thread({ bucle(g, pc, reenlazar) }, "remoto-conexion").apply { isDaemon = true; start() }
        }
    }

    /** El código de 4 dígitos que muestra la PC. */
    fun enviarCodigo(codigo: String): Boolean =
        if (!_pidiendoCodigo.value) false else enviar(JSONObject().put("t", "codigo").put("codigo", codigo.trim()))

    /** Corta la conexión y no se reconecta. */
    fun desconectar() {
        synchronized(lock) {
            gen++
            objetivo = null
            cortar()
            _conectadoA.value = null
            _estado.value = null
            _pidiendoCodigo.value = false
            _fase.value = Fase.DESCONECTADO
        }
    }

    /** Al cerrar la app: se desconecta y deja de buscar. */
    fun cerrar() { desconectar(); detenerBusqueda() }

    private fun cortar() {
        salida = null
        runCatching { socketActual?.close() }
        socketActual = null
        hiloConexion?.interrupt()
    }

    private enum class Fin { PERDIDA, NUNCA, REENLAZAR }

    private fun bucle(g: Int, pc: PcEncontrada, reenlazar0: Boolean) {
        var reenlazar = reenlazar0
        var conectoAntes = false
        while (g == gen) {
            val s = Sesion(g, pc, reenlazar)
            val fin = s.correr()
            if (g != gen) return
            if (s.huboOk) conectoAntes = true
            _conectadoA.value = null
            _estado.value = null
            _pidiendoCodigo.value = false
            when {
                fin == Fin.REENLAZAR -> { reenlazar = true; continue }
                conectoAntes -> { _fase.value = Fase.RECONECTANDO; reenlazar = false; if (!dormir(g, reconexionMs)) return }
                else -> { _fase.value = Fase.DESCONECTADO; objetivo = null; return }
            }
        }
    }

    private fun dormir(g: Int, ms: Long): Boolean {
        val hasta = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < hasta) {
            if (g != gen) return false
            try { Thread.sleep(50) } catch (_: InterruptedException) { return g == gen }
        }
        return g == gen
    }

    /** Una conexión TCP: del `connect` a que se cierre o se calle 40 s. */
    private inner class Sesion(val g: Int, val pc: PcEncontrada, reenlazar: Boolean) {
        private val token = if (reenlazar) null else almacen.token(pc.id)
        var huboOk = false
        private var fin = Fin.NUNCA
        private var ultimoPing = 0L

        fun correr(): Fin {
            val s = Socket()
            try {
                synchronized(lock) { if (g != gen) return Fin.NUNCA; socketActual = s }
                s.connect(InetSocketAddress(pc.host, pc.puerto), conexionMs)
                s.soTimeout = 300
                s.tcpNoDelay = true
                salida = s.getOutputStream()
                val entrada = s.getInputStream()
                enviar(if (token != null) JSONObject().put("t", "hola").put("token", token).put("id", almacen.idCel())
                    else JSONObject().put("t", "enlazar").put("nombre", nombreCel).put("id", almacen.idCel()))
                val lector = LectorLineas()
                val buf = ByteArray(8192)
                var ultimo = System.currentTimeMillis()
                while (g == gen) {
                    val ahora = System.currentTimeMillis()
                    if (huboOk && ahora - ultimoPing >= pingMs) { ultimoPing = ahora; enviar(JSONObject().put("t", "ping")) }
                    val n = try { entrada.read(buf) } catch (_: SocketTimeoutException) { 0 }
                    if (n < 0) break
                    // antes del `ok` se espera más: la persona está escribiendo el código (vale 2 min)
                    if (n == 0) { if (ahora - ultimo > (if (huboOk) silencioMs else maxOf(silencioMs, 130_000L))) break; continue }
                    ultimo = ahora
                    for (linea in lector.alimentar(buf, n)) {
                        manejar(linea)
                        if (fin == Fin.REENLAZAR) return fin
                    }
                }
                if (huboOk) fin = Fin.PERDIDA
            } catch (e: IOException) {
                if (g == gen) {
                    if (huboOk) fin = Fin.PERDIDA
                    else if (_error.value == null) _error.value = "No se pudo conectar con ${pc.nombre}"
                }
            } finally {
                runCatching { s.close() }
                if (socketActual === s) { socketActual = null; salida = null }
            }
            return fin
        }

        private fun manejar(linea: String) {
            val o = runCatching { JSONObject(linea) }.getOrNull() ?: return
            when (o.optString("t")) {
                "codigo" -> if (!huboOk) _pidiendoCodigo.value = true
                "ok" -> {
                    val nuevo = o.optString("token")
                    val nombre = o.optString("nombre").ifEmpty { pc.nombre }
                    if (nuevo.isNotEmpty()) almacen.guardarToken(pc.id, nuevo, nombre)
                    huboOk = true
                    ultimoPing = System.currentTimeMillis()
                    _pidiendoCodigo.value = false
                    _error.value = null
                    _conectadoA.value = pc.copy(nombre = nombre, enlazada = true)
                    _fase.value = Fase.CONECTADO
                }
                "error" -> {
                    val motivo = o.optString("motivo").ifEmpty { "No se pudo conectar" }
                    _error.value = motivo
                    if (!huboOk && token != null) { almacen.olvidar(pc.id); fin = Fin.REENLAZAR }   // «Ya no estás enlazado»: pide código de nuevo
                }
                "estado" -> if (huboOk) _estado.value = EstadoRemoto.deJson(o)
                "traido" -> if (huboOk) {
                    val c = o.optJSONArray("cola") ?: JSONArray()
                    _traidos.tryEmit(Traido((0 until c.length()).mapNotNull { i -> c.optJSONObject(i)?.let(EstadoRemoto::itemDeJson) },
                        o.optInt("indice"), o.optDouble("posicion", 0.0), o.optString("de")))
                }
            }
        }
    }

    // --- mandar ---------------------------------------------------------------------------------------

    /** Una línea JSON a la PC. false si no hay conexión o falló. */
    private val escritor = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "remoto-escritor").also { it.isDaemon = true } }

    private fun enviar(o: JSONObject): Boolean {
        val sal = salida ?: return false
        val bytes = (o.toString() + "\n").toByteArray(Charsets.UTF_8)
        // Android no deja escribir en un socket desde el hilo principal: un hilo propio, en orden.
        return try {
            escritor.execute {
                try { synchronized(escritura) { sal.write(bytes); sal.flush() } }
                catch (_: IOException) { runCatching { socketActual?.close() } }
            }
            true
        } catch (_: java.util.concurrent.RejectedExecutionException) { false }
    }

    private fun enviarConectado(o: JSONObject) = _conectadoA.value != null && enviar(o)

    /** 8.4: `alternar`, `tocar`, `pausa`, `siguiente`, `anterior`, `aleatorio`, `repetir`; con `v`: `posicion` (seg), `volumen` (0–100), `saltar` (índice de la cola). */
    fun cmd(c: String, v: Number? = null): Boolean =
        enviarConectado(JSONObject().put("t", "cmd").put("c", c).also { if (v != null) it.put("v", v) })

    fun alternar() = cmd("alternar")
    fun tocar() = cmd("tocar")
    fun pausa() = cmd("pausa")
    fun siguiente() = cmd("siguiente")
    fun anterior() = cmd("anterior")
    fun aleatorio() = cmd("aleatorio")
    fun repetir() = cmd("repetir")
    fun posicion(segundos: Double) = cmd("posicion", segundos)
    fun volumen(porcentaje: Int) = cmd("volumen", porcentaje.coerceIn(0, 100))
    fun saltar(indiceEnCola: Int) = cmd("saltar", indiceEnCola)

    /** 8.5 «Escuchar en la PC»: le pasa esta cola. Las que no tienen `videoId` se descartan. */
    fun pasar(cola: List<ItemRemoto>, indice: Int, posicionSeg: Double, de: String): Boolean {
        val (items, i) = paraPasar(cola, indice)
        if (items.isEmpty()) return false
        return enviarConectado(JSONObject().put("t", "pasar").put("indice", i).put("posicion", posicionSeg).put("de", de)
            .put("cola", JSONArray(items.map { JSONObject().put("titulo", it.titulo).put("artista", it.artista).put("videoId", it.videoId) })))
    }

    /** 8.5 «Escuchar en este cel»: pide la cola de la PC; la respuesta sale por [traidos]. */
    fun traer(): Boolean = enviarConectado(JSONObject().put("t", "traer"))

    /** [traer] y espera la respuesta (null si no hay conexión o no llega en `esperaMs`). */
    suspend fun traerYEsperar(esperaMs: Long = 8_000): Traido? = coroutineScope {
        val respuesta = async(start = CoroutineStart.UNDISPATCHED) { withTimeoutOrNull(esperaMs) { _traidos.first() } }
        if (traer()) respuesta.await() else { respuesta.cancel(); null }
    }

    /** Parte un flujo de bytes en líneas (UTF-8) aunque lleguen cortadas. */
    internal class LectorLineas {
        private val pendiente = ByteArrayOutputStream()
        fun alimentar(b: ByteArray, n: Int): List<String> {
            val salida = mutableListOf<String>()
            for (i in 0 until n) {
                if (b[i] == '\n'.code.toByte()) {
                    val l = pendiente.toString(Charsets.UTF_8).trim()
                    pendiente.reset()
                    if (l.isNotEmpty()) salida += l
                } else pendiente.write(b[i].toInt())
            }
            return salida
        }
    }

    companion object {
        const val PUERTO_TCP = 47820
        const val PUERTO_UDP = 47821

        /** 255.255.255.255 y la de broadcast de cada red (wifi) que esté arriba. */
        fun direccionesBroadcast(): List<InetAddress> {
            val salida = linkedSetOf<InetAddress>(InetAddress.getByName("255.255.255.255"))
            runCatching {
                for (ni in NetworkInterface.getNetworkInterfaces()) {
                    if (!ni.isUp || ni.isLoopback) continue
                    ni.interfaceAddresses.mapNotNullTo(salida) { it.broadcast }
                }
            }
            return salida.toList()
        }

        /** Quita las que no tienen `videoId` (no se pueden pasar) y ajusta el índice: (cola, índice). */
        fun paraPasar(cola: List<ItemRemoto>, indice: Int): Pair<List<ItemRemoto>, Int> {
            val buenas = cola.withIndex().filter { it.value.videoId.isNotEmpty() }
            val nuevo = buenas.indexOfFirst { it.index >= indice }.let { if (it < 0) (buenas.size - 1).coerceAtLeast(0) else it }
            return buenas.map { it.value } to nuevo
        }

        /** Una canción de la cola del reproductor, como se le pasa a la PC (null si no tiene `videoId`). */
        fun itemRemotoDe(item: MediaItem): ItemRemoto? {
            val md = item.mediaMetadata
            val id = md.extras?.getString("id")?.ifEmpty { null } ?: Radio.idDe(item.mediaId) ?: return null
            val portada = md.artworkUri?.toString().orEmpty()
            return ItemRemoto(md.title?.toString().orEmpty(), md.artist?.toString().orEmpty(), id, portada.takeIf { it.startsWith("http") }.orEmpty())
        }

        /** «Escuchar en la PC» desde el reproductor: (cola, índice, segundo) listos para [pasar]. */
        fun colaDe(jugador: Player): Triple<List<ItemRemoto>, Int, Double> {
            val items = (0 until jugador.mediaItemCount).map { itemRemotoDe(jugador.getMediaItemAt(it)) ?: ItemRemoto("", "", "") }
            val (cola, i) = paraPasar(items, jugador.currentMediaItemIndex)
            return Triple(cola, i, jugador.currentPosition / 1000.0)
        }

        /** De dónde sale cada canción de un `traido`: tu archivo (por `videoId`) o la radio (`ytradio://id`). */
        sealed interface Origen {
            data class Archivo(val pista: Pista) : Origen
            data class Streaming(val cancion: Cancion) : Origen
        }

        /** Cada canción con su origen y el índice nuevo (las sin `videoId` se saltan); el archivo de aquí gana si lo tienes. */
        fun planTraido(t: Traido, pistas: List<Pista>): Pair<List<Origen>, Int> {
            val locales = pistas.filter { it.videoId.isNotEmpty() }.associateBy { it.videoId }
            val salida = mutableListOf<Origen>()
            var indice = -1
            for ((i, x) in t.cola.withIndex()) {
                if (x.videoId.isEmpty()) continue
                if (indice < 0 && i >= t.indice) indice = salida.size
                salida += locales[x.videoId]?.let { Origen.Archivo(it) } ?: Origen.Streaming(Cancion(x.videoId, x.titulo, x.artista, "", 0, x.portada))
            }
            return salida to indice.let { if (it < 0) (salida.size - 1).coerceAtLeast(0) else it }
        }

        /** Los `MediaItem` para tocar un `traido` aquí, y por cuál empezar: lo que pide el reproductor. */
        fun itemsDeTraido(t: Traido, pistas: List<Pista>): Pair<List<MediaItem>, Int> {
            val (plan, i) = planTraido(t, pistas)
            return plan.map { when (it) { is Origen.Archivo -> Radio.itemPista(it.pista); is Origen.Streaming -> Radio.item(it.cancion) } } to i
        }
    }
}
