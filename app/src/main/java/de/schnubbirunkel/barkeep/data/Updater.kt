package de.schnubbirunkel.barkeep.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

/** A published release on GitHub. */
data class ReleaseInfo(val version: String, val notes: String, val apkUrl: String?, val apkSize: Long, val pageUrl: String)

/** Checks GitHub Releases of this repository for a newer version (shared; installing is platform code). */
object Updater {
    const val REPO = "Schnubbirunkel/Barkeep"

    suspend fun latest(): ReleaseInfo {
        val res = Http.get("https://api.github.com/repos/$REPO/releases/latest", mapOf("Accept" to "application/vnd.github+json"))
        if (!res.ok) throw IllegalStateException("HTTP ${res.code}")
        val o = AppJson.parseToJsonElement(res.body).jsonObject
        fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val apk = (o["assets"] as? JsonArray).orEmpty().map { it.jsonObject }.firstOrNull { it.s("name").endsWith(".apk") }
        return ReleaseInfo(
            version = o.s("tag_name").removePrefix("v"),
            notes = o.s("body"),
            apkUrl = apk?.s("browser_download_url")?.ifEmpty { null },
            apkSize = (apk?.get("size") as? JsonPrimitive)?.longOrNull ?: 0L,
            pageUrl = o.s("html_url"),
        )
    }

    /** "1.10.0" > "1.9.2"; development builds ("0.0.12-dev") are always older than real releases. */
    fun isNewer(remote: String, current: String): Boolean {
        fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val a = parts(remote)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return current.contains('-') && !remote.contains('-')
    }

    /** Release notes in the user's language: picks the "Deutsch" or "English" block if both exist. */
    fun notesFor(notes: String, lang: String): String {
        val clean = notes.replace("**", "").replace("\r", "")
        val de = clean.indexOf("Deutsch")
        val en = clean.indexOf("English")
        val text = when {
            de >= 0 && en > de -> if (lang == "de") clean.substring(de + 7, en) else clean.substring(en + 7)
            else -> clean
        }
        return text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.joinToString("\n").take(1500)
    }
}
