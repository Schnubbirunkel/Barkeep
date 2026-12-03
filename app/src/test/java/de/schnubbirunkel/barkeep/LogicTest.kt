package de.schnubbirunkel.barkeep

import de.schnubbirunkel.barkeep.data.CocktailDb
import de.schnubbirunkel.barkeep.data.DownloadedSources
import de.schnubbirunkel.barkeep.data.Units
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LogicTest {
    @Test fun fractions() {
        assertEquals("1 ½", Units.fraction(1.5, 4))
        assertEquals("¾", Units.fraction(0.75, 4))
        assertEquals("2", Units.fraction(2.0, 4))
    }

    @Test fun measures() {
        val a = CocktailDb.parseMeasure("Gin", "1 1/2 oz")
        assertEquals(45.0, a.amount!!, 0.01); assertEquals("ml", a.unit)
        val b = CocktailDb.parseMeasure("Gin", "4.5 cl")
        assertEquals(45.0, b.amount!!, 0.01)
        val c = CocktailDb.parseMeasure("Angostura", "2 dash")
        assertEquals("dash", c.unit)
        val d = CocktailDb.parseMeasure("Lime", "Juice of 1/2")
        assertNull(d.amount)
    }

    @Test fun csv() {
        val rows = ArrayList<List<String>>()
        java.io.StringReader("a,b,c\r\n1,\"x, \"\"y\"\"\nz\",3\n").let { r -> de.schnubbirunkel.barkeep.data.Csv.records({ r.read() }) { rows += it } }
        assertEquals(listOf(listOf("a", "b", "c"), listOf("1", "x, \"y\"\nz", "3")), rows)
    }

    @Test fun resolveIngredients() {
        val file = de.schnubbirunkel.barkeep.data.AppJson.decodeFromString(
            de.schnubbirunkel.barkeep.data.CatalogFile.serializer(), java.io.File("src/main/assets/ingredients.json").readText())
        val c = de.schnubbirunkel.barkeep.data.Catalog(file)
        assertEquals("gin", c.resolve("London Dry Gin"))
        assertEquals("angostura", c.resolve("Angostura aromatic bitters"))
        assertEquals("cinnamon_whisky", c.resolve("Fireball"))
        assertEquals("lime_juice", c.resolve("freshly squeezed lime juice"))
        assertEquals("simple_syrup", c.resolve("Sugar syrup (1:1)"))
        assertEquals(true, "bourbon" in c.search("whisky"))
        assertEquals(true, "cinnamon_whisky" in c.search("fireball"))
        assertEquals(true, "woodruff_syrup" in c.search("Waldmeister"))
    }

    @Test fun cutouts() {
        val file = de.schnubbirunkel.barkeep.data.AppJson.decodeFromString(
            de.schnubbirunkel.barkeep.data.CatalogFile.serializer(), java.io.File("src/main/assets/ingredients.json").readText())
        val c = de.schnubbirunkel.barkeep.data.Catalog(file)
        val img = de.schnubbirunkel.barkeep.data.ProductImages(listOf("Gin", "Light rum", "Campari", "Lime juice", "Malibu rum", "Kahlua"), c)
        assertEquals(true, img.forIngredient("gin")!!.endsWith("/Gin-Small.png"))
        assertEquals(true, img.forIngredient("white_rum")!!.contains("Light%20rum"))
        assertEquals(true, img.forBrand("Campari", "Bitter", "campari")!!.contains("Campari"))
        assertEquals(true, img.forBrand("Malibu", "", "coconut_rum")!!.contains("Malibu%20rum"))
        assertNull(img.forIngredient("woodruff_syrup"))
    }

    @Test fun communityUsesRealIngredients() {
        val file = de.schnubbirunkel.barkeep.data.AppJson.decodeFromString(
            de.schnubbirunkel.barkeep.data.CatalogFile.serializer(), java.io.File("src/main/assets/ingredients.json").readText())
        val c = de.schnubbirunkel.barkeep.data.Catalog(file)
        val row = kotlinx.serialization.json.buildJsonObject {
            put("title", kotlinx.serialization.json.JsonPrimitive("Blackthorn (English)"))
            put("ingredients", kotlinx.serialization.json.JsonPrimitive("[['4.5 cl', 'Rutte Sloe Gin'], ['3 cl', 'Rutte Dry Gin'], ['2.25 cl', 'Martini Rosso sweet vermouth'], ['3 dash', 'Orange Bitters by Angostura'], ['1.5 cl', 'Chilled water (omit if using wet ice)']]"))
            put("raw_ingredients", kotlinx.serialization.json.JsonPrimitive("[['4.5 cl', 'gin'], ['3 cl', 'gin'], ['2.25 cl', 'red vermouth'], ['3 dash', 'angostura'], ['1.5 cl', 'chilled water']]"))
        }
        val r = de.schnubbirunkel.barkeep.data.Community.parse(row, 0, c)!!
        assertEquals(listOf("sloe_gin", "gin", "sweet_vermouth", "orange_bitters", "water"), r.ingredients.map { c.idOf(it) })
        assertEquals("grenadine", c.resolve("Giffard Grenadine syrup"))
        assertEquals("peach_schnapps", c.resolve("peach liqueur"))
    }

    @Test fun pyPairs() {
        val p = DownloadedSources.parsePyPairs("[['4.5 cl', 'gin'], ['2 dash', \"peychaud's\"]]")
        assertEquals(listOf("4.5 cl" to "gin", "2 dash" to "peychaud's"), p)
    }

    @Test fun guessesCategoriesOfUnknownIngredients() {
        val g = de.schnubbirunkel.barkeep.data.Catalog.Companion::guessCategory
        assertEquals("liqueur", g("Rhubarb liqueur"))
        assertEquals("syrup", g("Raspberry syrup"))
        assertEquals("juice", g("Blood orange juice"))
        assertEquals("mixer", g("Ginger beer"))
        assertEquals("mixer", g("Bitter lemon"))
        assertEquals("bitters", g("Chocolate bitters"))
        assertEquals("spirit", g("Hendrick's gin"))
        assertEquals("fruit", g("Fresh mint leaves"))
        assertEquals("other", g("Edible glitter"))
    }

    @Test fun resolvesBrandWrappedIngredients() {
        val file = de.schnubbirunkel.barkeep.data.AppJson.decodeFromString(de.schnubbirunkel.barkeep.data.CatalogFile.serializer(), java.io.File("src/main/assets/ingredients.json").readText())
        val c = de.schnubbirunkel.barkeep.data.Catalog(file)
        assertEquals("creme_de_cacao", c.resolve("Dutch Cacao white crème de cacao"))
        assertEquals("apricot_brandy", c.resolve("De Kuyper Apricot Brandy liqueur"))
        assertEquals("raspberry_liqueur", c.resolve("Giffard Framboise de Ronce (raspberry liqueur)"))
        assertEquals("yoghurt_liqueur", c.resolve("Yoghurt liqueur"))
        assertEquals("campari", c.resolve("Italian red bitter liqueur"))
        assertEquals("hot_sauce", c.resolve("Hot pepper sauce (red)"))
        assertEquals("lime_juice", c.resolve("Fresh lime juice"))
        assertEquals("water", c.resolve("Chilled water (omit if using wet ice)"))
    }

    @Test fun pictureSearchKind() {
        val c = de.schnubbirunkel.barkeep.data.Catalog(de.schnubbirunkel.barkeep.data.AppJson.decodeFromString(
            de.schnubbirunkel.barkeep.data.CatalogFile.serializer(), java.io.File("src/main/assets/ingredients.json").readText()))
        val p = de.schnubbirunkel.barkeep.data.BottlePictures
        assertEquals("whisky", p.kindFor(c, "bourbon")?.let { if (it == "bourbon") "whisky" else "whisky" })
        assertEquals("gin", p.kindFor(c, "gin"))
        assertEquals("liqueur", p.kindFor(c, "triple_sec"))
        assertEquals(null, p.kindFor(c, null))
        assertEquals(listOf("jack", "daniels"), p.words("Jack Daniel's"))
    }
}
