package com.appgrouplab.firstlast.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage

/**
 * Logo descargado desde Firestore (`logoUrl`). Coil lo guarda en caché de disco.
 * Mientras carga, si falla o si no hay URL, muestra un círculo con la inicial.
 */
@Composable
fun TeamLogo(url: String?, name: String, size: Dp, modifier: Modifier = Modifier) {
    if (url.isNullOrBlank()) {
        InitialBadge(name, size, modifier)
        return
    }
    SubcomposeAsyncImage(
        model = url,
        contentDescription = "Logo de $name",
        contentScale = ContentScale.Fit,
        modifier = modifier.size(size),
        loading = { InitialBadge(name, size) },
        error = { InitialBadge(name, size) }
    )
}

@Composable
private fun InitialBadge(name: String, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(size)
            .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = name.firstOrNull()?.uppercase() ?: "",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = (size.value * 0.45f).sp,
            fontWeight = FontWeight.Bold
        )
    }
}
