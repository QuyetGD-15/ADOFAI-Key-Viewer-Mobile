package com.quyetgd.keyvieweroverlay.data

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import java.util.Locale

data class LanguageOption(
    val tag: String,
    val displayName: String,
    val flag: String
) {
    val label: String get() = "$flag  $displayName"
}

object SupportedLanguages {
    // Display order is part of the product requirement.
    val all = listOf(
        LanguageOption("en", "English", "🇬🇧"),
        LanguageOption("vi", "Tiếng Việt", "🇻🇳"),
        LanguageOption("ko", "한국어", "🇰🇷"),
        LanguageOption("zh", "中文", "🇨🇳"),
        LanguageOption("ja", "日本語", "🇯🇵"),
        LanguageOption("ru", "Русский", "🇷🇺"),
        LanguageOption("es", "Español", "🇪🇸"),
        LanguageOption("tr", "Türkçe", "🇹🇷")
    )

    private val supportedTags = all.map { it.tag }.toSet()

    fun currentTag(context: Context): String {
        val appLocales = AppCompatDelegate.getApplicationLocales()
        if (!appLocales.isEmpty) {
            val tag = appLocales[0]?.language
            if (tag != null && tag in supportedTags) return tag
        }
        val saved = context.getSharedPreferences(KeyViewerPreferences.PREFS_KEY_VIEWER, Context.MODE_PRIVATE)
            .getString(KeyViewerPreferences.KEY_APP_LANGUAGE, null)
        return if (saved != null && saved in supportedTags) saved else "en"
    }

    fun initDefaultIfUnset(context: Context) {
        val pref = context.getSharedPreferences(KeyViewerPreferences.PREFS_KEY_VIEWER, Context.MODE_PRIVATE)
        if (!pref.contains(KeyViewerPreferences.KEY_APP_LANGUAGE)) {
            val systemLang = Locale.getDefault().language
            val defaultLang = if (systemLang == "vi") "vi" else "en"
            pref.edit().putString(KeyViewerPreferences.KEY_APP_LANGUAGE, defaultLang).apply()
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(defaultLang))
        } else {
            val saved = pref.getString(KeyViewerPreferences.KEY_APP_LANGUAGE, "en") ?: "en"
            val currentLocales = AppCompatDelegate.getApplicationLocales()
            val active = currentLocales.takeIf { !it.isEmpty }?.get(0)?.language
            if (active != saved && saved in supportedTags) {
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(saved))
            }
        }
    }

    fun apply(context: Context, tag: String) {
        val normalized = if (tag in supportedTags) tag else "en"
        context.getSharedPreferences(KeyViewerPreferences.PREFS_KEY_VIEWER, Context.MODE_PRIVATE)
            .edit().putString(KeyViewerPreferences.KEY_APP_LANGUAGE, normalized).apply()
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(normalized))
    }

    /**
     * Wraps a non-AppCompat Context (such as a Service) so string lookups reflect the
     * user's chosen app language on Android versions below API 33.
     */
    fun wrapServiceContext(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
        val tag = currentTag(base)
        val locale = Locale.forLanguageTag(tag)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config)
    }
}
