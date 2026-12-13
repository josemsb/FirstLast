package com.appgrouplab.firstlast.presentation

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.appgrouplab.firstlast.R
import com.appgrouplab.firstlast.ui.theme.LocalFirstLastColors

/**
 * Página 1: una tabla de posiciones donde se resaltan los primeros (verde)
 * y los últimos (rojo), unidos por un "VS".
 */
@Composable
fun StandingsIllustration(modifier: Modifier = Modifier) {
    val colors = LocalFirstLastColors.current
    Box(modifier.width(260.dp), contentAlignment = Alignment.Center) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 4.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StandingRow(1, colors.topContainer, colors.topContent, 0.85f)
                StandingRow(2, colors.topContainer, colors.topContent, 0.7f)
                StandingRow(10, null, null, 0.6f, faded = true)
                StandingRow(11, null, null, 0.75f, faded = true)
                StandingRow(19, colors.bottomContainer, colors.bottomContent, 0.65f)
                StandingRow(20, colors.bottomContainer, colors.bottomContent, 0.8f)
            }
        }
        // Insignia VS que une ambos extremos
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .offset(x = 18.dp)
                .size(52.dp)
                .background(MaterialTheme.colorScheme.primary, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text("VS", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Black, fontSize = 18.sp)
        }
    }
}

@Composable
private fun StandingRow(
    pos: Int,
    container: androidx.compose.ui.graphics.Color?,
    content: androidx.compose.ui.graphics.Color?,
    barFraction: Float,
    faded: Boolean = false
) {
    val bone = MaterialTheme.colorScheme.surfaceVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.alpha(if (faded) 0.45f else 1f)
    ) {
        Box(
            Modifier
                .size(width = 40.dp, height = 24.dp)
                .background(container ?: bone, RoundedCornerShape(50)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "$pos.º",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = content ?: MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(10.dp))
        Box(Modifier.size(20.dp).background(bone, CircleShape))
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .fillMaxWidth(barFraction)
                .height(10.dp)
                .background(bone, RoundedCornerShape(5.dp))
        )
    }
}

/** Página 2: así se ve el aviso que llega una hora antes del partido. */
@Composable
fun NotificationIllustration(modifier: Modifier = Modifier) {
    Column(modifier.width(280.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(72.dp)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Notifications,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(40.dp)
            )
        }
        Spacer(Modifier.height(20.dp))
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 4.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
                Image(
                    painter = painterResource(R.drawable.logo),
                    contentDescription = null,
                    modifier = Modifier
                        .size(32.dp)
                        .background(LocalFirstLastColors.current.header, CircleShape)
                        .padding(4.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        "FirstLast · ahora",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "⚽ Partido en 1 hora",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "Arsenal vs Wolves · Premier League",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
