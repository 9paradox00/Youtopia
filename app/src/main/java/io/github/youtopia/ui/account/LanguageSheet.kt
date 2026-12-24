package io.github.youtopia.ui.account

import android.app.LocaleConfig
import android.app.LocaleManager
import android.content.Context
import android.os.LocaleList
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.youtopia.R
import io.github.youtopia.ui.glass.GlassSheet
import io.github.youtopia.ui.video.LanguageRow
import io.github.youtopia.ui.video.SheetHeading
import java.text.Collator
import java.util.Locale

/** What language the app is in. Android keeps the choice, and shows the same one in the phone's settings. */
@Composable
fun BoxScope.LanguageSheet(visible: Boolean, onDismiss: () -> Unit) = GlassSheet(visible, onDismiss) {
    val context = LocalContext.current
    val chosen = remember { chosenLanguage(context) }
    val languages = remember {
        val all = LocaleConfig(context).supportedLocales ?: LocaleList.getEmptyLocaleList()
        List(all.size()) { all[it] }.sortedWith(compareBy(Collator.getInstance()) { it.ownName() })
    }
    fun choose(language: Locale?) {
        onDismiss()
        // The screen is made anew in it.
        context.getSystemService(LocaleManager::class.java).applicationLocales = language?.let { LocaleList(it) } ?: LocaleList.getEmptyLocaleList()
    }
    LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
        item { SheetHeading(stringResource(R.string.language)) }
        item { LanguageRow(stringResource(R.string.language_of_phone), isSelected = chosen == null) { choose(null) } }
        items(languages) { LanguageRow(it.ownName(), isSelected = it.language == chosen?.language) { choose(it) } }
    }
}

/** Null if it's the phone's. */
fun chosenLanguage(context: Context): Locale? = context.getSystemService(LocaleManager::class.java).applicationLocales[0]

/** Like "Deutsch": whoever looks for it may not understand the language the app is in. */
fun Locale.ownName(): String = getDisplayLanguage(this).replaceFirstChar { it.titlecase(this) }
