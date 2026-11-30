package com.vortexine.player.motor

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 2.1: lo último que tocaste (hasta 20 «contextos»), el más nuevo primero y sin repetidos: la misma pareja
 * `tipo` + `id` sube arriba. Es lo que muestra «Recientes» en Inicio. Se guarda en las preferencias de
 * «ajustes» (como «seguir donde te quedaste»), en la llave `recientes`.
 */
object Recientes {
    const val MAXIMO = 20
    private const val LLAVE = "recientes"

    val TIPOS = setOf("playlist", "artista", "album", "mezcla", "radio", "cancion", "megusta")

    /** Un contexto tocado: una playlist, un artista, un álbum, una mezcla, una radio, una canción o «Tus me gusta». */
    data class Reciente(val tipo: String, val id: String, val nombre: String, val portada: String = "", val cuando: Long = 0)

    // --- lógica pura (con pruebas) -------------------------------------------------------------------

    /** `nuevo` va arriba; si ya estaba (mismo tipo e id) se quita de donde estaba. Se recorta a `max`. */
    fun anotar(lista: List<Reciente>, nuevo: Reciente, max: Int = MAXIMO): List<Reciente> =
        (listOf(nuevo) + lista.filterNot { it.tipo == nuevo.tipo && it.id == nuevo.id }).take(max)

    /** Quita uno (por ejemplo, una playlist que borraste). */
    fun quitar(lista: List<Reciente>, tipo: String, id: String): List<Reciente> =
        lista.filterNot { it.tipo == tipo && it.id == id }

    fun aJson(lista: List<Reciente>): String = JSONArray(lista.map {
        JSONObject().put("tipo", it.tipo).put("id", it.id).put("nombre", it.nombre)
            .put("portada", it.portada).put("cuando", it.cuando)
    }).toString()

    /** Lee lo guardado; lo que venga roto o sin tipo/id se ignora (nunca lanza). */
    fun deJson(texto: String?): List<Reciente> {
        if (texto.isNullOrBlank()) return emptyList()
        return runCatching {
            val a = JSONArray(texto)
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val tipo = o.optString("tipo"); val id = o.optString("id")
                if (tipo.isEmpty() || id.isEmpty()) null
                else Reciente(tipo, id, o.optString("nombre"), o.optString("portada"), o.optLong("cuando"))
            }
        }.getOrDefault(emptyList()).take(MAXIMO)
    }

    // --- en el teléfono -------------------------------------------------------------------------------

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE)

    fun leer(ctx: Context): List<Reciente> = deJson(prefs(ctx).getString(LLAVE, null))

    /** Se llama al empezar a tocar desde un contexto. Devuelve la lista nueva. */
    @Synchronized
    fun anotar(ctx: Context, tipo: String, id: String, nombre: String, portada: String = "",
               cuando: Long = System.currentTimeMillis()): List<Reciente> {
        val nueva = anotar(leer(ctx), Reciente(tipo, id, nombre, portada, cuando))
        prefs(ctx).edit().putString(LLAVE, aJson(nueva)).apply()
        return nueva
    }

    @Synchronized
    fun quitar(ctx: Context, tipo: String, id: String) {
        prefs(ctx).edit().putString(LLAVE, aJson(quitar(leer(ctx), tipo, id))).apply()
    }
}
