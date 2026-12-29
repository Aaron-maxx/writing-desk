package site.yuyu.xiezuotai.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.IntOffset

/**
 * 页面切换：M3 shared-axis X 风格。位移用 fastSpatialSpec（Expressive spring 0.6/800，
 * Standard 0.9/1400），淡入淡出用 fastEffectsSpec（spring 1.0/3800）。
 * Compose 动画会自动读取系统 MotionDurationScale；系统关闭动画时自动退化为直接到位。
 */
fun AnimatedContentTransitionScope<*>.sharedAxisTransition(forward: Boolean, motionScheme: MotionScheme): ContentTransform {
    val spatial = motionScheme.fastSpatialSpec<IntOffset>()
    val effects = motionScheme.fastEffectsSpec<Float>()
    val enter = slideInHorizontally(animationSpec = spatial) { width ->
        if (forward) width / 10 else -width / 10
    } + fadeIn(animationSpec = effects)
    val exit = slideOutHorizontally(animationSpec = spatial) { width ->
        if (forward) -width / 10 else width / 10
    } + fadeOut(animationSpec = effects)
    return (enter togetherWith exit).using(SizeTransform(clip = false))
}

/**
 * 按压缩放反馈：卡片 / 列表项按下时弹簧缩到 0.97，松开回弹。
 * 只用 fastSpatialSpec，不改变点击响应时机（不阻塞 onClick）。
 */
@Composable
fun rememberPressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.97f,
): State<Float> {
    val pressed by interactionSource.collectIsPressedAsState()
    return animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "pressScale",
    )
}

/** 内容淡入/淡出（状态文字、图标切换）：用 fastEffectsSpec，短且不位移。 */
fun AnimatedContentTransitionScope<*>.fadeOnlyTransition(motionScheme: MotionScheme): ContentTransform {
    val effects = motionScheme.fastEffectsSpec<Float>()
    return fadeIn(animationSpec = effects) togetherWith fadeOut(animationSpec = effects)
}
