package com.vortexine.player

import com.vortexine.player.motor.Catalogo
import com.vortexine.player.motor.Recientes
import com.vortexine.player.motor.Recientes.Reciente
import com.vortexine.player.motor.YtMusic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.IOException

private fun recurso(nombre: String) = Reciente::class.java.classLoader!!.getResource("ytm/$nombre")!!.readText()

/** 2.1 (Recientes) y 3 (páginas de artista y álbum), con respuestas reales de YouTube Music guardadas. */
class RecientesCatalogoTest {
    @Test fun recientesSinRepetidosYConTope() {
        var l = emptyList<Reciente>()
        l = Recientes.anotar(l, Reciente("playlist", "1", "Gym", "", 10))
        l = Recientes.anotar(l, Reciente("artista", "yoasobi", "YOASOBI", "", 20))
        l = Recientes.anotar(l, Reciente("playlist", "1", "Gym", "p.jpg", 30))   // sube arriba, no se repite
        assertEquals(listOf("playlist", "artista"), l.map { it.tipo })
        assertEquals(30L, l[0].cuando)
        assertEquals("p.jpg", l[0].portada)
        // «playlist 1» y «album 1» son distintos
        l = Recientes.anotar(l, Reciente("album", "1", "Otro", "", 40))
        assertEquals(3, l.size)
        // tope de 20
        for (i in 0 until 30) l = Recientes.anotar(l, Reciente("cancion", "c$i", "Canción $i", "", 100L + i))
        assertEquals(20, l.size)
        assertEquals("c29", l.first().id)
        assertEquals("c10", l.last().id)
        assertEquals(19, Recientes.quitar(l, "cancion", "c29").size)
    }

    @Test fun recientesJsonIdaYVuelta() {
        val l = listOf(Reciente("mezcla", "dia", "Tu mezcla del día", "u", 5), Reciente("megusta", "mg", "Tus me gusta", "", 4))
        assertEquals(l, Recientes.deJson(Recientes.aJson(l)))
        assertTrue(Recientes.deJson(null).isEmpty())
        assertTrue(Recientes.deJson("esto no es json").isEmpty())
        // lo que viene sin tipo o id se ignora
        assertEquals(1, Recientes.deJson("""[{"tipo":"","id":"x"},{"tipo":"radio","id":"r","nombre":"R"},{"id":"z"}]""").size)
    }

    @Test fun leePaginaDeArtista() {
        val p = YtMusic.leerArtista(recurso("artista.json"), "UCI6B8NkZKqlFWoiC_xE-hzA")
        assertEquals("YOASOBI", p.nombre)
        assertTrue(p.foto.startsWith("https://") && "w800-h800" in p.foto)
        assertTrue(p.oyentes.contains("usuarios mensuales"))
        assertTrue(p.descripcion.startsWith("Yoasobi es"))
        assertEquals(listOf("アイドル", "夜に駆ける", "怪物", "勇者"), p.populares.map { it.titulo })
        assertEquals("m9SMT5ipbxk", p.populares[0].id)
        assertEquals("YOASOBI", p.populares[0].artistas)
        assertEquals("アイドル", p.populares[0].album)
        assertEquals(3, p.albumes.size)
        assertTrue(p.albumes.all { it.tipo == "Álbum" && it.id.startsWith("MPREb") && it.anio == 2026 })
        assertEquals(listOf("KILLA", "咲き誇れ", "Orion (English Version)"), p.sencillos.map { it.titulo })
        assertTrue(p.sencillos.all { it.tipo == "Single" })
        assertTrue(p.albumes[0].portada.contains("w226-h226"))
        // los videos y demás estantes no se cuelan
        assertTrue(p.albumes.none { it.titulo == "KILLA" })
    }

    @Test fun leePaginaDeAlbum() {
        val p = YtMusic.leerAlbum(recurso("album.json"), "MPREb_JrinTzTkqO6")
        assertEquals("KILLA", p.titulo)
        assertEquals("YOASOBI", p.artista)
        assertEquals("UCI6B8NkZKqlFWoiC_xE-hzA", p.artistaId)
        assertEquals("Single", p.tipo)
        assertEquals(2026, p.anio)
        assertTrue("w544-h544" in p.portada)
        assertEquals(1, p.canciones.size)
        val c = p.canciones[0]
        assertEquals("K52lKbQymHg", c.id)
        assertEquals(185, c.duracion)   // 3:05
        assertEquals("YOASOBI", c.artistas)
        assertEquals("KILLA", c.album)
    }

    @Test fun cacheDeUnDia() {
        val dir = kotlin.io.path.createTempDirectory("catalogo").toFile()
        try {
            var reloj = 1_000_000L
            var llamadas = 0
            var sinRed = false
            val base = YtMusic.leerArtista(recurso("artista.json"), "UC1")
            val c = Catalogo(dir, { reloj }, { _, _ -> llamadas++; if (sinRed) throw IOException("sin red"); base }, { throw IOException("x") })
            assertNull(c.artistaGuardado("UC1"))
            assertEquals("YOASOBI", c.artista("UC1").nombre)
            assertEquals(1, llamadas)
            reloj += 23L * 3600_000
            val otra = c.artista("UC1")   // dentro del día: sale del archivo, sin pedir
            assertEquals(1, llamadas)
            assertEquals(base, otra)
            reloj += 2L * 3600_000        // ya pasó el día: se vuelve a pedir
            c.artista("UC1")
            assertEquals(2, llamadas)
            reloj += 30L * 3600_000
            sinRed = true                 // sin internet: lo viejo guardado
            assertEquals(base, c.artista("UC1"))
            assertNotNull(c.artistaGuardado("UC1"))
            try { c.artista("UC2"); fail() } catch (_: IOException) { }   // nada guardado y sin internet
            try { c.album("MPREb_x"); fail() } catch (_: IOException) { }
            // el álbum también va y viene por el archivo
            val alb = YtMusic.leerAlbum(recurso("album.json"), "MPREb_JrinTzTkqO6")
            val c2 = Catalogo(dir, { reloj }, { _, _ -> base }, { alb })
            assertEquals(alb, c2.album("MPREb_JrinTzTkqO6"))
            assertEquals(alb, Catalogo(dir, { reloj }, { _, _ -> base }, { throw IOException() }).album("MPREb_JrinTzTkqO6"))
        } finally { dir.deleteRecursively() }
    }
}
