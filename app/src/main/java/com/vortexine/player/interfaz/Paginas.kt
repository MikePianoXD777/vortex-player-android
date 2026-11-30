package com.vortexine.player.interfaz

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.SubcomposeAsyncImage
import com.vortexine.player.motor.Cancion
import com.vortexine.player.motor.Coleccion
import com.vortexine.player.motor.YtMusic
import java.io.IOException

// --- Páginas de artista y de álbum (§3) -------------------------------------------------------------------
// Se abren tocando el nombre de un artista (fila de canción, reproductor, Inicio, Biblioteca) o un álbum.

/** Una página abierta: `tipo` = «artista» o «album»; `id` = canal o álbum de YouTube Music (o la clave local); `nombre` para mostrar. */
data class Destino(val tipo: String, val id: String, val nombre: String = "") {
    fun aTexto() = listOf(tipo, id, nombre).joinToString("\u001f")

    companion object {
        fun deTexto(t: String) = t.split("\u001f").let { Destino(it.getOrElse(0) { "artista" }, it.getOrElse(1) { "" }, it.getOrElse(2) { "" }) }
    }
}

/** Abrir la página de un artista por su nombre (lo ponen la app y se usa en filas y en el reproductor). */
val LocalAbrirArtista = compositionLocalOf<(String) -> Unit> { {} }

/** Abrir la página de un álbum: (id de YouTube Music o clave local, nombre). */
val LocalAbrirAlbum = compositionLocalOf<(String, String) -> Unit> { { _, _ -> } }

private sealed interface Carga<out T> {
    data object Cargando : Carga<Nothing>
    data class Lista<T>(val dato: T) : Carga<T>
    data class Error(val mensaje: String) : Carga<Nothing>
}

private fun textoError(e: Throwable, que: String) =
    if (e is IOException) "Sin internet: solo se ve lo que tienes de $que." else "No pude cargar la página de $que."

/** La cabecera grande: la foto cubriendo el ancho, con un degradado hacia el fondo y el nombre encima. */
@Composable
private fun CabeceraFoto(foto: String, respaldo: String, titulo: String, sub: String, volver: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(330.dp)) {
        val url = foto.ifEmpty { respaldo }
        if (url.isNotEmpty()) SubcomposeAsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
            error = { Box(Modifier.fillMaxSize().background(C.realceFuerte)) }, loading = { Box(Modifier.fillMaxSize().background(C.realce)) })
        else Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(C.morado.copy(alpha = 0.55f), C.realce))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Black.copy(alpha = 0.35f), 0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.88f))))
        IconButton(volver, Modifier.statusBarsPadding().padding(start = 6.dp, top = 4.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f))) {
            Icon(Icons.Rounded.ArrowBack, "Volver", tint = C.blanco)
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 20.dp, end = 20.dp, bottom = 14.dp)) {
            Text(titulo, color = C.blanco, fontSize = 38.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp, lineHeight = 40.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (sub.isNotEmpty()) Text(sub, color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun AvisoCarga(c: Carga<*>, hayLocal: Boolean) {
    when (c) {
        is Carga.Cargando -> Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
            Text("Cargando de YouTube Music…", color = C.suave, fontSize = 13.sp)
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp), color = C.acento, trackColor = C.borde)
        }
        is Carga.Error -> Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).cristal(RoundedCornerShape(14.dp)).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CloudOff, null, tint = C.tenue, modifier = Modifier.size(20.dp))
            Text(c.mensaje + if (!hayLocal) " Todavía no tienes nada de esto en tu biblioteca." else "", color = C.suave, fontSize = 13.sp, modifier = Modifier.padding(start = 10.dp))
        }
        else -> {}
    }
}

@Composable
fun PantallaArtista(vm: VistaModelo, nombre: String, idCanal: String, volver: () -> Unit) {
    val pistas by vm.pistas.collectAsStateWithLifecycle()
    val sonando by vm.sonando.collectAsStateWithLifecycle()
    val meGusta by vm.meGusta.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val propias = remember(pistas, nombre) { vm.pistasDeArtista(nombre) }
    var carga by remember(nombre, idCanal) { mutableStateOf<Carga<YtMusic.PaginaArtista>>(Carga.Cargando) }
    var verTodas by remember { mutableStateOf(false) }
    var paraPlaylist by remember { mutableStateOf<Cancion?>(null) }
    val abrirAlbum = LocalAbrirAlbum.current

    LaunchedEffect(nombre, idCanal) {
        carga = try { Carga.Lista(vm.paginaArtista(nombre, idCanal)) } catch (e: Exception) { Carga.Error(textoError(e, nombre)) }
    }
    val pagina = (carga as? Carga.Lista)?.dato
    val populares = pagina?.populares.orEmpty()
    val foto = pagina?.foto.orEmpty()
    val contexto = Contexto("artista", Coleccion.normal(nombre), nombre, foto.ifEmpty { propias.firstOrNull { it.portada.isNotEmpty() }?.portada.orEmpty() })
    val hayAlgo = propias.isNotEmpty() || populares.isNotEmpty()

    fun tocar(aleatorio: Boolean) {
        when {
            propias.isNotEmpty() -> vm.tocar(propias, if (aleatorio) propias.indices.random() else 0, aleatorio, nombre, contexto)
            populares.isNotEmpty() -> vm.tocarCanciones(populares, if (aleatorio) populares.indices.random() else 0, nombre, aleatorio, contexto)
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            CabeceraFoto(foto, propias.firstOrNull { it.portada.isNotEmpty() }?.portada.orEmpty(), nombre,
                listOfNotNull(pagina?.oyentes?.takeIf { it.isNotEmpty() }, if (propias.isNotEmpty()) cuantas(propias.size) + " tuyas" else null).joinToString(" · "), volver)
            Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ tocar(true) }, enabled = hayAlgo) { Icon(Icons.Rounded.Shuffle, "Aleatorio", tint = C.blanco) }
                OutlinedButton({
                    propias.firstOrNull()?.let { vm.iniciarRadio(it) } ?: populares.firstOrNull()?.let { vm.iniciarRadio(it) }
                }, enabled = hayAlgo, shape = RoundedCornerShape(50), modifier = Modifier.padding(start = 4.dp)) {
                    Icon(Icons.Rounded.Radio, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Iniciar radio")
                }
                Spacer(Modifier.weight(1f))
                BotonTocar(sonando.tocando && propias.any { it.uri == sonando.uri }, 60.dp, hayAlgo) {
                    if (propias.any { it.uri == sonando.uri }) vm.pausarOSeguir() else tocar(false)
                }
            }
            AvisoCarga(carga, propias.isNotEmpty())
        }
        if (propias.isNotEmpty()) {
            item { TituloEstante("Tus canciones", cuantas(propias.size)) }
            items(if (verTodas) propias else propias.take(5), key = { "t" + it.uri }) { t ->
                FilaPista(t, t.uri == sonando.uri, { vm.tocar(propias, propias.indexOf(t), de = nombre, contexto = contexto) }, t.uri in meGusta) { cerrar ->
                    OpcionesCancion(vm, t, t.uri in meGusta, cerrar)
                }
            }
            if (propias.size > 5) item {
                TextButton({ verTodas = !verTodas }, Modifier.padding(horizontal = 8.dp)) {
                    Text(if (verTodas) "Ver menos" else "Ver las ${propias.size}", color = C.acento)
                }
            }
        }
        if (populares.isNotEmpty()) {
            item { TituloEstante("Populares", "Toca la portada para escuchar 30 segundos") }
            items(populares.take(10), key = { "p" + it.id }) { c -> FilaCancion(c, vm) { paraPlaylist = it } }
        }
        pagina?.let { p ->
            if (p.albumes.isNotEmpty()) item { EstanteLanzamientos("Álbumes", p.albumes) { abrirAlbum(it.id, it.titulo) } }
            if (p.sencillos.isNotEmpty()) item { EstanteLanzamientos("Sencillos y EP", p.sencillos) { abrirAlbum(it.id, it.titulo) } }
            if (p.descripcion.isNotBlank()) item {
                var abierta by remember { mutableStateOf(false) }
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).cristal(RoundedCornerShape(16.dp)).clickable { abierta = !abierta }.padding(14.dp)) {
                    Text("Acerca de", color = C.blanco, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(p.descripcion, color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp, lineHeight = 18.sp,
                        maxLines = if (abierta) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
        if (carga is Carga.Lista && !hayAlgo) item { Vacio(Icons.Rounded.Person, "Sin canciones", "No encontré nada de $nombre.") }
    }
    paraPlaylist?.let { c ->
        ElegirPlaylist(playlists, { id, nueva -> vm.bajar(c, id ?: vm.nuevaPlaylist(nueva!!)); paraPlaylist = null }) { paraPlaylist = null }
    }
}

@Composable
private fun EstanteLanzamientos(titulo: String, lista: List<YtMusic.Lanzamiento>, alTocar: (YtMusic.Lanzamiento) -> Unit) {
    Column {
        TituloEstante(titulo)
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(lista, key = { it.id }) { l ->
                TarjetaCristal(l.titulo, listOf(if (l.anio > 0) "${l.anio}" else "", l.tipo).filter { it.isNotEmpty() }.joinToString(" · "), alTocar = { alTocar(l) }) { t ->
                    Portada(l.portada.replace("=w226-h226", "=w320-h320"), t, 10.dp)
                }
            }
        }
    }
}

@Composable
fun PantallaAlbum(vm: VistaModelo, id: String, nombre: String, volver: () -> Unit) {
    val remoto = id.startsWith("MPRE") || id.startsWith("OLAK")
    if (remoto) AlbumRemoto(vm, id, nombre, volver) else AlbumLocal(vm, id, nombre, volver)
}

@Composable
private fun AlbumRemoto(vm: VistaModelo, id: String, nombre: String, volver: () -> Unit) {
    val bajadas by vm.bajadas.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val abrirArtista = LocalAbrirArtista.current
    var carga by remember(id) { mutableStateOf<Carga<YtMusic.PaginaAlbum>>(Carga.Cargando) }
    var paraPlaylist by remember { mutableStateOf<Cancion?>(null) }
    LaunchedEffect(id) { carga = try { Carga.Lista(vm.paginaAlbum(id)) } catch (e: Exception) { Carga.Error(textoError(e, nombre.ifEmpty { "este álbum" })) } }
    val a = (carga as? Carga.Lista)?.dato
    val canciones = a?.canciones.orEmpty()
    val titulo = a?.titulo?.ifEmpty { nombre } ?: nombre
    val contexto = Contexto("album", id, titulo, a?.portada.orEmpty())
    val tengo = canciones.count { it.id in bajadas }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(Modifier.statusBarsPadding().padding(top = 4.dp)) { IconButton(volver) { Icon(Icons.Rounded.ArrowBack, "Volver", tint = C.blanco) } }
            Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.graphicsLayer { shadowElevation = 48f; shape = RoundedCornerShape(8.dp); clip = false }) {
                    Portada(a?.portada.orEmpty().replace("=w226-h226", "=w600-h600"), 230.dp, 8.dp)
                }
            }
            Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                Text(titulo, color = C.blanco, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (a != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(a.artista, color = C.acento, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable { abrirArtista(a.artista) })
                    Text(" · " + listOf(a.tipo.ifEmpty { "Álbum" }, if (a.anio > 0) "${a.anio}" else "").filter { it.isNotEmpty() }.joinToString(" · "),
                        color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp)
                }
                if (canciones.isNotEmpty()) Text("$tengo de ${canciones.size} en tu biblioteca", color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp,
                    modifier = Modifier.padding(top = 2.dp))
            }
            Row(Modifier.padding(start = 12.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ vm.tocarCanciones(canciones, canciones.indices.random(), titulo, true, contexto) }, enabled = canciones.isNotEmpty()) {
                    Icon(Icons.Rounded.Shuffle, "Aleatorio", tint = C.blanco)
                }
                Spacer(Modifier.weight(1f))
                BotonTocar(false, 60.dp, canciones.isNotEmpty()) { vm.tocarCanciones(canciones, 0, titulo, false, contexto) }
            }
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ vm.bajarTodas(canciones, null); vm.aviso.value = "Bajando «$titulo»" }, enabled = canciones.isNotEmpty(), shape = RoundedCornerShape(50)) {
                    Icon(Icons.Rounded.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Bajar todo")
                }
                OutlinedButton({ vm.bajarTodas(canciones, titulo); vm.aviso.value = "Bajando «$titulo» como playlist" }, enabled = canciones.isNotEmpty(), shape = RoundedCornerShape(50)) {
                    Icon(Icons.Rounded.QueueMusic, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Como playlist")
                }
            }
            AvisoCarga(carga, false)
        }
        items(canciones, key = { "a" + it.id }) { c -> FilaCancion(c, vm) { paraPlaylist = it } }
    }
    paraPlaylist?.let { c ->
        ElegirPlaylist(playlists, { pid, nueva -> vm.bajar(c, pid ?: vm.nuevaPlaylist(nueva!!)); paraPlaylist = null }) { paraPlaylist = null }
    }
}

/** Un álbum de tu biblioteca: sus canciones tal cual las tienes. */
@Composable
private fun AlbumLocal(vm: VistaModelo, clave: String, nombre: String, volver: () -> Unit) {
    val pistas by vm.pistas.collectAsStateWithLifecycle()
    val sonando by vm.sonando.collectAsStateWithLifecycle()
    val meGusta by vm.meGusta.collectAsStateWithLifecycle()
    val abrirArtista = LocalAbrirArtista.current
    val dentro = remember(pistas, clave) { vm.pistasDeAlbum(clave) }
    val artista = dentro.firstOrNull()?.let { Coleccion.artistaPrincipal(it.artista) }.orEmpty()
    val contexto = Contexto("album", clave, nombre, dentro.firstOrNull { it.portada.isNotEmpty() }?.portada.orEmpty())
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(Modifier.statusBarsPadding().padding(top = 4.dp)) { IconButton(volver) { Icon(Icons.Rounded.ArrowBack, "Volver", tint = C.blanco) } }
            Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.graphicsLayer { shadowElevation = 48f; shape = RoundedCornerShape(8.dp); clip = false }) { Portada(contexto.portada, 230.dp, 8.dp) }
            }
            Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                Text(nombre, color = C.blanco, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row {
                    if (artista.isNotEmpty()) Text(artista, color = C.acento, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable { abrirArtista(artista) })
                    Text((if (artista.isNotEmpty()) " · " else "") + "Álbum · " + cuantas(dentro.size), color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp)
                }
            }
            Row(Modifier.padding(start = 12.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ vm.tocar(dentro, dentro.indices.random(), true, nombre, contexto) }, enabled = dentro.isNotEmpty()) {
                    Icon(Icons.Rounded.Shuffle, "Aleatorio", tint = C.blanco)
                }
                Spacer(Modifier.weight(1f))
                BotonTocar(sonando.tocando && dentro.any { it.uri == sonando.uri }, 60.dp, dentro.isNotEmpty()) {
                    if (dentro.any { it.uri == sonando.uri }) vm.pausarOSeguir() else vm.tocar(dentro, 0, de = nombre, contexto = contexto)
                }
            }
        }
        items(dentro, key = { "l" + it.uri }) { t ->
            FilaPista(t, t.uri == sonando.uri, { vm.tocar(dentro, dentro.indexOf(t), de = nombre, contexto = contexto) }, t.uri in meGusta) { cerrar ->
                OpcionesCancion(vm, t, t.uri in meGusta, cerrar)
            }
        }
        if (dentro.isEmpty()) item { Vacio(Icons.Rounded.Album, "Sin canciones", "Este álbum ya no está en tu biblioteca.") }
    }
}
