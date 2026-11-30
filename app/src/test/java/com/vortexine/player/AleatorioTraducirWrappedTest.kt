package com.vortexine.player

import com.vortexine.player.motor.Escucha
import com.vortexine.player.motor.Traducir
import com.vortexine.player.motor.Wrapped
import com.vortexine.player.reproductor.Aleatorio
import com.vortexine.player.reproductor.Aleatorio.Hueco
import com.vortexine.player.reproductor.ModoAleatorio
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

/** 4: aleatorio inteligente (la parte pura). */
class AleatorioTest {
    @Test fun estadoViejoYNuevo() {
        assertEquals(ModoAleatorio.NO, Aleatorio.modoDeGuardado(null, null))
        assertEquals(ModoAleatorio.NO, Aleatorio.modoDeGuardado(null, false))
        assertEquals(ModoAleatorio.SI, Aleatorio.modoDeGuardado(null, true))      // el booleano viejo
        assertEquals(ModoAleatorio.INTELIGENTE, Aleatorio.modoDeGuardado("inteligente", false))
        assertEquals(ModoAleatorio.NO, Aleatorio.modoDeGuardado("no", true))
        assertEquals(ModoAleatorio.SI, Aleatorio.modoDeGuardado("raro", true))
        assertEquals(ModoAleatorio.SI, ModoAleatorio.NO.siguiente())
        assertEquals(ModoAleatorio.INTELIGENTE, ModoAleatorio.SI.siguiente())
        assertEquals(ModoAleatorio.NO, ModoAleatorio.INTELIGENTE.siguiente())
        assertTrue(Aleatorio.permitidoEn("playlist") && Aleatorio.permitidoEn("megusta") && !Aleatorio.permitidoEn("radio"))
    }

    private fun tuyas(vararg ids: Int) = ids.map { Hueco(it, false) }

    @Test fun unaRecomendadaPorCadaTres() {
        // suena la tuya n.º 1 (cuenta como 1 seguida); faltan 2..8 y se meten 2 recomendadas (ids 100 y 101)
        val r = Aleatorio.intercalar(tuyas(2, 3, 4, 5, 6, 7, 8), listOf(100, 101), tuyasSeguidas = 1)
        assertEquals(listOf(2, 3, 100, 4, 5, 6, 101, 7, 8), r.map { it.id })
        assertEquals(listOf(false, false, true, false, false, false, true, false, false), r.map { it.reco })
    }

    @Test fun respetaLasQueYaEstan() {
        // ya hay una recomendada (50) en la cola: el conteo se reinicia ahí
        val restante = listOf(Hueco(1, false), Hueco(50, true), Hueco(2, false), Hueco(3, false), Hueco(4, false), Hueco(5, false))
        val r = Aleatorio.intercalar(restante, listOf(100), tuyasSeguidas = 2)
        assertEquals(listOf(1, 50, 2, 3, 4, 100, 5), r.map { it.id })
        // no se pierde ni se repite ninguna
        assertEquals(restante.map { it.id }.toSet() + 100, r.map { it.id }.toSet())
    }

    @Test fun siSobranVanAlFinal() {
        val r = Aleatorio.intercalar(tuyas(1, 2), listOf(100, 101, 102), tuyasSeguidas = 0)
        assertEquals(listOf(1, 2, 100, 101, 102), r.map { it.id })
        assertEquals(listOf(100, 101), Aleatorio.intercalar(emptyList(), listOf(100, 101), 0).map { it.id })
    }

    @Test fun cuandoPedirMasYContarTuyas() {
        assertFalse(Aleatorio.faltanRecomendadas(3))
        assertTrue(Aleatorio.faltanRecomendadas(2))
        assertTrue(Aleatorio.faltanRecomendadas(0))
        val orden = listOf(Hueco(1, false), Hueco(2, true), Hueco(3, false), Hueco(4, false), Hueco(5, false))
        assertEquals(3, Aleatorio.tuyasHasta(orden, 4))
        assertEquals(0, Aleatorio.tuyasHasta(orden, 1))
        assertEquals(1, Aleatorio.tuyasHasta(orden, 0))
    }
}

/** 5: traducción y romaji, con respuestas guardadas del traductor (formato real). */
class TraducirTest {
    // Lo que contestó el traductor a «夢をみた\n\n君のこと\nこんにちは» (el japonés junta todo y la romanización va sin saltos)
    private val respJa = """[[["tuve un sueño\n\nSobre ti\nhola","夢をみた\n\n君のこと\nこんにちは",null,null,3],[null,null,null,"Yume o mita | kimi no koto | kon'nichiwa"]],null,"ja"]"""
    private val respEn = """[[["hola mundo\n","Hello world\n",null,null,3],["como estas","How are you",null,null,3]],null,"en"]"""

    @Test fun leeLaRespuesta() {
        val r = Traducir.leerRespuesta(respEn)
        assertEquals("hola mundo\ncomo estas", r.traduccion)
        assertEquals("", r.romaji)
        assertEquals("en", r.idioma)
        val j = Traducir.leerRespuesta(respJa)
        assertEquals("ja", j.idioma)
        assertTrue(j.romaji.startsWith("Yume o mita"))
    }

    @Test fun tandasDeCuatroMilCaracteres() {
        val lineas = (0 until 10).map { "x".repeat(900) } + listOf("", "corta")
        val t = Traducir.tandas(lineas)
        assertEquals(listOf(listOf(0, 1, 2, 3), listOf(4, 5, 6, 7), listOf(8, 9, 11)), t)
        assertTrue(t.all { idx -> idx.sumOf { lineas[it].length + 3 } <= 4000 })
        assertTrue(Traducir.tandas(listOf("", " ")).isEmpty())
    }

    @Test fun coreanoEmparejaPorLinea() {
        val pedidos = mutableListOf<String>()
        Traducir.pedir = { q ->
            pedidos += q
            """[[["te amo\nhola\ngracias","a",null,null,3],[null,null,null,"salanghae\nannyeonghaseyo\ngomawo"]],null,"ko"]"""
        }
        val t = Traducir.traducir(listOf("사랑해", "안녕하세요", "", "고마워"))
        assertEquals(listOf("사랑해\n안녕하세요\n고마워"), pedidos)   // las vacías no se mandan: una sola pregunta
        assertEquals("ko", t.idioma)
        assertEquals(listOf("te amo", "hola", "", "gracias"), t.traduccion)
        assertEquals(listOf("salanghae", "annyeonghaseyo", "", "gomawo"), t.romaji)
    }

    @Test fun japonesSeReintentaConBarra() {
        val pedidos = mutableListOf<String>()
        Traducir.pedir = { q ->
            pedidos += q
            if (" | " in q) """[[["tuve un sueño | Sobre ti | hola","a",null,null,3],[null,null,null,"Yume o mita | kimi no koto | kon'nichiwa"]],null,"ja"]"""
            else respJa.replace("\\n\\n", "\\n")   // sin la vacía: 3 líneas de traducción, pero la romanización viene junta
        }
        val t = Traducir.traducir(listOf("夢をみた", "", "君のこと", "こんにちは"))
        assertEquals("ja", t.idioma)
        assertEquals(listOf("tuve un sueño", "", "Sobre ti", "hola"), t.traduccion)
        assertEquals(listOf("Yume o mita", "", "kimi no koto", "kon'nichiwa"), t.romaji)
        assertEquals(2, pedidos.size)
        assertTrue(" | " in pedidos[1])
        assertTrue(t.hayTraduccion && t.hayRomaji)
        assertEquals("Sobre ti", t.linea(Traducir.Modo.TRADUCCION, 2))
        assertEquals("kimi no koto", t.linea(Traducir.Modo.PRONUNCIACION, 2))
        assertEquals("", t.linea(Traducir.Modo.ORIGINAL, 2))
    }

    @Test fun inglesSinRomajiYEspanolSinTraduccion() {
        Traducir.pedir = { respEn }
        val t = Traducir.traducir(listOf("Hello world", "How are you"))
        assertEquals(listOf("hola mundo", "como estas"), t.traduccion)
        assertTrue(t.romaji.isEmpty())
        assertFalse(t.hayRomaji)
        assertFalse(Traducir.tieneRomanizacion("en"))
        assertTrue(Traducir.tieneRomanizacion("ja") && Traducir.tieneRomanizacion("zh-CN") && Traducir.tieneRomanizacion("ru"))
        Traducir.pedir = { """[[["Hola","Hola",null,null,3]],null,"es"]""" }
        assertFalse(Traducir.traducir(listOf("Hola")).hayTraduccion)   // ya está en español: el botón no sale
    }

    @Test fun cacheJuntoALaLetra() {
        val dir = kotlin.io.path.createTempDirectory("trad").toFile()
        try {
            var llamadas = 0
            Traducir.pedir = { llamadas++; respEn }
            val f = com.vortexine.player.motor.Letras.archivoTraduccion(dir, "Idol", "YOASOBI", 213)
            assertTrue(f.name.endsWith(".trad.json"))
            val lineas = listOf("Hello world", "How are you")
            assertNull(Traducir.guardada(f, lineas))
            val a = Traducir.de(f, lineas)
            val b = Traducir.de(f, lineas)
            assertEquals(1, llamadas)
            assertEquals(a, b)
            assertNotNull(Traducir.guardada(f, lineas))
            // si la letra cambió, la caché ya no vale
            assertNull(Traducir.guardada(f, listOf("otra", "letra")))
            // sin internet: lo guardado sale y lo que no, lanza
            Traducir.pedir = { throw java.io.IOException("sin red") }
            assertEquals(a, Traducir.de(f, lineas))
            try { Traducir.de(f, listOf("otra", "letra")); org.junit.Assert.fail() } catch (_: java.io.IOException) { }
            val o = JSONObject(f.readText())
            assertEquals("en", o.getString("idioma"))
            assertEquals(2, o.getJSONArray("traduccion").length())
        } finally { dir.deleteRecursively(); Traducir.pedir = { throw IllegalStateException() } }
    }
}

/** 6: Tu 2026. */
class WrappedTest {
    private val zona = TimeZone.getTimeZone("America/Mexico_City")
    private val fecha = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").apply { timeZone = zona }
    private fun t(s: String) = fecha.parse(s)!!.time
    private fun e(cuando: String, titulo: String, artista: String, min: Int, uri: String = "u/$titulo") =
        Escucha(t(cuando), uri, titulo, artista, "p-$titulo", min * 60_000L)

    @Test fun cuandoSale() {
        assertNull(Wrapped.anioQueToca(t("2026-11-30 23:59"), zona))
        assertEquals(2026, Wrapped.anioQueToca(t("2026-12-01 00:00"), zona))
        assertEquals(2026, Wrapped.anioQueToca(t("2026-12-31 23:59"), zona))
        assertEquals(2026, Wrapped.anioQueToca(t("2027-01-31 12:00"), zona))   // en enero cuenta el año anterior
        assertNull(Wrapped.anioQueToca(t("2027-02-01 00:00"), zona))
        assertNull(Wrapped.anioQueToca(t("2026-07-04 12:00"), zona))
    }

    @Test fun numerosDelAnio() {
        val l = listOf(
            e("2026-01-05 22:00", "Idol", "YOASOBI feat. X", 4), e("2026-01-06 23:00", "Idol", "YOASOBI", 4), e("2026-02-01 10:00", "Idol", "YOASOBI", 4),
            e("2026-02-01 21:00", "Tabun", "Yorushika", 5), e("2026-03-01 02:00", "Tabun", "Yorushika", 5),
            e("2026-03-02 15:00", "Sola", "Bad Bunny", 3),
            e("2025-12-31 23:00", "Viejo", "Nadie", 600),   // otro año: no cuenta
            e("2027-01-01 00:30", "Nuevo", "Nadie", 600),   // otro año (hora local): no cuenta
        )
        val w = Wrapped.wrapped(l, 2026, zona)
        assertEquals(2026, w.anio)
        assertEquals(25, w.minutos)
        assertEquals(6, w.escuchas)
        assertEquals(5, w.dias)
        assertEquals("Idol", w.topCanciones[0].titulo)
        assertEquals(3, w.topCanciones[0].veces)
        assertEquals(12, w.topCanciones[0].minutos)
        assertEquals("u/Idol", w.topCanciones[0].ruta)
        assertEquals(listOf("Idol", "Tabun", "Sola"), w.topCanciones.map { it.titulo })
        assertEquals(listOf("YOASOBI", "Yorushika", "Bad Bunny"), w.topArtistas.map { it.artista })   // «feat.» no parte al artista
        assertEquals(12, w.topArtistas[0].minutos)
        assertEquals(2, w.mesTop)      // febrero: 4 + 5 = 9 min; enero 8, marzo 8
        assertEquals(9, w.minutosMesTop)
        assertTrue(w.nocturno)         // 22, 23, 21, 2 h = 18 de 25 min
        assertEquals(2, w.horaTop)     // 21 h y 2 h empatan con 5 min: gana la más temprana
        assertFalse(w.suficiente)      // 25 min: menos de 60, no sale
        assertFalse(Wrapped.sale(w, t("2026-12-15 10:00"), zona))
        val largo = w.copy(minutos = 60)
        assertTrue(largo.suficiente)
        assertTrue(Wrapped.sale(largo, t("2026-12-15 10:00"), zona))
        assertTrue(Wrapped.sale(largo.copy(anio = 2026), t("2027-01-20 10:00"), zona))
        assertFalse(Wrapped.sale(largo, t("2026-10-15 10:00"), zona))
        assertFalse(Wrapped.sale(largo, t("2027-02-10 10:00"), zona))
        assertFalse(Wrapped.sale(largo.copy(anio = 2025), t("2026-12-15 10:00"), zona))
    }

    @Test fun conPocoNoSale() {
        val w = Wrapped.wrapped(listOf(e("2026-05-01 10:00", "A", "B", 30), e("2026-05-02 10:00", "A", "B", 29)), 2026, zona)
        assertEquals(59, w.minutos)
        assertFalse(w.suficiente)
        assertFalse(Wrapped.sale(w, t("2026-12-10 10:00"), zona))
        val vacio = Wrapped.wrapped(emptyList(), 2026, zona)
        assertEquals(0, vacio.minutos)
        assertTrue(vacio.topCanciones.isEmpty())
    }

    @Test fun diurnoYTop() {
        val l = (1..60).map { e("2026-06-%02d 1%d:00".format(1 + it % 28, it % 5), "C${it % 3}", "A", 2) }
        val w = Wrapped.wrapped(l, 2026, zona, n = 3)
        assertFalse(w.nocturno)
        assertEquals(6, w.mesTop)
        assertEquals(3, w.topCanciones.size)
        assertTrue(w.topCanciones.all { it.veces == 20 })
        assertEquals(120, w.minutos)
        assertEquals(1, w.topArtistas.size)
        assertEquals(setOf("u/C0", "u/C1", "u/C2"), Wrapped.rutasDelTop(l, 2026, zona).toSet())
        assertEquals(2, Wrapped.rutasDelTop(l, 2026, zona, n = 2).size)
    }
}
