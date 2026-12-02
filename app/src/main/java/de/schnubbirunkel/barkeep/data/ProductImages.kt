package de.schnubbirunkel.barkeep.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Finds pictures for ingredients and bottles without any API key:
 *  1. TheCocktailDB ingredient images (clean cut-outs, ~500 common ingredients and brands)
 *  2. Wikipedia page thumbnails (English, then German) as fallback
 * Results are cached per ingredient key by the ViewModel.
 */
object ProductImages {
    private fun title(s: String) = s.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }

    /** Names to try on TheCocktailDB, best first ("Gin", "Lime Juice", "Campari" …). */
    fun cocktailDbNames(key: String, catalog: Catalog): List<String> {
        val c = catalog.get(key) ?: return listOf(title(key.removePrefix("x:")))
        val base = c.en.replace(Regex("\\(.*?\\)"), "").trim()
        val names = LinkedHashSet<String>()
        names += title(base)
        Regex("\\((.*?)\\)").find(c.en)?.groupValues?.get(1)?.let { inner -> inner.split('/', ',').forEach { names += title(it.trim().removePrefix("e.g. ")) } }
        catalog.aliasesOf(key).take(6).forEach { names += title(it) }
        return names.filter { it.length > 1 }.take(6)
    }

    fun cocktailDbUrl(name: String) = "https://www.thecocktaildb.com/images/ingredients/${urlEncode(name).replace("+", "%20")}-Small.png"

    /** Wikipedia thumbnail for an ingredient (null if there is no article or no picture). */
    suspend fun wikipedia(key: String, catalog: Catalog): String? {
        val c = catalog.get(key)
        val tries = buildList {
            if (c != null) {
                add("en" to c.en.replace(Regex("\\(.*?\\)"), "").trim())
                add("de" to c.de.replace(Regex("\\(.*?\\)"), "").trim())
            } else add("en" to key.removePrefix("x:"))
        }
        for ((lang, t) in tries) {
            val res = runCatching { Http.get("https://$lang.wikipedia.org/api/rest_v1/page/summary/${urlEncode(t.replace(' ', '_')).replace("+", "%20")}", timeoutMs = 10000) }.getOrNull() ?: continue
            if (!res.ok) continue
            val o = runCatching { AppJson.parseToJsonElement(res.body).jsonObject }.getOrNull() ?: continue
            if ((o["type"] as? JsonPrimitive)?.contentOrNull == "disambiguation") continue
            val src = ((o["thumbnail"] as? JsonObject)?.get("source") as? JsonPrimitive)?.contentOrNull
            if (!src.isNullOrBlank()) return src
        }
        return null
    }
}
