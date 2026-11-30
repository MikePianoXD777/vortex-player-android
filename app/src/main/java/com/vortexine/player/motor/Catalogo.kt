package com.vortexine.player.motor

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * 3: las páginas de artista y de álbum de YouTube Music con caché de 1 día (una carpeta del teléfono, un
 * archivo por artista o álbum). Si ya pasó el día y no hay internet, se muestra lo guardado aunque esté viejo;
 * si no hay nada guardado, lanza IOException (la interfaz muestra solo lo tuyo).
 */
class Catalogo(
    private val dir: File,
    private val ahora: () -> Long = System::currentTimeMillis,
    private val pedirArtista: (String, String) -> YtMusic.PaginaArtista = { id, nombre -> YtMusic.paginaArtista(id, nombre) },
    private val pedirAlbum: (String) -> YtMusic.PaginaAlbum = { id -> YtMusic.paginaAlbum(id) },
) {
    fun artista(id: String, nombre: String = ""): YtMusic.PaginaArtista {
        val f = archivo("artista", id)
        val guardado = leer(f)
        if (guardado != null && ahora() - guardado.first < DIA_MS) return artistaDeJson(guardado.second)
        return try {
            pedirArtista(id, nombre).also { guardar(f, artistaAJson(it)) }
        } catch (e: IOException) { guardado?.let { artistaDeJson(it.second) } ?: throw e }
    }

    fun album(id: String): YtMusic.PaginaAlbum {
        val f = archivo("album", id)
        val guardado = leer(f)
        if (guardado != null && ahora() - guardado.first < DIA_MS) return albumDeJson(guardado.second)
        return try {
            pedirAlbum(id).also { guardar(f, albumAJson(it)) }
        } catch (e: IOException) { guardado?.let { albumDeJson(it.second) } ?: throw e }
    }

    /** Solo lo guardado (para abrir la página al instante, sin esperar a internet). null si no hay. */
    fun artistaGuardado(id: String): YtMusic.PaginaArtista? = leer(archivo("artista", id))?.let { artistaDeJson(it.second) }
    fun albumGuardado(id: String): YtMusic.PaginaAlbum? = leer(archivo("album", id))?.let { albumDeJson(it.second) }

    private fun archivo(clase: String, id: String) = File(dir, "$clase-${id.replace(Regex("[^\\w-]"), "_")}.json")

    private fun leer(f: File): Pair<Long, JSONObject>? = runCatching {
        if (!f.exists()) null else JSONObject(f.readText()).let { it.getLong("cuando") to it.getJSONObject("datos") }
    }.getOrNull()

    private fun guardar(f: File, datos: JSONObject) {
        runCatching {
            dir.mkdirs()
            f.writeText(JSONObject().put("cuando", ahora()).put("datos", datos).toString())
        }
    }

    companion object {
        const val DIA_MS = 24L * 3600 * 1000

        private fun cancionAJson(c: Cancion) = JSONObject().put("id", c.id).put("titulo", c.titulo).put("artistas", c.artistas)
            .put("album", c.album).put("duracion", c.duracion).put("portada", c.portada)
        private fun cancionDeJson(o: JSONObject) = Cancion(o.getString("id"), o.getString("titulo"), o.optString("artistas"),
            o.optString("album"), o.optInt("duracion"), o.optString("portada"))

        private fun lanzAJson(l: YtMusic.Lanzamiento) = JSONObject().put("id", l.id).put("titulo", l.titulo).put("artista", l.artista)
            .put("tipo", l.tipo).put("anio", l.anio).put("portada", l.portada)
        private fun lanzDeJson(o: JSONObject) = YtMusic.Lanzamiento(o.getString("id"), o.optString("titulo"), o.optString("artista"),
            o.optString("tipo"), o.optInt("anio"), o.optString("portada"))

        private fun <T> lista(a: JSONArray?, f: (JSONObject) -> T): List<T> =
            if (a == null) emptyList() else (0 until a.length()).map { f(a.getJSONObject(it)) }

        fun artistaAJson(p: YtMusic.PaginaArtista) = JSONObject().put("id", p.id).put("nombre", p.nombre).put("foto", p.foto)
            .put("descripcion", p.descripcion).put("oyentes", p.oyentes)
            .put("populares", JSONArray(p.populares.map(::cancionAJson)))
            .put("albumes", JSONArray(p.albumes.map(::lanzAJson))).put("sencillos", JSONArray(p.sencillos.map(::lanzAJson)))

        fun artistaDeJson(o: JSONObject) = YtMusic.PaginaArtista(o.getString("id"), o.optString("nombre"), o.optString("foto"),
            o.optString("descripcion"), o.optString("oyentes"), lista(o.optJSONArray("populares"), ::cancionDeJson),
            lista(o.optJSONArray("albumes"), ::lanzDeJson), lista(o.optJSONArray("sencillos"), ::lanzDeJson))

        fun albumAJson(p: YtMusic.PaginaAlbum) = JSONObject().put("id", p.id).put("titulo", p.titulo).put("artista", p.artista)
            .put("artistaId", p.artistaId).put("tipo", p.tipo).put("anio", p.anio).put("portada", p.portada)
            .put("canciones", JSONArray(p.canciones.map(::cancionAJson)))

        fun albumDeJson(o: JSONObject) = YtMusic.PaginaAlbum(o.getString("id"), o.optString("titulo"), o.optString("artista"),
            o.optString("artistaId"), o.optString("tipo"), o.optInt("anio"), o.optString("portada"),
            lista(o.optJSONArray("canciones"), ::cancionDeJson))
    }
}
