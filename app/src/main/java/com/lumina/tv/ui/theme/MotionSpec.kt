package com.lumina.tv.ui.theme

import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween

/** Shared focus motion; individual components retain their own scale targets. */
object MotionSpec {
    const val ENTER_DAMPING = 0.82f
    const val ENTER_STIFFNESS = 620f
    const val EXIT_DURATION_MS = 190
}

fun <T> enterSpring() = spring<T>(
    dampingRatio = MotionSpec.ENTER_DAMPING,
    stiffness = MotionSpec.ENTER_STIFFNESS,
)

fun <T> exitTween() = tween<T>(MotionSpec.EXIT_DURATION_MS, easing = EaseOutCubic)
