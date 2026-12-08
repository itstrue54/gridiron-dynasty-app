package com.example.nflsimtext.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * How the app fits the window it is given (SPEC 10.1): a phone held upright,
 * a phone on its side, a tablet, a foldable open or closed, or a window in
 * split screen. Sizes are the window's, not the device's, so split screen
 * and a foldable's two screens are each laid out for what they are.
 *
 * The breakpoints are Material's window size classes: under 600 dp wide is
 * a phone upright, 600 to 840 a phone on its side, a small tablet or an
 * open foldable, and 840 and up a tablet held flat.
 */
object Adaptive {

    enum class Width { COMPACT, MEDIUM, EXPANDED }

    /** Material's breakpoints, in dp of window width. */
    const val MEDIUM_FROM = 600
    const val EXPANDED_FROM = 840

    /** The widest the screens' content runs: tables and cards past this read as stretched. */
    val CONTENT_MAX: Dp = 840.dp

    /** The widest the title screen's mark and buttons run, over its full-bleed art. */
    val TITLE_MAX: Dp = 560.dp

    fun width(widthDp: Int): Width = when {
        widthDp >= EXPANDED_FROM -> Width.EXPANDED
        widthDp >= MEDIUM_FROM -> Width.MEDIUM
        else -> Width.COMPACT
    }

    /**
     * Whether the five main tabs run down the side instead of along the foot.
     * A wide window has width to spare and, on its side, little height: a
     * bar along the foot would take a row the screen needs.
     */
    fun sideRail(widthDp: Int): Boolean = width(widthDp) != Width.COMPACT
}

/** The window's width in dp, which follows a fold, a rotation and split screen without the Activity being rebuilt. */
@Composable
internal fun windowWidthDp(): Int = LocalConfiguration.current.screenWidthDp
