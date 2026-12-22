package io.github.youtopia.ui.video

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.youtopia.R
import io.github.youtopia.data.Chapter
import io.github.youtopia.data.TextLink
import io.github.youtopia.data.Video
import io.github.youtopia.data.VideoDetails
import io.github.youtopia.ui.common.rememberDeviceFling
import io.github.youtopia.ui.glass.GlassPill
import io.github.youtopia.ui.glass.PillLook
import io.github.youtopia.ui.glass.smoothShape

/**
 * What the video is about, over what's under the player: the video goes on above.
 *
 * @param details null until loaded, it isn't shown before that
 * @param handlesBack whether Back closes it
 */
@Composable
fun DescriptionPanel(visible: Boolean, video: Video, details: VideoDetails?, handlesBack: Boolean, onDismiss: () -> Unit) {
    val isShown = visible && details != null
    BackHandler(enabled = isShown && handlesBack, onBack = onDismiss)
    InfoPanel(isShown, stringResource(R.string.description), onBack = null, onDismiss) {
        if (details == null) return@InfoPanel
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState(), flingBehavior = rememberDeviceFling())
                .padding(top = 4.dp, bottom = 20.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val sides = Modifier.padding(horizontal = 20.dp)
            SelectionContainer(sides) {
                Text(video.title, style = MaterialTheme.typography.titleMedium)
            }
            val figures = remember(video, details) { figures(video, details) }
            if (figures.isNotEmpty()) Row(sides.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                figures.forEach { FigureTile(it, Modifier.weight(1f).fillMaxHeight()) }
            }
            // Before the text, however long that is.
            if (details.chapters.isNotEmpty()) Chapters(details.chapters)
            SelectionContainer(sides) {
                Text(
                    details.description?.let { linkedText(it) } ?: linkedText(stringResource(R.string.no_description)),
                    color = if (details.description != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun FigureTile(figure: Figure, modifier: Modifier) = Column(
    modifier
        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f), smoothShape(16.dp))
        .padding(horizontal = 10.dp, vertical = 10.dp)
        .semantics(mergeDescendants = true) {},
    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    Text(figure.value, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
    figure.label?.let {
        Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Chapters(chapters: List<Chapter>) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val links = LocalTextLinks.current
    val color = MaterialTheme.colorScheme.primary
    Text(
        stringResource(R.string.chapters),
        Modifier.padding(horizontal = 20.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelLarge,
    )
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        flingBehavior = rememberDeviceFling(),
    ) {
        items(chapters, key = { it.startMs }) { chapter ->
            GlassPill(
                { links.open(TextLink.Target.Time(chapter.startMs)) },
                color = color.copy(alpha = 0.16f),
                look = PillLook.Flat,
                sidePadding = 12.dp,
            ) {
                Text(formatTime(chapter.startMs), color = color, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                if (chapter.title.isNotBlank()) Text(chapter.title, color = color, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
    }
}

/** Like "25M" of "views". */
data class Figure(val value: String, val label: String?)

/** How often it's been watched and when it came out: YouTube tells either in one line, with the words around the number. */
fun figures(video: Video, details: VideoDetails): List<Figure> = listOfNotNull(
    details.views?.let { text ->
        VIEWS.matchEntire(text)?.let { (_, value, label) -> Figure(value, label) } ?: Figure(text, null)
    },
    details.published?.let { text ->
        val date = DATE.find(text) ?: return@let Figure(text, null)
        val words = text.take(date.range.first).trim().removeSuffix(":")
        Figure(date.value, video.age(details) ?: words.ifEmpty { null })
    },
)

/** Like "3 days ago", which only feeds tell, as the last part of the subtitle. */
private fun Video.age(details: VideoDetails): String? {
    val parts = subtitle?.split(" • ").orEmpty()
    return parts.lastOrNull()?.takeIf {
        !isLive && parts.size > 2 && it != details.published && details.views?.startsWith(it) != true && it.any(Char::isDigit)
    }
}

private operator fun MatchResult.component1() = value
private operator fun MatchResult.component2() = groupValues[1].trim()
private operator fun MatchResult.component3() = groupValues[2]

private val VIEWS = Regex("""(\d[\d.,\s\u00A0\u202F]*(?:[KMB]\b|тыс\.|млн|млрд)?)[\s\u00A0]+(\D+)""")

/** "5 окт. 2017 г." or "Oct 5, 2017". */
private val DATE = Regex("""(?:\d{1,2}[\s\u00A0]\p{L}{3,}\.?|\p{L}{3,}\.?[\s\u00A0]\d{1,2},)[\s\u00A0]\d{4}.*""")
