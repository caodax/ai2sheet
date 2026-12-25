package com.ai2sheet.app.ui.theme

import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

// 圆角规格：4 / 8 / 12 / 16 / 28（M3 Expressive 大圆角）
val Ai2SheetShapes = Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(4.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(28.dp)
)
