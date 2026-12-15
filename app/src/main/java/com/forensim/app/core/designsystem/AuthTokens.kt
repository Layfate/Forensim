package com.forensim.app.core.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * Design tokens for the authentication screens (Sign in, Sign up). Every size, gap and radius on
 * those screens comes from here, so the screens stay consistent and can be tuned in one place.
 *
 * Heights are minimums (`heightIn(min = …)`), never fixed, so controls grow with the system font
 * scale instead of clipping their text.
 */
object AuthDimens {
    val Logo: Dp = 64.dp
    /** Text boxes: slimmer than Material's 56 dp default, still a full touch target. */
    val InputHeight: Dp = 48.dp
    /** Continue, Google and Facebook. Drawn 44 dp tall; Material keeps the touch area at 48 dp. */
    val ButtonHeight: Dp = 44.dp
    val Radius: Dp = 8.dp
    val SocialIcon: Dp = 20.dp
    val ScreenPadding: Dp = 24.dp
    val FieldGap: Dp = 16.dp
    val SectionGap: Dp = 24.dp
    /** Description to the first field. */
    val FormGap: Dp = 32.dp
    /** Heading to description. */
    val HeadingGap: Dp = 8.dp
    val RequirementIcon: Dp = 16.dp
    /** Content column cap on tablets, foldables and landscape. */
    val MaxContentWidth: Dp = 420.dp
    /** Below this width (or at large font scales) the social buttons stack instead of sharing a row. */
    val SocialStackBelow: Dp = 320.dp

    val Shape = RoundedCornerShape(Radius)
}

/**
 * Auth type scale, set in Inter regardless of the app font picked in Settings. Sizes are in sp so
 * they follow the system font scale. No colours here: callers pick them from the colour scheme.
 */
object AuthType {
    private fun inter(size: Int, line: Int, weight: androidx.compose.ui.text.font.FontWeight, tracking: TextUnit = 0.em) = TextStyle(
        fontFamily = Inter,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = line.sp,
        letterSpacing = tracking,
        lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
            androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
            androidx.compose.ui.text.style.LineHeightStyle.Trim.None,
        ),
        platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
    )

    val Heading = inter(24, 30, Weights.SemiBold, (-0.02).em)
    val Description = inter(14, 20, Weights.Regular)
    val Input = inter(15, 22, Weights.Regular)
    val Button = inter(15, 20, Weights.SemiBold)
    /** Inline links and secondary actions ("Forgot password?", "Sign up"). */
    val Link = inter(14, 20, Weights.Medium)
    val Requirement = inter(13, 18, Weights.Regular)
    val Legal = inter(12, 18, Weights.Regular)
}
