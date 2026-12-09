package de.schnubbirunkel.barkeep.ui

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.core.os.LocaleListCompat
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/*
 * Platform layer (Android). Everything the shared UI needs from the operating system goes through
 * these functions; the web build (web/) has its own Platform.kt with the same signatures.
 */

fun nowMillis(): Long = System.currentTimeMillis()

/** Whether the background drifts (redraws every frame). */
const val ANIMATED_BACKGROUND = true

/** UI language of the app: "de" or "en". */
@Composable
fun appLang(): String {
    val l = LocalConfiguration.current.locales[0]?.language ?: "en"
    return if (l == "de") "de" else "en"
}

/** Language chosen in the settings: "" = system, "de", "en". */
fun appLanguageSetting(): String = AppCompatDelegate.getApplicationLocales().toLanguageTags()

fun setAppLanguage(tag: String) {
    AppCompatDelegate.setApplicationLocales(if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag))
}

/** Looks up a string resource outside of composition (for labels computed in callbacks). */
@Composable
fun rememberStrings(): (Int) -> String {
    val ctx = LocalContext.current
    return remember(ctx) { { id: Int -> ctx.getString(id) } }
}

/** Opens the system share sheet with plain text. */
@Composable
fun rememberShareText(): (String) -> Unit {
    val ctx = LocalContext.current
    return remember(ctx) {
        { text: String ->
            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }, null))
        }
    }
}

/** Hands the JSON backup to the user (share sheet on Android, file download on the web). */
@Composable
fun rememberExportData(): (String) -> Unit {
    val ctx = LocalContext.current
    return remember(ctx) {
        { json: String ->
            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "application/json"; putExtra(Intent.EXTRA_TEXT, json) }, null))
        }
    }
}

/** Reads a JSON backup (from the clipboard on Android, from a chosen file on the web). */
@Composable
fun rememberImportData(): ((String) -> Unit) -> Unit {
    val ctx = LocalContext.current
    return remember(ctx) {
        { onText: (String) -> Unit ->
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            onText(cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty())
        }
    }
}

/** Starts the barcode scanner; returns a function that opens it. */
@Composable
fun rememberBarcodeScanner(onCode: (String) -> Unit, onError: () -> Unit): () -> Unit {
    val ctx = LocalContext.current
    return {
        val options = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E)
            .enableAutoZoom()
            .build()
        GmsBarcodeScanning.getClient(ctx, options).startScan()
            .addOnSuccessListener { code -> code.rawValue?.let(onCode) }
            .addOnFailureListener { onError() }
    }
}

// ------------------------------------------------------------------ photos for AI recognition
typealias Photo = Bitmap

fun Photo.toImageBitmap(): ImageBitmap = asImageBitmap()

suspend fun Photo.toJpegBase64(maxSide: Int = 1024): String = withContext(Dispatchers.Default) {
    val scale = maxSide.toFloat() / maxOf(width, height)
    val b = if (scale < 1f) Bitmap.createScaledBitmap(this@toJpegBase64, (width * scale).toInt(), (height * scale).toInt(), true) else this@toJpegBase64
    val out = ByteArrayOutputStream()
    b.compress(Bitmap.CompressFormat.JPEG, 82, out)
    Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
}

class PhotoPicker(val takePhoto: () -> Unit, val pickPhoto: () -> Unit)

@Composable
fun rememberPhotoPicker(onPhoto: (Photo) -> Unit): PhotoPicker {
    val ctx = LocalContext.current
    val photoFile = remember { File(ctx.cacheDir, "scan.jpg") }
    val photoUri = remember { FileProvider.getUriForFile(ctx, ctx.packageName + ".files", photoFile) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) loadBitmap(ctx, photoUri)?.let(onPhoto) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) loadBitmap(ctx, uri)?.let(onPhoto) }
    return PhotoPicker(
        takePhoto = { camera.launch(photoUri) },
        pickPhoto = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
    )
}

private fun loadBitmap(ctx: Context, uri: Uri, maxSide: Int = 1600): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
    val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
        ?: return@runCatching null
    // camera photos are often stored sideways with an EXIF rotation tag
    val degrees = runCatching {
        ctx.contentResolver.openInputStream(uri)?.use {
            when (android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL)) {
                android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f
    }.getOrDefault(0f)
    if (degrees == 0f) bmp
    else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, android.graphics.Matrix().apply { postRotate(degrees) }, true)
}.getOrNull()

// ------------------------------------------------------------------ own recipe pictures
/** Stores an own photo for a recipe in the app's files and returns its URI (new name each time, so no stale cache). */
suspend fun saveRecipePhoto(app: android.app.Application, photo: Photo, id: String): String = withContext(Dispatchers.IO) {
    val dir = File(app.filesDir, "recipe_photos").apply { mkdirs() }
    val scale = 1280f / maxOf(photo.width, photo.height)
    val b = if (scale < 1f) Bitmap.createScaledBitmap(photo, (photo.width * scale).toInt(), (photo.height * scale).toInt(), true) else photo
    val f = File(dir, id.replace(Regex("[^a-zA-Z0-9_.-]"), "_") + "_" + System.currentTimeMillis() + ".jpg")
    f.outputStream().use { if (!b.compress(Bitmap.CompressFormat.JPEG, 86, it)) throw java.io.IOException("JPEG") }
    Uri.fromFile(f).toString()
}

/** Deletes an own recipe photo stored by [saveRecipePhoto]; other URIs are left alone. */
fun deleteRecipePhoto(app: android.app.Application, uri: String) {
    val dir = File(app.filesDir, "recipe_photos")
    val path = runCatching { Uri.parse(uri).path }.getOrNull() ?: return
    val f = File(path)
    if (uri.startsWith("file:") && f.parentFile?.canonicalPath == dir.canonicalPath) f.delete()
}

// ------------------------------------------------------------------ in-app updates
/** Android installs updates itself; the web version is updated by its service worker. */
const val SUPPORTS_APP_UPDATE = true

class NeedsInstallPermission : Exception("NEEDS_INSTALL_PERMISSION")

class UpdateInstaller(val install: suspend (url: String, size: Long, onProgress: (Float) -> Unit) -> Unit)

/** Downloads the APK into the cache and hands it to the system installer (data stays, same signature). */
@Composable
fun rememberUpdateInstaller(): UpdateInstaller {
    val ctx = LocalContext.current
    return remember(ctx) {
        UpdateInstaller { url, size, onProgress ->
            val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
            val apk = File(dir, "Barkeep-update.apk")
            if (!(apk.exists() && size > 0 && apk.length() == size)) {
                withContext(Dispatchers.IO) {
                    val tmp = File(dir, "download.tmp")
                    val c = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                        instanceFollowRedirects = true; connectTimeout = 15000; readTimeout = 60000
                        setRequestProperty("User-Agent", "Barkeep-Android")
                    }
                    try {
                        if (c.responseCode !in 200..299) throw IllegalStateException("HTTP ${c.responseCode}")
                        val total = c.contentLengthLong.takeIf { it > 0 } ?: size
                        c.inputStream.use { input ->
                            tmp.outputStream().use { out ->
                                val buf = ByteArray(64 * 1024)
                                var done = 0L
                                while (true) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    out.write(buf, 0, n)
                                    done += n
                                    if (total > 0) withContext(Dispatchers.Main) { onProgress((done.toFloat() / total).coerceAtMost(1f)) }
                                }
                            }
                        }
                    } finally { c.disconnect() }
                    apk.delete()
                    tmp.renameTo(apk)
                }
            }
            onProgress(1f)
            if (android.os.Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
                ctx.startActivity(
                    Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                throw NeedsInstallPermission()
            }
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", apk)
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}

/** Opens a web page (e.g. the release page). */
@Composable
fun rememberOpenUrl(): (String) -> Unit {
    val ctx = LocalContext.current
    return remember(ctx) { { url: String -> ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
}

// ------------------------------------------------------------------ product picture cut-outs
/** Android syncs the data between devices through the user's Google Drive (hidden app folder). */
const val SUPPORTS_CLOUD_SYNC = true

/** Android removes picture backgrounds on the device (ML Kit subject segmentation). */
const val SUPPORTS_CUTOUTS = true

/**
 * Downloads a product/ingredient photo, removes the background, trims it and stores a PNG.
 * Returns a file URI for Coil, or null if the photo has no clear subject.
 * Throws on network or ML Kit problems so the caller can try again later.
 */
suspend fun createCutout(app: android.app.Application, imageUrl: String, id: String): String? = withContext(Dispatchers.IO) {
    val dir = File(app.filesDir, "cutouts").apply { mkdirs() }
    val out = File(dir, id.replace(Regex("[^a-zA-Z0-9_.-]"), "_") + ".png")
    val bytes = (if (imageUrl.startsWith("file:")) {
        File(Uri.parse(imageUrl).path ?: return@withContext null).takeIf { it.exists() }?.readBytes()
    } else run {
        val c = (java.net.URL(imageUrl).openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = 15000; readTimeout = 20000; instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Barkeep/${de.schnubbirunkel.barkeep.BuildConfig.VERSION_NAME} (https://github.com/Schnubbirunkel/Barkeep; Android app)")
        }
        try {
            when (c.responseCode) {
                in 200..299 -> c.inputStream.use { it.readBytes() }
                404, 410 -> null // picture gone: not suitable
                else -> throw java.io.IOException("HTTP ${c.responseCode}")
            }
        } finally { c.disconnect() }
    }) ?: return@withContext null
    val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext null
    val scale = 768f / maxOf(src.width, src.height)
    val input = if (scale < 1f) Bitmap.createScaledBitmap(src, (src.width * scale).toInt(), (src.height * scale).toInt(), true) else src
    val fg = segmentForeground(input) ?: return@withContext null // throws if ML Kit is not ready
    val trimmed = trimTransparent(fg, input.width * input.height) ?: return@withContext null
    out.outputStream().use { trimmed.compress(Bitmap.CompressFormat.PNG, 100, it) }
    Uri.fromFile(out).toString() + "?v=" + out.lastModified()
}

private suspend fun segmentForeground(b: Bitmap): Bitmap? = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
    val options = com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions.Builder().enableForegroundBitmap().build()
    val client = com.google.mlkit.vision.segmentation.subject.SubjectSegmentation.getClient(options)
    client.process(com.google.mlkit.vision.common.InputImage.fromBitmap(b, 0))
        .addOnSuccessListener { r ->
            if (cont.isActive) cont.resumeWith(Result.success(r.foregroundBitmap)) // null = no subject
        }
        .addOnFailureListener { e -> if (cont.isActive) cont.resumeWith(Result.failure(e)) }
}

/** Crops to the visible subject; rejects results where almost nothing (or everything) survived. */
private fun trimTransparent(b: Bitmap, sourceArea: Int): Bitmap? {
    val w = b.width
    val h = b.height
    val px = IntArray(w * h)
    b.getPixels(px, 0, w, 0, 0, w, h)
    var minX = w; var minY = h; var maxX = -1; var maxY = -1; var solid = 0
    for (y in 0 until h) for (x in 0 until w) {
        if ((px[y * w + x] ushr 24) > 40) {
            solid++
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
        }
    }
    if (maxX < 0) return null
    val ratio = solid.toFloat() / sourceArea
    if (ratio < 0.03f || ratio > 0.92f) return null
    val pad = (maxOf(maxX - minX, maxY - minY) * 0.04f).toInt()
    val x0 = (minX - pad).coerceAtLeast(0)
    val y0 = (minY - pad).coerceAtLeast(0)
    val x1 = (maxX + pad).coerceAtMost(w - 1)
    val y1 = (maxY + pad).coerceAtMost(h - 1)
    return Bitmap.createBitmap(b, x0, y0, x1 - x0 + 1, y1 - y0 + 1)
}
