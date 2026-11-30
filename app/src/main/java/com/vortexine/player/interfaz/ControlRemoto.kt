package com.vortexine.player.interfaz

import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vortexine.player.motor.AlmacenRemotoPrefs
import com.vortexine.player.motor.EstadoRemoto
import com.vortexine.player.motor.PcEncontrada
import com.vortexine.player.motor.Remoto
import com.vortexine.player.motor.RepetirRemoto
import com.vortexine.player.reproductor.ModoAleatorio
import kotlinx.coroutines.delay

// --- Control remoto PC ↔ cel (§8) -------------------------------------------------------------------------

/** Android 17 (API 37) pide el permiso de «red local» para hablar con aparatos de tu wifi; antes no existe ni hace falta. */
const val PERMISO_RED_LOCAL = "android.permission.ACCESS_LOCAL_NETWORK"

fun puedeRedLocal(ctx: android.content.Context): Boolean =
    Build.VERSION.SDK_INT < 37 || ContextCompat.checkSelfPermission(ctx, PERMISO_RED_LOCAL) == PackageManager.PERMISSION_GRANTED

/** «ip» o «ip:puerto» (si no trae puerto, el de siempre, 47820): (host, puerto). */
fun hostYPuerto(texto: String): Pair<String, Int> {
    val t = texto.trim()
    val i = t.lastIndexOf(':')
    val puerto = if (i > 0) t.substring(i + 1).toIntOrNull()?.takeIf { it in 1..65535 } else null
    return if (puerto != null) t.substring(0, i) to puerto else t to Remoto.PUERTO_TCP
}

/** El botón de aleatorio de tres estados: apagado, aleatorio y aleatorio inteligente (con chispa). */
@Composable
fun IconoAleatorio(modo: ModoAleatorio, tam: androidx.compose.ui.unit.Dp = 24.dp) {
    val tinta = if (modo == ModoAleatorio.NO) C.blanco else C.acento
    Box(contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Shuffle, if (modo == ModoAleatorio.INTELIGENTE) "Aleatorio inteligente" else "Aleatorio", tint = tinta, modifier = Modifier.size(tam))
        if (modo == ModoAleatorio.INTELIGENTE) Icon(Icons.Rounded.AutoAwesome, null, tint = C.blanco,
            modifier = Modifier.size(tam * 0.5f).align(Alignment.TopEnd).offset(x = tam * 0.28f, y = -tam * 0.28f))
        if (modo != ModoAleatorio.NO) Box(Modifier.align(Alignment.BottomCenter).offset(y = tam * 0.42f).size(4.dp).clip(androidx.compose.foundation.shape.CircleShape).background(C.acento))
    }
}

/** La hoja «Conectar»: PCs encontradas, enlazar con el código de 4 dígitos y, ya conectado, pasar la música de un lado a otro. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HojaConectar(vm: VistaModelo, cerrar: () -> Unit) {
    val ctx = LocalContext.current
    val remoto = vm.remoto
    val pcs by remoto.pcs.collectAsStateWithLifecycle()
    val conectada by remoto.conectadoA.collectAsStateWithLifecycle()
    val pidiendo by remoto.pidiendoCodigo.collectAsStateWithLifecycle()
    val error by remoto.error.collectAsStateWithLifecycle()
    val fase by remoto.fase.collectAsStateWithLifecycle()
    var permiso by remember { mutableStateOf(puedeRedLocal(ctx)) }
    val pedir = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permiso = it || puedeRedLocal(ctx) }
    var codigo by remember { mutableStateOf("") }
    var verIp by remember { mutableStateOf(false) }
    var ip by remember { mutableStateOf(if (ctx.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) "10.0.2.2" else "") }
    var olvidadas by remember { mutableStateOf(setOf<String>()) }

    DisposableEffect(permiso) {
        if (permiso) remoto.iniciarBusqueda()
        onDispose { remoto.detenerBusqueda() }
    }
    LaunchedEffect(Unit) { remoto.limpiarError() }

    HojaCristal(cerrar, rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.82f).verticalScroll(rememberScrollState()).imePadding().padding(start = 24.dp, end = 24.dp, bottom = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // El toque largo en el título es la entrada de depuración «Conectar por IP»
                Text("Conectar", color = C.blanco, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f)
                    .combinedClickable(onClick = {}, onLongClick = { verIp = !verIp }))
                Icon(Icons.Rounded.Devices, null, tint = C.acento)
            }
            Text("Controla Vortex Player de tu PC desde el cel, o pasa la música de un lado a otro. Todo por tu wifi, nada sale a internet.",
                color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))

            val c = conectada
            if (c != null) {
                Column(Modifier.fillMaxWidth().cristal(RoundedCornerShape(16.dp)).padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).clip(androidx.compose.foundation.shape.CircleShape).background(C.exito))
                        Text("Conectada a ${c.nombre}", color = C.blanco, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(start = 10.dp))
                    }
                    Text(if (fase == Remoto.Fase.RECONECTANDO) "Se cayó la conexión; reconectando…" else "Los botones del reproductor mandan órdenes a la PC.",
                        color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ vm.pasarALaPc(); cerrar() }, colors = ButtonDefaults.buttonColors(containerColor = C.morado, contentColor = C.blanco), modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Computer, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("En la PC", maxLines = 1, fontSize = 14.sp)
                        }
                        OutlinedButton({ vm.traerDeLaPc(); cerrar() }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.PhoneAndroid, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("En este cel", maxLines = 1, fontSize = 13.sp)
                        }
                    }
                    Row(Modifier.padding(top = 6.dp)) {
                        TextButton({ vm.controlandoPc.value = true; cerrar() }) { Text("Controlar la PC", color = C.acento) }
                        Spacer(Modifier.weight(1f))
                        TextButton({ remoto.desconectar() }) { Text("Desconectar", color = C.peligro) }
                    }
                }
            } else {
                if (!permiso) {
                    Column(Modifier.fillMaxWidth().cristal(RoundedCornerShape(16.dp)).padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Wifi, null, tint = C.acento)
                            Text("Para encontrar tu PC", color = C.blanco, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 10.dp))
                        }
                        Text("Tu versión de Android pide un permiso para hablar con los aparatos de tu wifi («red local»). Solo se usa para ver y controlar tu PC con Vortex Player.",
                            color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                        Button({ pedir.launch(PERMISO_RED_LOCAL) }, Modifier.padding(top = 10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = C.morado, contentColor = C.blanco)) { Text("Permitir") }
                    }
                } else if (pidiendo) {
                    Column(Modifier.fillMaxWidth().cristal(RoundedCornerShape(16.dp)).padding(16.dp)) {
                        Text("Escribe el código de tu PC", color = C.blanco, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text("Se ve en la pantalla de Vortex Player de la PC: 4 dígitos que valen 2 minutos.", color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp,
                            modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
                        OutlinedTextField(codigo, { codigo = it.filter(Char::isDigit).take(4) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("0000") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 28.sp, letterSpacing = 8.sp, fontWeight = FontWeight.Bold))
                        Row(Modifier.padding(top = 8.dp)) {
                            Button({ remoto.enviarCodigo(codigo) }, enabled = codigo.length == 4, colors = ButtonDefaults.buttonColors(containerColor = C.morado, contentColor = C.blanco)) { Text("Enlazar") }
                            TextButton({ remoto.desconectar(); codigo = "" }) { Text("Cancelar") }
                        }
                    }
                } else {
                    Text("PCs en tu wifi", color = C.blanco, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 6.dp))
                    if (pcs.isEmpty()) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 10.dp)) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = C.acento, strokeWidth = 2.dp)
                        Text("Buscando… abre Vortex Player en la PC.", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, modifier = Modifier.padding(start = 12.dp))
                    }
                    pcs.forEach { pc ->
                        val enlazada = pc.enlazada && pc.id !in olvidadas
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).cristal(RoundedCornerShape(14.dp)).clickable { remoto.conectar(pc, reenlazar = !enlazada) }.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Computer, null, tint = C.blanco, modifier = Modifier.size(28.dp))
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(pc.nombre, color = C.blanco, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(if (enlazada) "Enlazada · toca para conectar" else "Toca para enlazar con un código", color = if (enlazada) C.exito else Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
                            }
                            if (enlazada) TextButton({ AlmacenRemotoPrefs(ctx).olvidar(pc.id); olvidadas = olvidadas + pc.id }) { Text("Olvidar", color = C.tenue, fontSize = 12.sp) }
                        }
                    }
                }
                if (fase == Remoto.Fase.CONECTANDO && !pidiendo) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = C.acento, strokeWidth = 2.dp)
                    Text("Conectando…", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, modifier = Modifier.padding(start = 10.dp))
                }
                error?.let { Text(it, color = C.peligro, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }

                // Si el router no deja pasar el broadcast, se escribe la IP de la PC (toque largo en «Conectar» o este enlace)
                TextButton({ verIp = !verIp }, Modifier.padding(top = 6.dp)) { Text("¿No aparece? Conéctala con su IP", color = C.tenue, fontSize = 12.sp) }
                if (verIp) Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(ip, { ip = it.trim() }, singleLine = true, modifier = Modifier.weight(1f), placeholder = { Text("192.168.1.20") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                    Button({ val (host, puerto) = hostYPuerto(ip); remoto.conectar(PcEncontrada("ip:$ip", "PC ($ip)", host, puerto), reenlazar = false) }, enabled = ip.isNotEmpty(),
                        modifier = Modifier.padding(start = 8.dp), colors = ButtonDefaults.buttonColors(containerColor = C.morado, contentColor = C.blanco)) { Text("Conectar") }
                }
            }
        }
    }
}

/** El mini reproductor cuando estás controlando la PC: dice el nombre de la PC y manda las órdenes por el wifi. */
@Composable
fun MiniRemoto(est: EstadoRemoto?, pc: PcEncontrada, vm: VistaModelo, abrir: () -> Unit, aparatos: () -> Unit) {
    val forma = RoundedCornerShape(18.dp)
    val e = est ?: EstadoRemoto()
    var ahora by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { ahora = System.currentTimeMillis(); delay(500) } }
    Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp).cristal(forma, fuerte = true).clickable(onClick = abrir)) {
        Row(Modifier.padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Portada(e.portada, 44.dp, 8.dp)
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(e.titulo.ifEmpty { "No suena nada" }, color = C.blanco, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Computer, null, tint = C.acento, modifier = Modifier.size(13.dp))
                    Text(" " + pc.nombre, color = C.acento, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(aparatos, Modifier.size(40.dp)) { Icon(Icons.Rounded.Devices, "Aparatos", tint = C.acento) }
            IconButton({ vm.remoto.alternar() }, Modifier.size(44.dp)) {
                Icon(if (e.sonando) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Tocar o pausar en la PC", tint = C.blanco, modifier = Modifier.size(32.dp))
            }
            IconButton({ vm.remoto.siguiente() }, Modifier.size(40.dp)) { Icon(Icons.Rounded.SkipNext, "Siguiente en la PC", tint = C.blanco) }
        }
        val avance by animateFloatAsState(if (e.duracion > 0) (e.posicionEn(ahora) / e.duracion).toFloat() else 0f, tween(300, easing = LinearEasing), label = "avance remoto")
        Box(Modifier.align(Alignment.BottomStart).padding(horizontal = 14.dp).fillMaxWidth().height(2.dp).clip(RoundedCornerShape(1.dp)).background(C.blanco.copy(alpha = 0.2f))) {
            Box(Modifier.fillMaxWidth(avance.coerceIn(0f, 1f)).fillMaxHeight().background(C.acento))
        }
    }
}

/** El reproductor grande en modo remoto: lo que suena en la PC, con sus controles, el volumen y su cola. */
@Composable
fun ReproductorRemoto(est: EstadoRemoto?, pc: PcEncontrada, vm: VistaModelo, cerrar: () -> Unit, aparatos: () -> Unit) {
    val e = est ?: EstadoRemoto()
    val remoto = vm.remoto
    var arrastrando by remember { mutableStateOf<Float?>(null) }
    var volumen by remember { mutableStateOf<Float?>(null) }
    var ahora by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { ahora = System.currentTimeMillis(); delay(250) } }
    val vivo = LocalFondoVivo.current

    Box(Modifier.fillMaxSize()) {
        if (vivo) FondoVivo(e.portada, velo = 0.45f) else Box(Modifier.fillMaxSize().background(C.fondo))
        BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding()) {
            val alto = maxHeight
            val ancho = maxWidth
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
                Column(Modifier.height(alto), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(cerrar) { Icon(Icons.Rounded.KeyboardArrowDown, "Cerrar", tint = C.blanco, modifier = Modifier.size(32.dp)) }
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("CONTROLANDO", color = C.blanco.copy(alpha = 0.7f), fontSize = 11.sp, letterSpacing = 1.sp)
                            Text("Sonando en ${pc.nombre}", color = C.acento, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(aparatos) { Icon(Icons.Rounded.Devices, "Aparatos", tint = C.acento) }
                    }
                    Spacer(Modifier.weight(0.4f))
                    val escala by animateFloatAsState(if (e.sonando) 1f else 0.9f, androidx.compose.animation.core.spring(dampingRatio = 0.6f, stiffness = 220f), label = "portada remota")
                    AnimatedContent(e.videoId + e.portada, transitionSpec = { cambioDeCancion() }, label = "portada remota grande") { _ ->
                        Box(Modifier.fillMaxWidth().then(conDesenfoque()), contentAlignment = Alignment.Center) {
                            Box(Modifier.graphicsLayer { scaleX = escala; scaleY = escala; shadowElevation = 48f; shape = RoundedCornerShape(16.dp); clip = true }) {
                                Portada(e.portada, minOf(ancho - 48.dp, 340.dp), 16.dp)
                            }
                        }
                    }
                    Spacer(Modifier.weight(0.4f))
                    Column(Modifier.fillMaxWidth()) {
                        Text(e.titulo.ifEmpty { "No suena nada en la PC" }, color = C.blanco, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOf(e.artista, e.de).filter { it.isNotEmpty() }.joinToString(" · "), color = C.blanco.copy(alpha = 0.7f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(10.dp))
                    val dur = e.duracion.coerceAtLeast(1.0)
                    val pos = e.posicionEn(ahora)
                    BarraTiempo(arrastrando ?: (pos / dur).toFloat().coerceIn(0f, 1f), { arrastrando = it },
                        { arrastrando?.let { remoto.posicion(it * dur) }; arrastrando = null })
                    Row(Modifier.fillMaxWidth()) {
                        Text(tiempo(((arrastrando?.times(dur) ?: pos) * 1000).toLong()), color = C.blanco.copy(alpha = 0.7f), fontSize = 12.sp)
                        Spacer(Modifier.weight(1f))
                        Text(tiempo((e.duracion * 1000).toLong()), color = C.blanco.copy(alpha = 0.7f), fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        IconButton({ remoto.aleatorio() }) { IconoAleatorio(e.aleatorio) }
                        IconButton({ remoto.anterior() }, Modifier.size(56.dp)) { Icon(Icons.Rounded.SkipPrevious, "Anterior", Modifier.size(40.dp), tint = C.blanco) }
                        BotonTocar(e.sonando, 72.dp, blanco = true) { remoto.alternar() }
                        IconButton({ remoto.siguiente() }, Modifier.size(56.dp)) { Icon(Icons.Rounded.SkipNext, "Siguiente", Modifier.size(40.dp), tint = C.blanco) }
                        IconButton({ remoto.repetir() }) {
                            Icon(if (e.repetir == RepetirRemoto.UNA) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, "Repetir",
                                tint = if (e.repetir != RepetirRemoto.NO) C.acento else C.blanco)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.VolumeDown, null, tint = C.blanco.copy(alpha = 0.8f))
                        Slider(volumen ?: e.volumen.toFloat(), { volumen = it }, Modifier.weight(1f), valueRange = 0f..100f,
                            onValueChangeFinished = { volumen?.let { remoto.volumen(it.toInt()) }; volumen = null },
                            colors = SliderDefaults.colors(thumbColor = C.blanco, activeTrackColor = C.acento, inactiveTrackColor = C.blanco.copy(alpha = 0.2f)))
                        Icon(Icons.Rounded.VolumeUp, null, tint = C.blanco.copy(alpha = 0.8f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ vm.traerDeLaPc() }, Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = C.morado, contentColor = C.blanco)) {
                            Icon(Icons.Rounded.PhoneAndroid, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Escuchar en este cel", maxLines = 1, fontSize = 13.sp)
                        }
                        OutlinedButton({ vm.controlandoPc.value = false; cerrar() }, Modifier.weight(0.7f)) { Text("Ver mi cel", maxLines = 1, fontSize = 13.sp) }
                    }
                    Spacer(Modifier.weight(0.3f))
                    if (e.cola.isNotEmpty()) Text("Desliza para ver la cola de la PC", color = C.blanco.copy(alpha = 0.5f), fontSize = 12.sp)
                    Spacer(Modifier.height(12.dp))
                }
                // La cola de la PC: tocar una la salta
                Column(Modifier.fillMaxWidth().cristal(RoundedCornerShape(20.dp), fuerte = true).padding(vertical = 12.dp)) {
                    Text("Cola de la PC", color = C.blanco, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    if (e.cola.isEmpty()) Text("No viene nada después.", color = C.blanco.copy(alpha = 0.6f), fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    e.cola.forEachIndexed { i, q ->
                        Row(Modifier.fillMaxWidth().clickable { remoto.saltar(i) }.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Portada(q.portada, 44.dp, 6.dp)
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(q.titulo, color = C.blanco, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(q.artista, color = C.blanco.copy(alpha = 0.6f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}
