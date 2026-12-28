package com.jwxt.express.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * Restrained Material 3 Expressive shape family:
 * - Standard radii stay architectural (4–16dp) for precision tooling.
 * - Full pill shape is reserved exclusively for semantic status pills and chip indicators,
 *   never applied indiscriminately to every card or button group.
 */
val JwxtShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

object JwxtCornerShapes {
    val stepBadge = RoundedCornerShape(6.dp)
    val codeBlock = RoundedCornerShape(8.dp)
    val field = RoundedCornerShape(10.dp)
    val container = RoundedCornerShape(14.dp)
    val card = RoundedCornerShape(16.dp)
    val dialog = RoundedCornerShape(24.dp)
    val sheetTop = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val pill = RoundedCornerShape(percent = 50)
}
