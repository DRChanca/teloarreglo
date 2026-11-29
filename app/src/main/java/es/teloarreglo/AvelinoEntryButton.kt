package es.teloarreglo

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.hypot
import kotlin.math.max

/**
 * Entry to Avelino in the search header (#112): his portrait (a worker in a hard hat with a trowel), top right.
 * [onClick] receives the logo's centre in root coordinates, where the screen expands from. Without a home or a session the description says why.
 */
@Composable
fun AvelinoEntryButton(entry: AvelinoEntry, onClick: (Offset) -> Unit) {
    var centre by remember { mutableStateOf(Offset.Zero) }
    val description = stringResource(when (entry) {
        AvelinoEntry.READY -> R.string.avelino_entry_action
        AvelinoEntry.NO_HOME -> R.string.avelino_entry_no_home_text
        AvelinoEntry.SIGNED_OUT -> R.string.avelino_entry_sign_in_text
    })
    IconButton(
        onClick = { onClick(centre) },
        modifier = Modifier.size(60.dp).testTag("avelino_entry_action")
            .onGloballyPositioned { centre = it.boundsInRoot().center }
            .semantics { contentDescription = description },
    ) {
        Image(painterResource(R.drawable.avelino_logo), contentDescription = null,
            Modifier.size(60.dp).clip(CircleShape))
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
