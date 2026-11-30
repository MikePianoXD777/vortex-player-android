package com.vortexine.player.interfaz

import android.os.Build
import android.provider.Settings
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// --- Estilo B «Portada viva» ----------------------------------------------------------------------------
// El fondo es la portada de lo que suena, muy desenfocada y en movimiento lento, con un velo oscuro. Encima,
// todo es de cristal: relleno blanco translúcido con degradado diagonal, borde fino y un brillo arriba. El
// cristal no desenfoca nada por su cuenta (el fondo ya viene desenfocado), así que casi no cuesta batería.

/** ¿Está prendido «Fondo con la portada»? Apagado, el cristal se vuelve tarjeta sólida y el fondo es liso. */
val LocalFondoVivo = compositionLocalOf { true }

private val CRISTAL = Brush.linearGradient(
    0f to Color.White.copy(alpha = 0.13f), 0.45f to Color.White.copy(alpha = 0.035f), 1f to Color.White.copy(alpha = 0.07f),
    start = Offset.Zero, end = Offset.Infinite,
)

/** Una lámina de cristal: degradado blanco translúcido, borde de 1 dp al 14 % y un brillo arriba. */
@Composable
fun Modifier.cristal(forma: Shape = RoundedCornerShape(18.dp), fuerte: Boolean = false): Modifier {
    if (!LocalFondoVivo.current) {
        return this.clip(forma).background(C.tarjeta).border(1.dp, C.borde.copy(alpha = 0.5f), forma)
    }
    return this.clip(forma)
        .then(if (fuerte) Modifier.background(Color.Black.copy(alpha = 0.28f)) else Modifier)
        .background(CRISTAL)
        .border(1.dp, Color.White.copy(alpha = 0.14f), forma)
        .drawBehind {
            val r = 16.dp.toPx()
            if (size.width > 2 * r) drawLine(
                Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.28f), Color.Transparent), startX = r, endX = size.width - r),
                Offset(r, 0.5f), Offset(size.width - r, 0.5f), strokeWidth = 1.dp.toPx(),
            )
        }
}

private fun animacionesPrendidas(ctx: android.content.Context): Boolean =
    runCatching { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f }.getOrDefault(true)

/**
 * El fondo vivo: la portada (versión chica, se desenfoca una vez), cubriendo todo, con una deriva lenta de ida y
 * vuelta (~50 s) y un velo oscuro. Cambia de canción con un fundido de 800 ms. Sin portada, un degradado tenue.
 * La deriva se detiene con la app en segundo plano, con `animar = false` y si el sistema apagó las animaciones.
 */
@Composable
fun FondoVivo(portada: String, modifier: Modifier = Modifier.fillMaxSize(), animar: Boolean = true, velo: Float = 0.5f) {
    val ctx = LocalContext.current
    val ciclo = LocalLifecycleOwner.current.lifecycle
    val estado by ciclo.currentStateFlow.collectAsState()
    val mueve = animar && estado.isAtLeast(Lifecycle.State.RESUMED) && remember { animacionesPrendidas(ctx) }

    val bitmap by produceState<ImageBitmap?>(null, portada) {
        if (portada.isEmpty()) { value = null; return@produceState }
        val lado = if (Build.VERSION.SDK_INT >= 31) 96 else 40   // en 12+ se desenfoca; antes, la poca resolución ya lo parece
        val b = withContext(Dispatchers.Default) {
            runCatching {
                val r = SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(portada).size(lado).allowHardware(false).build())
                (r as? SuccessResult)?.image?.toBitmap()?.asImageBitmap()
            }.getOrNull()
        }
        if (b != null || value == null) value = b
    }

    val fase: State<Float> = if (mueve) {
        rememberInfiniteTransition("fondo vivo").animateFloat(0f, 1f, infiniteRepeatable(tween(26_000, easing = LinearEasing), RepeatMode.Reverse), "deriva")
    } else remember { mutableStateOf(0.5f) }

    Box(modifier.background(C.fondo)) {
        Crossfade(bitmap, Modifier.fillMaxSize(), animationSpec = tween(800), label = "portada del fondo") { b ->
            if (b == null) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(C.morado.copy(alpha = 0.32f), C.fondo))))
            } else {
                Image(b, null, Modifier.fillMaxSize()
                    .graphicsLayer {
                        val p = fase.value - 0.5f
                        val e = 1.75f + 0.12f * (fase.value)
                        scaleX = e; scaleY = e
                        rotationZ = p * 14f
                        translationX = p * size.width * 0.10f
                        translationY = -p * size.height * 0.06f
                    }
                    .then(if (Build.VERSION.SDK_INT >= 31) Modifier.blur(28.dp, BlurredEdgeTreatment.Unbounded) else Modifier),
                    contentScale = ContentScale.Crop, filterQuality = FilterQuality.Medium,
                    colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1.35f) }))
            }
        }
        // El velo: negro parejo y un poco más oscuro abajo, para que el texto siempre se lea
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = velo * 0.8f), Color.Black.copy(alpha = velo + 0.12f)))))
    }
}

/** Una hoja de abajo (cola, temporizador, practicar…) de cristal oscuro. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HojaCristal(cerrar: () -> Unit, estado: SheetState = rememberModalBottomSheetState(), contenido: @Composable () -> Unit) {
    val forma = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ModalBottomSheet(cerrar, sheetState = estado, containerColor = Color.Transparent, tonalElevation = 0.dp, scrimColor = Color.Black.copy(alpha = 0.5f),
        shape = forma, dragHandle = null) {
        Box(Modifier.fillMaxWidth().clip(forma).background(Color(0xF0161616)).cristal(forma)) {
            Box(Modifier.align(androidx.compose.ui.Alignment.TopCenter).padding(top = 10.dp).size(width = 36.dp, height = 4.dp)
                .clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.3f)))
            Box(Modifier.padding(top = 18.dp)) { contenido() }
        }
    }
}
