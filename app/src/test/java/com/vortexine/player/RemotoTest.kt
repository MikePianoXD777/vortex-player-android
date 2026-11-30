package com.vortexine.player

import com.vortexine.player.motor.AlmacenRemotoMemoria
import com.vortexine.player.motor.EstadoRemoto
import com.vortexine.player.motor.ItemRemoto
import com.vortexine.player.motor.Pista
import com.vortexine.player.motor.Remoto
import com.vortexine.player.motor.Remoto.Companion.Origen
import com.vortexine.player.motor.Traido
import com.vortexine.player.reproductor.ModoAleatorio
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** Una «PC» falsa en 127.0.0.1 que sigue el protocolo del §8 de la especificación. */
class PcFalsa(val idPc: String = "pc-123", val nombre: String = "PC de Mike", val codigoBueno: String = "1234") {
    val tcp = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
    val udp = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
    val tokens = CopyOnWriteArrayList<String>()
    val recibidos = CopyOnWriteArrayList<JSONObject>()
    val conexiones = AtomicInteger(0)
    @Volatile var cerrarEn = -1            // cierra la conexión tras este número de mensajes (para probar la reconexión)
    @Volatile var sinPong = false
    @Volatile var sonando = true
    private val hilos = mutableListOf<Thread>()
    @Volatile private var activo = true
    private val clientes = CopyOnWriteArrayList<Socket>()

    init {
        hilos += Thread { while (activo) runCatching {
            val b = ByteArray(512); val p = DatagramPacket(b, b.size); udp.receive(p)
            if (String(p.data, 0, p.length).trim() == "VORTEX-PLAYER?") {
                val r = JSONObject().put("t", "aqui").put("nombre", nombre).put("puerto", tcp.localPort).put("id", idPc).put("v", 1).toString().toByteArray()
                udp.send(DatagramPacket(r, r.size, p.address, p.port))
            }
        } }.apply { isDaemon = true; start() }
        hilos += Thread { while (activo) runCatching { val s = tcp.accept(); clientes += s; Thread { atender(s) }.apply { isDaemon = true; start() } } }
            .apply { isDaemon = true; start() }
    }

    private fun estado() = JSONObject().put("t", "estado").put("titulo", "Idol").put("artista", "YOASOBI").put("album", "The Book 3")
        .put("videoId", "ZRtdQ81jPUQ").put("portada", "https://i.ytimg.com/vi/ZRtdQ81jPUQ/mqdefault.jpg").put("duracion", 213).put("posicion", 10)
        .put("sonando", sonando).put("volumen", 80).put("aleatorio", "inteligente").put("repetir", "todo")
        .put("cola", JSONArray().put(JSONObject().put("titulo", "Monster").put("artista", "YOASOBI").put("videoId", "v2").put("portada", ""))).put("de", "Gym")

    private fun atender(s: Socket) {
        conexiones.incrementAndGet()
        val ent = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
        val sal = s.getOutputStream()
        fun decir(o: JSONObject) { synchronized(sal) { sal.write((o.toString() + "\n").toByteArray()); sal.flush() } }
        var ok = false
        var intentos = 0
        var esperaCodigo = false
        var mensajes = 0
        fun darOk() { ok = true; val tk = tokens.lastOrNull() ?: "tokenX"; decir(JSONObject().put("t", "ok").put("token", tk).put("nombre", nombre).put("id", idPc)); decir(estado()) }
        runCatching {
            while (true) {
                val l = ent.readLine() ?: break
                val o = JSONObject(l)
                recibidos += o
                mensajes++
                if (cerrarEn in 1..mensajes) break
                when (o.getString("t")) {
                    "enlazar" -> { esperaCodigo = true; decir(JSONObject().put("t", "codigo")) }
                    "codigo" -> if (esperaCodigo && !ok) {
                        if (o.getString("codigo") == codigoBueno) { tokens += "a1b2c3d4e5f60718293a4b5c6d7e8f90"; darOk() }
                        else { intentos++; if (intentos >= 5) break; decir(JSONObject().put("t", "error").put("motivo", "Código incorrecto")) }
                    }
                    "hola" -> if (o.getString("token") in tokens) darOk() else { decir(JSONObject().put("t", "error").put("motivo", "Ya no estás enlazado")); break }
                    else -> if (ok) when (o.getString("t")) {
                        "ping" -> if (!sinPong) decir(JSONObject().put("t", "pong"))
                        "cmd" -> { if (o.getString("c") == "alternar") sonando = !sonando; decir(estado()) }
                        "traer" -> decir(JSONObject().put("t", "traido").put("indice", 1).put("posicion", 42.5).put("de", "Gym").put("cola", JSONArray()
                            .put(JSONObject().put("titulo", "A").put("artista", "x").put("videoId", "v1").put("portada", ""))
                            .put(JSONObject().put("titulo", "B").put("artista", "x").put("videoId", "").put("portada", ""))
                            .put(JSONObject().put("titulo", "C").put("artista", "x").put("videoId", "v3").put("portada", ""))))
                    }
                }
            }
        }
        runCatching { s.close() }
    }

    /** Pone al cel sin token aceptado: la PC «ya no lo conoce». */
    fun olvidarTokens() = tokens.clear()

    fun cerrarConexiones() { clientes.forEach { runCatching { it.close() } } }

    fun cerrar() { activo = false; runCatching { tcp.close() }; runCatching { udp.close() }; cerrarConexiones() }
}

class RemotoTest {
    private val pcs = mutableListOf<PcFalsa>()
    private val remotos = mutableListOf<Remoto>()

    @After fun limpiar() { remotos.forEach { it.cerrar() }; pcs.forEach { it.cerrar() } }

    private fun nueva(pc: PcFalsa = PcFalsa(), almacen: AlmacenRemotoMemoria = AlmacenRemotoMemoria("cel-uuid"), reconexionMs: Long = 150, pingMs: Long = 15_000, silencioMs: Long = 40_000): Triple<PcFalsa, Remoto, AlmacenRemotoMemoria> {
        pcs += pc
        val r = Remoto(almacen, "POCO M5s", pc.udp.localPort, { listOf(InetAddress.getByName("127.0.0.1")) },
            pingMs = pingMs, silencioMs = silencioMs, reconexionMs = reconexionMs, buscaCadaMs = 100, expiraPcMs = 600)
        remotos += r
        return Triple(pc, r, almacen)
    }

    private fun <T> esperar(flujo: StateFlow<T>, ms: Long = 5000, cond: (T) -> Boolean): T = runBlocking { withTimeout(ms) { flujo.first(cond) } }
    private fun hasta(ms: Long = 5000, cond: () -> Boolean) { val fin = System.currentTimeMillis() + ms; while (!cond()) { check(System.currentTimeMillis() < fin) { "no pasó a tiempo" }; Thread.sleep(20) } }

    private fun conectadoYEnlazado(): Triple<PcFalsa, Remoto, AlmacenRemotoMemoria> {
        val t = nueva()
        val (_, r, _) = t
        r.iniciarBusqueda()
        val pc = esperar(r.pcs) { it.isNotEmpty() }[0]
        r.conectar(pc)
        esperar(r.pidiendoCodigo) { it }
        assertTrue(r.enviarCodigo("1234"))
        esperar(r.conectadoA) { it != null }
        return t
    }

    @Test fun descubreLaPC() {
        val (pc, r, _) = nueva()
        r.iniciarBusqueda()
        val l = esperar(r.pcs) { it.isNotEmpty() }
        assertEquals(1, l.size)
        assertEquals("PC de Mike", l[0].nombre)
        assertEquals("pc-123", l[0].id)
        assertEquals("127.0.0.1", l[0].host)
        assertEquals(pc.tcp.localPort, l[0].puerto)
        assertFalse(l[0].enlazada)
        r.detenerBusqueda()
    }

    @Test fun enlazaConCodigoYRecibeElEstado() {
        val (pc, r, almacen) = conectadoYEnlazado()
        assertEquals("PC de Mike", r.conectadoA.value!!.nombre)
        assertEquals(Remoto.Fase.CONECTADO, r.fase.value)
        assertFalse(r.pidiendoCodigo.value)
        assertNull(r.error.value)
        // el token quedó guardado por id de PC
        assertEquals("a1b2c3d4e5f60718293a4b5c6d7e8f90", almacen.token("pc-123"))
        val enlazar = pc.recibidos.first { it.getString("t") == "enlazar" }
        assertEquals("POCO M5s", enlazar.getString("nombre"))
        assertEquals("cel-uuid", enlazar.getString("id"))
        val e = esperar(r.estado) { it != null }!!
        assertEquals("Idol", e.titulo)
        assertEquals("ZRtdQ81jPUQ", e.videoId)
        assertTrue(e.sonando)
        assertEquals(80, e.volumen)
        assertEquals(ModoAleatorio.INTELIGENTE, e.aleatorio)
        assertEquals("todo", e.repetir.clave)
        assertEquals(listOf("Monster"), e.cola.map { it.titulo })
        assertEquals(213.0, e.duracion, 0.01)
        assertEquals("Gym", e.de)
    }

    @Test fun codigoIncorrecto() {
        val (_, r, almacen) = nueva()
        r.iniciarBusqueda()
        r.conectar(esperar(r.pcs) { it.isNotEmpty() }[0])
        esperar(r.pidiendoCodigo) { it }
        r.enviarCodigo("0000")
        assertEquals("Código incorrecto", esperar(r.error) { it != null })
        assertTrue(r.pidiendoCodigo.value)   // puede volver a intentar
        assertNull(r.conectadoA.value)
        assertNull(almacen.token("pc-123"))
        r.limpiarError()
        assertNull(r.error.value)
        r.enviarCodigo("1234")
        esperar(r.conectadoA) { it != null }
    }

    @Test fun cincoErroresCortan() {
        val (_, r, _) = nueva()
        r.iniciarBusqueda()
        r.conectar(esperar(r.pcs) { it.isNotEmpty() }[0])
        esperar(r.pidiendoCodigo) { it }
        repeat(5) { r.enviarCodigo("9999"); Thread.sleep(80) }
        esperar(r.fase) { it == Remoto.Fase.DESCONECTADO }
        assertFalse(r.pidiendoCodigo.value)
        assertNull(r.conectadoA.value)
    }

    @Test fun lasSiguientesVecesUsanHolaConToken() {
        val (pc, r, almacen) = conectadoYEnlazado()
        r.desconectar()
        assertEquals(Remoto.Fase.DESCONECTADO, r.fase.value)
        assertNull(r.estado.value)
        r.iniciarBusqueda()
        val l = esperar(r.pcs) { it.any { x -> x.enlazada } }
        r.conectar(l[0])
        esperar(r.conectadoA) { it != null }
        assertFalse(r.pidiendoCodigo.value)
        val hola = pc.recibidos.last { it.getString("t") == "hola" }
        assertEquals(almacen.token("pc-123"), hola.getString("token"))
        assertEquals("cel-uuid", hola.getString("id"))
        assertEquals(1, pc.recibidos.count { it.getString("t") == "enlazar" })   // no se vuelve a enlazar
    }

    @Test fun siLaPCYaNoTeConoceVuelveAPedirCodigo() {
        val (pc, r, almacen) = conectadoYEnlazado()
        r.desconectar()
        pc.olvidarTokens()
        r.iniciarBusqueda()
        r.conectar(esperar(r.pcs) { it.isNotEmpty() }[0])
        esperar(r.pidiendoCodigo) { it }
        assertNull(almacen.token("pc-123"))   // el token viejo se borró
        assertEquals("Ya no estás enlazado", r.error.value)
        r.enviarCodigo("1234")
        esperar(r.conectadoA) { it != null }
        assertNull(r.error.value)
    }

    @Test fun mandaOrdenesYRecibeEstadoNuevo() {
        val (pc, r, _) = conectadoYEnlazado()
        esperar(r.estado) { it != null && it.sonando }
        assertTrue(r.alternar())
        esperar(r.estado) { it != null && !it.sonando }
        assertTrue(r.posicion(95.5))
        assertTrue(r.volumen(150))   // se recorta a 100
        assertTrue(r.saltar(0))
        assertTrue(r.siguiente())
        hasta { pc.recibidos.count { it.getString("t") == "cmd" } >= 5 }
        val cmds = pc.recibidos.filter { it.getString("t") == "cmd" }
        assertEquals(listOf("alternar", "posicion", "volumen", "saltar", "siguiente"), cmds.map { it.getString("c") })
        assertEquals(95.5, cmds[1].getDouble("v"), 0.001)
        assertEquals(100, cmds[2].getInt("v"))
        assertEquals(0, cmds[3].getInt("v"))
        assertFalse(cmds[4].has("v"))
    }

    @Test fun sinConexionNoMandaNada() {
        val (_, r, _) = nueva()
        assertFalse(r.alternar())
        assertFalse(r.traer())
        assertFalse(r.pasar(listOf(ItemRemoto("a", "b", "v")), 0, 0.0, "x"))
        assertFalse(r.enviarCodigo("1234"))
    }

    @Test fun pasarYTraer() {
        val (pc, r, _) = conectadoYEnlazado()
        // las que no tienen videoId se saltan y el índice se acomoda
        assertTrue(r.pasar(listOf(ItemRemoto("Mía", "yo", ""), ItemRemoto("A", "x", "v1", "https://p"), ItemRemoto("B", "x", "v2")), 1, 33.0, "Mi lista"))
        hasta { pc.recibidos.any { it.getString("t") == "pasar" } }
        val p = pc.recibidos.first { it.getString("t") == "pasar" }
        assertEquals(0, p.getInt("indice"))
        assertEquals(33.0, p.getDouble("posicion"), 0.001)
        assertEquals("Mi lista", p.getString("de"))
        assertEquals(listOf("v1", "v2"), (0 until 2).map { p.getJSONArray("cola").getJSONObject(it).getString("videoId") })
        val t = runBlocking { r.traerYEsperar(3000) }
        assertNotNull(t)
        assertEquals(3, t!!.cola.size)
        assertEquals(1, t.indice)
        assertEquals(42.5, t.posicion, 0.001)
        assertEquals("Gym", t.de)
    }

    @Test fun reconectaSiSeCae() {
        val (pc, r, _) = conectadoYEnlazado()
        assertEquals(1, pc.conexiones.get())
        pc.cerrarConexiones()
        esperar(r.fase) { it == Remoto.Fase.RECONECTANDO || it == Remoto.Fase.CONECTANDO }
        // vuelve solo, con el token (sin pedir código)
        hasta(8000) { pc.conexiones.get() >= 2 && r.conectadoA.value != null }
        assertEquals(Remoto.Fase.CONECTADO, r.fase.value)
        assertFalse(r.pidiendoCodigo.value)
        assertTrue(pc.recibidos.any { it.getString("t") == "hola" })
        esperar(r.estado) { it != null }
    }

    @Test fun desconectarNoReconecta() {
        val (pc, r, _) = conectadoYEnlazado()
        r.desconectar()
        Thread.sleep(500)
        assertEquals(1, pc.conexiones.get())
        assertNull(r.conectadoA.value)
    }

    @Test fun mandaPingYSeCaeSiLaPCSeCalla() {
        val (pc, r, _) = nueva(pingMs = 100, silencioMs = 600)
        r.iniciarBusqueda()
        r.conectar(esperar(r.pcs) { it.isNotEmpty() }[0])
        esperar(r.pidiendoCodigo) { it }
        r.enviarCodigo("1234")
        esperar(r.conectadoA) { it != null }
        hasta { pc.recibidos.count { it.getString("t") == "ping" } >= 3 }
        // la PC deja de contestar: tras el silencio se considera caída y se reconecta
        pc.sinPong = true
        val antes = pc.conexiones.get()
        hasta(8000) { pc.conexiones.get() > antes }
    }

    @Test fun laPCSeFueDeLaLista() {
        val (pc, r, _) = nueva()
        r.iniciarBusqueda()
        esperar(r.pcs) { it.isNotEmpty() }
        pc.cerrar()
        esperar(r.pcs, 5000) { it.isEmpty() }
    }

    @Test fun estadoCalculaLaPosicion() {
        val e = EstadoRemoto(duracion = 100.0, posicion = 10.0, sonando = true, recibidoMs = 1_000)
        assertEquals(15.0, e.posicionEn(6_000), 0.001)
        assertEquals(100.0, e.posicionEn(200_000), 0.001)
        assertEquals(10.0, e.copy(sonando = false).posicionEn(6_000), 0.001)
    }

    @Test fun lectorDeLineasJuntaLoCortado() {
        val l = Remoto.LectorLineas()
        val a = "{\"t\":\"pon".toByteArray(); val b = "g\"}\n{\"t\":\"pong\"}\nñ".toByteArray()
        assertTrue(l.alimentar(a, a.size).isEmpty())
        assertEquals(listOf("{\"t\":\"pong\"}", "{\"t\":\"pong\"}"), l.alimentar(b, b.size))
        val c = "á\n".toByteArray()
        assertEquals(listOf("ñá"), l.alimentar(c, c.size))
    }

    @Test fun traidoSeArmaConArchivoLocalOStreaming() {
        val local = Pista("content://media/external/audio/media/9", "A local", "x", "", 1000, 1, videoId = "v1")
        val t = Traido(listOf(ItemRemoto("A", "x", "v1"), ItemRemoto("Mía", "x", ""), ItemRemoto("C", "x", "v3", "https://p")), 2, 12.0, "Gym")
        val (plan, i) = Remoto.planTraido(t, listOf(local, Pista("content://x/1", "Sin id", "", "", 1, 1)))
        assertEquals(2, plan.size)               // la sin videoId se salta
        assertEquals(Origen.Archivo(local), plan[0])   // la que tienes se toca de tu archivo
        assertEquals("v3", (plan[1] as Origen.Streaming).cancion.id)
        assertEquals("https://p", (plan[1] as Origen.Streaming).cancion.portada)
        assertEquals(1, i)                       // el índice 2 de la cola de la PC es ahora el 1
        // si pedía una que se saltó, empieza en la siguiente
        assertEquals(1, Remoto.planTraido(t.copy(indice = 1), listOf(local)).second)
        assertEquals(Pair(listOf(ItemRemoto("A", "x", "v1")), 0), Remoto.paraPasar(listOf(ItemRemoto("M", "", ""), ItemRemoto("A", "x", "v1")), 0))
    }

    @Test fun `conectar por IP acepta ip y ip con puerto`() {
        assertEquals("192.168.1.20" to 47820, com.vortexine.player.interfaz.hostYPuerto("192.168.1.20"))
        assertEquals("10.0.2.2" to 47830, com.vortexine.player.interfaz.hostYPuerto(" 10.0.2.2:47830 "))
        // un puerto que no sirve se ignora y queda el de siempre
        assertEquals("pc.local:abc" to 47820, com.vortexine.player.interfaz.hostYPuerto("pc.local:abc"))
        assertEquals("1.2.3.4:99999" to 47820, com.vortexine.player.interfaz.hostYPuerto("1.2.3.4:99999"))
    }
}
