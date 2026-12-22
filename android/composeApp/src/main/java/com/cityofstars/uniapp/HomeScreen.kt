package com.cityofstars.uniapp

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cityofstars.uniapp.shared.SubAppEntry

private val lightColors = lightColorScheme(
    background = Color(0xFFF5F6FB),
    surface = Color.White,
    primary = Color(0xFF4846C8),
    primaryContainer = Color(0xFFE9E9FF),
    tertiary = Color(0xFF087863),
)

private val darkColors = darkColorScheme(
    background = Color(0xFF11121B),
    surface = Color(0xFF20212F),
    primary = Color(0xFFC4C2FF),
    primaryContainer = Color(0xFF373565),
    tertiary = Color(0xFF7DE5CC),
)

@Composable
internal fun UniAppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColors else lightColors, content = content)
}

@Composable
internal fun HomeScreen(
    entries: List<SubAppEntry>,
    supportingText: @Composable (SubAppEntry) -> String?,
    onSettings: (() -> Unit)?,
    onOpen: (SubAppEntry) -> Unit,
) {
    Scaffold { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(
                    modifier = Modifier.padding(top = 24.dp, bottom = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(painterResource(R.drawable.ic_uniapp), contentDescription = null)
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (onSettings != null) {
                        TextButton(onClick = onSettings) { Text(stringResource(R.string.settings_title)) }
                    }
                }
                Text(stringResource(R.string.my_apps), style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
            }
            if (entries.isEmpty()) {
                item {
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppIcon()
                        Text(stringResource(R.string.empty_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.empty_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            items(entries, key = { it.id }) { entry ->
                AppCard(entry.displayName, supportingText(entry)) { onOpen(entry) }
            }
        }
    }
}

@Composable
private fun AppIcon() {
    Box(
        modifier = Modifier.size(52.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(16.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_app), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun AppCard(name: String, supportingText: String?, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            AppIcon()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(7.dp).background(colors.tertiary, CircleShape))
                    Text(stringResource(R.string.available), style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant)
                }
                supportingText?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            Icon(painterResource(R.drawable.ic_next), contentDescription = null, tint = colors.onSurfaceVariant)
        }
    }
}
