package com.vortexine.player.motor

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * 5: la letra traducida al español y su pronunciación (romaji, romanización del coreano, cirílico…), con el
 * traductor gratis de Google (el mismo que usa la PC). Se pide por tandas de hasta 4 000 caracteres y se
 * empareja por línea. Se guarda junto a la letra (`.trad.json`): sin internet sale lo que ya esté guardado.
 */
object Traducir {
    const val URL = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=es&dt=t&dt=rm"
    const val MAX_TANDA = 4000

    /** Lo que se muestra debajo de cada línea. */
    enum class Modo(val clave: String) {
        ORIGINAL("original"), TRADUCCION("traduccion"), PRONUNCIACION("pronunciacion");
        companion object { fun deClave(t: String?) = entries.firstOrNull { it.clave == t } ?: ORIGINAL }
    }

    /**
     * `idioma`: el que detectó el traductor («ja», «en»…). `traduccion` y `romaji` van línea por línea, igual que
     * la letra (las líneas vacías quedan vacías); `romaji` está vacía si el idioma no tiene romanización.
     */
    data class Traduccion(val idioma: String, val traduccion: List<String>, val romaji: List<String>) {
        /** Si ya está en español, el botón «Traducción» no sale. */
        val hayTraduccion get() = !idioma.startsWith("es") && traduccion.any { it.isNotBlank() }
        val hayRomaji get() = romaji.any { it.isNotBlank() }
        fun linea(modo: Modo, i: Int): String = when (modo) {
            Modo.ORIGINAL -> ""
            Modo.TRADUCCION -> traduccion.getOrElse(i) { "" }
            Modo.PRONUNCIACION -> romaji.getOrElse(i) { "" }
        }
    }

    /** Para las pruebas: cómo se le pregunta al traductor (el cuerpo es `q=…`). */
    var pedir: (String) -> String = { q -> Red.pedirForm(URL, mapOf("q" to q)) }

    /** Idiomas que tienen romanización (el traductor la da para estos). */
    private val ROMANIZABLES = setOf("ja", "ko", "zh", "zh-cn", "zh-tw", "ru", "uk", "be", "bg", "sr", "mk", "el", "ar", "fa", "ur",
        "he", "iw", "hi", "bn", "ta", "te", "th", "kn", "ml", "mr", "gu", "pa", "ne", "my", "km", "lo", "ka", "hy", "mn", "yi", "kk", "ky", "tg")
    fun tieneRomanizacion(idioma: String) = idioma.lowercase() in ROMANIZABLES || idioma.lowercase().substringBefore('-') in ROMANIZABLES

    // --- respuesta del traductor ------------------------------------------------------------------------

    /** (traducción, romanización del original, idioma detectado) de una respuesta; los textos van con sus «\n». */
    data class Respuesta(val traduccion: String, val romaji: String, val idioma: String)

    fun leerRespuesta(texto: String): Respuesta {
        val raiz = JSONArray(texto)
        val segmentos = raiz.optJSONArray(0) ?: JSONArray()
        val trad = StringBuilder()
        val rom = StringBuilder()
        for (i in 0 until segmentos.length()) {
            val s = segmentos.optJSONArray(i) ?: continue
            if (s.optString(0, "").isNotEmpty() && !s.isNull(0)) trad.append(s.getString(0))
            // la romanización viene en un segmento aparte: [null, null, <de la traducción>, <del original>]
            if (!s.isNull(3) && s.optString(3).isNotEmpty()) rom.append(s.getString(3))
        }
        return Respuesta(trad.toString(), rom.toString(), raiz.optString(2, "").takeUnless { raiz.isNull(2) }.orEmpty())
    }

    /** Parte las líneas (sin las vacías) en tandas de máximo `max` caracteres; devuelve los índices de cada tanda. */
    fun tandas(lineas: List<String>, max: Int = MAX_TANDA): List<List<Int>> {
        val salida = mutableListOf<MutableList<Int>>()
        var largo = 0
        for ((i, l) in lineas.withIndex()) {
            if (l.isBlank()) continue
            val n = l.length + 3   // el separador
            if (salida.isEmpty() || largo + n > max) { salida.add(mutableListOf()); largo = 0 }
            salida.last() += i; largo += n
        }
        return salida
    }

    private fun partir(texto: String, separador: String, esperadas: Int): List<String>? {
        val partes = (if (separador == "\n") texto.split("\n") else texto.split("|")).map { it.trim() }.toMutableList()
        // a veces el traductor deja un salto de línea de más al final
        var sobran = partes.size - esperadas
        while (sobran > 0 && partes.last().isEmpty()) { partes.removeAt(partes.size - 1); sobran-- }
        return partes.takeIf { it.size == esperadas }
    }

    /**
     * Una tanda: primero con líneas separadas por salto de línea; si el traductor junta líneas (el japonés),
     * se repite separando con « | ». `null` en una parte si no hubo forma de emparejarla línea por línea.
     */
    private fun tanda(lineas: List<String>): Triple<List<String>?, List<String>?, String> {
        var trad: List<String>? = null
        var rom: List<String>? = null
        var idioma = ""
        var sinRomaji = false
        for (sep in listOf("\n", " | ")) {
            val r = leerRespuesta(pedir(lineas.joinToString(sep)))
            if (idioma.isEmpty()) idioma = r.idioma
            if (trad == null) trad = partir(r.traduccion, sep, lineas.size)
            if (rom == null && r.romaji.isNotEmpty()) rom = partir(r.romaji, sep, lineas.size)
            if (r.romaji.isEmpty()) sinRomaji = true
            if (trad != null && (rom != null || sinRomaji)) break
        }
        return Triple(trad, rom, idioma)
    }

    /** Traduce una letra (una línea de texto por elemento, vacías incluidas). Lanza IOException sin internet. */
    fun traducir(lineas: List<String>): Traduccion {
        val trad = MutableList(lineas.size) { "" }
        val rom = MutableList(lineas.size) { "" }
        var idioma = ""
        for (indices in tandas(lineas)) {
            val (t, r, i) = tanda(indices.map { lineas[it].trim() })
            if (idioma.isEmpty()) idioma = i
            t?.forEachIndexed { k, x -> trad[indices[k]] = x }
            r?.forEachIndexed { k, x -> rom[indices[k]] = if (x.equals(lineas[indices[k]].trim(), true)) "" else x }
        }
        if (idioma.startsWith("es")) trad.replaceAll { "" }
        return Traduccion(idioma, trad, if (rom.any { it.isNotBlank() }) rom else emptyList())
    }

    // --- caché junto a la letra -----------------------------------------------------------------------

    private fun huella(lineas: List<String>) = MessageDigest.getInstance("SHA-1").digest(lineas.joinToString("\n").toByteArray())
        .joinToString("") { "%02x".format(it) }.take(16)

    private fun leerCache(f: File, lineas: List<String>): Traduccion? = runCatching {
        if (!f.exists()) return null
        val o = JSONObject(f.readText())
        if (o.optString("huella") != huella(lineas)) return null
        fun lista(a: JSONArray?) = if (a == null) emptyList() else (0 until a.length()).map { a.getString(it) }
        Traduccion(o.optString("idioma"), lista(o.optJSONArray("traduccion")), lista(o.optJSONArray("romaji")))
    }.getOrNull()

    /** Solo lo que ya está guardado para esa letra (sin internet). */
    fun guardada(archivo: File, lineas: List<String>): Traduccion? = leerCache(archivo, lineas)

    /**
     * La traducción guardada o, si no hay, la pide y la guarda. `archivo`: de `Letras.archivoTraduccion`.
     * Lanza IOException sin internet (y no guarda nada).
     */
    fun de(archivo: File, lineas: List<String>): Traduccion {
        leerCache(archivo, lineas)?.let { return it }
        val t = traducir(lineas)
        runCatching {
            archivo.parentFile?.mkdirs()
            archivo.writeText(JSONObject().put("huella", huella(lineas)).put("idioma", t.idioma)
                .put("traduccion", JSONArray(t.traduccion)).put("romaji", JSONArray(t.romaji)).toString())
        }
        return t
    }

    // --- el modo elegido --------------------------------------------------------------------------------

    fun modo(ctx: Context): Modo = Modo.deClave(ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE).getString("letra_modo", null))
    fun ponerModo(ctx: Context, m: Modo) = ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE).edit().putString("letra_modo", m.clave).apply()
}
