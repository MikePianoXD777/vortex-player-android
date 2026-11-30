package com.vortexine.player.motor

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/** Una canción encontrada en línea (YouTube Music, YouTube o Spotify). */
data class Cancion(
    val id: String,
    val titulo: String,
    val artistas: String = "",
    val album: String = "",
    val duracion: Int = 0,
    val portada: String = "",
) {
    val url get() = "https://music.youtube.com/watch?v=$id"
}

/**
 * Buscar, recomendar y leer enlaces, igual que `descargas.py` de Vortex Player en la PC.
 * YouTube Music por su API web (`youtubei/v1`), sin llave ni cuenta. Spotify por su página «embed»:
 * solo se leen los nombres y cada canción se busca en YouTube Music.
 */
object YtMusic {
    private const val CLIENTE = """{"clientName":"WEB_REMIX","clientVersion":"1.20251020.01.00","hl":"es","gl":"MX"}"""
    private const val SOLO_CANCIONES = "EgWKAQIIAWoQEAMQBBAJEAoQBRAREBUQFQ=="   // el filtro «Canciones» de su página

    /** Para las pruebas: cambia cómo se piden las cosas a internet. */
    var pedir: (String, String) -> String = Red::pedirJson
    var bajarTexto: (String) -> String = Red::bajarTexto

    // --- enlaces -------------------------------------------------------------------------------------

    data class Enlace(val fuente: String, val clase: String, val id: String)

    /** («spotify» | «youtube», clase, id) o null si no es un enlace que se pueda bajar. */
    fun tipoDe(texto: String): Enlace? {
        val url = texto.trim()
        Regex("^spotify:(track|album|playlist):([A-Za-z0-9]+)$").find(url)?.let {
            return Enlace("spotify", it.groupValues[1], it.groupValues[2])
        }
        val u = runCatching { URI(if ("://" in url) url else "https://$url") }.getOrNull() ?: return null
        val host = (u.host ?: "").lowercase()
        val ruta = u.path ?: ""
        val q = (u.rawQuery ?: "").split("&").mapNotNull {
            val p = it.split("=", limit = 2); if (p.size == 2) p[0] to URLDecoder.decode(p[1], "UTF-8") else null
        }.toMap()
        if (host == "open.spotify.com") {
            val m = Regex("/(track|album|playlist)/([A-Za-z0-9]+)").find(ruta) ?: return null
            return Enlace("spotify", m.groupValues[1], m.groupValues[2])
        }
        if (host == "youtu.be") return Enlace("youtube", "cancion", ruta.trim('/'))
        if (host.endsWith("youtube.com")) {
            if (ruta == "/watch" && q["v"] != null) return Enlace("youtube", "cancion", q.getValue("v"))
            if (ruta == "/playlist" && q["list"] != null) return Enlace("youtube", "playlist", q.getValue("list"))
            // 1.6: una playlist compartida (enlacesPlaylist); el id es «nombre\nid1,id2,…»
            if (ruta == "/watch_videos" && q["video_ids"] != null)
                return Enlace("youtube", "compartida", q["title"].orEmpty().ifBlank { "Playlist compartida" } + "\n" + q.getValue("video_ids"))
            Regex("^/(?:browse|channel)/([\\w-]+)").find(ruta)?.let { return Enlace("youtube", "playlist", it.groupValues[1]) }
            Regex("^/shorts/([\\w-]+)").find(ruta)?.let { return Enlace("youtube", "cancion", it.groupValues[1]) }
        }
        return null
    }

    private const val POR_ENLACE = 50   // YouTube no toma más de 50 en una playlist sin cuenta

    private fun cifrar(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20").replace("%2C", ",")

    /**
     * 1.6: la playlist como enlace(s) de YouTube que abre cualquiera, sin cuenta (YouTube arma la lista al
     * abrirlo), y que Vortex Player, aquí o en la PC, baja entero con su nombre. De 50 en 50.
     */
    fun enlacesPlaylist(nombre: String, ids: List<String>): List<String> {
        val partes = ids.filter { it.isNotEmpty() }.distinct().chunked(POR_ENLACE)
        return partes.mapIndexed { i, parte ->
            val titulo = if (partes.size == 1) nombre else "$nombre (${i + 1}/${partes.size})"
            "https://www.youtube.com/watch_videos?video_ids=${parte.joinToString(",")}&title=${cifrar(titulo)}"
        }
    }

    // --- Spotify -------------------------------------------------------------------------------------

    data class PistaSpotify(val titulo: String, val artistas: String, val duracion: Int)

    /** (nombre, pistas) desde la página «embed» de Spotify. */
    fun leerSpotify(pagina: String): Pair<String, List<PistaSpotify>> {
        val m = Regex("<script id=\"__NEXT_DATA__\"[^>]*>(.*?)</script>", RegexOption.DOT_MATCHES_ALL).find(pagina)
            ?: throw IllegalStateException("Spotify cambió su página: no encontré la lista de canciones")
        var crudo = m.groupValues[1]
        if (crudo.trimStart().startsWith("&")) crudo = android.text.Html.fromHtml(crudo).toString()
        val entidad = JSONObject(crudo).getJSONObject("props").getJSONObject("pageProps")
            .getJSONObject("state").getJSONObject("data").getJSONObject("entity")
        val nombre = entidad.optString("name").ifEmpty { entidad.optString("title") }.ifEmpty { "Spotify" }
        val pistas = mutableListOf<PistaSpotify>()
        val lista = entidad.optJSONArray("trackList") ?: JSONArray()
        for (i in 0 until lista.length()) {
            val t = lista.getJSONObject(i)
            pistas += PistaSpotify(t.optString("title"), t.optString("subtitle").replace(' ', ' '),
                Math.round(t.optLong("duration") / 1000.0).toInt())
        }
        if (pistas.isEmpty() && entidad.optString("type") == "track") {
            val arts = entidad.optJSONArray("artists") ?: JSONArray()
            val nombres = (0 until arts.length()).joinToString(", ") { arts.getJSONObject(it).optString("name") }
            pistas += PistaSpotify(nombre, nombres, Math.round(entidad.optLong("duration") / 1000.0).toInt())
        }
        return nombre to pistas.filter { it.titulo.isNotEmpty() }
    }

    fun pistasSpotify(clase: String, id: String) = leerSpotify(bajarTexto("https://open.spotify.com/embed/$clase/$id"))

    // --- buscar --------------------------------------------------------------------------------------

    private fun todos(o: Any?, clave: String, salida: MutableList<JSONObject> = mutableListOf()): MutableList<JSONObject> {
        when (o) {
            is JSONObject -> for (k in o.keys()) {
                val v = o.get(k)
                if (k == clave && v is JSONObject) salida += v
                todos(v, clave, salida)
            }
            is JSONArray -> for (i in 0 until o.length()) todos(o.get(i), clave, salida)
        }
        return salida
    }

    private fun runs(o: JSONObject?): String {
        val r = o?.optJSONArray("runs") ?: return ""
        return (0 until r.length()).joinToString("") { r.getJSONObject(it).optString("text") }
    }

    /** «3:34» o «1:02:03» → segundos (0 si no es una duración). */
    fun segundos(texto: String): Int {
        val t = texto.trim()
        if (!Regex("\\d{1,2}(:\\d{2}){1,2}").matches(t)) return 0
        return t.split(":").fold(0) { s, p -> s * 60 + p.toInt() }
    }

    private fun portadaGrande(fotos: JSONArray?): String {
        if (fotos == null || fotos.length() == 0) return ""
        // Vienen a 60 px: se piden a 226, el tamaño de su lista grande
        return fotos.getJSONObject(fotos.length() - 1).optString("url").replace(Regex("=w\\d+-h\\d+"), "=w226-h226")
    }

    /** Las canciones de una respuesta de búsqueda de YouTube Music. */
    fun leerBusqueda(respuesta: String): List<Cancion> {
        val canciones = mutableListOf<Cancion>()
        for (it in todos(JSONObject(respuesta), "musicResponsiveListItemRenderer")) {
            val vid = it.optJSONObject("playlistItemData")?.optString("videoId").orEmpty()
            val cols = it.optJSONArray("flexColumns") ?: continue
            val columnas = (0 until cols.length()).map {
                runs(cols.getJSONObject(it).optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text"))
            }
            if (vid.isEmpty() || columnas.isEmpty() || columnas[0].isEmpty()) continue
            // La segunda columna: «Artista • Álbum • 3:34» (con «Canción •» delante si no va filtrada)
            var datos = (columnas.getOrNull(1) ?: "").split("•").map { it.trim() }
                .filter { it.isNotEmpty() && it != "Canción" && it != "Song" }
            val dur = datos.lastOrNull()?.let { segundos(it) } ?: 0
            if (dur > 0) datos = datos.dropLast(1)
            val fotos = it.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
            canciones += Cancion(vid, columnas[0], datos.getOrElse(0) { "" }, datos.getOrElse(1) { "" }, dur, portadaGrande(fotos))
        }
        return canciones
    }

    private fun contexto() = JSONObject().put("client", JSONObject(CLIENTE))

    /** Canciones de YouTube Music. Lanza IOException sin conexión. */
    fun buscar(texto: String, n: Int = 20): List<Cancion> {
        val q = texto.trim().split(Regex("\\s+")).joinToString(" ")
        if (q.isEmpty()) return emptyList()
        val cuerpo = JSONObject().put("context", contexto()).put("query", q).put("params", SOLO_CANCIONES)
        val r = pedir("https://music.youtube.com/youtubei/v1/search?prettyPrint=false", cuerpo.toString())
        return leerBusqueda(r).take(n)
    }

    // --- recomendaciones -----------------------------------------------------------------------------

    /** Las canciones de la «radio» de YouTube Music (lo que su página pone en «A continuación»). */
    fun leerRadio(respuesta: String): List<Cancion> {
        val canciones = mutableListOf<Cancion>()
        for (it in todos(JSONObject(respuesta), "playlistPanelVideoRenderer")) {
            val vid = it.optString("videoId")
            val titulo = runs(it.optJSONObject("title"))
            if (vid.isEmpty() || titulo.isEmpty()) continue
            val datos = runs(it.optJSONObject("longBylineText")).split("•").map { it.trim() }
                .filter { it.isNotEmpty() && !Regex("\\d{4}").matches(it) }
            canciones += Cancion(vid, titulo, datos.getOrElse(0) { "" }, datos.getOrElse(1) { "" },
                segundos(runs(it.optJSONObject("lengthText"))),
                portadaGrande(it.optJSONObject("thumbnail")?.optJSONArray("thumbnails")))
        }
        return canciones
    }

    fun radio(videoId: String): List<Cancion> {
        val cuerpo = JSONObject().put("context", contexto()).put("videoId", videoId)
            .put("playlistId", "RDAMVM$videoId").put("isAudioOnly", true)
        val r = pedir("https://music.youtube.com/youtubei/v1/next?prettyPrint=false", cuerpo.toString())
        return leerRadio(r).filter { it.id != videoId }
    }

    /** Para reconocer la misma canción aunque venga de otro lado: «idol (from oshi no ko)» ≈ «idol». */
    /** 1.3: con el título limpio, «YOASOBI - アイドル (Official Music Video)» de «YOASOBI - Topic» ≈ «アイドル» de «YOASOBI». */
    fun clave(titulo: String, artista: String): String {
        val t = Letras.tituloLimpio(titulo, artista).lowercase().replace(Regex("[(\\[].*?[)\\]]|\\s-\\s.*$"), "")
        return t.replace(Regex("\\W+"), "") + "|" + Letras.limpiarArtista(artista).lowercase().replace(Regex("\\W+"), "")
    }

    data class Semilla(val id: String, val titulo: String, val artista: String)

    /**
     * Recomendaciones para unas canciones de semilla: las radios de cada una, intercaladas, sin repetir y sin
     * lo que ya tienes. Las semillas sin id (tus archivos) se buscan primero en YouTube Music.
     */
    fun recomendar(semillas: List<Semilla>, tienes: List<Semilla>, n: Int = 20): List<Cancion> {
        val ids = mutableListOf<String>()
        for (s in semillas) {
            val vid = s.id.ifEmpty {
                runCatching { buscar("${s.artista} ${s.titulo}", 1).firstOrNull()?.id }.getOrNull().orEmpty()
            }
            if (vid.isNotEmpty() && vid !in ids) ids += vid
        }
        if (ids.isEmpty()) return emptyList()
        val radios = mutableListOf<List<Cancion>>()
        var error: Exception? = null
        for (vid in ids) runCatching { radios += radio(vid) }.onFailure { error = it as? Exception }
        if (radios.isEmpty()) throw error ?: java.io.IOException("Sin conexión con YouTube")
        val yaIds = tienes.map { it.id }.filter { it.isNotEmpty() }.toSet() + ids
        val yaClaves = tienes.map { clave(it.titulo, it.artista) }.toSet()
        val salida = mutableListOf<Cancion>()
        val vistas = mutableSetOf<String>()
        for (fila in 0 until radios.maxOf { it.size }) for (r in radios) {
            val c = r.getOrNull(fila) ?: continue
            val k = clave(c.titulo, c.artistas)
            if (c.id in yaIds || k in yaClaves || c.id in vistas || k in vistas) continue
            vistas += c.id; vistas += k
            salida += c
            if (salida.size >= n) return salida
        }
        return salida
    }

    // --- 1.5: lo nuevo de tus artistas -----------------------------------------------------------------

    /** Un álbum, single o EP («MPREb…») de un artista. */
    data class Lanzamiento(val id: String, val titulo: String, val artista: String, val tipo: String, val anio: Int, val portada: String)

    /** El id del canal del artista en YouTube Music («UC…»), o "" si no lo encuentra. */
    fun artistaId(nombre: String): String {
        val cuerpo = JSONObject().put("context", contexto()).put("query", nombre).put("params", "EgWKAQIgAWoKEAkQBRAKEAMQBA%3D%3D")
        val r = JSONObject(pedir("https://music.youtube.com/youtubei/v1/search?prettyPrint=false", cuerpo.toString()))
        return todos(r, "musicResponsiveListItemRenderer").map {
            it.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
        }.firstOrNull { it.startsWith("UC") }.orEmpty()
    }

    /** Lo que muestra la página del artista: sus álbumes, singles y EP, los más nuevos primero. */
    fun leerLanzamientos(respuesta: String, artista: String): List<Lanzamiento> {
        val salida = mutableListOf<Lanzamiento>()
        for (estante in todos(JSONObject(respuesta), "musicCarouselShelfRenderer")) {
            val cont = estante.optJSONArray("contents") ?: continue
            for (k in 0 until cont.length()) {
                val it = cont.getJSONObject(k).optJSONObject("musicTwoRowItemRenderer") ?: continue
                val id = it.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
                if (!id.startsWith("MPREb")) continue
                val sub = runs(it.optJSONObject("subtitle"))
                val tipo = when { "EP" in sub -> "EP"; Regex("Single|Sencillo").containsMatchIn(sub) -> "Single"; else -> "Álbum" }
                val fotos = it.optJSONObject("thumbnailRenderer")?.optJSONObject("musicThumbnailRenderer")
                    ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                salida += Lanzamiento(id, runs(it.optJSONObject("title")), artista, tipo,
                    Regex("\\b(19|20)\\d\\d\\b").find(sub)?.value?.toInt() ?: 0, portadaGrande(fotos))
            }
        }
        return salida.sortedByDescending { it.anio }
    }

    fun lanzamientos(canal: String, artista: String): List<Lanzamiento> = leerLanzamientos(
        pedir("https://music.youtube.com/youtubei/v1/browse?prettyPrint=false",
            JSONObject().put("context", contexto()).put("browseId", canal).toString()), artista)

    /** Las canciones de un álbum o single: [Cancion] con la portada y el artista del lanzamiento. */
    fun leerCancionesDe(respuesta: String, l: Lanzamiento): List<Cancion> =
        todos(JSONObject(respuesta), "musicResponsiveListItemRenderer").mapNotNull {
            val vid = it.optJSONObject("playlistItemData")?.optString("videoId").orEmpty()
            val col = it.optJSONArray("flexColumns")?.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            val titulo = runs(col?.optJSONObject("text"))
            if (vid.isEmpty() || titulo.isEmpty()) null else Cancion(vid, titulo, l.artista, l.titulo, 0, l.portada)
        }

    fun cancionesDe(l: Lanzamiento): List<Cancion> = leerCancionesDe(
        pedir("https://music.youtube.com/youtubei/v1/browse?prettyPrint=false",
            JSONObject().put("context", contexto()).put("browseId", l.id).toString()), l)

    /** La letra que muestra YouTube Music (pestaña «Letra», de Musixmatch); sin tiempos. null si no tiene. */
    fun letra(videoId: String): String? {
        val n = JSONObject(pedir("https://music.youtube.com/youtubei/v1/next?prettyPrint=false",
            JSONObject().put("context", contexto()).put("videoId", videoId).put("isAudioOnly", true).toString()))
        val tabs = n.optJSONObject("contents")?.optJSONObject("singleColumnMusicWatchNextResultsRenderer")
            ?.optJSONObject("tabbedRenderer")?.optJSONObject("watchNextTabbedResultsRenderer")?.optJSONArray("tabs") ?: return null
        val id = (0 until tabs.length()).map { tabs.getJSONObject(it).optJSONObject("tabRenderer")?.optJSONObject("endpoint")
            ?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty() }.firstOrNull { it.startsWith("MPLY") } ?: return null
        val b = JSONObject(pedir("https://music.youtube.com/youtubei/v1/browse?prettyPrint=false",
            JSONObject().put("context", contexto()).put("browseId", id).toString()))
        val sec = b.optJSONObject("contents")?.optJSONObject("sectionListRenderer")?.optJSONArray("contents") ?: return null
        for (i in 0 until sec.length()) {
            val runs = sec.getJSONObject(i).optJSONObject("musicDescriptionShelfRenderer")?.optJSONObject("description")?.optJSONArray("runs") ?: continue
            return (0 until runs.length()).joinToString("") { runs.getJSONObject(it).optString("text") }.takeIf { it.isNotBlank() }
        }
        return null
    }

    // --- 3: páginas de artista y de álbum ---------------------------------------------------------------

    /** La página de un artista: su foto, lo más popular y sus álbumes y sencillos (los más nuevos primero). */
    data class PaginaArtista(
        val id: String, val nombre: String, val foto: String, val descripcion: String, val oyentes: String,
        val populares: List<Cancion>, val albumes: List<Lanzamiento>, val sencillos: List<Lanzamiento>,
    )

    /** La página de un álbum, single o EP. */
    data class PaginaAlbum(
        val id: String, val titulo: String, val artista: String, val artistaId: String, val tipo: String,
        val anio: Int, val portada: String, val canciones: List<Cancion>,
    )

    /** Una foto a `lado` px (YouTube las sirve con el tamaño en la URL: «=w226-h226-…»). */
    private fun fotoA(fotos: JSONArray?, lado: Int): String {
        if (fotos == null || fotos.length() == 0) return ""
        return fotos.getJSONObject(fotos.length() - 1).optString("url").replace(Regex("=w\\d+-h\\d+"), "=w$lado-h$lado")
    }

    private fun anioDe(texto: String) = Regex("\\b(19|20)\\d\\d\\b").find(texto)?.value?.toInt() ?: 0

    /** Las canciones de una lista de filas («musicResponsiveListItemRenderer») de artista o de álbum. */
    private fun filasDeCanciones(filas: List<JSONObject>, artistaDefecto: String, albumDefecto: String, portadaDefecto: String): List<Cancion> =
        filas.mapNotNull { f ->
            val vid = f.optJSONObject("playlistItemData")?.optString("videoId").orEmpty()
            val cols = f.optJSONArray("flexColumns") ?: return@mapNotNull null
            val col = (0 until cols.length()).map {
                runs(cols.getJSONObject(it).optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text"))
            }
            if (vid.isEmpty() || col.isEmpty() || col[0].isEmpty()) return@mapNotNull null
            val fijas = f.optJSONArray("fixedColumns")
            val dur = fijas?.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")
                ?.optJSONObject("text")?.let { segundos(runs(it)) } ?: 0
            val foto = f.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
            val artista = col.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: artistaDefecto
            val album = col.getOrNull(3)?.takeIf { it.isNotEmpty() } ?: albumDefecto
            Cancion(vid, col[0], artista, album, dur, fotoA(foto, 226).ifEmpty { portadaDefecto })
        }

    private fun tituloDeEstante(estante: JSONObject): String =
        runs(estante.optJSONObject("header")?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")?.optJSONObject("title"))

    /** Lo que trae `browse` de un artista («UC…»). `idArtista` y `nombreSiFalta` por si la respuesta no los trae. */
    fun leerArtista(respuesta: String, idArtista: String, nombreSiFalta: String = ""): PaginaArtista {
        val raiz = JSONObject(respuesta)
        val h = raiz.optJSONObject("header")?.let {
            it.optJSONObject("musicImmersiveHeaderRenderer") ?: it.optJSONObject("musicVisualHeaderRenderer")
        }
        val nombre = runs(h?.optJSONObject("title")).ifEmpty { nombreSiFalta }
        val foto = fotoA(h?.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails"), 800)
        val descripcion = runs(h?.optJSONObject("description"))
        val oyentes = runs(h?.optJSONObject("monthlyListenerCount")).replace(' ', ' ')
        // «Canciones más escuchadas»: la primera lista de canciones de la página
        val filas = todos(raiz, "musicShelfRenderer").firstOrNull()?.optJSONArray("contents")
            ?.let { c -> (0 until c.length()).mapNotNull { c.getJSONObject(it).optJSONObject("musicResponsiveListItemRenderer") } }.orEmpty()
        val populares = filasDeCanciones(filas, nombre, "", "")
        val albumes = mutableListOf<Lanzamiento>()
        val sencillos = mutableListOf<Lanzamiento>()
        for (estante in todos(raiz, "musicCarouselShelfRenderer")) {
            val titulo = tituloDeEstante(estante)
            val destino = when {
                Regex("single|sencillo|\\bEP", RegexOption.IGNORE_CASE).containsMatchIn(titulo) -> sencillos
                Regex("[aá]lbum", RegexOption.IGNORE_CASE).containsMatchIn(titulo) -> albumes
                else -> continue
            }
            // Un estante de «Álbumes» solo trae álbumes; el de «Singles y EPs», singles y EPs (el tipo sale de su subtítulo)
            val cont = estante.optJSONArray("contents") ?: continue
            for (k in 0 until cont.length()) {
                val it = cont.getJSONObject(k).optJSONObject("musicTwoRowItemRenderer") ?: continue
                val id = it.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
                if (!id.startsWith("MPREb")) continue
                val sub = runs(it.optJSONObject("subtitle"))
                val tipo = when {
                    destino === albumes -> "Álbum"
                    "EP" in sub -> "EP"
                    else -> "Single"
                }
                val fotos = it.optJSONObject("thumbnailRenderer")?.optJSONObject("musicThumbnailRenderer")
                    ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                destino += Lanzamiento(id, runs(it.optJSONObject("title")), nombre, tipo, anioDe(sub), portadaGrande(fotos))
            }
        }
        return PaginaArtista(idArtista, nombre, foto, descripcion, oyentes, populares,
            albumes.sortedByDescending { it.anio }, sencillos.sortedByDescending { it.anio })
    }

    /** Lo que trae `browse` de un álbum («MPREb_…»). */
    fun leerAlbum(respuesta: String, idAlbum: String): PaginaAlbum {
        val raiz = JSONObject(respuesta)
        val cab = todos(raiz, "musicResponsiveHeaderRenderer").firstOrNull() ?: todos(raiz, "musicDetailHeaderRenderer").firstOrNull()
        val titulo = runs(cab?.optJSONObject("title"))
        val sub = runs(cab?.optJSONObject("subtitle"))
        val tipo = sub.split("•").firstOrNull()?.trim()?.takeIf { it.isNotEmpty() && !Regex("\\d{4}").matches(it) }
            .let { when { it == null -> "Álbum"; "EP" in it -> "EP"; Regex("Single|Sencillo").containsMatchIn(it) -> "Single"; else -> "Álbum" } }
        // El artista: «straplineTextOne» (con su id de canal) o, en la cabecera vieja, las «runs» del subtítulo
        val artistaRuns = cab?.optJSONObject("straplineTextOne")?.optJSONArray("runs")
        val artista = artistaRuns?.let { r -> (0 until r.length()).joinToString("") { r.getJSONObject(it).optString("text") } }
            ?: sub.split("•").map { it.trim() }.getOrElse(1) { "" }
        val artistaId = artistaRuns?.let { r -> (0 until r.length()).map { r.getJSONObject(it).optJSONObject("navigationEndpoint")
            ?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty() }.firstOrNull { it.startsWith("UC") } }.orEmpty()
        val portada = fotoA(cab?.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails"), 544)
        val filas = todos(raiz, "musicResponsiveListItemRenderer")
        val canciones = filasDeCanciones(filas, artista, titulo, portada).map {
            // en la página del álbum, la columna del artista casi siempre viene vacía o repetida: el artista es el del álbum
            it.copy(album = titulo, portada = portada.ifEmpty { it.portada })
        }
        return PaginaAlbum(idAlbum, titulo, artista, artistaId, tipo, anioDe(sub), portada, canciones)
    }

    private fun browse(id: String) = pedir("https://music.youtube.com/youtubei/v1/browse?prettyPrint=false",
        JSONObject().put("context", contexto()).put("browseId", id).toString())

    /** De internet (sin caché; para eso está [Catalogo]). Lanza IOException sin conexión. */
    fun paginaArtista(id: String, nombre: String = ""): PaginaArtista = leerArtista(browse(id), id, nombre)
    fun paginaAlbum(id: String): PaginaAlbum = leerAlbum(browse(id), id)

    fun busquedaDe(p: PistaSpotify) = "${p.artistas.split(",")[0].trim()} ${p.titulo}".trim()

    fun codificar(s: String): String = URLEncoder.encode(s, "UTF-8")
}
