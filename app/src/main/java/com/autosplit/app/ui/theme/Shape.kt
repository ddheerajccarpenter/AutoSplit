package com.autosplit.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

val AutoSplitShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

object AutoSplitSpacing {
    val ScreenHorizontal = 20.dp
    val SectionGap = 16.dp
    val CardPadding = 18.dp
    val CompactCardPadding = 14.dp
    val ItemGap = 10.dp
    val MaxContentWidth = 640.dp
    val FloatingBarHeight = 68.dp
    val FloatingBarBottomMargin = 14.dp
    val FabSize = 58.dp
    val ListBottomClearance = 168.dp
}
