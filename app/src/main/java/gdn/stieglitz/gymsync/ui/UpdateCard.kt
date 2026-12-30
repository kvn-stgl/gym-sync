package gdn.stieglitz.gymsync.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import gdn.stieglitz.gymsync.R
import gdn.stieglitz.gymsync.ui.theme.spacing

private const val URL_LATEST = "https://github.com/kvn-stgl/gym-sync/releases/latest"

/** Points to a newer release. The user downloads and installs it. */
@Composable
fun UpdateCard(version: String, onDismiss: () -> Unit) {
    val spacing = MaterialTheme.spacing
    val scheme = MaterialTheme.colorScheme
    val uriHandler = LocalUriHandler.current
    val ctx = LocalContext.current
    val noBrowser = stringResource(R.string.no_browser)
    Surface(shape = MaterialTheme.shapes.large, color = scheme.secondaryContainer) {
        Column(Modifier.padding(spacing.lg).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
            Text(stringResource(R.string.update_title, version), style = MaterialTheme.typography.titleMedium, color = scheme.onSecondaryContainer,
                modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.update_text), style = MaterialTheme.typography.bodyMedium, color = scheme.onSecondaryContainer)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                Button(onClick = {
                    runCatching { uriHandler.openUri(URL_LATEST) }.onFailure { Toast.makeText(ctx, noBrowser, Toast.LENGTH_SHORT).show() }
                }) { Text(stringResource(R.string.update_open)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.update_dismiss)) }
            }
        }
    }
}
