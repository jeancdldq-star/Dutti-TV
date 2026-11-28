package com.shieldstream.tv.intro

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.shieldstream.tv.ui.R
import com.shieldstream.tv.ui.component.ProfileAvatar
import android.content.Context
import android.graphics.BitmapFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

private val BrandRed = Color(0xFFE50914)
private val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val Accelerate = CubicBezierEasing(0.55f, 0f, 1f, 0.45f)

// Tira de película de la salida: base casi negra con perforaciones claras (la luz del proyector pasa por ellas).
private val StripBase = Color(0xFF151518)
private val StripHole = Color(0xFFD9DDE2)

/** Lo que tarda el logo en llegar a su tamaño (ms, a velocidad normal). */
private const val LOGO_IN_MS = 420f

/** Ancho del logo D-TV respecto al de la pantalla. */
private const val LOGO_WIDTH = 0.36f


/**
 * Entrada de Dutti TV al abrir la app (solo en frío). Mientras se ve, [onStartPreload] prepara el Inicio y sus carátulas.
 *
 * 1. Sobre negro, el logo D-TV llega de golpe: aparece grande y se asienta en su tamaño con un destello rojo detrás.
 * 2. Queda quieto mientras se espera (como mínimo [minMs], como máximo [maxMs]); si tarda, aparece una línea fina abajo.
 * 3. Salida: la pantalla se convierte en un fotograma de una tira de película (se aleja y aparecen las perforaciones),
 *    la película avanza y el fotograma siguiente es la app, que ya estaba debajo; al encajar vuelve a ocupar toda la
 *    pantalla. [onReveal] le pasa al anfitrión el avance (0–1) para que coloque su pantalla con [IntroReveal].
 *
 * [holdStart]: mientras sea true la animación espera quieta en negro (el anfitrión aún está montando lo de debajo),
 * para que ese trabajo no le robe fotogramas al logo. [fadeFromBlack] se mantiene por compatibilidad: el fondo ya es
 * negro desde el primer fotograma (fondo de la ventana).
 *
 * OK o Atrás la saltan.
 */
@Composable
fun IntroScreen(
    onStartPreload: () -> Unit,
    awaitReady: suspend (timeoutMs: Long) -> Boolean,
    onFinished: () -> Unit,
    quick: Boolean = false,
    onReveal: (Float) -> Unit = {},
    fadeFromBlack: Boolean = true,
    holdStart: Boolean = false,
    onAnimationStart: () -> Unit = {},
) {
    val minMs = if (quick) 1_100L else 1_600L
    val maxMs = if (quick) 1_700L else 4_800L
    val speed = if (quick) 2.2f else 1f

    var clock by remember { mutableFloatStateOf(0f) }
    val waiting = remember { Animatable(0f) }
    val exit = remember { Animatable(0f) }
    val started = remember { CompletableDeferred<Unit>() }
    val proceed = remember { CompletableDeferred<Unit>() }
    val startedAt = remember { System.currentTimeMillis() }
    val hold by rememberUpdatedState(holdStart)

    // El logo se decodifica fuera del hilo principal: el primer fotograma (negro) sale sin esperar a nada.
    val context = LocalContext.current
    val images by produceState<IntroImages?>(null) {
        value = withContext(Dispatchers.IO) { IntroImages.load(context).also { warmUp() } }
    }

    fun skip() {
        // Un margen para que la pulsación que abrió la app no la salte de golpe.
        if (System.currentTimeMillis() - startedAt > 350) proceed.complete(Unit)
    }
    DisposableEffect(Unit) {
        IntroKeyGate.onKey = { skip() }
        onDispose { IntroKeyGate.onKey = null }
    }

    // Reloj de la animación (ms): todo lo que se dibuja sale de él, así que solo se repinta, no se recompone.
    // Arranca cuando están las piezas y el anfitrión ha terminado; un fotograma lento no hace saltar la animación
    // (como mucho avanza 50 ms), solo la frena un instante.
    // Además espera a que el hilo principal esté tranquilo (unos fotogramas seguidos a tiempo), porque justo tras
    // montarse la pantalla de debajo aún queda trabajo pendiente; como mucho 1,5 s.
    LaunchedEffect(Unit) {
        var last = withFrameMillis { it }
        var calm = 0
        var readySince = -1L
        while (true) {
            withFrameMillis { now ->
                val raw = now - last
                val dt = raw.coerceIn(0L, 50L)
                last = now
                if (images != null && !hold) {
                    if (!started.isCompleted) {
                        if (readySince < 0) readySince = now
                        calm = if (raw <= 22L) calm + 1 else 0
                        if (calm >= CALM_FRAMES || now - readySince > 1_500L) {
                            com.shieldstream.tv.StartupTrace.finish("intro arranca (espera ${now - readySince} ms)")
                            started.complete(Unit)
                            onAnimationStart()
                        }
                    } else {
                        if (raw > 60L) android.util.Log.i("DuttiStartup", "intro: fotograma lento de $raw ms en t=${clock.toInt()}")
                        clock += dt * speed
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        onReveal(0f)
        com.shieldstream.tv.StartupTrace.mark("intro compuesta")
        onStartPreload()
        // Espera: mínimo para que se vea la animación; máximo para no retener a nadie (contados desde que arranca).
        launch {
            val loaded = async { awaitReady(maxMs + 2_000L) }
            started.await()
            delay(minMs)
            val stillLoading = launch {
                delay(max(0L, 3_000L - minMs))
                waiting.animateTo(1f, tween(400))
            }
            withTimeoutOrNull(maxMs - minMs) { loaded.await() }
            stillLoading.cancel()
            proceed.complete(Unit)
        }
    }
    LaunchedEffect(Unit) {
        proceed.await()
        listOf(
            async { waiting.animateTo(0f, tween(150)) },
            async {
                exit.animateTo(1f, tween(if (quick) 750 else 1_250, easing = LinearEasing)) { onReveal(value) }
            },
        ).awaitAll()
        onReveal(1f)
        onFinished()
    }

    val strip = remember { Path() }
    Canvas(
        Modifier
            .fillMaxSize()
    ) {
        drawIntro(clock, exit.value, waiting.value, images, strip)
    }
}

/**
 * Ensaya el dibujo completo (entrada y salida) en un lienzo diminuto fuera del hilo principal: así las clases y el
 * código de dibujo ya están cargados cuando empieza la animación de verdad. Usa una imagen de 1×1 normal (la de verdad
 * es "hardware" y no se puede pintar aquí).
 */
private fun warmUp() {
    runCatching {
        val fake = IntroImages(ImageBitmap(1, 1))
        val target = ImageBitmap(96, 54)
        val strip = Path()
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(target), Size(96f, 54f)) {
            for (t in floatArrayOf(60f, 250f, 500f, 1_000f, 2_000f)) drawIntro(t, 0f, 0.5f, fake, strip)
            for (e in floatArrayOf(0.1f, 0.5f, 0.9f)) drawIntro(2_000f, e, 0f, fake, strip)
        }
    }
}

/**
 * La salida "de película", de 0 a 1: la pantalla se aleja hasta ser un fotograma, la tira avanza al siguiente (la app)
 * y este vuelve a acercarse hasta ocupar la pantalla. La usan la intro (para dibujar) y su anfitrión (para colocar la
 * app justo en el hueco del fotograma siguiente).
 */
object IntroReveal {
    /** Separación entre fotogramas, en fracción de la altura de un fotograma. */
    private const val GAP = 0.07f

    /** Escala de los fotogramas (1 = pantalla completa). */
    fun scale(p: Float): Float {
        val away = easeInOutCubic(segment(p, 0f, 0.30f))
        val back = easeInOutCubic(segment(p, 0.72f, 1f))
        return 1f - 0.2f * away + 0.2f * back
    }

    /** Avance de la tira (0 = la intro en el centro, 1 = la app en el centro). */
    fun advance(p: Float): Float = easeInOutCubic(segment(p, 0.20f, 0.78f))

    /** Distancia entre centros de fotogramas, en fracción de la altura de la pantalla. */
    fun pitch(p: Float): Float = scale(p) * (1f + GAP)

    /** Desplazamiento vertical (fracción de la altura) del fotograma de la app respecto al centro. */
    fun appOffset(p: Float): Float = pitch(p) * (1f - advance(p))
}

/** Fotogramas seguidos "a tiempo" que hacen falta para dar por tranquilo el hilo principal. */
private const val CALM_FRAMES = 8

private class IntroImages(val logo: ImageBitmap) {
    companion object {
        fun load(context: Context): IntroImages {
            // En Android 8+ directamente como bitmap "hardware": la subida a la GPU ocurre aquí, antes de que arranque
            // la animación, y no en su primer fotograma.
            val options = BitmapFactory.Options().apply {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    inPreferredConfig = android.graphics.Bitmap.Config.HARDWARE
                }
            }
            val logo = BitmapFactory.decodeResource(context.resources, R.drawable.intro_logo, options).asImageBitmap()
            return IntroImages(logo.also { it.prepareToDraw() })
        }
    }
}

private fun DrawScope.drawIntro(
    t: Float,
    exit: Float,
    waiting: Float,
    images: IntroImages?,
    strip: Path,
) {
    if (exit <= 0f) {
        drawScene(t, waiting, images)
        return
    }
    // Salida: la pantalla es un fotograma de una tira vertical que avanza hasta el siguiente, la app.
    val s = IntroReveal.scale(exit)
    val pitch = IntroReveal.pitch(exit) * size.height
    val offset = -pitch * IntroReveal.advance(exit)
    val frame = Size(size.width * s, size.height * s)
    val corner = CornerRadius(size.width * 0.018f * s)
    val left = (size.width - frame.width) / 2f
    val introTop = center.y - frame.height / 2f + offset

    // Fotograma 0: la intro, que sigue moviéndose, a escala (recorte rectangular, barato).
    if (introTop + frame.height > 0f) {
        clipRect(left, introTop, left + frame.width, introTop + frame.height) {
            withTransform({
                translate(0f, offset)
                scale(s, s, center)
            }) {
                drawScene(t, waiting, images)
            }
        }
    }
    // La tira: toda la pantalla menos los dos fotogramas (con esquinas redondeadas). El de la app queda vacío y por
    // ahí se ve la pantalla de debajo, que el anfitrión coloca justo en ese sitio. Sin capas ni modos de mezcla.
    strip.reset()
    strip.fillType = PathFillType.EvenOdd
    strip.addRect(Rect(Offset.Zero, size))
    strip.addRoundRect(RoundRect(Rect(Offset(left, introTop), frame), corner))
    strip.addRoundRect(RoundRect(Rect(Offset(left, introTop + pitch), frame), corner))
    drawPath(strip, StripBase)
    // Mientras la película corre se oscurece un poco, como con el obturador del proyector.
    val shutter = 0.22f * sin(PI.toFloat() * segment(exit, 0.20f, 0.78f))
    if (shutter > 0.005f) drawRect(Color.Black.copy(alpha = shutter))
    // Perforaciones en los márgenes: cuatro por fotograma y se mueven con la tira.
    if (left > 2f) {
        val step = pitch / 4f
        val holeW = left * 0.30f
        val holeH = step * 0.46f
        val holeCorner = CornerRadius(holeW * 0.22f)
        val firstY = introTop - pitch + step / 2f
        val skip = floor(-firstY / step).toInt().coerceAtLeast(0)
        for (side in 0..1) {
            val cx = if (side == 0) left / 2f else size.width - left / 2f
            var y = firstY + skip * step
            while (y - holeH < size.height) {
                drawRoundRect(StripHole, Offset(cx - holeW / 2f, y - holeH / 2f), Size(holeW, holeH), holeCorner)
                y += step
            }
        }
    }
}

/** La escena a pantalla completa: fondo negro, el logo D-TV con su destello y (si tarda) la línea de espera. */
private fun DrawScope.drawScene(t: Float, waiting: Float, images: IntroImages?) {
    drawRect(Color.Black)
    if (images == null) return

    // Llegada "de golpe": de 1,35× a su tamaño frenando, mientras se enciende; detrás, un destello rojo que se apaga.
    val arrive = easeOutCubic(segment(t, 0f, LOGO_IN_MS))
    val alpha = segment(t, 0f, LOGO_IN_MS * 0.6f)
    val glow = segment(t, LOGO_IN_MS * 0.4f, LOGO_IN_MS * 0.75f) * (1f - segment(t, LOGO_IN_MS * 0.75f, LOGO_IN_MS + 700f))
    if (glow > 0.01f) {
        drawRect(
            Brush.radialGradient(
                0f to BrandRed.copy(alpha = 0.42f * glow),
                1f to Color.Transparent,
                center = center,
                radius = size.minDimension * 0.6f,
            ),
        )
    }
    val logo = images.logo
    val w = size.width * LOGO_WIDTH
    val h = w * logo.height / logo.width
    val s = 1f + 0.35f * (1f - arrive)
    withTransform({ scale(s, s, center) }) {
        drawImage(
            image = logo,
            dstOffset = IntOffset(((size.width - w) / 2f).toInt(), ((size.height - h) / 2f).toInt()),
            dstSize = IntSize(w.toInt(), h.toInt()),
            alpha = alpha,
            filterQuality = FilterQuality.High,
        )
    }

    // Solo si tarda: línea fina que barre de lado a lado.
    if (waiting > 0f) {
        val lineW = 140.dp.toPx()
        val lineH = 3.dp.toPx()
        val left = (size.width - lineW) / 2f
        val top = size.height * 0.955f
        drawRoundRect(Color.White.copy(alpha = 0.18f * waiting), Offset(left, top), Size(lineW, lineH), CornerRadius(lineH, lineH))
        val seg = lineW * 0.35f
        val x = -seg + (lineW + seg) * ((t % 1_100f) / 1_100f)
        val from = x.coerceAtLeast(0f)
        val to = (x + seg).coerceAtMost(lineW)
        if (to > from) {
            drawRoundRect(Color.White.copy(alpha = waiting), Offset(left + from, top), Size(to - from, lineH), CornerRadius(lineH, lineH))
        }
    }
}

private fun segment(t: Float, from: Float, to: Float): Float = ((t - from) / (to - from)).coerceIn(0f, 1f)

private fun easeOutCubic(x: Float): Float = 1f - (1f - x).pow(3)

private fun easeInOutCubic(x: Float): Float = if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).pow(3) / 2f


/**
 * Tras elegir perfil, si el Inicio aún no está listo: el avatar en el centro con un anillo rojo girando, y al terminar
 * se funde con el Inicio. Si ya estaba listo, esta pantalla ni se ve.
 */
@Composable
fun ProfileLoadingScreen(
    initial: String,
    avatar: Int,
    image: String? = null,
    awaitReady: suspend (timeoutMs: Long) -> Boolean,
    onReady: () -> Unit,
) {
    val appear = remember { Animatable(0f) }
    val leave = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { appear.animateTo(1f, tween(420, easing = Emphasized)) }
        val started = System.currentTimeMillis()
        awaitReady(10_000)
        // Que no parpadee si se resuelve al momento.
        val shown = System.currentTimeMillis() - started
        if (shown < 600) delay(600 - shown)
        leave.animateTo(1f, tween(320, easing = Accelerate))
        onReady()
    }
    val spin = rememberInfiniteTransition(label = "spin")
    val angle by spin.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(950, easing = LinearEasing)),
        label = "angle",
    )
    val sweep by spin.animateFloat(
        initialValue = 40f,
        targetValue = 40f,
        animationSpec = infiniteRepeatable(
            androidx.compose.animation.core.keyframes {
                durationMillis = 1_400
                40f at 0
                250f at 700 using FastOutSlowInEasing
                40f at 1_400 using FastOutSlowInEasing
            },
        ),
        label = "sweep",
    )
    BackHandler { /* se espera a que cargue */ }
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.graphicsLayer {
                val a = appear.value
                val l = leave.value
                alpha = a * (1f - l)
                val sc = (0.86f + 0.14f * a) * (1f + 0.12f * l)
                scaleX = sc
                scaleY = sc
            },
        ) {
            Canvas(Modifier.size(232.dp)) {
                val stroke = 4.dp.toPx()
                drawCircle(Color.White.copy(alpha = 0.08f), style = Stroke(stroke))
                drawArc(
                    color = BrandRed,
                    startAngle = angle - 90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
            ProfileAvatar(initial = initial, avatar = avatar, size = 140.dp, shape = RoundedCornerShape(12.dp), image = image)
        }
    }
}
