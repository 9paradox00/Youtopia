package io.github.youtopia.ui.video

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import io.github.youtopia.R
import io.github.youtopia.data.QrCode
import io.github.youtopia.data.TextLink
import io.github.youtopia.ui.glass.GlassButtonSurface
import io.github.youtopia.ui.glass.GlassGroup
import io.github.youtopia.ui.glass.GlassIconButton
import io.github.youtopia.ui.glass.GlassSheet
import io.github.youtopia.ui.glass.GlassStyles
import io.github.youtopia.ui.touch.felt

/** Over the picture there are [codes] in: says where the only one leads. */
@Composable
fun QrButton(codes: List<QrCode>, onClick: () -> Unit, modifier: Modifier = Modifier) = GlassButtonSurface(
    onClick, modifier, style = GlassStyles.Clear,
) {
    Row(
        // Clear glass alone wouldn't keep it readable over a bright picture.
        Modifier.background(Color.Black.copy(alpha = 0.35f)).padding(start = 12.dp, end = 16.dp, top = LabelPadding, bottom = LabelPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val name = stringResource(R.string.qr_code)
        Icon(ImageVector.vectorResource(R.drawable.ic_qr_code), contentDescription = name, Modifier.size(QrIconSize), tint = Color.White)
        Text(
            codes.singleOrNull()?.site ?: name,
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The same without a word, for where there's no room for one. */
@Composable
fun QrIconButton(onClick: () -> Unit, size: Dp, modifier: Modifier = Modifier) = GlassIconButton(
    ImageVector.vectorResource(R.drawable.ic_qr_code), stringResource(R.string.qr_code), onClick, modifier,
    size = size, iconSize = size * 0.54f, style = GlassStyles.Clear, tint = Color.White,
)

/** How high the [QrButton] is, and any other with a word over the picture: the text grows with the user's settings. */
@Composable
fun labelHeight(): Dp = with(LocalDensity.current) { MaterialTheme.typography.labelLarge.lineHeight.toDp() }.coerceAtLeast(QrIconSize) + LabelPadding * 2

private val QrIconSize = 20.dp
internal val LabelPadding = 8.dp

/** Shows the whole of what the [codes] say before it's opened: nobody can read them with their own eyes. */
@Composable
fun BoxScope.QrSheet(visible: Boolean, codes: List<QrCode>, onOpen: (TextLink.Target) -> Unit, onDismiss: () -> Unit) {
    // Goes on being shown while the sheet slides away, or the video plays on.
    var shown by remember { mutableStateOf(codes) }
    if (codes.isNotEmpty()) shown = codes
    val context = LocalContext.current
    GlassSheet(visible, onDismiss) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SheetHeading(stringResource(R.string.qr_code))
            shown.forEach { code ->
                GlassGroup {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        code.site?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                        Text(
                            code.text,
                            color = if (code.site == null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 8,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(Modifier.align(Alignment.End).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                {
                                    context.copy(code.text)
                                    onDismiss()
                                }.felt(),
                            ) { Text(stringResource(R.string.copy)) }
                            code.link?.let { link ->
                                Button(
                                    {
                                        onDismiss()
                                        onOpen(link)
                                    }.felt(),
                                ) { Text(stringResource(R.string.open)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun Context.copy(text: String) =
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("QR", text))
