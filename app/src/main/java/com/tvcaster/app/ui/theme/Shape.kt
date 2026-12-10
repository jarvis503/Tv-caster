package com.tvcaster.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

val UrlBarShape = RoundedCornerShape(24.dp)
val SheetCardShape = RoundedCornerShape(16.dp)
val ButtonShape = RoundedCornerShape(12.dp)

val TVCasterShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = ButtonShape,
    medium = SheetCardShape,
    large = SheetCardShape,
    extraLarge = UrlBarShape
)
