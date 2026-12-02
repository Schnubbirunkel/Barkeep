package de.schnubbirunkel.barkeep.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Consistent cut-out pictures from TheCocktailDB's ingredient list (~500 ingredients and brands,
 * transparent PNGs). Matching is exact against the official list – no guessing, no random photos.
 * Anything without a match is drawn as an illustration by the UI.
 */
class ProductImages(names: List<String>, private val catalog: Catalog) {
    private val byNorm: Map<String, String> = names.associateBy { norm(it) }

    /** catalog key -> best TheCocktailDB name (generic names preferred over brands). */
    private val byKey: Map<String, String> = run {
        val m = HashMap<String, MutableList<String>>()
        names.forEach { n -> catalog.resolve(n)?.let { k -> m.getOrPut(k) { mutableListOf() } += n } }
        catalog.ingredients.forEach { c ->
            exact(c.en)?.let { m.getOrPut(c.key) { mutableListOf() }.add(0, it) }
            SYNONYMS[c.key]?.mapNotNull { exact(it) }?.forEach { m.getOrPut(c.key) { mutableListOf() }.add(0, it) }
        }
        m.mapValues { (k, list) ->
            val c = catalog.get(k)
            list.firstOrNull { c != null && norm(it) == norm(strip(c.en)) } ?: list.minBy { it.length }
        }
    }

    val isEmpty get() = byNorm.isEmpty()

    private fun exact(s: String): String? = byNorm[norm(strip(s))]

    /** Picture for an ingredient, or null (then the UI draws one). */
    fun forIngredient(key: String): String? = byKey[key]?.let(::url)

    /** Picture for a bottle: its brand's cut-out if TheCocktailDB has one ("Campari", "Malibu Rum" …). */
    fun forBrand(brand: String, name: String, ingredientId: String): String? {
        val tries = listOf("$brand $name", brand, name)
        tries.firstNotNullOfOrNull { t -> t.takeIf { it.isNotBlank() }?.let(::exact) }?.let { return url(it) }
        // "Malibu" -> "Malibu rum": brand word at the start of a list name of the same ingredient
        val b = norm(brand.ifBlank { name }).substringBefore(' ')
        if (b.length < 3) return null
        return byNorm.entries.firstOrNull { (n, real) -> (n == b || n.startsWith("$b ")) && catalog.resolve(real) == ingredientId }?.value?.let(::url)
    }

    /** Cut-outs whose name contains the query – offered first when picking a bottle picture. */
    fun search(query: String, limit: Int = 12): List<Pair<String, String>> {
        val q = norm(query)
        if (q.length < 2) return emptyList()
        val words = q.split(' ').filter { it.length > 1 }
        return byNorm.entries.filter { (n, _) -> words.any { w -> w in n } }
            .sortedByDescending { (n, _) -> words.count { it in n } * 10 - n.length / 10 }
            .take(limit).map { (_, name) -> name to url(name) }
    }

    companion object {
        /** TheCocktailDB spellings for our ingredients (used only if the name is on their list). */
        private val SYNONYMS = mapOf(
            "lime_juice" to listOf("Lime juice"), "lemon_juice" to listOf("Lemon juice"), "orange_juice" to listOf("Orange juice"),
            "simple_syrup" to listOf("Sugar syrup", "Simple syrup"), "soda" to listOf("Carbonated water", "Soda water", "Club soda"),
            "tonic" to listOf("Tonic water"), "sweet_vermouth" to listOf("Sweet Vermouth"), "dry_vermouth" to listOf("Dry Vermouth"),
            "white_rum" to listOf("Light rum", "White rum"), "aged_rum" to listOf("Gold rum", "Añejo rum"), "dark_rum" to listOf("Dark rum"),
            "spiced_rum" to listOf("Spiced rum"), "overproof_rum" to listOf("151 proof rum"), "scotch" to listOf("Scotch", "Blended Scotch"),
            "angostura" to listOf("Angostura bitters", "Bitters"), "orange_bitters" to listOf("Orange bitters"), "peychauds" to listOf("Peychaud bitters"),
            "egg_white" to listOf("Egg white"), "whole_egg" to listOf("Egg"), "egg_yolk" to listOf("Egg yolk"), "cream" to listOf("Heavy cream", "Cream"),
            "sparkling_wine" to listOf("Champagne"), "cola" to listOf("Coca-Cola"), "lemon_soda" to listOf("7-Up", "Sprite", "Lemonade"),
            "orgeat" to listOf("Orgeat syrup"), "irish_cream" to listOf("Baileys irish cream", "Irish cream"), "coffee_liqueur" to listOf("Kahlua", "Coffee liqueur"),
            "creme_de_menthe" to listOf("Green Creme de Menthe", "Creme de Menthe"), "creme_de_cacao" to listOf("Creme de Cacao"),
            "creme_de_cassis" to listOf("Creme de Cassis"), "triple_sec" to listOf("Triple sec"), "blue_curacao" to listOf("Blue Curacao"),
            "elderflower_syrup" to listOf("Elderflower cordial"), "elderflower_liqueur" to listOf("St. Germain", "Elderflower liqueur"),
            "ginger_beer" to listOf("Ginger Beer"), "ginger_ale" to listOf("Ginger ale"), "cranberry_juice" to listOf("Cranberry juice"),
            "pineapple_juice" to listOf("Pineapple juice"), "grapefruit_juice" to listOf("Grapefruit juice"), "apple_juice" to listOf("Apple juice"),
            "tomato_juice" to listOf("Tomato juice"), "passion_fruit_juice" to listOf("Passion fruit juice"), "coconut_milk" to listOf("Coconut milk"),
            "cream_of_coconut" to listOf("Cream of coconut"), "maraschino" to listOf("Maraschino liqueur"), "peach_schnapps" to listOf("Peach schnapps"),
            "apricot_brandy" to listOf("Apricot brandy"), "cherry_heering" to listOf("Cherry Heering", "Cherry brandy"), "green_chartreuse" to listOf("Green Chartreuse"),
            "yellow_chartreuse" to listOf("Yellow Chartreuse"), "jagermeister" to listOf("Jägermeister", "Jagermeister"), "egg_liqueur" to listOf("Advocaat"),
            "honey" to listOf("Honey"), "maple_syrup" to listOf("Maple syrup"), "agave_syrup" to listOf("Agave syrup"), "sugar" to listOf("Sugar", "Powdered sugar"),
            "demerara_syrup" to listOf("demerara Sugar"), "brown_sugar" to listOf("Brown sugar"), "mint" to listOf("Mint"), "basil" to listOf("Basil"),
            "lime" to listOf("Lime"), "lemon" to listOf("Lemon"), "orange" to listOf("Orange"), "strawberries" to listOf("Strawberries"),
            "raspberries" to listOf("Raspberries"), "blueberries" to listOf("Blueberries"), "blackberries" to listOf("Blackberries"),
            "cucumber" to listOf("Cucumber"), "ginger" to listOf("Ginger"), "nutmeg" to listOf("Nutmeg"), "cinnamon_stick" to listOf("Cinnamon"),
            "cloves" to listOf("Cloves"), "salt" to listOf("Salt"), "pepper" to listOf("Pepper", "Black pepper"), "olive" to listOf("Olive"),
            "cherry" to listOf("Maraschino cherry", "Cherry"), "worcestershire" to listOf("Worcestershire sauce"), "hot_sauce" to listOf("Tabasco sauce"),
            "espresso" to listOf("Espresso"), "coffee" to listOf("Coffee"), "milk" to listOf("Milk"), "yogurt" to listOf("Yoghurt"),
            "vanilla_ice_cream" to listOf("Vanilla ice-cream"), "whipped_cream" to listOf("Whipped cream"), "ice" to listOf("Ice"),
            "red_wine" to listOf("Red wine"), "white_wine" to listOf("White wine"), "port" to listOf("Port"), "dry_sherry" to listOf("Sherry"),
            "beer" to listOf("Lager", "Beer"), "stout" to listOf("Guinness stout"), "cider" to listOf("Cider"), "energy_drink" to listOf("Red Bull"),
            "tennessee_whiskey" to listOf("Jack Daniels"), "cinnamon_whisky" to listOf("Fireball whiskey"), "coconut_rum" to listOf("Malibu rum"),
            "melon_liqueur" to listOf("Midori melon liqueur"), "hazelnut_liqueur" to listOf("Frangelico"), "chocolate_liqueur" to listOf("Chocolate liqueur"),
            "banana_liqueur" to listOf("Banana liqueur", "Creme de Banane"), "goldschlager" to listOf("Goldschlager"), "sambuca" to listOf("Sambuca"),
            "southern_comfort" to listOf("Southern Comfort"), "tia_maria" to listOf("Tia maria"), "grand_marnier" to listOf("Grand Marnier"),
        )

        private fun strip(s: String) = s.replace(Regex("\\(.*?\\)"), " ").trim()
        private fun norm(s: String) = Catalog.spelling(Catalog.norm(s)).replace(Regex("[^a-z0-9 ]"), "").replace(Regex("\\s+"), " ").trim()

        /** Wikipedia lead photo of an ingredient (to be cut out) – English article first, then German. */
        suspend fun wikipediaPhoto(c: CatalogIngredient): String? {
            for ((lang, t) in listOf("en" to c.en, "de" to c.de)) {
                val title = t.replace(Regex("\\(.*?\\)"), "").trim().replace(' ', '_')
                // network errors propagate (retry later); a missing article just means "no photo"
                val res = Http.get("https://$lang.wikipedia.org/api/rest_v1/page/summary/${urlEncode(title)}", timeoutMs = 10000)
                if (res.code == 404) continue
                if (!res.ok) throw IllegalStateException("HTTP ${res.code}")
                val o = runCatching { AppJson.parseToJsonElement(res.body).jsonObject }.getOrNull() ?: continue
                if ((o["type"] as? JsonPrimitive)?.contentOrNull == "disambiguation") continue
                val img = ((o["originalimage"] as? JsonObject)?.get("source") as? JsonPrimitive)?.contentOrNull
                    ?: ((o["thumbnail"] as? JsonObject)?.get("source") as? JsonPrimitive)?.contentOrNull
                if (!img.isNullOrBlank() && !img.endsWith(".svg", true)) return img
            }
            return null
        }

        fun url(name: String) = "https://www.thecocktaildb.com/images/ingredients/${urlEncode(name)}-Small.png"
        fun isCutout(url: String?) = url != null && "thecocktaildb.com/images/ingredients" in url

        /** Official ingredient list of TheCocktailDB. */
        suspend fun loadNames(key: String): List<String> {
            val res = Http.get("https://www.thecocktaildb.com/api/json/v1/${key.ifBlank { "1" }}/list.php?i=list", timeoutMs = 15000)
            if (!res.ok) throw IllegalStateException("HTTP ${res.code}")
            val arr = AppJson.parseToJsonElement(res.body).jsonObject["drinks"] as? JsonArray ?: return emptyList()
            return arr.mapNotNull { ((it as? JsonObject)?.get("strIngredient1") as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
        }
    }
}
