package de.schnubbirunkel.barkeep.data

/**
 * 3D pictures from Microsoft's Fluent Emoji (MIT licence, transparent PNGs) – used for every
 * ingredient TheCocktailDB has no cut-out for, so the whole bar looks consistent.
 * Picked by flavour words first (strawberry syrup -> strawberry), then by kind of ingredient.
 */
object EmojiArt {
    private const val BASE = "https://raw.githubusercontent.com/microsoft/fluentui-emoji/main/assets/"

    fun url(name: String): String =
        BASE + name.replace(" ", "%20") + "/3D/" + name.lowercase().replace(' ', '_') + "_3d.png"

    /** Flavour words (searched in key + English name) -> emoji. Order matters: specific before generic. */
    private val FLAVOURS: List<Pair<List<String>, String>> = listOf(
        listOf("coconut") to "Coconut",
        listOf("coffee", "espresso", "kahlua", "tia_maria", "cold_brew") to "Hot beverage",
        listOf("choc", "cacao", "cocoa", "nutella") to "Chocolate bar",
        listOf("strawberr") to "Strawberry",
        listOf("raspberr", "blackberr", "blueberr", "cassis", "currant", "elderberr", "mure", "sloe", "chambord", "hpnotiq") to "Blueberries",
        listOf("cherr", "maraschino", "kirsch", "amarena", "heering", "cranberr", "pomegranate", "grenadine") to "Cherries",
        listOf("watermelon") to "Watermelon",
        listOf("melon") to "Melon",
        listOf("peach", "apricot", "mirabelle") to "Peach",
        listOf("mango", "passion", "passoa", "papaya", "guava", "lychee") to "Mango",
        listOf("pineapple") to "Pineapple",
        listOf("banana", "pisang") to "Banana",
        listOf("green apple", "sour apple", "apple_schnapps", "apple_syrup") to "Green apple",
        listOf("apple", "calvados", "cider") to "Red apple",
        listOf("pear", "williams") to "Pear",
        listOf("lime") to "Lime",
        listOf("lemon", "limoncello", "yuzu", "citrus", "sour_mix") to "Lemon",
        listOf("orange", "curacao", "cointreau", "triple_sec", "grand_marnier", "tangerine", "clementine", "kumquat", "grapefruit", "blood", "aperol", "campari", "aperitivo") to "Tangerine",
        listOf("grape", "raisin") to "Grapes",
        listOf("kiwi") to "Kiwi fruit",
        listOf("basil", "rosemary", "thyme", "sage", "dill", "tarragon", "coriander", "woodruff", "lemongrass", "matcha") to "Herb",
        listOf("rose_syrup", "rose_liqueur", "rose_water") to "Rose",
        listOf("hibiscus") to "Hibiscus",
        listOf("elderflower", "violet", "lavender", "flower", "st_germain", "orange_flower") to "Blossom",
        listOf("ginger") to "Ginger root",
        listOf("mint", "menthe", "berliner") to "Herb",
        listOf("basil", "rosemary", "thyme", "sage", "dill", "tarragon", "coriander", "woodruff", "lemongrass", "matcha") to "Herb",
        listOf("chartreuse", "jager", "benedictine", "strega", "drambuie", "underberg", "becherovka", "averna", "ramazzotti",
            "montenegro", "cynar", "fernet", "amaro", "gentian", "galliano", "herbal") to "Leafy green",
        listOf("anis", "sambuca", "ouzo", "pastis", "raki", "absinth") to "Seedling",
        listOf("honey") to "Honey pot",
        listOf("maple") to "Maple leaf",
        listOf("agave") to "Seedling",
        listOf("vanilla", "licor_43") to "Pea pod",
        listOf("caramel", "butterscotch", "goldschlager") to "Candy",
        listOf("cinnamon", "clove", "nutmeg", "cardamom", "star_anise", "allspice", "falernum", "gingerbread", "pumpkin", "spice") to "Chestnut",
        listOf("hazelnut", "walnut", "nocino", "frangelico", "chestnut") to "Chestnut",
        listOf("almond", "amaretto", "orgeat", "peanut") to "Peanuts",
        listOf("egg", "advocaat", "aquafaba") to "Egg",
        listOf("butter") to "Butter",
        listOf("ice_cream", "sorbet") to "Ice cream",
        listOf("whipped") to "Soft ice cream",
        listOf("cream", "milk", "baileys", "half_and_half", "yogurt") to "Glass of milk",
        listOf("cucumber", "pickle") to "Cucumber",
        listOf("celery") to "Leafy green",
        listOf("tomato", "clamato") to "Tomato",
        listOf("chili", "jalapeno", "pepper", "hot_sauce", "sriracha", "tajin", "fireball", "cinnamon_whisky") to "Hot pepper",
        listOf("olive") to "Olive",
        listOf("avocado") to "Avocado",
        listOf("onion") to "Onion",
        listOf("carrot") to "Carrot",
        listOf("garlic", "horseradish") to "Garlic",
        listOf("salt", "saline") to "Salt",
        listOf("chai", "_tea", "tea ") to "Teacup without handle",
        listOf("mate") to "Mate",
        listOf("energy") to "High voltage",
        listOf("glitter") to "Bubbles",
        listOf("oats", "chia") to "Seedling",
        listOf("sugar", "rich_syrup", "simple_syrup", "demerara", "gomme") to "Candy",
    )

    private val CLEAR_SPIRITS = setOf("vodka", "gin", "white_rum", "tequila", "cachaca", "pisco", "korn", "grappa", "soju", "shochu", "baijiu",
        "moonshine", "genever", "aquavit", "rhum_agricole", "overproof_rum", "kirsch", "obstler", "slivovitz", "pink_gin", "old_tom_gin",
        "citrus_vodka", "vanilla_vodka", "raspberry_vodka", "mezcal", "arrack")

    fun nameFor(key: String, catalog: Catalog): String {
        val c = catalog.get(key)
        val hay = (key + " " + (c?.en ?: key.removePrefix("x:"))).lowercase().replace(' ', '_') + " " + (c?.en ?: "").lowercase()
        val cat = c?.category ?: "other"
        // drinks whose kind matters more than any flavour word in their name
        when {
            cat == "bitters" -> return "Test tube"
            key in setOf("soda", "sparkling_water") || "soda_water" in hay -> return "Bubbles"
            key in setOf("water", "hot_water") -> return "Droplet"
            key in setOf("champagne", "prosecco", "sparkling_wine", "sparkling_rose", "cremant") -> return "Bottle with popping cork"
            key == "sake" -> return "Sake"
            key in setOf("ice", "crushed_ice") -> return "Ice"
            "beer" in hay && "ginger" !in hay && "root" !in hay || key in setOf("stout", "ipa", "lager") -> return "Beer mug"
        }
        FLAVOURS.firstOrNull { (words, _) -> words.any { it in hay } }?.let { return it.second }
        return when (cat) {
            "spirit" -> if (key in CLEAR_SPIRITS) "Cocktail glass" else "Tumbler glass"
            "liqueur" -> "Tropical drink"
            "wine" -> "Wine glass"
            "mixer" -> "Cup with straw"
            "juice" -> "Beverage box"
            "syrup" -> "Jar"
            "dairy" -> "Glass of milk"
            "fruit" -> "Leafy green"
            else -> "Jar"
        }
    }

    fun forKey(key: String, catalog: Catalog): String = url(nameFor(key, catalog))
}
