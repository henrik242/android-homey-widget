package no.synth.homeywidget.ui

import android.app.LocaleManager
import android.content.Context
import android.os.LocaleList
import androidx.annotation.StringRes
import no.synth.homeywidget.R

/** The languages the app has. [tag] null follows the phone. */
enum class AppLanguage(val tag: String?, @StringRes val label: Int) {
    SYSTEM(null, R.string.language_system),
    ENGLISH("en", R.string.language_english),
    NORWEGIAN("nb", R.string.language_norwegian),
    ;

    companion object {
        /** The language chosen for this app; Android remembers it and shows it in the system settings too. */
        fun current(context: Context): AppLanguage {
            val tag = context.getSystemService(LocaleManager::class.java).applicationLocales.get(0)?.language
            return entries.firstOrNull { it.tag != null && it.tag == tag } ?: SYSTEM
        }

        /** Android restarts the activity in the new language. */
        fun set(context: Context, language: AppLanguage) {
            context.getSystemService(LocaleManager::class.java).applicationLocales =
                language.tag?.let { LocaleList.forLanguageTags(it) } ?: LocaleList.getEmptyLocaleList()
        }
    }
}
