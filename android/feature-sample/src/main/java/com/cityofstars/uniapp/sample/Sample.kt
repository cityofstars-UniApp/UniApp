package com.cityofstars.uniapp.sample

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.cityofstars.uniapp.shared.SubAppEntry

object Sample {
    val entry = SubAppEntry(id = "sample", displayName = "Sample", entryRoute = "sample")

    fun install(graph: NavGraphBuilder, route: String, onBack: () -> Unit) {
        graph.composable(route) { SampleScreen(onBack) }
    }
}

@Composable
private fun SampleScreen(onBack: () -> Unit) {
    Scaffold { padding ->
        Column(
            modifier = Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Text(stringResource(R.string.sample_title), style = MaterialTheme.typography.headlineLarge)
            Surface(shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.sample_loaded), style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary)
                    Text(stringResource(R.string.sample_message), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Button(onClick = onBack) { Text(stringResource(R.string.back)) }
        }
    }
}
