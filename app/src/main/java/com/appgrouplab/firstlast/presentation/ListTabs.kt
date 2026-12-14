package com.appgrouplab.firstlast.presentation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

enum class ListTab { UPCOMING, RESULTS }

/**
 * Interruptor Próximos | Resultados: una píldora verde que se desliza sobre un riel claro.
 * Cada lado lleva un contador (partidos próximos, sorpresas recientes).
 */
@Composable
fun ListTabSwitcher(
    selected: ListTab,
    upcoming: Int,
    upsets: Int,
    onSelect: (ListTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val trackShape = RoundedCornerShape(50)
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
            .height(48.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), trackShape)
            .padding(4.dp)
    ) {
        val half = maxWidth / 2
        val indicatorOffset by animateDpAsState(
            targetValue = if (selected == ListTab.UPCOMING) 0.dp else half,
            animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow),
            label = "indicator"
        )
        Box(
            Modifier
                .offset(x = indicatorOffset)
                .width(half)
                .fillMaxHeight()
                .shadow(3.dp, trackShape)
                .background(MaterialTheme.colorScheme.primary, trackShape)
        )
        Row(Modifier.fillMaxSize().selectableGroup()) {
            TabItem(
                text     = "Próximos",
                badge    = upcoming.takeIf { it > 0 }?.toString(),
                selected = selected == ListTab.UPCOMING,
                onClick  = { onSelect(ListTab.UPCOMING) },
                modifier = Modifier.weight(1f)
            )
            TabItem(
                text     = "Resultados",
                badge    = upsets.takeIf { it > 0 }?.let { "😱 $it" },
                selected = selected == ListTab.RESULTS,
                onClick  = { onSelect(ListTab.RESULTS) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun TabItem(
    text: String,
    badge: String?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val content by animateColorAsState(
        if (selected) scheme.onPrimary else scheme.onSurfaceVariant, label = "content"
    )
    val badgeBg by animateColorAsState(
        if (selected) scheme.onPrimary.copy(alpha = 0.22f) else scheme.primary.copy(alpha = 0.12f), label = "badge"
    )
    Row(
        modifier = modifier
            .fillMaxHeight()
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.Tab,
                interactionSource = remember { MutableInteractionSource() },
                indication = null   // el indicador deslizante ya marca la selección
            ),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = content
        )
        if (badge != null) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (selected) content else scheme.primary,
                modifier = Modifier
                    .padding(start = 6.dp)
                    .background(badgeBg, RoundedCornerShape(50))
                    .padding(horizontal = 7.dp, vertical = 1.dp)
            )
        }
    }
}

