package io.github.youtopia.ui.links

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.youtopia.R
import io.github.youtopia.ui.glass.GlassGroup
import io.github.youtopia.ui.touch.felt

private const val YOUTUBE_APP = "com.google.android.youtube"

private enum class LinksState { On, Partly, Off }

/** Whether links to YouTube open in this app, which only the user can allow, and only in the system's settings. */
@RequiresApi(Build.VERSION_CODES.S)
private fun Context.linksState(): LinksState {
    val state = getSystemService(DomainVerificationManager::class.java)?.getDomainVerificationUserState(packageName)
    val sites = state?.hostToStateMap?.values.orEmpty()
    val allowed = sites.count { it != DomainVerificationUserState.DOMAIN_STATE_NONE }
    return when {
        state?.isLinkHandlingAllowed != true || allowed == 0 -> LinksState.Off
        allowed < sites.size -> LinksState.Partly
        else -> LinksState.On
    }
}

@RequiresApi(Build.VERSION_CODES.S)
@Composable
fun LinksRow(onClick: () -> Unit) {
    val context = LocalContext.current
    var state by remember { mutableStateOf(context.linksState()) }
    // The user may come back from the settings.
    LifecycleResumeEffect(context) {
        state = context.linksState()
        onPauseOrDispose {}
    }
    val hint = when (state) {
        LinksState.On -> R.string.open_links_on
        LinksState.Partly -> R.string.open_links_partly
        LinksState.Off -> R.string.open_links_off
    }
    ListItem(
        headlineContent = { Text(stringResource(R.string.open_links)) },
        modifier = Modifier.clickable(onClick = onClick.felt()),
        supportingContent = { Text(stringResource(hint)) },
        leadingContent = { Icon(ImageVector.vectorResource(R.drawable.ic_link), contentDescription = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

/** What to do in the settings, for a sheet. */
@RequiresApi(Build.VERSION_CODES.S)
@Composable
fun LinksHelp() {
    val context = LocalContext.current
    val hasYouTube = remember { context.isInstalled(YOUTUBE_APP) }
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.open_links), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.links_help), style = MaterialTheme.typography.bodyLarge)
        }
        if (hasYouTube) {
            Step(stringResource(R.string.links_step_youtube), stringResource(R.string.links_open_youtube)) {
                context.openLinkSettings(YOUTUBE_APP)
            }
        }
        Step(stringResource(R.string.links_step_here), stringResource(R.string.links_open_here)) {
            context.openLinkSettings(context.packageName)
        }
        Text(
            stringResource(R.string.links_share_hint, stringResource(R.string.app_name)),
            Modifier.padding(horizontal = 12.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun Step(text: String, action: String, onClick: () -> Unit) = GlassGroup {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
        Button(onClick.felt()) { Text(action) }
    }
}

private fun Context.isInstalled(app: String): Boolean = try {
    packageManager.getApplicationInfo(app, 0).enabled
} catch (_: PackageManager.NameNotFoundException) {
    false
}

@RequiresApi(Build.VERSION_CODES.S)
private fun Context.openLinkSettings(app: String) {
    val address = Uri.fromParts("package", app, null)
    try {
        startActivity(Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, address))
    } catch (_: ActivityNotFoundException) {
        // Some makers leave that screen out, but it can be reached from this one.
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, address))
    }
}
