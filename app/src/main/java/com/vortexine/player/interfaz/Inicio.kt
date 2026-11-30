package com.vortexine.player.interfaz

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vortexine.player.motor.Pista
import com.vortexine.player.reproductor.Mezcla

/** «Buenos días» de 5 a 12, «Buenas tardes» de 12 a 19 y «Buenas noches» el resto. */
fun saludoDeLaHora(hora: Int = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) = when (hora) {
    in 5..11 -> "Buenos días"
    in 12..18 -> "Buenas tardes"
    else -> "Buenas noches"
}

/** Los chips redondos de filtro (Inicio y Biblioteca): el elegido va en morado, el resto de cristal. */
@Composable
fun Ficha(texto: String, activa: Boolean, alTocar: () -> Unit) {
    val forma = RoundedCornerShape(50)
    Text(texto, color = if (activa) C.blanco else Color.White.copy(alpha = 0.88f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        modifier = Modifier.then(if (activa) Modifier.clip(forma).background(C.morado) else Modifier.cristal(forma))
            .clickable(onClick = alTocar).padding(horizontal = 12.dp, vertical = 6.dp))
}

/** El título de cada estante («Hecho para ti»). */
@Composable
fun TituloEstante(texto: String, sub: String = "") {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 10.dp)) {
        Text(texto, color = C.blanco, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        if (sub.isNotEmpty()) Text(sub, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Una tarjeta de cristal con portada cuadrada arriba y dos líneas de texto (los estantes de Inicio). */
@Composable
fun TarjetaCristal(titulo: String, sub: String, ancho: Dp = 156.dp, alTocar: () -> Unit, portada: @Composable (Dp) -> Unit) {
    val fuente = remember { MutableInteractionSource() }
    Column(Modifier.width(ancho).alPresionar(fuente).cristal(RoundedCornerShape(16.dp))
        .clickable(fuente, null, onClick = alTocar).padding(8.dp)) {
        portada(ancho - 16.dp)
        Text(titulo, color = C.blanco, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp))
        Text(sub, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, minLines = 2)
    }
}

/** Una celda de la cuadrícula de recientes: lo que tocaste (o, si hay pocos, tus playlists). */
private class Celda(val tipo: String, val id: String, val nombre: String, val portadas: List<String>, val redonda: Boolean = false,
                    val reciente: com.vortexine.player.motor.Recientes.Reciente? = null)

private fun esDePlaylists(t: String) = t == "playlist" || t == "megusta"

@Composable
fun PantallaInicio(vm: VistaModelo, abrirPlaylist: (Long) -> Unit, abrirAjustes: () -> Unit, verResumen: () -> Unit) {
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val portadas by vm.portadas.collectAsStateWithLifecycle()
    val pistas by vm.pistas.collectAsStateWithLifecycle()
    val mezcla by vm.mezcla.collectAsStateWithLifecycle()
    val novedades by vm.novedades.collectAsStateWithLifecycle()
    val paraTi by vm.paraTi.collectAsStateWithLifecycle()
    val bajadas by vm.bajadas.collectAsStateWithLifecycle()
    val cuenta by vm.cuenta.collectAsStateWithLifecycle()
    val recientes by vm.recientes.collectAsStateWithLifecycle()
    val artistasTop by vm.artistasTop.collectAsStateWithLifecycle()
    val masEscuchadas by vm.masEscuchadas.collectAsStateWithLifecycle()
    val wrapped by vm.wrapped.collectAsStateWithLifecycle()
    val abrirArtista = LocalAbrirArtista.current
    val abrirAlbum = LocalAbrirAlbum.current
    var filtro by rememberSaveable { mutableStateOf("Todo") }
    LaunchedEffect(Unit) { vm.recomendarParaTi() }

    val saludo = remember { saludoDeLaHora() }
    val portadasMezcla = remember(mezcla, pistas) { Mezcla.portadas(mezcla, pistas) }
    val cuantasMezcla = remember(mezcla, pistas) { Mezcla.items(mezcla, pistas).size }
    val artistas = remember(pistas, artistasTop) {
        val grupos = agruparArtistas(pistas)
        val porNombre = grupos.associateBy { it.nombre.lowercase() }
        (artistasTop.mapNotNull { porNombre[it.lowercase()] } + grupos).distinctBy { it.nombre }.take(12)
    }

    // §2.1: lo último que tocaste; si hay pocos, se completa con tus playlists (y la mezcla del día)
    val celdas = remember(recientes, playlists, portadas, portadasMezcla, cuantasMezcla, filtro) {
        val salida = mutableListOf<Celda>()
        fun agregar(c: Celda) { if (salida.none { (esDePlaylists(it.tipo) && esDePlaylists(c.tipo) || it.tipo == c.tipo) && it.id == c.id }) salida += c }
        for (r in recientes) when (r.tipo) {
            "playlist", "megusta" -> playlists.firstOrNull { it.id.toString() == r.id }?.let { agregar(Celda(if (it.meGusta) "megusta" else "playlist", r.id, it.nombre, portadas[it.id].orEmpty(), reciente = r)) }
            "mezcla" -> if (cuantasMezcla > 0) agregar(Celda("mezcla", r.id, "Tu mezcla del día", portadasMezcla, reciente = r))
            "artista" -> agregar(Celda("artista", r.id, r.nombre, listOf(r.portada).filter { it.isNotEmpty() }, redonda = true, reciente = r))
            else -> agregar(Celda(r.tipo, r.id, r.nombre, listOf(r.portada).filter { it.isNotEmpty() }, reciente = r))
        }
        playlists.firstOrNull { it.meGusta }?.let { agregar(Celda("megusta", it.id.toString(), it.nombre, portadas[it.id].orEmpty())) }
        if (cuantasMezcla > 0) agregar(Celda("mezcla", "dia", "Tu mezcla del día", portadasMezcla))
        playlists.filter { !it.meGusta }.forEach { agregar(Celda("playlist", it.id.toString(), it.nombre, portadas[it.id].orEmpty())) }
        salida.filter {
            when (filtro) {
                "Música" -> !esDePlaylists(it.tipo) && it.tipo != "artista"
                "Playlists" -> esDePlaylists(it.tipo)
                "Artistas" -> it.tipo == "artista"
                else -> true
            }
        }.take(8)
    }
    val verHecho = filtro == "Todo" || filtro == "Música"
    val verArtistas = filtro == "Todo" || filtro == "Artistas"
    val verNuevo = filtro == "Todo" || filtro == "Música"
    val verMas = filtro == "Todo" || filtro == "Música"

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // Arriba: el avatar morado, los chips y el engrane de Ajustes
        Row(Modifier.entrada(0).padding(start = 16.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(C.morado).clickable(onClick = abrirAjustes), contentAlignment = Alignment.Center) {
                Text(cuenta.nombre.trim().firstOrNull()?.uppercase() ?: "V", color = C.blanco, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Todo", "Música", "Playlists", "Artistas").forEach { Ficha(it, filtro == it) { filtro = it } }
            }
            IconButton(abrirAjustes) { Icon(Icons.Rounded.Settings, "Ajustes", tint = Color.White.copy(alpha = 0.9f)) }
        }
        Text(saludo, color = C.blanco, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp,
            modifier = Modifier.entrada(0).padding(start = 20.dp, top = 14.dp, bottom = 12.dp))

        Column(Modifier.entrada(1)) {
            AvisoNube(vm)
            AvisoResumen(vm, verResumen)
            if (filtro == "Todo") wrapped?.let { TarjetaAnio(it, pistas) { vm.wrappedAbierto.value = true } }
        }

        if (celdas.isNotEmpty()) {
            Column(Modifier.entrada(1).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                celdas.chunked(2).forEach { fila ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        fila.forEach { c ->
                            Box(Modifier.weight(1f)) {
                                RecienteCelda(c) {
                                    when (c.tipo) {
                                        "playlist", "megusta" -> c.id.toLongOrNull()?.let(abrirPlaylist)
                                        "artista" -> abrirArtista(c.nombre)
                                        "album" -> abrirAlbum(c.id, c.nombre)
                                        else -> c.reciente?.let(vm::tocarReciente) ?: vm.tocarMezcla()
                                    }
                                }
                            }
                        }
                        if (fila.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        } else if (filtro == "Todo" && pistas.isEmpty() && playlists.isEmpty()) {
            Vacio(Icons.Rounded.LibraryMusic, "Todavía no hay música", "Busca canciones en «Buscar» o copia tus FLAC a la carpeta Música.")
        }

        if (verHecho && (cuantasMezcla > 0 || paraTi.isNotEmpty())) {
            Column(Modifier.entrada(2)) {
                TituloEstante("Hecho para ti")
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (cuantasMezcla > 0) item {
                        TarjetaCristal("Tu mezcla del día", "$cuantasMezcla canciones: lo que más escuchas y ${mezcla.nuevas.size} parecidas", alTocar = { vm.tocarMezcla() }) { t ->
                            Mosaico(portadasMezcla, t, 10.dp)
                        }
                    }
                    items(paraTi.filter { it.id !in bajadas }.take(10), key = { "t" + it.id }) { c ->
                        TarjetaCristal(c.titulo, c.artistas.ifEmpty { "Para ti" }, alTocar = { vm.escuchar(c) }) { t ->
                            Box { Portada(c.portada, t, 10.dp); BotonBajar(t) { vm.bajar(c) } }
                        }
                    }
                }
            }
        }

        if (verArtistas && artistas.isNotEmpty()) {
            Column(Modifier.entrada(3)) {
                TituloEstante("Tus artistas", "Los que más escuchas")
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(artistas, key = { it.nombre }) { a ->
                        Column(Modifier.width(112.dp).clickable { abrirArtista(a.nombre) }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Portada(a.pistas.firstOrNull { it.portada.isNotEmpty() }?.portada.orEmpty(), 112.dp, 56.dp)
                            Text(a.nombre, color = C.blanco, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
                            Text("Artista", color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        if (verMas && masEscuchadas.isNotEmpty()) {
            Column(Modifier.entrada(4)) {
                TituloEstante("Tus más escuchadas", "De los últimos 2 meses")
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(masEscuchadas.size, key = { masEscuchadas[it].uri }) { i ->
                        val p = masEscuchadas[i]
                        TarjetaCristal(p.titulo, p.artista, alTocar = { vm.tocar(masEscuchadas, i, de = "Tus más escuchadas") }) { t -> Portada(p.portada, t, 10.dp) }
                    }
                }
            }
        }

        if (verNuevo && novedades.isNotEmpty()) {
            Column(Modifier.entrada(4)) {
                TituloEstante("Lo nuevo de tus artistas")
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(novedades.size) { i ->
                        val l = novedades[i]
                        TarjetaCristal(l.titulo, listOf(l.tipo, if (l.anio > 0) "${l.anio}" else "", l.artista).filter { it.isNotEmpty() }.joinToString(" · "),
                            alTocar = { abrirAlbum(l.id, l.titulo) }) { t ->
                            Box { Portada(l.portada.replace("=w226-h226", "=w320-h320"), t, 10.dp); BotonBajar(t) { vm.bajarLanzamiento(l) } }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** 6: la tarjeta de «Tu 2026» (en diciembre y enero, con 60 minutos o más): abre las historias. */
@Composable
private fun TarjetaAnio(r: com.vortexine.player.motor.Wrapped.Resultado, pistas: List<Pista>, abrir: () -> Unit) {
    val fuente = remember { MutableInteractionSource() }
    val portada = r.topCanciones.firstOrNull()?.portada.orEmpty()
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).alPresionar(fuente)
        .clip(RoundedCornerShape(20.dp))
        .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF3B1FA3), C.morado, Color(0xFFD25CF5))))
        .clickable(fuente, null, onClick = abrir)) {
        Row(Modifier.padding(start = 18.dp, top = 16.dp, bottom = 16.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Tu ${r.anio}", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp)
                Text("Tu año en Vortex Player ya está listo", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
                Text("Míralo", color = C.morado, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                    modifier = Modifier.padding(top = 10.dp).clip(RoundedCornerShape(50)).background(Color.White).padding(horizontal = 16.dp, vertical = 6.dp))
            }
            Box(Modifier.graphicsLayerInclinada()) { Portada(portada, 84.dp, 10.dp) }
        }
    }
}

private fun Modifier.graphicsLayerInclinada() = this.then(Modifier.graphicsLayer { rotationZ = 6f; shadowElevation = 24f; shape = RoundedCornerShape(10.dp); clip = false })

/** El botoncito de «Bajarlo a tu biblioteca» sobre la esquina de una portada. */
@Composable
private fun BoxScope.BotonBajar(lado: Dp, alTocar: () -> Unit) {
    Box(Modifier.align(Alignment.BottomEnd).padding(6.dp).size(34.dp).clip(CircleShape)
        .background(Color.Black.copy(alpha = 0.6f)).clickable(onClick = alTocar), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Download, "Bajarlo a tu biblioteca", tint = C.blanco, modifier = Modifier.size(20.dp))
    }
}

/** Una celda de la cuadrícula de recientes: la portada pegada a la izquierda y el nombre. */
@Composable
private fun RecienteCelda(r: Celda, alTocar: () -> Unit) {
    val fuente = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().alPresionar(fuente).cristal(RoundedCornerShape(12.dp)).clickable(fuente, null, onClick = alTocar),
        verticalAlignment = Alignment.CenterVertically) {
        if (r.redonda) Box(Modifier.padding(4.dp)) { Portada(r.portadas.firstOrNull().orEmpty(), 48.dp, 24.dp) }
        else Mosaico(r.portadas, 56.dp, 0.dp, r.tipo == "megusta")
        Text(r.nombre, color = C.blanco, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            lineHeight = 16.sp, modifier = Modifier.padding(horizontal = 10.dp))
    }
}

/** Un artista de tu biblioteca con sus canciones (el artista principal, sin «feat.»). */
class GrupoArtista(val nombre: String, val pistas: List<Pista>)

/** Un álbum de tu biblioteca. */
class GrupoAlbum(val nombre: String, val artista: String, val pistas: List<Pista>)

/** El artista principal de una etiqueta: «A feat. B», «A, B» o «A & B» son de A. */
fun artistaPrincipal(etiqueta: String): String {
    val corte = Regex("""\s+(feat\.?|ft\.?|featuring)\s+|\s*[,&;/]\s*""", RegexOption.IGNORE_CASE).find(etiqueta)
    return (if (corte != null && corte.range.first > 0) etiqueta.substring(0, corte.range.first) else etiqueta).trim()
}

/** Tus artistas, los que tienen más canciones primero. */
fun agruparArtistas(pistas: List<Pista>): List<GrupoArtista> =
    pistas.filter { it.artista.isNotBlank() }.groupBy { artistaPrincipal(it.artista) }
        .map { (n, l) -> GrupoArtista(n, l) }.sortedByDescending { it.pistas.size }

/** Tus álbumes (por nombre y artista). */
fun agruparAlbumes(pistas: List<Pista>): List<GrupoAlbum> =
    pistas.filter { it.album.isNotBlank() }.groupBy { it.album.trim() to artistaPrincipal(it.artista) }
        .map { (k, l) -> GrupoAlbum(k.first, k.second, l) }.sortedBy { it.nombre.lowercase() }
