package com.vortexine.player

import com.vortexine.player.interfaz.agruparAlbumes
import com.vortexine.player.interfaz.agruparArtistas
import com.vortexine.player.interfaz.artistaPrincipal
import com.vortexine.player.interfaz.saludoDeLaHora
import com.vortexine.player.motor.Pista
import com.vortexine.player.reproductor.Aleatorio
import com.vortexine.player.reproductor.ModoAleatorio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** La lógica de las pantallas nuevas (Inicio, aleatorio de 3 estados) que se puede probar sin Android. */
class InterfazLogicaTest {
    private fun p(t: String, a: String, al: String = "") = Pista("u/$t", t, a, al, 90_000, 1)

    @Test fun saludoSegunLaHora() {
        assertEquals("Buenos días", saludoDeLaHora(5))
        assertEquals("Buenos días", saludoDeLaHora(11))
        assertEquals("Buenas tardes", saludoDeLaHora(12))
        assertEquals("Buenas tardes", saludoDeLaHora(18))
        assertEquals("Buenas noches", saludoDeLaHora(19))
        assertEquals("Buenas noches", saludoDeLaHora(3))
    }

    @Test fun artistaPrincipalQuitaColaboraciones() {
        assertEquals("Luna Vega", artistaPrincipal("Luna Vega feat. Dani Rey"))
        assertEquals("Luna Vega", artistaPrincipal("Luna Vega, Dani Rey"))
        assertEquals("Luna Vega", artistaPrincipal("Luna Vega & Dani Rey"))
        assertEquals("Luna Vega", artistaPrincipal("Luna Vega"))
    }

    @Test fun tusArtistasAgrupaYOrdenaPorCanciones() {
        val g = agruparArtistas(listOf(p("a", "Luna Vega"), p("b", "Los Cometas"), p("c", "Luna Vega feat. X"), p("d", "")))
        assertEquals(listOf("Luna Vega", "Los Cometas"), g.map { it.nombre })
        assertEquals(2, g[0].pistas.size)
    }

    @Test fun tusAlbumesSeparaPorArtista() {
        val g = agruparAlbumes(listOf(p("a", "X", "Mareas"), p("b", "X", "Mareas"), p("c", "Y", "Mareas"), p("d", "Z", "")))
        assertEquals(2, g.size)
        assertEquals(2, g.first { it.artista == "X" }.pistas.size)
    }

    @Test fun elAleatorioCiclaNoSiInteligente() {
        assertEquals(ModoAleatorio.SI, ModoAleatorio.NO.siguiente())
        assertEquals(ModoAleatorio.INTELIGENTE, ModoAleatorio.SI.siguiente())
        assertEquals(ModoAleatorio.NO, ModoAleatorio.INTELIGENTE.siguiente())
    }

    @Test fun elInteligenteSoloVaEnPlaylistArtistaAlbumYMeGusta() {
        for (t in listOf("playlist", "artista", "album", "megusta")) assertTrue(t, Aleatorio.permitidoEn(t))
        for (t in listOf("biblioteca", "mezcla", "radio", "")) assertFalse(t, Aleatorio.permitidoEn(t))
    }
}
