package com.vortexine.player.interfaz

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vortexine.player.motor.Pista

private val FILTROS = listOf("Playlists", "Artistas", "Álbumes", "Canciones", "Bajadas")

/**
 * «Biblioteca»: junta lo que antes eran «Tu música» y «Playlists». Chips arriba (Playlists, Artistas, Álbumes,
 * Canciones y Bajadas; tocar el elegido lo quita). Sin filtro: tus playlists y la entrada a «Tu música».
 * `alAbrirArtista` y `alAbrirAlbum` quedan listos para conectarse a las páginas de artista y álbum; mientras,
 * tocar uno pone sus canciones.
 */
@Composable
fun PantallaBiblioteca(
    vm: VistaModelo, abrirPlaylist: (Long) -> Unit,
    alAbrirArtista: (GrupoArtista) -> Unit = { vm.tocar(it.pistas, 0, de = it.nombre) },
    alAbrirAlbum: (GrupoAlbum) -> Unit = { vm.tocar(it.pistas, 0, de = it.nombre) },
) {
    val pistas by vm.pistas.collectAsStateWithLifecycle()
    val cargando by vm.cargando.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val portadas by vm.portadas.collectAsStateWithLifecycle()
    val sonando by vm.sonando.collectAsStateWithLifecycle()
    val meGusta by vm.meGusta.collectAsStateWithLifecycle()
    var filtro by rememberSaveable { mutableStateOf("") }
    var buscando by rememberSaveable { mutableStateOf(false) }
    var q by rememberSaveable { mutableStateOf("") }
    var nueva by remember { mutableStateOf(false) }
    var paraPlaylist by remember { mutableStateOf<Pista?>(null) }
    var paraBorrar by remember { mutableStateOf<Pista?>(null) }

    val consulta = q.trim().lowercase()
    val hay = { t: String -> consulta.isEmpty() || consulta in t.lowercase() }
    val listas = remember(playlists, consulta) { playlists.filter { hay(it.nombre) } }
    val artistas = remember(pistas, consulta) { agruparArtistas(pistas).filter { hay(it.nombre) } }
    val albumes = remember(pistas, consulta) { agruparAlbumes(pistas).filter { hay(it.nombre) || hay(it.artista) } }
    val canciones = remember(pistas, consulta, filtro) {
        pistas.filter { (filtro != "Bajadas" || it.videoId.isNotEmpty()) && (hay(it.titulo) || hay(it.artista) || hay(it.album)) }
    }
    val cancionesVista = filtro == "Canciones" || filtro == "Bajadas"

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Tu biblioteca", color = C.blanco, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp, modifier = Modifier.weight(1f))
            IconButton({ buscando = !buscando; if (!buscando) q = "" }) { Icon(Icons.Rounded.Search, "Buscar en tu biblioteca", tint = if (buscando) C.acento else C.blanco) }
            IconButton({ nueva = true }) { Icon(Icons.Rounded.Add, "Nueva playlist", tint = C.blanco) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FILTROS.forEach { f -> Ficha(f, filtro == f) { filtro = if (filtro == f) "" else f } }
        }
        if (buscando) OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), singleLine = true,
            placeholder = { Text("Buscar en " + if (filtro.isEmpty()) "tu biblioteca" else filtro.lowercase()) },
            leadingIcon = { Icon(Icons.Rounded.Search, null) }, shape = RoundedCornerShape(24.dp),
            trailingIcon = { if (q.isNotEmpty()) IconButton({ q = "" }) { Icon(Icons.Rounded.Close, "Borrar") } })
        Text(when {
            cargando -> "Leyendo tu música…"
            cancionesVista -> cuantas(canciones.size) + if (filtro == "Bajadas") " de YouTube Music" else ""
            filtro == "Artistas" -> if (artistas.size == 1) "1 artista" else "${artistas.size} artistas"
            filtro == "Álbumes" -> if (albumes.size == 1) "1 álbum" else "${albumes.size} álbumes"
            else -> if (playlists.size == 1) "1 playlist · " + cuantas(pistas.size) else "${playlists.size} playlists · " + cuantas(pistas.size)
        }, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, modifier = Modifier.padding(start = 20.dp, bottom = 6.dp))

        LazyColumn(Modifier.fillMaxSize()) {
            if (cancionesVista) {
                item {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        FilledTonalButton({ if (canciones.isNotEmpty()) vm.tocar(canciones, canciones.indices.random(), aleatorio = true, de = "Tu música") },
                            enabled = canciones.isNotEmpty()) {
                            Icon(Icons.Rounded.Shuffle, null); Spacer(Modifier.width(6.dp)); Text("Aleatorio")
                        }
                    }
                }
                if (!cargando && canciones.isEmpty()) item {
                    Vacio(Icons.Rounded.LibraryMusic, if (pistas.isEmpty()) "Todavía no hay música" else "No encontré nada",
                        if (pistas.isEmpty()) "Busca canciones en «Buscar» o copia tus FLAC a la carpeta Música." else "")
                }
                items(canciones, key = { it.uri }) { p ->
                    FilaPista(p, p.uri == sonando.uri, { vm.tocar(canciones, canciones.indexOf(p), de = "Tu música") }, p.uri in meGusta,
                        Modifier.animateItem()) { cerrar ->
                        OpcionesCancion(vm, p, p.uri in meGusta, cerrar)
                        DropdownMenuItem({ Text("Agregar a una playlist") }, { cerrar(); paraPlaylist = p },
                            leadingIcon = { Icon(Icons.Rounded.PlaylistAdd, null) })
                        if (p.videoId.isNotEmpty()) DropdownMenuItem({ Text("Borrar del teléfono") }, { cerrar(); paraBorrar = p },
                            leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = C.peligro) })
                    }
                }
            } else if (filtro == "Artistas") {
                if (artistas.isEmpty()) item { Vacio(Icons.Rounded.Person, "Sin artistas", "Salen de las etiquetas de tu música.") }
                items(artistas, key = { it.nombre }) { a ->
                    FilaBiblioteca(Modifier.animateItem().clickable { alAbrirArtista(a) }, a.nombre, "Artista · " + cuantas(a.pistas.size)) {
                        Portada(a.pistas.firstOrNull { it.portada.isNotEmpty() }?.portada.orEmpty(), 64.dp, 32.dp)
                    }
                }
            } else if (filtro == "Álbumes") {
                if (albumes.isEmpty()) item { Vacio(Icons.Rounded.Album, "Sin álbumes", "Salen de las etiquetas de tu música.") }
                items(albumes, key = { it.nombre + "|" + it.artista }) { a ->
                    FilaBiblioteca(Modifier.animateItem().clickable { alAbrirAlbum(a) }, a.nombre, "Álbum · " + a.artista.ifEmpty { "Varios" }) {
                        Portada(a.pistas.firstOrNull { it.portada.isNotEmpty() }?.portada.orEmpty(), 64.dp, 8.dp)
                    }
                }
            } else {
                if (listas.isEmpty() && consulta.isEmpty()) item { Vacio(Icons.Rounded.QueueMusic, "Sin playlists", "Crea una y agrégale canciones desde tu música o Buscar.") }
                items(listas, key = { it.id }) { p ->
                    FilaBiblioteca(Modifier.animateItem().clickable { abrirPlaylist(p.id) }, p.nombre, "Playlist · " + cuantas(p.cuantas)) {
                        Mosaico(portadas[p.id].orEmpty(), 64.dp, 8.dp, meGusta = p.meGusta)
                    }
                }
                if (consulta.isEmpty()) item {
                    FilaBiblioteca(Modifier.animateItem().clickable { filtro = "Canciones" }, "Tu música", "Todas tus canciones · " + cuantas(pistas.size)) {
                        Mosaico(pistas.map { it.portada }.filter { it.isNotEmpty() }.distinct().take(4), 64.dp, 8.dp)
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
    if (nueva) PedirTexto("Nueva playlist", "", "Crear", { vm.nuevaPlaylist(it); nueva = false }) { nueva = false }
    paraPlaylist?.let { p ->
        ElegirPlaylist(playlists, { id, nuevaPl -> vm.agregarA(id ?: vm.nuevaPlaylist(nuevaPl!!), p); paraPlaylist = null }) { paraPlaylist = null }
    }
    paraBorrar?.let { p ->
        AlertDialog({ paraBorrar = null }, containerColor = C.tarjeta, title = { Text("¿Borrar «${p.titulo}»?") },
            text = { Text("Se quita del teléfono y de tus playlists.") },
            confirmButton = { TextButton({ vm.borrar(p); paraBorrar = null }) { Text("Borrar", color = C.peligro) } },
            dismissButton = { TextButton({ paraBorrar = null }) { Text("Cancelar") } })
    }
}

@Composable
private fun FilaBiblioteca(modifier: Modifier, titulo: String, sub: String, portada: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        portada()
        Column(Modifier.padding(start = 14.dp)) {
            Text(titulo, color = C.blanco, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
