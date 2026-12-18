package dev.caraalink.ui

import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import dev.caraalink.ui.theme.Dash
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import dev.caraalink.BuildConfig
import dev.caraalink.R

/** maspinguin's Saweria page; also a row in Settings. */
internal const val DONATE_URL = "https://saweria.co/maspinguin"
private const val CREDIT_URL = "https://github.com/JObersi10/CarAALink"
private const val LICENSE_URL = "https://github.com/maspinguin/AA-Bridge-awan/blob/main/LICENSE"
private const val SOURCE_URL = "https://github.com/maspinguin/AA-Bridge-awan"

@Composable
fun AboutScreen(onBack: () -> Unit) {
    SubScreen(stringResource(R.string.settings_about), onBack) {
        Column(Modifier.padding(horizontal = 24.dp)) {
            Spacer(Modifier.height(24.dp))
            Box(
                Modifier.size(72.dp).background(Dash.GlowTeal, RoundedCornerShape(22.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_stat_bridge),
                    contentDescription = null,
                    tint = Dash.Teal,
                    modifier = Modifier.size(42.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium, color = Dash.Text)
            Text(
                stringResource(R.string.about_mod_version, BuildConfig.VERSION_NAME, BuildConfig.BASE_VERSION),
                style = MaterialTheme.typography.bodyLarge,
                color = Dash.Muted,
            )
            Spacer(Modifier.height(20.dp))
            Text(stringResource(R.string.about_modified_by), style = MaterialTheme.typography.bodyLarge, color = Dash.Text)
            Spacer(Modifier.height(4.dp))
            // GPL-3.0: a modified version says what it builds on.
            Text(stringResource(R.string.about_base, BuildConfig.BASE_VERSION), style = MaterialTheme.typography.bodyLarge, color = Dash.Muted)
            Link(stringResource(R.string.about_donate), DONATE_URL)
            Link(stringResource(R.string.about_credit), CREDIT_URL)
            Link(stringResource(R.string.about_license), LICENSE_URL)
            Link(stringResource(R.string.about_source), SOURCE_URL)
        }
    }
}

@Composable
private fun Link(label: String, url: String) {
    val uriHandler = LocalUriHandler.current
    Text(
        label,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.primary,
        textDecoration = TextDecoration.Underline,
        modifier = Modifier.clickable { runCatching { uriHandler.openUri(url) } }.padding(vertical = 10.dp),
    )
}
