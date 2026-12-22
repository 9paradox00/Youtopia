package io.github.youtopia.ui.video

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.core.net.toUri
import io.github.youtopia.R
import io.github.youtopia.appContainer
import io.github.youtopia.data.TextLink
import io.github.youtopia.data.YouTubeLink

/** Where the links in what's written under a video lead. */
class TextLinks(val durationMs: Long?, val open: (TextLink.Target) -> Unit)

val LocalTextLinks = compositionLocalOf { TextLinks(durationMs = null, open = {}) }

/** A time leads to its place in the video, YouTube's addresses are opened in this app, the rest in the browser. */
@Composable
fun rememberTextLinks(durationMs: Long?, onTime: (Long) -> Unit, onLink: (YouTubeLink) -> Unit): TextLinks {
    val context = LocalContext.current
    val currentOnTime by rememberUpdatedState(onTime)
    val currentOnLink by rememberUpdatedState(onLink)
    return remember(durationMs, context) {
        TextLinks(durationMs) {
            when (it) {
                is TextLink.Target.Time -> currentOnTime(it.ms)
                is TextLink.Target.YouTube -> currentOnLink(it.link)
                is TextLink.Target.Web -> context.browse(it.address)
            }
        }
    }
}

/** The text with its links, see [LocalTextLinks]. */
@Composable
fun linkedText(text: String): AnnotatedString {
    val links = LocalTextLinks.current
    val color = MaterialTheme.colorScheme.primary
    return remember(text, links, color) {
        val styles = TextLinkStyles(SpanStyle(color = color))
        buildAnnotatedString {
            append(text)
            TextLink.findAll(text, links.durationMs).forEach { link ->
                addLink(
                    LinkAnnotation.Clickable(text.substring(link.range), styles) { links.open(link.target) },
                    link.range.first,
                    link.range.last + 1,
                )
            }
        }
    }
}

private fun Context.browse(address: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, address.toUri()).addCategory(Intent.CATEGORY_BROWSABLE))
    } catch (_: ActivityNotFoundException) {
        appContainer.notices.tell(R.string.nothing_opens_link)
    }
}
