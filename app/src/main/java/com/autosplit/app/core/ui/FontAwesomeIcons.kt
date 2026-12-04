package com.autosplit.app.core.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.autosplit.app.R

enum class FaSolidIcon(@param:DrawableRes val resId: Int) {
    HOUSE(R.drawable.ic_fa_house),
    CHART_SIMPLE(R.drawable.ic_fa_chart_simple),
    RECEIPT(R.drawable.ic_fa_receipt),
    SCALE_BALANCED(R.drawable.ic_fa_scale_balanced),
    PLUS(R.drawable.ic_fa_plus),
    ARROW_LEFT(R.drawable.ic_fa_arrow_left),
    ARROW_RIGHT(R.drawable.ic_fa_arrow_right),
    CHEVRON_DOWN(R.drawable.ic_fa_chevron_down),
    CHECK(R.drawable.ic_fa_check),
    CLOCK(R.drawable.ic_fa_clock),
    ROTATE_RIGHT(R.drawable.ic_fa_rotate_right),
    USERS(R.drawable.ic_fa_users),
    INDIAN_RUPEE(R.drawable.ic_fa_indian_rupee_sign),
    BUILDING(R.drawable.ic_fa_building),
    CIRCLE_EXCLAMATION(R.drawable.ic_fa_circle_exclamation),
    ARROW_RIGHT_ARROW_LEFT(R.drawable.ic_fa_arrow_right_arrow_left),
    USER(R.drawable.ic_fa_user)
}

@Composable
fun FaIcon(
    icon: FaSolidIcon,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    tint: Color = LocalContentColor.current
) {
    Icon(
        painter = painterResource(id = icon.resId),
        contentDescription = contentDescription,
        modifier = modifier.size(size),
        tint = tint
    )
}
