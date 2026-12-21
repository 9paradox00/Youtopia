package io.github.youtopia.ui.video

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.youtopia.R
import io.github.youtopia.data.SkipCategory
import io.github.youtopia.ui.common.SwitchRow
import io.github.youtopia.ui.glass.GlassSheet

/** Which of the parts SponsorBlock users have marked are skipped, one switch for each kind. */
@Composable
fun BoxScope.SkipSheet(
    visible: Boolean,
    skipped: Set<SkipCategory>,
    onChange: (Set<SkipCategory>) -> Unit,
    onDismiss: () -> Unit,
) = GlassSheet(visible, onDismiss) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
        SheetHeading(stringResource(R.string.skip_title))
        Text(
            stringResource(R.string.skip_explained),
            Modifier.padding(start = 12.dp, end = 12.dp, bottom = 4.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        SkipCategory.entries.forEach { category ->
            SwitchRow(
                title = stringResource(category.title).replaceFirstChar { it.uppercase() },
                hint = stringResource(category.hint),
                checked = category in skipped,
                onChange = { onChange(if (it) skipped + category else skipped - category) },
            )
        }
    }
}

/** Like "реклама, заставка", or that nothing is skipped. */
@Composable
fun skipText(skipped: Set<SkipCategory>): String =
    if (skipped.isEmpty()) stringResource(R.string.skip_nothing)
    else SkipCategory.entries.filter { it in skipped }.map { stringResource(it.title) }.joinToString()
        .replaceFirstChar { it.uppercase() }

/** In lower case, to be put in a sentence. */
val SkipCategory.title: Int
    get() = when (this) {
        SkipCategory.Sponsor -> R.string.skip_sponsor
        SkipCategory.SelfPromotion -> R.string.skip_selfpromo
        SkipCategory.Interaction -> R.string.skip_interaction
        SkipCategory.Intro -> R.string.skip_intro
        SkipCategory.Outro -> R.string.skip_outro
        SkipCategory.Preview -> R.string.skip_preview
        SkipCategory.NonMusic -> R.string.skip_nonmusic
        SkipCategory.Filler -> R.string.skip_filler
    }

private val SkipCategory.hint: Int
    get() = when (this) {
        SkipCategory.Sponsor -> R.string.skip_sponsor_hint
        SkipCategory.SelfPromotion -> R.string.skip_selfpromo_hint
        SkipCategory.Interaction -> R.string.skip_interaction_hint
        SkipCategory.Intro -> R.string.skip_intro_hint
        SkipCategory.Outro -> R.string.skip_outro_hint
        SkipCategory.Preview -> R.string.skip_preview_hint
        SkipCategory.NonMusic -> R.string.skip_nonmusic_hint
        SkipCategory.Filler -> R.string.skip_filler_hint
    }
