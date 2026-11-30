package com.vortexine.player.interfaz

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vortexine.player.motor.Coleccion
import com.vortexine.player.motor.Pista

private val FILTROS = listOf("Playlists", "Artistas", "Álbumes", "Bajadas", "Canciones")

private fun filtroDe(f: String): Coleccion.Filtro? = when (f) {
    "Playlists" -> Coleccion.Filtro.PLAYLISTS
    "Artistas" -> Coleccion.Filtro.ARTISTAS
    "Álbumes" -> Coleccion.Filtro.ALBUMES
    "Bajadas" -> Coleccion.Filtro.BAJADAS
    else -> null
}

private val ORDENES = listOf(
    Coleccion.Orden.RECIENTES to "Recientes", Coleccion.Orden.AGREGADAS to "Agregadas recientemente",
    Coleccion.Orden.AZ to "A-Z", Coleccion.Orden.MAS_ESCUCHADAS to "Más escuchadas",
)

/**
 * «Tu biblioteca» tipo Spotify (§7): chips (Playlists, Artistas, Álbumes y Bajadas; «Canciones» sigue para ver toda tu
 * música), orden (Recientes, Agregadas recientemente, A-Z, Más escuchadas), lupa y vista en lista o cuadrícula (se recuerda).
 */
@Composable
fun PantallaBiblioteca(
    vm: VistaModelo, abrirPlaylist: (Long) -> Unit,
    alAbrirArtista: (Coleccion.Elemento) -> Unit = { vm.tocar(Coleccion.pistasDe(it, vm.pistas.value), 0, de = it.nombre) },
    alAbrirAlbum: (Coleccion.Elemento) -> Unit = { vm.tocar(Coleccion.pistasDe(it, vm.pistas.value), 0, de = it.nombre) },
) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("ajustes", android.content.Context.MODE_PRIVATE) }
    val pistas by vm.pistas.collectAsStateWithLifecycle()
    val cargando by vm.cargando.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val portadas by vm.portadas.collectAsStateWithLifecycle()
    val sonando by vm.sonando.collectAsStateWithLifecycle()
    val meGusta by vm.meGusta.collectAsStateWithLifecycle()
    val coleccion by vm.coleccion.collectAsStateWithLifecycle()
    var filtro by rememberSaveable { mutableStateOf("") }
    var buscando by rememberSaveable { mutableStateOf(false) }
    var q by rememberSaveable { mutableStateOf("") }
    var orden by remember { mutableStateOf(Coleccion.Orden.entries.firstOrNull { it.name == prefs.getString("biblioteca_orden", null) } ?: Coleccion.Orden.RECIENTES) }
    var cuadricula by remember { mutableStateOf(prefs.getString("biblioteca_vista", "lista") == "cuadricula") }
    var menuOrden by remember { mutableStateOf(false) }
    var nueva by remember { mutableStateOf(false) }
    var paraPlaylist by remember { mutableStateOf<Pista?>(null) }
    var paraBorrar by remember { mutableStateOf<Pista?>(null) }

    val porUri = remember(pistas) { pistas.associateBy { it.uri } }
    val elementos = remember(coleccion, filtro, q, orden) { Coleccion.ordenar(Coleccion.filtrar(coleccion, filtroDe(filtro), q), orden) }
    val consulta = Coleccion.normal(q)
    // «Canciones»: toda tu música (con su menú); «Bajadas»: las de YouTube, con el mismo orden elegido
    val canciones = remember(pistas, elementos, filtro, consulta) {
        when (filtro) {
            "Bajadas" -> elementos.mapNotNull { porUri[it.id] }
            "Canciones" -> pistas.filter { consulta.isEmpty() || consulta in Coleccion.normal(it.titulo) || consulta in Coleccion.normal(it.artista) || consulta in Coleccion.normal(it.album) }
            else -> emptyList()
        }
    }
    val cancionesVista = filtro == "Canciones" || filtro == "Bajadas"

    fun abrir(e: Coleccion.Elemento) {
        when (e.tipo) {
            Coleccion.Tipo.PLAYLIST -> e.id.toLongOrNull()?.let(abrirPlaylist)
            Coleccion.Tipo.ARTISTA -> alAbrirArtista(e)
            Coleccion.Tipo.ALBUM -> alAbrirAlbum(e)
            Coleccion.Tipo.CANCION -> { val l = elementos.mapNotNull { porUri[it.id] }; vm.tocar(l, l.indexOfFirst { it.uri == e.id }.coerceAtLeast(0), de = "Tu música") }
        }
    }

    @Composable fun PortadaDe(e: Coleccion.Elemento, tam: Dp) {
        when (e.tipo) {
            Coleccion.Tipo.PLAYLIST -> Mosaico(portadas[e.id.toLongOrNull()].orEmpty().ifEmpty { listOf(e.portada).filter { it.isNotEmpty() } }, tam, 8.dp, meGusta = e.fijo)
            Coleccion.Tipo.ARTISTA -> Portada(e.portada, tam, tam / 2)
            else -> Portada(e.portada, tam, 8.dp)
        }
    }
    fun subtitulo(e: Coleccion.Elemento) = when (e.tipo) {
        Coleccion.Tipo.PLAYLIST -> "Playlist · " + cuantas(e.cuantas)
        Coleccion.Tipo.ARTISTA -> "Artista · " + cuantas(e.cuantas)
        Coleccion.Tipo.ALBUM -> "Álbum · " + e.subtitulo.ifEmpty { "Varios" }
        Coleccion.Tipo.CANCION -> e.subtitulo
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 20.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Tu biblioteca", color = C.blanco, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp, modifier = Modifier.weight(1f))
            IconButton({ buscando = !buscando; if (!buscando) q = "" }) { Icon(Icons.Rounded.Search, "Buscar en tu biblioteca", tint = if (buscando) C.acento else C.blanco) }
            IconButton({ nueva = true }) { Icon(Icons.Rounded.Add, "Nueva playlist", tint = C.blanco) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FILTROS.forEach { f -> Ficha(f, filtro == f) { filtro = if (filtro == f) "" else f } }
        }
        if (buscando) OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), singleLine = true,
            placeholder = { Text("Buscar en " + if (filtro.isEmpty()) "tu biblioteca" else filtro.lowercase()) },
            leadingIcon = { Icon(Icons.Rounded.Search, null) }, shape = RoundedCornerShape(24.dp),
            trailingIcon = { if (q.isNotEmpty()) IconButton({ q = "" }) { Icon(Icons.Rounded.Close, "Borrar") } })
        // El orden y la vista, como en Spotify: «↕ Recientes» a la izquierda y la cuadrícula a la derecha
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                Row(Modifier.clickable { menuOrden = true }.padding(vertical = 6.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.SwapVert, null, tint = C.blanco, modifier = Modifier.size(18.dp))
                    Text(ORDENES.first { it.first == orden }.second, color = C.blanco, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp))
                }
                DropdownMenu(menuOrden, { menuOrden = false }, containerColor = C.tarjeta) {
                    ORDENES.forEach { (o, nombre) ->
                        DropdownMenuItem({ Text(nombre, color = if (o == orden) C.acento else C.texto, fontWeight = if (o == orden) FontWeight.Bold else FontWeight.Normal) },
                            { orden = o; prefs.edit().putString("biblioteca_orden", o.name).apply(); menuOrden = false },
                            trailingIcon = { if (o == orden) Icon(Icons.Rounded.Check, null, tint = C.acento) })
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Text(when {
                cargando -> "Leyendo tu música…"
                cancionesVista -> cuantas(canciones.size)
                else -> elementos.size.toString() + if (elementos.size == 1) " elemento" else " elementos"
            }, color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
            IconButton({ cuadricula = !cuadricula; prefs.edit().putString("biblioteca_vista", if (cuadricula) "cuadricula" else "lista").apply() }) {
                Icon(if (cuadricula) Icons.Rounded.ViewList else Icons.Rounded.GridView, if (cuadricula) "Ver en lista" else "Ver en cuadrícula", tint = C.blanco)
            }
        }

        if (cuadricula) {
            LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp, top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (!cargando && elementos.isEmpty() && !cancionesVista) item(span = { GridItemSpan(2) }) { VacioBiblioteca(filtro, pistas.isEmpty()) }
                if (cancionesVista) {
                    items(canciones, key = { it.uri }) { p ->
                        TarjetaBiblioteca(p.titulo, p.artista, false, { vm.tocar(canciones, canciones.indexOf(p), de = "Tu música") }) { t -> Portada(p.portada, t, 8.dp) }
                    }
                } else items(elementos, key = { it.tipo.name + it.id }) { e ->
                    TarjetaBiblioteca(e.nombre, subtitulo(e), e.tipo == Coleccion.Tipo.ARTISTA, { abrir(e) }) { t -> PortadaDe(e, t) }
                }
            }
        } else LazyColumn(Modifier.fillMaxSize()) {
            if (cancionesVista) {
                item {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        FilledTonalButton({ if (canciones.isNotEmpty()) vm.tocar(canciones, canciones.indices.random(), aleatorio = true, de = "Tu música") },
                            enabled = canciones.isNotEmpty()) {
                            Icon(Icons.Rounded.Shuffle, null); Spacer(Modifier.width(6.dp)); Text("Aleatorio")
                        }
                    }
                }
                if (!cargando && canciones.isEmpty()) item { VacioBiblioteca(filtro, pistas.isEmpty()) }
                items(canciones, key = { it.uri }) { p ->
                    FilaPista(p, p.uri == sonando.uri, {
                        vm.tocar(canciones, canciones.indexOf(p), de = "Tu música", contexto = Contexto("cancion", p.uri, p.titulo, p.portada))
                    }, p.uri in meGusta, Modifier.animateItem()) { cerrar ->
                        OpcionesCancion(vm, p, p.uri in meGusta, cerrar)
                        DropdownMenuItem({ Text("Agregar a una playlist") }, { cerrar(); paraPlaylist = p },
                            leadingIcon = { Icon(Icons.Rounded.PlaylistAdd, null) })
                        if (p.videoId.isNotEmpty()) DropdownMenuItem({ Text("Borrar del teléfono") }, { cerrar(); paraBorrar = p },
                            leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = C.peligro) })
                    }
                }
            } else {
                if (!cargando && elementos.isEmpty()) item { VacioBiblioteca(filtro, pistas.isEmpty() && playlists.isEmpty()) }
                items(elementos, key = { it.tipo.name + it.id }) { e ->
                    FilaBiblioteca(Modifier.animateItem().clickable { abrir(e) }, e.nombre, subtitulo(e)) { PortadaDe(e, 64.dp) }
                }
                if (filtro.isEmpty() && consulta.isEmpty() && pistas.isNotEmpty()) item {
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
private fun VacioBiblioteca(filtro: String, sinNada: Boolean) {
    when {
        sinNada -> Vacio(Icons.Rounded.LibraryMusic, "Todavía no hay música", "Busca canciones en «Buscar» o copia tus FLAC a la carpeta Música.")
        filtro == "Bajadas" -> Vacio(Icons.Rounded.Download, "Sin bajadas", "Las canciones que bajes de YouTube Music salen aquí.")
        else -> Vacio(Icons.Rounded.Search, "No encontré nada", "Prueba con otro nombre o quita el filtro.")
    }
}

/** Una tarjeta de la vista en cuadrícula: portada grande (redonda para artistas) y dos líneas. */
@Composable
private fun TarjetaBiblioteca(titulo: String, sub: String, centrado: Boolean, alTocar: () -> Unit, portada: @Composable (Dp) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val lado = maxWidth
        Column(Modifier.fillMaxWidth().clickable(onClick = alTocar), horizontalAlignment = if (centrado) Alignment.CenterHorizontally else Alignment.Start) {
            portada(lado)
            Text(titulo, color = C.blanco, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = if (centrado) TextAlign.Center else TextAlign.Start, modifier = Modifier.padding(top = 8.dp))
            Text(sub, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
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
