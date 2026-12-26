package io.github.youtopia.ui.account

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.youtopia.AppLanguage
import io.github.youtopia.R
import io.github.youtopia.ui.glass.GlassSheet
import io.github.youtopia.ui.video.LanguageRow
import io.github.youtopia.ui.video.SheetHeading
import java.text.Collator
import java.util.Locale

/** What language the app is in, see [AppLanguage]. */
@Composable
fun BoxScope.LanguageSheet(visible: Boolean, onDismiss: () -> Unit) = GlassSheet(visible, onDismiss) {
    val activity = LocalActivity.current ?: return@GlassSheet
    val chosen = remember { AppLanguage.chosen(activity) }
    val languages = remember {
        AppLanguage.all(activity).sortedWith(compareBy(Collator.getInstance()) { it.ownName() })
    }
    fun choose(language: Locale?) {
        onDismiss()
        AppLanguage.choose(activity, language)
    }
    LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
        item { SheetHeading(stringResource(R.string.language)) }
        item { LanguageRow(stringResource(R.string.language_of_phone), isSelected = chosen == null) { choose(null) } }
        items(languages) { LanguageRow(it.ownName(), isSelected = it.language == chosen?.language) { choose(it) } }
    }
}

/** Like "Deutsch": whoever looks for it may not understand the language the app is in. */
fun Locale.ownName(): String = getDisplayLanguage(this).replaceFirstChar { it.titlecase(this) }
