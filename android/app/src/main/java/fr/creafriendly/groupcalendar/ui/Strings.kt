package fr.creafriendly.groupcalendar.ui

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale

/** The web app's translations (backend/app/i18n, packaged as assets), with the same {name} placeholders. */
class Strings(private val strings: JsonObject, val lang: String) {
    val locale: Locale = Locale.forLanguageTag(lang)

    operator fun invoke(key: String, vararg values: Pair<String, Any>): String {
        var text = (strings[key] as? JsonPrimitive)?.content ?: key
        for ((name, value) in values) text = text.replace("{$name}", value.toString())
        return text
    }

    fun ordinal(index: Int): String = (strings["ordinals"] as? JsonArray)?.getOrNull(index)?.jsonPrimitive?.content ?: "${index + 1}"

    companion object {
        val LANGUAGES = linkedMapOf("fr" to "Français", "en" to "English", "es" to "Español")

        fun load(context: Context, lang: String): Strings {
            val code = if (lang in LANGUAGES) lang else "fr"
            val text = context.assets.open("$code.json").bufferedReader().use { it.readText() }
            return Strings(Json.parseToJsonElement(text).jsonObject, code)
        }
    }
}

val LocalStrings = staticCompositionLocalOf<Strings> { error("Strings not provided") }
