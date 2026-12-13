package com.appgrouplab.firstlast.presentation

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Pantalla de carga: la forma de la lista (filtros y tarjetas) en gris,
 * con un leve latido, mientras llegan los partidos.
 */
@Composable
fun LoadingSkeleton(modifier: Modifier = Modifier) {
    val pulse = rememberInfiniteTransition(label = "skeleton")
    val alpha by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 0.6f,
        animationSpec = infiniteRepeatable(tween(800, easing = LinearEasing), RepeatMode.Reverse),
        label = "skeletonAlpha"
    )
    val bone = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .semantics { contentDescription = "Cargando partidos" }
    ) {
        // Filtros de liga
        Row(
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .alpha(alpha),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(64.dp, 120.dp, 80.dp, 100.dp).forEach { Bone(bone, it, 32.dp, RoundedCornerShape(8.dp)) }
        }
        Text(
            text = "Buscando partidos…",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 8.dp)
        )
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .alpha(alpha),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            repeat(3) { SkeletonCard(bone) }
        }
    }
}

@Composable
private fun SkeletonCard(bone: Color) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Bone(bone, 18.dp, 18.dp, CircleShape)
                Spacer(Modifier.width(8.dp))
                Bone(bone, 110.dp, 12.dp)
                Spacer(Modifier.weight(1f))
                Bone(bone, 48.dp, 18.dp)
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                SkeletonTeam(bone, Modifier.weight(1f))
                Bone(bone, 20.dp, 12.dp)
                SkeletonTeam(bone, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SkeletonTeam(bone: Color, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Bone(bone, 44.dp, 44.dp, CircleShape)
        Spacer(Modifier.height(10.dp))
        Bone(bone, 96.dp, 14.dp)
        Spacer(Modifier.height(10.dp))
        Bone(bone, 40.dp, 22.dp, RoundedCornerShape(50))
    }
}

@Composable
private fun Bone(color: Color, width: Dp, height: Dp, shape: Shape = RoundedCornerShape(4.dp)) {
    Box(
        Modifier
            .size(width, height)
            .background(color, shape)
    )
}
