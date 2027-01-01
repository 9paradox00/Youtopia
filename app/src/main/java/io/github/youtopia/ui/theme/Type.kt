package io.github.youtopia.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/** Material's, but for the small ones: the app is denser than Material has it, and they'd be too small to read. */
internal val AppTypography = Typography().run {
    copy(
        bodyMedium = bodyMedium.sized(15.sp, 21.sp),
        bodySmall = bodySmall.sized(13.sp, 18.sp),
        labelMedium = labelMedium.sized(14.sp, 18.sp),
        labelSmall = labelSmall.sized(13.sp, 18.sp),
    )
}

/** For what's read at length, like a comment. */
val Typography.reading: TextStyle get() = bodyLarge.sized(17.sp, 24.sp)

private fun TextStyle.sized(size: TextUnit, line: TextUnit) = copy(fontSize = size, lineHeight = line)
