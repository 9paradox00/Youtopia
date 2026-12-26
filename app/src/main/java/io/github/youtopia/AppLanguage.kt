package io.github.youtopia

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import android.view.ContextThemeWrapper
import androidx.core.content.edit
import java.util.Locale
import org.xmlpull.v1.XmlPullParser

/**
 * The language chosen for this app alone. From Android 13 on the system keeps it and shows it in the phone's settings.
 * On older ones the app does it all by itself: its screen and services take it as they're made, and everything else has to
 * get its texts from [of]. It isn't in the resources of the application itself: WebView adds its own to them.
 */
object AppLanguage {
    private val isKeptBySystem = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /** Null if it's the phone's. */
    fun chosen(context: Context): Locale? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.getSystemService(LocaleManager::class.java).applicationLocales[0]
    } else {
        kept(context).getString(LANGUAGE, null)?.let(Locale::forLanguageTag)
    }

    /** The screen is made anew in it. */
    fun choose(activity: Activity, language: Locale?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.getSystemService(LocaleManager::class.java).applicationLocales =
                language?.let { LocaleList(it) } ?: LocaleList.getEmptyLocaleList()
        } else {
            kept(activity).edit { if (language == null) remove(LANGUAGE) else putString(LANGUAGE, language.toLanguageTag()) }
            // Tells itself, as the system otherwise does.
            activity.application.onConfigurationChanged(Resources.getSystem().configuration)
            activity.recreate()
        }
    }

    /** The phone's own, whatever is chosen for the app. */
    fun ofPhone(context: Context): Locale? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.getSystemService(LocaleManager::class.java).systemLocales[0]
    } else {
        Resources.getSystem().configuration.locales[0]
    }

    /** Those the app speaks. */
    fun all(context: Context): List<Locale> = buildList {
        context.resources.getXml(R.xml.locales_config).use { list ->
            while (list.next() != XmlPullParser.END_DOCUMENT) {
                if (list.eventType != XmlPullParser.START_TAG || list.name != "locale") continue
                add(Locale.forLanguageTag(list.getAttributeValue("http://schemas.android.com/apk/res/android", "name")))
            }
        }
    }

    /** For all that goes by the language of the process. To be called at the start and whenever the system's settings change. */
    fun setDefault(context: Context) {
        if (!isKeptBySystem) LocaleList.setDefault(chosen(context)?.let { LocaleList(it) } ?: Resources.getSystem().configuration.locales)
    }

    /** To be called before the activity's resources are used. */
    fun applyTo(activity: ContextThemeWrapper) {
        if (isKeptBySystem) return
        chosen(activity)?.let { activity.applyOverrideConfiguration(only(it)) }
        // Opening an activity, the system puts its own back.
        setDefault(activity)
    }

    /** The same context with the texts in the chosen language. */
    fun of(context: Context): Context = if (isKeptBySystem) context else chosen(context)?.let { context.createConfigurationContext(only(it)) } ?: context

    /** The rest stays the phone's. */
    private fun only(language: Locale) = Configuration().apply {
        fontScale = 0f
        setLocale(language)
    }

    private fun kept(context: Context) = context.getSharedPreferences("app_language", Context.MODE_PRIVATE)

    private const val LANGUAGE = "language"
}
