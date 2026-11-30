package com.vortexine.player.interfaz

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vortexine.player.motor.Wrapped
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// --- Tu 2026 (§6): historias a pantalla completa --------------------------------------------------------
// 8 pantallas que pasan solas cada ~6 s. Toque a la derecha adelanta, a la izquierda regresa, mantener pausa.

private const val MS_PANTALLA = 6000

private fun nombreMes(m: Int): String = java.text.DateFormatSymbols(java.util.Locale("es", "MX")).months.getOrElse(m - 1) { "" }
    .replaceFirstChar { it.uppercase() }

private fun horaTexto(h: Int): String = "${if (h % 12 == 0) 12 else h % 12}:00 ${if (h < 12) "a. m." else "p. m."}"

/** Entrada fuerte: sale con resorte desde abajo y más chico. `retardo` en ms para escalonar. */
@Composable
private fun Modifier.golpe(retardo: Int = 0, escalaInicial: Float = 0.55f, sube: Float = 140f): Modifier {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(retardo.toLong()); a.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 160f)) }
    return graphicsLayer {
        val v = a.value
        alpha = (v * 1.6f).coerceIn(0f, 1f)
        val e = escalaInicial + (1f - escalaInicial) * v
        scaleX = e; scaleY = e
        translationY = (1f - v) * sube
    }
}

/** Un número que sube contando hasta `meta`. */
@Composable
private fun contando(meta: Int, ms: Int = 1500, retardo: Int = 300): Int {
    val a = remember { Animatable(0f) }
    LaunchedEffect(meta) { delay(retardo.toLong()); a.animateTo(1f, tween(ms, easing = FastOutSlowInEasing)) }
    return (a.value * meta).toInt()
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
fun PantallaTuAnio(vm: VistaModelo, r: Wrapped.Resultado, cerrar: () -> Unit) {
    val total = 8
    var pagina by remember { mutableIntStateOf(0) }
    var pausado by remember { mutableStateOf(false) }
    val progreso = remember { Animatable(0f) }
    val alcance = rememberCoroutineScope()

    fun ir(n: Int) {
        if (n < 0) { alcance.launch { progreso.snapTo(0f) }; return }
        if (n >= total) return
        alcance.launch { progreso.snapTo(0f); pagina = n }
    }
    LaunchedEffect(pagina, pausado) {
        if (pausado) return@LaunchedEffect
        progreso.animateTo(1f, tween(((1f - progreso.value) * MS_PANTALLA).toInt().coerceAtLeast(1), easing = LinearEasing))
        if (pagina < total - 1) ir(pagina + 1)
    }

    // La portada de cada pantalla: la canción o el artista del que habla
    val tops = r.topCanciones
    val portada = when (pagina) {
        0, 1 -> tops.getOrNull(1)?.portada ?: tops.firstOrNull()?.portada
        2, 3 -> tops.firstOrNull()?.portada
        4 -> r.topArtistas.firstOrNull()?.portada
        5 -> tops.getOrNull(2)?.portada ?: tops.firstOrNull()?.portada
        6 -> tops.getOrNull(3)?.portada ?: tops.firstOrNull()?.portada
        else -> tops.firstOrNull()?.portada
    }.orEmpty()

    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {
        detectTapGestures(
            onPress = { pausado = true; tryAwaitRelease(); pausado = false },
            onTap = { p -> if (p.x > size.width * 0.35f) { if (pagina < total - 1) ir(pagina + 1) else cerrar() } else if (pagina > 0) ir(pagina - 1) else ir(-1) },
        )
    }) {
        FondoVivo(portada, velo = 0.5f)
        // Un halo morado que respira por detrás, para que ninguna pantalla se vea quieta
        Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(C.morado.copy(alpha = 0.28f), Color.Transparent))))

        AnimatedContent(pagina, Modifier.fillMaxSize().systemBarsPadding().padding(top = 22.dp),
            transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(160)) }, label = "pantalla de Tu año") { p ->
            Box(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 12.dp)) {
                when (p) {
                    0 -> Intro(r)
                    1 -> Minutos(r)
                    2 -> Numero1(r)
                    3 -> TopCanciones(r)
                    4 -> TopArtistas(r)
                    5 -> Mes(r)
                    6 -> Hora(r)
                    else -> Final(vm, r, cerrar)
                }
            }
        }

        // La barra de progreso arriba (una rayita por pantalla) y la X
        Row(Modifier.fillMaxWidth().systemBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(total) { i ->
                Box(Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.28f))) {
                    val f = when { i < pagina -> 1f; i == pagina -> progreso.value; else -> 0f }
                    Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(Color.White))
                }
            }
        }
        IconButton(cerrar, Modifier.align(Alignment.TopEnd).systemBarsPadding().padding(top = 14.dp, end = 4.dp)) {
            Icon(Icons.Rounded.Close, "Cerrar", tint = Color.White)
        }
    }
}

@Composable
private fun Pie(texto: String) = Text(texto, color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())

@Composable
private fun BoxScope.Intro(r: Wrapped.Resultado) {
    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("TU AÑO EN MÚSICA", color = C.acento, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp, modifier = Modifier.golpe(0))
        Text("Tu ${r.anio}", color = Color.White, fontSize = 92.sp, fontWeight = FontWeight.Black, letterSpacing = (-4).sp, lineHeight = 96.sp,
            modifier = Modifier.golpe(150, 0.3f, 220f))
        Text("en Vortex Player", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.golpe(420))
        Spacer(Modifier.height(28.dp))
        Text("Vamos a ver cómo sonó tu año.", color = Color.White.copy(alpha = 0.75f), fontSize = 16.sp, modifier = Modifier.golpe(750, 0.9f, 40f))
    }
}

@Composable
private fun BoxScope.Minutos(r: Wrapped.Resultado) {
    val n = contando(r.minutos)
    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Escuchaste", color = Color.White.copy(alpha = 0.8f), fontSize = 22.sp, modifier = Modifier.golpe(0))
        Text("%,d".format(java.util.Locale("es", "MX"), n), color = Color.White, fontSize = 88.sp, fontWeight = FontWeight.Black, letterSpacing = (-3).sp,
            modifier = Modifier.golpe(150, 0.4f, 200f))
        Text("minutos de música", color = C.acento, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.golpe(400))
        Spacer(Modifier.height(26.dp))
        Text("repartidos en ${r.dias} ${if (r.dias == 1) "día" else "días"} con música", color = Color.White.copy(alpha = 0.8f), fontSize = 16.sp, modifier = Modifier.golpe(800, 0.9f, 40f))
        Text("${r.escuchas} canciones escuchadas de verdad", color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp, modifier = Modifier.golpe(1000, 0.9f, 40f))
    }
}

@Composable
private fun BoxScope.Numero1(r: Wrapped.Resultado) {
    val c = r.topCanciones.firstOrNull()
    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("TU CANCIÓN N.º 1", color = C.acento, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp, modifier = Modifier.golpe(0))
        Spacer(Modifier.height(18.dp))
        Box(Modifier.golpe(150, 0.2f, 260f).graphicsLayer { rotationZ = -4f; shadowElevation = 60f; shape = RoundedCornerShape(14.dp); clip = false }) {
            Portada(c?.portada.orEmpty(), 250.dp, 14.dp)
        }
        Spacer(Modifier.height(24.dp))
        Text(c?.titulo.orEmpty(), color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center, maxLines = 2,
            overflow = TextOverflow.Ellipsis, lineHeight = 33.sp, modifier = Modifier.golpe(450))
        Text(c?.artista.orEmpty(), color = Color.White.copy(alpha = 0.75f), fontSize = 17.sp, modifier = Modifier.golpe(550))
        Spacer(Modifier.height(18.dp))
        val veces = c?.veces ?: 0
        Text("La escuchaste $veces ${if (veces == 1) "vez" else "veces"}", color = C.acento, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.golpe(850, 0.7f, 60f))
    }
}

@Composable
private fun BoxScope.TopCanciones(r: Wrapped.Resultado) {
    Column(Modifier.align(Alignment.Center).fillMaxWidth()) {
        Text("Tus 5 canciones", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black, letterSpacing = (-1).sp, modifier = Modifier.golpe(0))
        Text("las que más sonaron este año", color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp, modifier = Modifier.golpe(80).padding(bottom = 18.dp))
        r.topCanciones.take(5).forEachIndexed { i, c ->
            Row(Modifier.fillMaxWidth().golpe(200 + i * 130, 0.8f, 90f).padding(vertical = 6.dp).cristal(RoundedCornerShape(16.dp)).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", color = if (i == 0) C.acento else Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black, modifier = Modifier.width(34.dp), textAlign = TextAlign.Center)
                Portada(c.portada, 52.dp, 8.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(c.titulo, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(c.artista, color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("${c.veces}×", color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun BoxScope.TopArtistas(r: Wrapped.Resultado) {
    Column(Modifier.align(Alignment.Center).fillMaxWidth()) {
        Text("Tus 5 artistas", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black, letterSpacing = (-1).sp, modifier = Modifier.golpe(0))
        Text("con los que pasaste más tiempo", color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp, modifier = Modifier.golpe(80).padding(bottom = 18.dp))
        r.topArtistas.take(5).forEachIndexed { i, a ->
            Row(Modifier.fillMaxWidth().golpe(200 + i * 130, 0.8f, 90f).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", color = if (i == 0) C.acento else Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black, modifier = Modifier.width(34.dp), textAlign = TextAlign.Center)
                Portada(a.portada, if (i == 0) 72.dp else 56.dp, 40.dp)
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(a.artista, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = if (i == 0) 24.sp else 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(minutos(a.minutos), color = C.acento, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun BoxScope.Mes(r: Wrapped.Resultado) {
    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Tu mes con más música", color = Color.White.copy(alpha = 0.85f), fontSize = 20.sp, modifier = Modifier.golpe(0))
        Text(nombreMes(r.mesTop), color = Color.White, fontSize = 70.sp, fontWeight = FontWeight.Black, letterSpacing = (-2).sp, modifier = Modifier.golpe(150, 0.3f, 200f))
        Text("${"%,d".format(java.util.Locale("es", "MX"), r.minutosMesTop)} minutos", color = C.acento, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.golpe(450))
        Spacer(Modifier.height(24.dp))
        Text("Ese mes tu música no se detuvo.", color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp, modifier = Modifier.golpe(800, 0.9f, 40f))
    }
}

@Composable
private fun BoxScope.Hora(r: Wrapped.Resultado) {
    val de = when { r.nocturno -> "Eres de noche"; r.horaTop in 5..11 -> "Eres de mañanas"; r.horaTop in 12..19 -> "Eres de tardes"; else -> "Eres de madrugada" }
    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Tu hora favorita", color = Color.White.copy(alpha = 0.85f), fontSize = 20.sp, modifier = Modifier.golpe(0))
        Text(horaTexto(r.horaTop), color = Color.White, fontSize = 64.sp, fontWeight = FontWeight.Black, letterSpacing = (-2).sp, modifier = Modifier.golpe(150, 0.3f, 200f))
        Spacer(Modifier.height(10.dp))
        Text(de, color = C.acento, fontSize = 34.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, modifier = Modifier.golpe(480, 0.5f, 120f))
        Spacer(Modifier.height(20.dp))
        Text(if (r.nocturno) "La mayor parte de tu música sonó de 8 de la noche a 5 de la mañana." else "A esa hora es cuando más suena tu música.",
            color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.golpe(850, 0.9f, 40f).padding(horizontal = 16.dp))
    }
}

@Composable
private fun BoxScope.Final(vm: VistaModelo, r: Wrapped.Resultado, cerrar: () -> Unit) {
    Column(Modifier.align(Alignment.Center).fillMaxWidth().cristal(RoundedCornerShape(26.dp), fuerte = true).golpe(0, 0.8f, 100f).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Tu ${r.anio}", color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Black, letterSpacing = (-1).sp)
        Text("en Vortex Player", color = C.acento, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Dato("%,d".format(java.util.Locale("es", "MX"), r.minutos), "minutos")
            Dato("${r.dias}", "días")
            Dato(nombreMes(r.mesTop), "tu mes")
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("CANCIONES", color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Bold)
                r.topCanciones.take(3).forEachIndexed { i, c ->
                    Text("${i + 1}. ${c.titulo}", color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                }
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text("ARTISTAS", color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Bold)
                r.topArtistas.take(3).forEachIndexed { i, a ->
                    Text("${i + 1}. ${a.artista}", color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Color.White)
            .pointerInput(Unit) { detectTapGestures(onTap = { vm.tocarTop() }) }.padding(vertical = 14.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.PlayArrow, null, tint = Color.Black)
            Text("Tocar tu top ${r.anio}", color = Color.Black, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, modifier = Modifier.padding(start = 6.dp))
        }
        Text("Cerrar", color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp)
            .pointerInput(Unit) { detectTapGestures(onTap = { cerrar() }) }.padding(8.dp))
    }
}

@Composable
private fun Dato(valor: String, etiqueta: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(valor, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black, maxLines = 1)
        Text(etiqueta, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
    }
}
