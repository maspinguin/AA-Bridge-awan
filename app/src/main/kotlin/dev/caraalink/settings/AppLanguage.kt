package dev.caraalink.settings

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

/**
 * The app's own language, apart from the phone's. Android 13+ keeps it as the
 * per-app language (also in the phone's Settings → Apps → Language); older
 * phones get it from AppCompat, which stores it itself (see the manifest).
 */
enum class AppLanguage(val tag: String?, val label: String?) {
    SYSTEM(null, null),
    ENGLISH("en", "English"),
    INDONESIAN("id", "Bahasa Indonesia");

    companion object {
        fun current(): AppLanguage {
            // Java still reports Indonesian as "in" on Android.
            return when (AppCompatDelegate.getApplicationLocales()[0]?.language) {
                "en" -> ENGLISH
                "id", "in" -> INDONESIAN
                else -> SYSTEM
            }
        }

        fun set(language: AppLanguage) {
            AppCompatDelegate.setApplicationLocales(
                language.tag?.let { LocaleListCompat.forLanguageTags(it) } ?: LocaleListCompat.getEmptyLocaleList(),
            )
        }
    }
}
