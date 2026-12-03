package de.schnubbirunkel.barkeep

import de.schnubbirunkel.barkeep.data.AppJson
import de.schnubbirunkel.barkeep.data.BottlePictures
import de.schnubbirunkel.barkeep.data.Catalog
import de.schnubbirunkel.barkeep.data.CatalogFile
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** Temporary diagnosis: runs the real picture search against the live servers and fails with the full error. */
class NetPictureTest {
    @Test fun liveSearch(): Unit = runBlocking {
        val c = Catalog(AppJson.decodeFromString(CatalogFile.serializer(), java.io.File("src/main/assets/ingredients.json").readText()))
        val report = StringBuilder()
        for ((q, ing) in listOf("Jack Daniel's" to "tennessee_whiskey", "Aperol" to "aperol", "Jack" to null)) {
            val kind = BottlePictures.kindFor(c, ing?.takeIf { c.get(it) != null })
            report.append("== $q / $kind\n")
            for ((name, call) in listOf<Pair<String, suspend () -> Any>>(
                "commons" to { BottlePictures.commons(q, kind) },
                "searchCommons" to { BottlePictures.searchCommons(q, kind) },
                "off" to { BottlePictures.openFoodFacts(q) },
                "search" to { BottlePictures.search(q, kind) },
            )) {
                val r = runCatching { call() }
                report.append("  $name: ").append(r.fold({ (it as List<*>).size.toString() + " hits " + it.take(3) }, { it.stackTraceToString().take(1500) })).append('\n')
            }
        }
        throw AssertionError("DIAGNOSIS\n$report")
    }
}
