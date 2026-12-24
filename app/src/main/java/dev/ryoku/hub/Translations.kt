package dev.ryoku.hub

import android.content.res.Configuration
import android.content.res.Resources
import org.json.JSONObject
import java.io.IOException

private var loaded: String? = null

/** Reads assets/i18n/<lang>.json for the configuration's language; true when the language changed. */
internal fun loadTranslations(resources: Resources, configuration: Configuration = resources.configuration): Boolean {
    val language = translationLanguage(configuration.locales[0].language).orEmpty()
    if (language == loaded) return false
    loaded = language
    useTranslations(if (language.isEmpty()) emptyMap() else try {
        val json = JSONObject(resources.assets.open("i18n/$language.json").bufferedReader().use { it.readText() })
        json.keys().asSequence().associateWith { json.optString(it) }
    } catch (_: IOException) {
        emptyMap()
    } catch (_: org.json.JSONException) {
        emptyMap()
    })
    return true
}
