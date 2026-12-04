package com.silpa.core.design

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Studio "hardware" colours, kept in one place. The studio chrome stays dark in both themes on purpose. */
object StudioChrome {
    val Backdrop = Color(0xFF2A2B2F)
    val Key = Color(0xFF34363C)
    val Selected = Color(0xFF1F3FD1)
    val Label = Color(0xFFE8E9EE)
    val LabelDim = Color(0xB3FFFFFF)
    val OpacityAccent = Color(0xFFB8C4FF)
    /** Canvas backdrop and paper checkerboard, as ARGB ints for the Android View canvas. */
    const val BackdropArgb = 0xFF2A2B2F.toInt()
    const val CheckerLightArgb = 0xFFFFFFFF.toInt()
    const val CheckerDarkArgb = 0xFFDADCE2.toInt()
    /** Canvas overlays: guides, handles, vertices and the mask tint. */
    const val GuideArgb = 0xFF4CB4E6.toInt()
    const val HandleArgb = 0xFF1F3FD1.toInt()
    const val HandleWarmArgb = 0xFFF28B6B.toInt()
    const val MaskTintArgb = 0xFF4C6BFF.toInt()
    const val PreviewInkArgb = 0xFFE8E9EE.toInt()
    const val DefaultInkArgb = 0xFF1F3FD1.toInt()
}


/**
 * Lets fixed-size chrome (tool keys, rails) follow the user's text size up to [max], so large
 * system fonts don't truncate labels that have no room to grow. Everything else scales fully.
 */
@Composable
fun CappedFontScale(max: Float = 1.15f, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    if (d.fontScale <= max) content()
    else CompositionLocalProvider(LocalDensity provides Density(d.density, max)) { content() }
}

/** Fades the edges of a horizontally scrolling row where more content is hidden, so it reads as scrollable. */
fun Modifier.edgeFade(state: ScrollState, width: Dp = 24.dp): Modifier = edgeFade({ state.value > 0 }, { state.value < state.maxValue }, width)

fun Modifier.edgeFade(state: androidx.compose.foundation.lazy.LazyListState, width: Dp = 24.dp): Modifier =
    edgeFade({ state.canScrollBackward }, { state.canScrollForward }, width)

fun Modifier.edgeFade(back: () -> Boolean, forward: () -> Boolean, width: Dp = 24.dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val w = width.toPx().coerceAtMost(size.width / 3)
        if (back()) drawRect(Brush.horizontalGradient(0f to Color.Transparent, 1f to Color.Black, startX = 0f, endX = w), size = size.copy(width = w), blendMode = BlendMode.DstIn)
        if (forward()) drawRect(Brush.horizontalGradient(0f to Color.Black, 1f to Color.Transparent, startX = size.width - w, endX = size.width),
            topLeft = androidx.compose.ui.geometry.Offset(size.width - w, 0f), size = size.copy(width = w), blendMode = BlendMode.DstIn)
    }

/** A horizontally scrolling row with edge fades. */
@Composable
fun FadingRow(modifier: Modifier = Modifier, spacing: Dp = 6.dp, content: @Composable RowScope.() -> Unit) {
    val s = rememberScrollState()
    Row(modifier.edgeFade(s).horizontalScroll(s), horizontalArrangement = Arrangement.spacedBy(spacing), verticalAlignment = Alignment.CenterVertically, content = content)
}

/** Snackbars on a dark surface that matches the app (Material's default inverse surface is near-white). */
@Composable
fun SilpaSnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(state, modifier) { data ->
        Snackbar(data, containerColor = MaterialTheme.colorScheme.surfaceContainerHighest, contentColor = MaterialTheme.colorScheme.onSurface,
            actionColor = MaterialTheme.colorScheme.primary, shape = MaterialTheme.shapes.medium)
    }
}
