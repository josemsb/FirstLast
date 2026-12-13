package com.appgrouplab.firstlast.presentation

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.appgrouplab.firstlast.R
import com.appgrouplab.firstlast.ui.theme.LocalFirstLastColors

/** Alto de la barra (logo + ajustes) y lo que se agrega cuando la cabecera está abierta. */
private val TOOLBAR_HEIGHT: Dp = 56.dp
private val EXPANDED_EXTRA: Dp = 84.dp
private val BALL_SIZE: Dp = 96.dp

/**
 * Estado de la cabecera plegable. Se conecta al scroll de la lista:
 * al deslizar hacia abajo la cabecera se pliega y al deslizar hacia arriba
 * se vuelve a abrir, antes de que la lista se mueva.
 */
class HeaderCollapseState(private val rangePx: Float) : NestedScrollConnection {

    private var offsetPx by mutableFloatStateOf(0f)

    /** 0 = abierta, 1 = plegada. */
    val fraction: Float get() = if (rangePx <= 0f) 0f else -offsetPx / rangePx

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        val newOffset = (offsetPx + available.y).coerceIn(-rangePx, 0f)
        val consumed = newOffset - offsetPx
        offsetPx = newOffset
        return Offset(0f, consumed)
    }
}

@Composable
fun rememberHeaderCollapseState(): HeaderCollapseState {
    val rangePx = with(LocalDensity.current) { EXPANDED_EXTRA.toPx() }
    return remember(rangePx) { HeaderCollapseState(rangePx) }
}

@Composable
fun DashboardTopSection(
    collapseFraction: Float = 0f,
    onSettingsClick: () -> Unit = {}
) {
    val f = collapseFraction.coerceIn(0f, 1f)
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val height = statusBar + TOOLBAR_HEIGHT + EXPANDED_EXTRA * (1f - f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(height),
        contentAlignment = Alignment.TopCenter
    ) {
        // Fondo verde con onda; al plegarse la onda se aplana
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(
                    WavyShape(
                        splitYPosition = lerp(0.78f, 1f, f),
                        amplitude = lerp(40f, 0f, f)
                    )
                )
                .background(LocalFirstLastColors.current.header)
        )
        GameHeader(
            modifier = Modifier.align(Alignment.TopCenter),
            onSettingsClick = onSettingsClick
        )
        if (f < 0.95f) {
            Image(
                painter = painterResource(id = R.drawable.header),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 32.dp)
                    .size(BALL_SIZE * (1f - f))
                    .alpha(1f - f)
            )
        }
    }
}
