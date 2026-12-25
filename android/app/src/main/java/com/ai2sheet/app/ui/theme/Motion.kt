package com.ai2sheet.app.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring

// 弹簧动效规格（M3 Expressive 的柔和回弹）
object Ai2Motion {
    val soft = spring<Float>(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
    val bouncy = spring<Float>(dampingRatio = 0.65f, stiffness = Spring.StiffnessLow)
    val snappy = spring<Float>(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium)
}
