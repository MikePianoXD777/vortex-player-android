package com.vortexine.player

import com.vortexine.player.motor.Coleccion
import com.vortexine.player.motor.Coleccion.Filtro
import com.vortexine.player.motor.Coleccion.Orden
import com.vortexine.player.motor.Coleccion.Tipo
import com.vortexine.player.motor.Pista
import com.vortexine.player.motor.Playlist
import com.vortexine.player.motor.Recientes.Reciente
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 7: tu biblioteca tipo Spotify (agrupar, filtrar, buscar y ordenar). */
class ColeccionTest {
    private fun pista(n: Int, titulo: String, artista: String, album: String, agregada: Long, videoId: String = "") =
        Pista("content://media/external/audio/media/$n", titulo, artista, album, 200_000, 1000, "", videoId, agregadaMs = agregada)

    private val pistas = listOf(
        pista(1, "Idol", "YOASOBI", "The Book", 100, "v1"),
        pista(2, "Monster", "YOASOBI feat. Lilas", "The Book", 300, "v2"),
        pista(3, "Tabun", "Yorushika", "Dancing", 200),
        pista(4, "Sola", "Ñengo Flow & Bad Bunny", "Éxitos", 400, "v4"),
        pista(5, "Sin álbum", "Yorushika", "", 50),
    )
    private fun uri(n: Int) = "content://media/external/audio/media/$n"

    @Test fun artistaPrincipal() {
        assertEquals("Bad Bunny", Coleccion.artistaPrincipal("Bad Bunny feat. Jhay Cortez"))
        assertEquals("Bad Bunny", Coleccion.artistaPrincipal("Bad Bunny ft. Jhay Cortez"))
        assertEquals("Bad Bunny", Coleccion.artistaPrincipal("Bad Bunny & Jhay Cortez"))
        assertEquals("Bad Bunny", Coleccion.artistaPrincipal("Bad Bunny, Jhay Cortez"))
        assertEquals("Bad Bunny", Coleccion.artistaPrincipal("Bad Bunny (feat. Jhay Cortez)"))
        assertEquals("Martin Garrix", Coleccion.artistaPrincipal("Martin Garrix x Bono"))
        assertEquals("YOASOBI", Coleccion.artistaPrincipal("YOASOBI - Topic"))
        assertEquals("Lil Nas X", Coleccion.artistaPrincipal("Lil Nas X"))
        assertEquals("Tyler, The Creator", Coleccion.artistaPrincipal("Tyler, The Creator"))
        assertEquals("Hall & Oates", Coleccion.artistaPrincipal("Hall & Oates"))
        assertEquals("", Coleccion.artistaPrincipal("<unknown>"))
        assertEquals("", Coleccion.artistaPrincipal(""))
    }

    @Test fun agrupaPorArtistaYAlbum() {
        val escuchas = mapOf(uri(1) to 3, uri(2) to 1, uri(3) to 7)
        val artistas = Coleccion.artistas(pistas, escuchas)
        assertEquals(setOf("yoasobi", "yorushika", "nengo flow"), artistas.map { it.id }.toSet())
        val yoasobi = artistas.first { it.id == "yoasobi" }
        assertEquals(2, yoasobi.cuantas)
        assertEquals(4, yoasobi.escuchas)
        assertEquals(300L, yoasobi.agregadaMs)
        assertEquals("YOASOBI", yoasobi.nombre)
        val albumes = Coleccion.albumes(pistas, escuchas)
        assertEquals(3, albumes.size)   // «Sin álbum» (vacío) no cuenta
        assertEquals(2, albumes.first { it.nombre == "The Book" }.cuantas)
        assertEquals("YOASOBI", albumes.first { it.nombre == "The Book" }.subtitulo)
        assertEquals(listOf(uri(1), uri(2)), Coleccion.pistasDe(yoasobi, pistas).map { it.uri }.sorted())
    }

    @Test fun filtrosBusquedaYOrden() {
        val playlists = listOf(Playlist(1, "Tus me gusta", 1, true), Playlist(2, "Gym", 2), Playlist(3, "Árbol", 0))
        val todo = Coleccion.armar(pistas, playlists, mapOf(uri(3) to 7, uri(1) to 2), fechas = mapOf(1L to 10L, 2L to 500L, 3L to 20L),
            contenido = mapOf(1L to listOf(uri(1)), 2L to listOf(uri(3), uri(4))),
            recientes = listOf(Reciente("artista", "yorushika", "Yorushika", "", 9_000), Reciente("playlist", "3", "Árbol", "", 8_000)))
        // sin filtro: playlists, artistas y álbumes (sin canciones sueltas)
        val sin = Coleccion.filtrar(todo)
        assertEquals(3 + 3 + 3, sin.size)
        assertTrue(sin.none { it.tipo == Tipo.CANCION })
        assertEquals(3, Coleccion.filtrar(todo, Filtro.PLAYLISTS).size)
        assertEquals(3, Coleccion.filtrar(todo, Filtro.ARTISTAS).size)
        assertEquals(3, Coleccion.filtrar(todo, Filtro.ALBUMES).size)
        // bajadas: las canciones con videoId
        assertEquals(listOf("Idol", "Monster", "Sola"), Coleccion.filtrar(todo, Filtro.BAJADAS).map { it.nombre })
        // la lupa no distingue acentos ni mayúsculas
        assertEquals(listOf("Árbol"), Coleccion.filtrar(todo, Filtro.PLAYLISTS, "arbol").map { it.nombre })
        assertEquals(listOf("Éxitos"), Coleccion.filtrar(todo, Filtro.ALBUMES, "exitos").map { it.nombre })
        // orden: «Tus me gusta» siempre primero
        val az = Coleccion.ordenar(Coleccion.filtrar(todo, Filtro.PLAYLISTS), Orden.AZ)
        assertEquals(listOf("Tus me gusta", "Árbol", "Gym"), az.map { it.nombre })
        val agregadas = Coleccion.ordenar(Coleccion.filtrar(todo, Filtro.PLAYLISTS), Orden.AGREGADAS)
        assertEquals(listOf("Tus me gusta", "Gym", "Árbol"), agregadas.map { it.nombre })
        val mas = Coleccion.ordenar(Coleccion.filtrar(todo, Filtro.ARTISTAS), Orden.MAS_ESCUCHADAS)
        assertEquals(listOf("Yorushika", "YOASOBI"), mas.take(2).map { it.nombre })
        // recientes: lo último tocado (Yorushika a las 9000) gana a lo agregado
        val rec = Coleccion.ordenar(Coleccion.filtrar(todo, Filtro.ARTISTAS), Orden.RECIENTES)
        assertEquals("Yorushika", rec.first().nombre)
        assertEquals("Ñengo Flow", rec[1].nombre)   // el siguiente es el agregado más nuevo (400)
        // las playlists llevan sus escuchas (suma de sus canciones)
        assertEquals(7, todo.first { it.tipo == Tipo.PLAYLIST && it.id == "2" }.escuchas)
    }
}
