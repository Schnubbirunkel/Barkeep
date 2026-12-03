package de.schnubbirunkel.barkeep.data

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** A bottle photo found online. */
data class PictureHit(val url: String, val label: String, val source: String)

/**
 * Picture search for bottles.
 *
 * Main source is Wikimedia Commons: fast (< 1 s), no key, no tight rate limit, and for brands it has real
 * photos of the bottles. Every search adds the kind of drink ("Jack" + whiskey) and only keeps files whose
 * title contains all typed words – so "Jack" never turns into car jacks or biscuits.
 * Open Food Facts is only a second source, restricted to the exact brand and to alcoholic drinks.
 */
object BottlePictures {
    const val COMMONS = "Wikimedia Commons"
    const val OFF = "Open Food Facts"

    /**
     * Thumbnail width asked from Commons. Must be one of Wikimedia's standard steps (…, 250, 330, 500, …):
     * those are cached or generated cheaply. 330 px is plenty for the 92 dp tiles and lighter than 500.
     */
    const val THUMB_WIDTH = 330

    private val BAD = Regex(
        "hydraulic|car jack|costume|portrait|logo|\\bmap\\b|distillery|brennerei|factory|\\btour\\b|\\bshop|\\bstore|supermarket|market|museum|" +
            "advert|poster|\\bsign\\b|truck|building|street|\\blabel\\b|cocktail|glass of|\\bmenu\\b|festival|people|\\bman\\b|woman|crowd"
    )

    fun words(s: String): List<String> = Catalog.spelling(Catalog.norm(s)).replace("'", "")
        .replace(Regex("[^a-z0-9 ]"), " ").split(' ').filter { it.length > 1 }

    /** One word for the kind of drink the bottle counts as ("whiskey", "gin", "liqueur"); null when unknown. */
    fun kindFor(catalog: Catalog, ingredientId: String?): String? {
        val c = ingredientId?.let { catalog.get(it) } ?: return null
        return when (c.category) {
            "liqueur" -> "liqueur"
            "bitters" -> "bitters"
            "spirit", "wine" -> words(c.en.replace(Regex("\\(.*?\\)"), " ")).lastOrNull()
            else -> null
        }
    }

    private fun cleanTitle(t: String) = t.removePrefix("File:").substringBeforeLast('.')
        .replace(Regex("\\(\\d{6,}\\)"), "").replace(Regex("\\s+"), " ").trim()

    /** One Commons query; throws on network trouble. */
    /** Busy servers (429/5xx) get two more chances after a short pause. */
    private suspend fun getWithRetry(url: String, timeoutMs: Int = 10000): HttpResponse {
        var res = Http.get(url, timeoutMs = timeoutMs)
        var wait = 1200L
        repeat(2) {
            if (res.code != 429 && res.code < 500) return res
            kotlinx.coroutines.delay(wait); wait *= 2
            res = Http.get(url, timeoutMs = timeoutMs)
        }
        return res
    }

    suspend fun commons(query: String, kind: String?, limit: Int = 24): List<PictureHit> {
        val search = listOfNotNull(query, kind, "bottle", "filetype:bitmap").joinToString(" ")
        val res = getWithRetry(
            "https://commons.wikimedia.org/w/api.php?action=query&format=json&origin=*&generator=search&gsrnamespace=6" +
                "&gsrlimit=$limit&prop=imageinfo&iiprop=url&iiurlwidth=$THUMB_WIDTH&gsrsearch=" + urlEncode(search),
        )
        if (!res.ok) throw PictureSearchException("Wikimedia: HTTP ${res.code}")
        val pages = AppJson.parseToJsonElement(res.body).jsonObject["query"]?.jsonObject?.get("pages")?.jsonObject?.values
            ?: return emptyList()
        val need = words(query)
        return pages.map { it.jsonObject }
            .sortedBy { it["index"]?.jsonPrimitive?.intOrNull ?: 999 }
            .mapNotNull { p ->
                val title = p["title"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val info = p["imageinfo"]?.jsonArray?.firstOrNull()?.jsonObject ?: return@mapNotNull null
                val url = (info["thumburl"] ?: info["url"])?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val label = cleanTitle(title)
                val tw = words(label).joinToString(" ")
                if (need.all { it in tw } && !BAD.containsMatchIn(label.lowercase())) PictureHit(url, label, COMMONS) else null
            }
    }

    /**
     * Commons with sensible fallbacks: full text + kind, then without the kind (only for longer names),
     * then shorter versions of the name ("Havana Club 7" -> "Havana Club"). Stops once there is enough.
     */
    suspend fun searchCommons(query: String, kind: String?): List<PictureHit> {
        val ws = query.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (ws.isEmpty()) return emptyList()
        val tries = buildList<Pair<String, String?>> {
            add(query.trim() to kind)
            if (kind != null && query.trim().length >= 6) add(query.trim() to null)
            if (ws.size > 2) add(ws.take(2).joinToString(" ") to kind)
            if (ws.size > 1 && ws[0].length >= 4) add(ws[0] to kind)
        }.distinct()
        val out = LinkedHashMap<String, PictureHit>()
        var error: Throwable? = null
        for ((q, k) in tries) {
            try {
                commons(q, k).forEach { h -> if (h.url !in out) out[h.url] = h }
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e
                if (e is PictureSearchException) break // server says no: don't hammer it with more variants
            }
            if (out.size >= 8) break
        }
        if (out.isEmpty() && error != null) throw error!!
        return out.values.take(18)
    }

    private fun offTag(s: String) = Catalog.spelling(Catalog.norm(s)).replace(Regex("[^a-z0-9]+"), "-").trim('-')

    /** Open Food Facts, exact brand + alcoholic drinks only. */
    suspend fun openFoodFacts(query: String): List<PictureHit> {
        val ws = query.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val tags = listOfNotNull(offTag(query), ws.takeIf { it.size > 1 }?.let { offTag(it.take(2).joinToString(" ")) },
            ws.firstOrNull()?.takeIf { ws.size > 1 && it.length >= 4 }?.let(::offTag)).filter { it.length >= 3 }.distinct()
        for (tag in tags) {
            val res = getWithRetry(
                "https://world.openfoodfacts.org/api/v2/search?brands_tags=${urlEncode(tag)}&categories_tags=en:alcoholic-beverages" +
                    "&fields=product_name,brands,image_front_url,image_front_small_url&page_size=24&sort_by=unique_scans_n",
                timeoutMs = 9000,
            )
            if (!res.ok) throw PictureSearchException("Open Food Facts: HTTP ${res.code}")
            val hits = AppJson.parseToJsonElement(res.body).jsonObject["products"]?.jsonArray.orEmpty().mapNotNull { e ->
                val p = e as? JsonObject ?: return@mapNotNull null
                val url = (p["image_front_url"] ?: p["image_front_small_url"])?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val name = listOfNotNull(p["brands"]?.jsonPrimitive?.contentOrNull?.substringBefore(','), p["product_name"]?.jsonPrimitive?.contentOrNull)
                    .filter { it.isNotBlank() }.distinct().joinToString(" ")
                if (Regex("(?i)tonic|sin alcohol|alkoholfrei|0[.,]0|glass|glas\\b").containsMatchIn(name)) null
                else PictureHit(url.replace(".100.jpg", ".400.jpg").replace(".200.jpg", ".400.jpg"), name, OFF)
            }.distinctBy { it.url }
            if (hits.isNotEmpty()) return hits.take(12)
        }
        return emptyList()
    }

    /** Both sources at once; only fails when both fail (the message names both reasons). */
    suspend fun search(query: String, kind: String?): List<PictureHit> = coroutineScope {
        val a = async { try { Result.success(searchCommons(query, kind)) } catch (e: kotlin.coroutines.cancellation.CancellationException) { throw e } catch (e: Exception) { Result.failure(e) } }
        val b = async { try { Result.success(openFoodFacts(query)) } catch (e: kotlin.coroutines.cancellation.CancellationException) { throw e } catch (e: Exception) { Result.failure(e) } }
        val ra = a.await(); val rb = b.await()
        if (ra.isFailure && rb.isFailure) {
            throw PictureSearchException(listOf(ra, rb).joinToString(" · ") { reason(it.exceptionOrNull()!!) })
        }
        ra.getOrDefault(emptyList()) + rb.getOrDefault(emptyList())
    }

    fun reason(e: Throwable): String = when (e) {
        is PictureSearchException -> e.message.orEmpty()
        else -> (e::class.simpleName ?: "Error") + (e.message?.let { ": " + it.take(60) } ?: "")
    }
}

class PictureSearchException(message: String) : Exception(message)
