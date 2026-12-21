package io.github.smarttubemobile.ui.account

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.smarttubemobile.R
import io.github.smarttubemobile.ui.common.BackButton
import io.github.smarttubemobile.ui.common.appViewModel
import io.github.smarttubemobile.ui.common.message
import io.github.smarttubemobile.ui.glass.GlassScreen
import io.github.smarttubemobile.ui.glass.GlassSurface
import io.github.smarttubemobile.ui.glass.GlassTopBar
import io.github.smarttubemobile.ui.glass.glassBarsPadding
import io.github.smarttubemobile.ui.glass.glassContent
import io.github.smarttubemobile.ui.glass.smoothShape
import io.github.smarttubemobile.ui.touch.Touch
import io.github.smarttubemobile.ui.touch.felt
import io.github.smarttubemobile.ui.touch.play


private const val ACTIVATION_URL = "https://www.youtube.com/activate"

@Composable
fun SignInScreen(
    onBack: () -> Unit,
    onSignedIn: () -> Unit,
    viewModel: SignInViewModel = appViewModel { app, _ -> SignInViewModel(app.accounts) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    val haptic = LocalHapticFeedback.current
    LaunchedEffect(state) {
        if (state == SignInState.Done) {
            haptic.play(Touch.Done)
            onSignedIn()
        }
    }

    GlassScreen {
        Box(
            Modifier
                .glassContent()
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(glassBarsPadding())
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            when (val current = state) {
                SignInState.Loading, SignInState.Done -> CircularWavyProgressIndicator()
                is SignInState.Code -> Panel { Code(current.code) }
                is SignInState.Failed -> Panel {
                    Text(current.error.message(), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.sign_in_failed_hint),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Button(onClick = viewModel::start.felt()) { Text(stringResource(R.string.get_new_code)) }
                }
            }
        }
        GlassTopBar(
            title = stringResource(R.string.sign_in),
            modifier = Modifier.align(Alignment.TopCenter),
            navigation = { BackButton(onBack) },
        )
    }
}

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) {
    GlassSurface(Modifier.widthIn(max = 480.dp).fillMaxWidth(), shape = smoothShape(36.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
            content = content,
        )
    }
}

@Composable
private fun Code(code: String) {
    val context = LocalContext.current

    Text(stringResource(R.string.sign_in_hint), textAlign = TextAlign.Center)
    SelectionContainer {
        Text(
            text = code,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.displaySmall,
        )
    }
    Button(onClick = {
        copyCode(context, code)
        openActivationPage(context)
    }.felt()) { Text(stringResource(R.string.copy_and_open)) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        Text(stringResource(R.string.waiting_for_confirmation), style = MaterialTheme.typography.bodyMedium)
    }
    Text(
        stringResource(R.string.sign_in_warning),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodySmall,
    )
}

private fun copyCode(context: Context, code: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("code", code))
}

/** In a browser, named by its package: a plain link may be taken over by the YouTube app. */
private fun openActivationPage(context: Context) {
    val tab = CustomTabsIntent.Builder().build()
    CustomTabsClient.getPackageName(context, null)?.let(tab.intent::setPackage)
    try {
        tab.launchUrl(context, ACTIVATION_URL.toUri())
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.no_browser, Toast.LENGTH_LONG).show()
    }
}
