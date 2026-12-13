package com.appgrouplab.firstlast.presentation

import android.annotation.SuppressLint
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun TeamInfoLocal(
    teamName: String,
    position: Int,
    logoUrl: String? = null,
    @SuppressLint("ModifierParameter") modifier: Modifier = Modifier
) {

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {

        Box(
            modifier = Modifier.size(50.dp),
            contentAlignment = Alignment.Center
        ) {
            TeamLogo(url = logoUrl, name = teamName, size = 40.dp)
        }

        Column(
            horizontalAlignment = Alignment.End,
            modifier = Modifier.padding(vertical = 0.dp)// Elimina el padding vertical predeterminado
        ) {
            Text(
                modifier = Modifier.padding(top = 10.dp, bottom = 0.dp),
                text = teamName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                modifier = Modifier.padding(top = 0.dp).align(Alignment.Start),
                text = "Puesto $position",
                fontSize = 10.sp,
            )
        }
    }
}