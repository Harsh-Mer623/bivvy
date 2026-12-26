package com.mcplocal.app.ui.theme

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset

/**
 * Motion tokens: every animation in the app draws from these, so the whole
 * UI moves as one family. Springs rather than fixed durations for anything
 * spatial (position, scale, size) — they stay natural when interrupted
 * mid-flight, which taps and streaming text constantly do. Effects (alpha,
 * color) use non-bouncy springs: a fading color that overshoots looks like
 * a glitch, not like physics.
 */
object Springs {
    /** Default for things that move or resize: a little life, settles fast. */
    fun <T> spatial(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.78f, stiffness = 420f)

    /** Quick, playful feedback: press-scale, nav indicator, toggles. */
    fun <T> snappy(): FiniteAnimationSpec<T> = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMedium)

    /** Large content (screens, sheets): heavier, no bounce, so big areas never wobble. */
    fun <T> gentle(): FiniteAnimationSpec<T> = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessLow)

    /** Color, alpha, other non-spatial effects. */
    fun <T> effect(): FiniteAnimationSpec<T> = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)

    val offset: FiniteAnimationSpec<IntOffset> = spring(dampingRatio = 0.82f, stiffness = 380f, visibilityThreshold = IntOffset(1, 1))

    /** Exits are quicker than entrances: leaving content should get out of the way. */
    fun <T> exit(): FiniteAnimationSpec<T> = tween(durationMillis = 140)
}

/**
 * True when the user turned off animations in Android's developer or
 * accessibility settings (animator duration scale 0). Decorative, looping
 * motion (pulsing dots, blinking caret) is then replaced by its still final
 * state; meaningful transitions shrink to simple cross-fades.
 */
val LocalReducedMotion = staticCompositionLocalOf { false }

@Composable
fun rememberSystemReducedMotion(): Boolean {
    val context = LocalContext.current
    fun read() = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    var reduced by remember { mutableStateOf(read()) }
    // The user can flip the setting while the app sits in the background; pick it up on return.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) reduced = read() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return reduced
}

/**
 * Press feedback: the element sinks to [pressedScale] while held and springs
 * back with a slight overshoot on release. Pass the same
 * [interactionSource] as the clickable so they share one press state.
 */
fun Modifier.pressScale(interactionSource: MutableInteractionSource, pressedScale: Float = 0.97f): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val reduced = LocalReducedMotion.current
    val scale = remember { Animatable(1f) }
    LaunchedEffect(pressed, reduced) {
        if (reduced) scale.snapTo(1f) else scale.animateTo(if (pressed) pressedScale else 1f, Springs.snappy())
    }
    graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

