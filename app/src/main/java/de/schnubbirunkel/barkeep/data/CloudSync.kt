package de.schnubbirunkel.barkeep.data

import android.accounts.Account
import android.app.Activity
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.add
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/*
 * Optional sync of the user data between devices through the user's own Google Drive.
 *
 * Everything lives in the hidden app folder of Drive (scope drive.appdata): the user cannot see or edit
 * those files in Drive, and Barkeep cannot see anything else there. No own server, no client id in the code:
 * Google identifies the app by package name + signing certificate (OAuth client of type Android).
 *
 * Remote files: "barkeep-user.json" (all user data except the AI key, appProperty changedAt = time of the
 * last local change) and "img/<folder>/<name>" for own recipe photos and picture cut-outs that the data refers to.
 * Conflicts (changed on two devices before syncing): the newer change wins, the other version is kept
 * as a backup file in the app's files (sync-backup-*.json).
 */

private const val SCOPE = "https://www.googleapis.com/auth/drive.appdata"
private const val JSON_NAME = "barkeep-user.json"
private const val IMG_PREFIX = "img/"
private val IMAGE_DIRS = listOf("recipe_photos", "cutouts")

/** "file:///data/user/0/…/files/cutouts/rum.png?v=1" → (cutouts, rum.png); the path differs between devices. */
private val IMAGE_REF = Regex("""file://[^"]*?/files/(recipe_photos|cutouts)/([^"?/]+)""")

class NeedsSignInException : Exception("NEEDS_SIGN_IN")

@Serializable
internal data class SyncMeta(
    val account: String? = null,
    /** Drive version of barkeep-user.json at the last sync, -1 = never synced with this account. */
    val remoteVersion: Long = -1,
    val dirty: Boolean = false,
    val localChangedAt: Long = 0,
    val lastSync: Long = 0,
)

internal data class RemoteFile(val id: String, val name: String, val version: Long, val md5: String?, val changedAt: Long)

class CloudSync(context: Context, private val store: UserStore, metaFile: String = "user.json.sync") {
    private val app = context.applicationContext
    private val metaPath = File(app.filesDir, metaFile)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var pending: Job? = null
    @Volatile private var changes = 0L

    @Volatile private var meta: SyncMeta = runCatching { AppJson.decodeFromString<SyncMeta>(metaPath.readText()) }.getOrDefault(SyncMeta())

    private val _state = MutableStateFlow(CloudState(account = meta.account, lastSync = meta.lastSync))
    val state: StateFlow<CloudState> = _state.asStateFlow()

    init {
        store.onLocalChange = {
            changes++
            val wasDirty = meta.dirty
            meta = meta.copy(dirty = true, localChangedAt = System.currentTimeMillis())
            if (!wasDirty) saveMeta()
            if (meta.account != null) schedule(15_000)
        }
    }

    private fun saveMeta() {
        runCatching {
            val tmp = File(metaPath.parentFile, metaPath.name + ".tmp")
            tmp.writeText(AppJson.encodeToString(SyncMeta.serializer(), meta))
            tmp.renameTo(metaPath)
        }
    }

    fun syncNow() = schedule(0)

    /** App came to the front: fetch changes made on the other device. */
    fun onForeground() = schedule(0)

    /** App goes to the background: send pending changes right away. */
    fun onBackground() { if (meta.dirty) schedule(0) }

    private fun schedule(delayMs: Long) {
        if (meta.account == null) return
        pending?.cancel()
        // only the waiting is cancelled by newer requests; a sync that already started always finishes
        pending = scope.launch {
            delay(delayMs)
            scope.launch { lock.withLock { runSync() } }
        }
    }

    private suspend fun runSync() {
        if (meta.account == null) return
        _state.update { it.copy(syncing = true) }
        try {
            syncOnce()
            _state.update { it.copy(syncing = false, error = null, needsSignIn = false, lastSync = meta.lastSync) }
        } catch (e: NeedsSignInException) {
            _state.update { it.copy(syncing = false, needsSignIn = true, error = null) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            _state.update { it.copy(syncing = false) }
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(syncing = false, error = e.message ?: e.javaClass.simpleName) }
        }
    }

    // ------------------------------------------------------------------ sign-in

    internal fun authRequest(): AuthorizationRequest {
        val b = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE)))
        meta.account?.let { b.setAccount(Account(it, "com.google")) }
        return b.build()
    }

    /** The user allowed access in the Google dialog: remember the account and sync for the first time. */
    internal fun connected(token: String?) {
        scope.launch {
            lock.withLock {
                try {
                    val t = token ?: throw IOException("no access token")
                    val email = Drive(t).about()
                    if (email != meta.account) meta = SyncMeta(account = email, dirty = true, localChangedAt = meta.localChangedAt)
                    saveMeta()
                    _state.value = CloudState(account = email, lastSync = meta.lastSync)
                } catch (e: Exception) {
                    _state.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
                    return@withLock
                }
                runSync()
            }
        }
    }

    internal fun signInFailed(e: Throwable?) {
        if (e != null) _state.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
    }

    /** Stops syncing on this device. Data here and in the account stays. */
    fun signOut() {
        pending?.cancel()
        scope.launch {
            lock.withLock {
                runCatching { revoke(freshToken()) }
                meta = SyncMeta(dirty = meta.dirty, localChangedAt = meta.localChangedAt)
                saveMeta()
                _state.value = CloudState()
            }
        }
    }

    private suspend fun freshToken(): String {
        if (meta.account == null) throw NeedsSignInException()
        val r = Identity.getAuthorizationClient(app).authorize(authRequest()).await()
        if (r.hasResolution()) throw NeedsSignInException()
        return r.accessToken ?: throw NeedsSignInException()
    }

    private suspend fun revoke(token: String) = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("https://oauth2.googleapis.com/revoke")
            .post(okhttp3.FormBody.Builder().add("token", token).build()).build()
        http.newCall(req).execute().close()
    }

    // ------------------------------------------------------------------ sync

    private suspend fun syncOnce() {
        val drive = Drive(freshToken())
        val files = drive.list()
        val remote = files[JSON_NAME]
        val m = meta
        when {
            remote == null -> push(drive, files)
            m.remoteVersion < 0 -> {
                // first sync with this account on this device: keep whichever side has data, else the newer one
                val local = store.state.value
                when {
                    local.isBlank() -> pull(drive, files, remote, backup = false)
                    else -> {
                        val text = drive.download(remote.id)
                        val remoteData = runCatching { decode(text) }.getOrNull()
                        if (remoteData == null || remoteData.isBlank() || m.localChangedAt > remote.changedAt) push(drive, files)
                        else pull(drive, files, remote, backup = true, text = text)
                    }
                }
            }
            remote.version != m.remoteVersion && !m.dirty -> pull(drive, files, remote, backup = false)
            remote.version != m.remoteVersion -> {
                if (remote.changedAt > m.localChangedAt) pull(drive, files, remote, backup = true) else push(drive, files)
            }
            m.dirty -> push(drive, files)
            else -> {
                meta = m.copy(lastSync = System.currentTimeMillis())
                saveMeta()
            }
        }
    }

    private suspend fun push(drive: Drive, files: Map<String, RemoteFile>) {
        val startChanges = changes
        val changedAt = meta.localChangedAt.takeIf { it > 0 } ?: System.currentTimeMillis()
        val data = store.state.value
        val text = AppJson.encodeToString(UserData.serializer(), data.copy(settings = data.settings.copy(aiKey = "")))
        val refs = imageRefs(text)
        // pictures first, so the other device never sees data that points to missing pictures
        for ((dir, name) in refs) {
            val f = File(File(app.filesDir, dir), name)
            if (!f.exists()) continue
            val remoteName = IMG_PREFIX + dir + "/" + name
            val r = files[remoteName]
            if (r == null) drive.create(remoteName, f.asRequestBody(mime(name)), emptyMap())
            else if (r.md5 != md5(f)) drive.update(r.id, f.asRequestBody(mime(name)), emptyMap())
        }
        val body = text.toRequestBody(JSON)
        val props = mapOf("changedAt" to changedAt.toString())
        val existing = files[JSON_NAME]
        val version = if (existing == null) drive.create(JSON_NAME, body, props) else drive.update(existing.id, body, props)
        val wanted = refs.map { IMG_PREFIX + it.first + "/" + it.second }.toSet()
        files.values.filter { it.name.startsWith(IMG_PREFIX) && it.name !in wanted }.forEach { runCatching { drive.delete(it.id) } }
        meta = meta.copy(remoteVersion = version, dirty = changes != startChanges, lastSync = System.currentTimeMillis())
        saveMeta()
    }

    private suspend fun pull(drive: Drive, files: Map<String, RemoteFile>, remote: RemoteFile, backup: Boolean, text: String? = null) {
        val startChanges = changes
        val raw = text ?: drive.download(remote.id)
        val local = localizePaths(raw)
        val incoming = decode(local)
        for ((dir, name) in imageRefs(local)) {
            val r = files[IMG_PREFIX + dir + "/" + name] ?: continue
            val f = File(File(app.filesDir, dir).apply { mkdirs() }, name)
            if (f.exists() && md5(f) == r.md5) continue
            val tmp = File(f.parentFile, "$name.sync")
            drive.downloadTo(r.id, tmp)
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        }
        if (changes != startChanges) {
            // edited here while downloading: decide again on the next round
            schedule(2_000)
            return
        }
        val current = store.state.value
        if (backup) writeBackup(current)
        store.replaceFromSync(incoming.copy(settings = incoming.settings.copy(aiKey = current.settings.aiKey)))
        meta = meta.copy(remoteVersion = remote.version, dirty = false, localChangedAt = remote.changedAt, lastSync = System.currentTimeMillis())
        saveMeta()
    }

    private fun decode(text: String): UserData = AppJson.decodeFromString(UserData.serializer(), text)

    private fun writeBackup(data: UserData) {
        runCatching {
            File(app.filesDir, "sync-backup-${System.currentTimeMillis()}.json").writeText(AppJson.encodeToString(UserData.serializer(), data))
            app.filesDir.listFiles { f -> f.name.startsWith("sync-backup-") }.orEmpty()
                .sortedByDescending { it.name }.drop(5).forEach { it.delete() }
        }
    }

    private fun imageRefs(json: String): Set<Pair<String, String>> =
        IMAGE_REF.findAll(json).map { it.groupValues[1] to it.groupValues[2] }.toSet()

    /** Points picture URIs from the other device to the same files on this device. */
    private fun localizePaths(json: String): String =
        IMAGE_REF.replace(json) { m -> android.net.Uri.fromFile(File(File(app.filesDir, m.groupValues[1]), m.groupValues[2])).toString() }

    private fun mime(name: String) = (if (name.endsWith(".png")) "image/png" else "image/jpeg").toMediaType()

    private fun md5(f: File): String {
        val d = MessageDigest.getInstance("MD5")
        f.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = input.read(buf); if (n < 0) break; d.update(buf, 0, n) }
        }
        return d.digest().joinToString("") { "%02x".format(it) }
    }

    // ------------------------------------------------------------------ Drive REST v3

    private inner class Drive(private var token: String) {
        private val base = "https://www.googleapis.com/drive/v3"
        private val upload = "https://www.googleapis.com/upload/drive/v3"

        private suspend fun call(build: Request.Builder.() -> Unit): okhttp3.Response = withContext(Dispatchers.IO) {
            fun send(): okhttp3.Response = http.newCall(Request.Builder().apply(build).header("Authorization", "Bearer $token").build()).execute()
            var res = send()
            if (res.code == 401) {
                // token expired or revoked: drop it from the cache and ask Google for a new one
                res.close()
                runCatching { GoogleAuthUtil.clearToken(app, token) }
                token = this@CloudSync.freshToken()
                res = send()
            }
            if (!res.isSuccessful) {
                val msg = res.body?.string().orEmpty()
                res.close()
                val reason = runCatching {
                    (AppJson.parseToJsonElement(msg).jsonObject["error"]?.jsonObject?.get("message") as? JsonPrimitive)?.contentOrNull
                }.getOrNull()
                throw IOException("Google Drive: HTTP ${res.code}" + (reason?.let { " – $it" } ?: ""))
            }
            res
        }

        private suspend fun json(build: Request.Builder.() -> Unit): JsonObject =
            call(build).use { AppJson.parseToJsonElement(it.body?.string().orEmpty()).jsonObject }

        suspend fun about(): String {
            val o = json { url("$base/about?fields=user(emailAddress)") }
            return o["user"]?.jsonObject?.s("emailAddress")?.ifEmpty { null } ?: throw IOException("no account")
        }

        suspend fun list(): Map<String, RemoteFile> {
            val out = HashMap<String, RemoteFile>()
            var page: String? = null
            do {
                val q = "$base/files?spaces=appDataFolder&pageSize=1000&fields=nextPageToken,files(id,name,version,md5Checksum,appProperties)" +
                    (page?.let { "&pageToken=" + java.net.URLEncoder.encode(it, "UTF-8") } ?: "")
                val o = json { url(q) }
                (o["files"] as? JsonArray).orEmpty().map { it.jsonObject }.forEach { f ->
                    val name = f.s("name")
                    val changedAt = (f["appProperties"] as? JsonObject)?.s("changedAt")?.toLongOrNull() ?: 0L
                    val rf = RemoteFile(f.s("id"), name, f.s("version").toLongOrNull() ?: 0L, f.s("md5Checksum").ifEmpty { null }, changedAt)
                    // duplicates (two devices creating at once): keep the newest version
                    if ((out[name]?.version ?: -1) < rf.version) out[name] = rf
                }
                page = o.s("nextPageToken").ifEmpty { null }
            } while (page != null)
            return out
        }

        suspend fun download(id: String): String = call { url("$base/files/$id?alt=media") }.use { it.body?.string().orEmpty() }

        suspend fun downloadTo(id: String, target: File) {
            call { url("$base/files/$id?alt=media") }.use { res ->
                withContext(Dispatchers.IO) { target.outputStream().use { out -> res.body?.byteStream()?.copyTo(out) } }
            }
        }

        /** Returns the new Drive version of the file. */
        suspend fun create(name: String, media: RequestBody, props: Map<String, String>): Long {
            val meta = buildJsonObject {
                put("name", name)
                putJsonArray("parents") { add("appDataFolder") }
                putJsonObject("appProperties") { props.forEach { (k, v) -> put(k, v) } }
            }
            return json { url("$upload/files?uploadType=multipart&fields=id,version").post(multipart(meta, media)) }.s("version").toLongOrNull() ?: 0L
        }

        suspend fun update(id: String, media: RequestBody, props: Map<String, String>): Long {
            val meta = buildJsonObject { putJsonObject("appProperties") { props.forEach { (k, v) -> put(k, v) } } }
            return json { url("$upload/files/$id?uploadType=multipart&fields=id,version").patch(multipart(meta, media)) }.s("version").toLongOrNull() ?: 0L
        }

        suspend fun delete(id: String) { call { url("$base/files/$id").delete() }.close() }

        private fun multipart(meta: JsonObject, media: RequestBody): RequestBody =
            MultipartBody.Builder().setType("multipart/related".toMediaType())
                .addPart(meta.toString().toRequestBody(JSON))
                .addPart(media)
                .build()
    }

    private companion object {
        val JSON = "application/json; charset=UTF-8".toMediaType()
        val http: OkHttpClient by lazy {
            OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()
        }
    }
}

private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()

/** Nothing the user collected yet (fresh install). */
private fun UserData.isBlank() = inventory.isEmpty() && bottles.isEmpty() && custom.isEmpty() && savedOnline.isEmpty() &&
    shopping.isEmpty() && ratings.isEmpty() && hidden.isEmpty() && recipeImages.isEmpty() && folders.values.all { it.isEmpty() }

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
    addOnSuccessListener { if (c.isActive) c.resume(it) }
    addOnFailureListener { if (c.isActive) c.resumeWithException(it) }
    addOnCanceledListener { c.cancel() }
}

/** Opens Google's dialog (pick account, allow access to the app folder in Drive) and connects the sync. */
@Composable
fun rememberCloudSignIn(cloud: CloudSync): () -> Unit {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        val data = res.data
        if (res.resultCode == Activity.RESULT_OK && data != null) {
            runCatching { Identity.getAuthorizationClient(ctx).getAuthorizationResultFromIntent(data) }
                .onSuccess { cloud.connected(it.accessToken) }
                .onFailure { cloud.signInFailed(it) }
        }
    }
    return remember(cloud, launcher) {
        val signIn: () -> Unit = {
            scope.launch {
                runCatching { Identity.getAuthorizationClient(ctx).authorize(cloud.authRequest()).await() }
                    .onSuccess { r ->
                        val pi = r.pendingIntent
                        if (r.hasResolution() && pi != null) launcher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                        else cloud.connected(r.accessToken)
                    }
                    .onFailure { cloud.signInFailed(it) }
            }
        }
        signIn
    }
}
