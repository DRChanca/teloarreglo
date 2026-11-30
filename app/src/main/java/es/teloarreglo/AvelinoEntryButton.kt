package es.teloarreglo

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.hypot
import kotlin.math.max

/**
 * Entry to Avelino in the search header (#112): the worker logo, top right. [onClick] receives the logo's centre in
 * root coordinates, where the screen expands from. Without a home or a session the description says why.
 */
@Composable
fun AvelinoEntryButton(entry: AvelinoEntry, onClick: (Offset) -> Unit) {
    var centre by remember { mutableStateOf(Offset.Zero) }
    val description = stringResource(when (entry) {
        AvelinoEntry.READY -> R.string.avelino_entry_action
        AvelinoEntry.NO_HOME -> R.string.avelino_entry_no_home_text
        AvelinoEntry.SIGNED_OUT -> R.string.avelino_entry_sign_in_text
    })
    Box(
        Modifier.size(60.dp).clip(CircleShape).testTag("avelino_entry_action")
            .onGloballyPositioned { centre = it.boundsInRoot().center }
            .semantics { contentDescription = description; role = Role.Button }
            .clickable(onClick = { onClick(centre) }),
        contentAlignment = Alignment.Center,
    ) { AvelinoLogo(Modifier.size(width = 54.dp, height = 46.dp)) }
}

private val NeonColours = listOf(Color(0xFF00E5FF), Color(0xFFB026FF), Color(0xFFFF2BD6))

/**
 * Avelino's logo: a chat bubble that says "IA", its border a neon snake that runs around the outline. Static
 * (a short neon stretch, no movement) when the person turned animations off.
 */
@Composable
fun AvelinoLogo(modifier: Modifier = Modifier) {
    val animated = rememberAnimationsOn()
    val progress = if (animated) {
        rememberInfiniteTransition(label = "avelino_snake")
            .animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "snake").value
    } else 0.12f
    val fill = MaterialTheme.colorScheme.surfaceVariant
    val textColour = MaterialTheme.colorScheme.onSurfaceVariant
    val measurer = rememberTextMeasurer()
    val label = remember(textColour) {
        TextStyle(color = textColour, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
    }
    Canvas(modifier) {
        val stroke = 2.5.dp.toPx()
        val inset = stroke
        val tail = 6.dp.toPx()
        val body = Rect(inset, inset, size.width - inset, size.height - inset - tail)
        val outline = Path().apply {
            addRoundRect(RoundRect(body, CornerRadius(10.dp.toPx())))
            val tailPath = Path().apply {
                moveTo(body.left + 9.dp.toPx(), body.bottom - 1f)
                lineTo(body.left + 6.dp.toPx(), body.bottom + tail)
                lineTo(body.left + 17.dp.toPx(), body.bottom - 1f)
                close()
            }
            op(this, tailPath, PathOperation.Union)
        }
        drawPath(outline, fill)
        drawPath(outline, NeonColours[0].copy(alpha = 0.25f), style = Stroke(stroke))
        val measure = PathMeasure().apply { setPath(outline, true) }
        val length = measure.length
        val snake = length * 0.35f
        val steps = 14
        val head = progress * length
        for (i in 0 until steps) {
            // Tail to head: each piece is brighter and the colour moves along the neon palette.
            val from = head - snake + snake * i / steps
            val to = head - snake + snake * (i + 1) / steps + 1f
            val t = (i + 1f) / steps
            val colour = lerp(NeonColours[0], NeonColours[1], t).let { if (t > 0.8f) lerp(it, NeonColours[2], (t - 0.8f) * 5f) else it }
            val segment = Path()
            fun piece(a: Float, b: Float) { segment.reset(); if (measure.getSegment(a, b, segment, true))
                drawPath(segment, colour.copy(alpha = 0.25f + 0.75f * t), style = Stroke(stroke, cap = StrokeCap.Round)) }
            val a = from.mod(length); val b = to.mod(length)
            if (a <= b) piece(a, b) else { piece(a, length); piece(0f, b) }
        }
        val text = measurer.measure("IA", label)
        drawText(text, topLeft = Offset((size.width - text.size.width) / 2f, body.center.y - text.size.height / 2f))
    }
}

/** True unless the person turned animations off: then Avelino opens without the expansion. */
@Composable
fun rememberAnimationsOn(): Boolean {
    val context = LocalContext.current
    return remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f }
}

/**
 * The screen expanding from the Avelino logo (#112): a circle of the background colour grows from [origin] until it
 * covers everything, [onCovered] opens Avelino underneath, and the circle fades away. Touches are held meanwhile.
 */
@Composable
fun AvelinoReveal(origin: Offset, onCovered: () -> Unit, onFinished: () -> Unit) {
    val radius = remember { Animatable(0f) }
    val fade = remember { Animatable(1f) }
    var target by remember { mutableStateOf(0f) }
    val covered by rememberUpdatedState(onCovered)
    val finished by rememberUpdatedState(onFinished)
    val colour = MaterialTheme.colorScheme.background
    LaunchedEffect(target) {
        if (target == 0f) return@LaunchedEffect
        radius.animateTo(target, tween(320, easing = FastOutSlowInEasing))
        covered()
        fade.animateTo(0f, tween(160))
        finished()
    }
    Canvas(
        Modifier.fillMaxSize().testTag("avelino_reveal").graphicsLayer { alpha = fade.value }
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } }
            .onSizeChanged { size ->
                // The farthest corner from the logo: the circle that reaches it covers the whole screen.
                val w = size.width.toFloat(); val h = size.height.toFloat()
                if (target == 0f) target = max(max(hypot(origin.x, origin.y), hypot(w - origin.x, origin.y)),
                    max(hypot(origin.x, h - origin.y), hypot(w - origin.x, h - origin.y)))
            },
    ) { drawCircle(colour, radius.value, origin) }
}
