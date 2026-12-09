package de.schnubbirunkel.barkeep.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.schnubbirunkel.barkeep.ai.AiException
import de.schnubbirunkel.barkeep.ai.CocktailGuess
import de.schnubbirunkel.barkeep.ai.VisionClient
import de.schnubbirunkel.barkeep.data.Catalog
import de.schnubbirunkel.barkeep.data.CocktailDb
import de.schnubbirunkel.barkeep.data.BarcodeLookup
import de.schnubbirunkel.barkeep.data.Bottle
import de.schnubbirunkel.barkeep.data.ProductInfo
import de.schnubbirunkel.barkeep.data.DownloadedSources
import de.schnubbirunkel.barkeep.data.SourceIds
import de.schnubbirunkel.barkeep.data.LocalData
import de.schnubbirunkel.barkeep.data.LocalizedText
import de.schnubbirunkel.barkeep.data.Recipe
import de.schnubbirunkel.barkeep.data.RecipeIngredient
import de.schnubbirunkel.barkeep.data.RecipeSource
import de.schnubbirunkel.barkeep.data.Settings
import de.schnubbirunkel.barkeep.data.ShoppingItem
import de.schnubbirunkel.barkeep.data.UserData
import de.schnubbirunkel.barkeep.data.UserStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface BarcodeState {
    data object Idle : BarcodeState
    data object Looking : BarcodeState
    /** product may be null when the barcode is unknown */
    data class Result(val barcode: String, val product: ProductInfo?, val ingredientId: String?) : BarcodeState
    data class Error(val message: String) : BarcodeState
}

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    /** [manual]: started from settings – show even if the user skipped this version */
    data class Available(val release: de.schnubbirunkel.barkeep.data.ReleaseInfo, val manual: Boolean) : UpdateState
    data class Error(val message: String) : UpdateState
}

sealed interface ScanState {
    data object Idle : ScanState
    data object Working : ScanState
    data class Cocktail(val guess: CocktailGuess, val match: Recipe?) : ScanState
    data class Ingredients(val ids: List<String>) : ScanState
    data class Error(val message: String) : ScanState
}

/** An ingredient from recipes that is not in the catalog. */
data class ExtraIngredient(val id: String, val name: String, val uses: Int)

class AppViewModel @JvmOverloads constructor(
    private val app: Application,
    storeFile: String = "user.json",
    private val autoDownload: Boolean = true,
) : AndroidViewModel(app) {
    private val local = LocalData(app)
    val catalog: Catalog = local.catalog
    private val store = UserStore(app, storeFile)
    val user: StateFlow<UserData> = store.state
    /** Optional sync through the user's Google Drive (Android only). */
    val cloud = de.schnubbirunkel.barkeep.data.CloudSync(app, store, "$storeFile.sync")
    private val cdb = CocktailDb { user.value.settings.cocktailDbKey }

    /** Online recipes seen in this session (search results, lookups). */
    private val onlineCache = mutableMapOf<String, Recipe>()

    private val downloads = DownloadedSources(app, catalog)
    private val sourceData = MutableStateFlow<Map<String, List<Recipe>>>(emptyMap())

    init {
        viewModelScope.launch(Dispatchers.IO) {
            sourceData.value = listOf(SourceIds.COCKTAILDB, SourceIds.COMMUNITY)
                .filter { downloads.isDownloaded(it) }.associateWith { downloads.load(it) }
        }
    }

    val allRecipes: StateFlow<List<Recipe>> = combine(user, sourceData) { u, src -> buildAll(u, src) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, buildAll(user.value, emptyMap()))

    private fun buildAll(u: UserData, src: Map<String, List<Recipe>>): List<Recipe> {
        // Photos from TheCocktailDB are reused for every recipe with the same name.
        val photos = HashMap<String, String>()
        (src[SourceIds.COCKTAILDB].orEmpty() + u.savedOnline).forEach { r -> r.imageUrl?.let { photos.getOrPut(photoKey(r.name)) { it } } }
        val seen = HashSet<String>()
        val out = ArrayList<Recipe>()
        fun addAll(list: List<Recipe>) = list.forEach { r ->
            if (seen.add(Catalog.norm(r.name))) {
                val photo = if (r.imageUrl == null) photos[photoKey(r.name)] ?: r.nameDe?.let { photos[photoKey(it)] } else null
                out += if (photo != null) r.copy(imageUrl = photo) else r
            }
        }
        addAll(u.custom)
        addAll(local.recipes)
        if (SourceIds.COCKTAILDB in u.settings.sources) addAll(src[SourceIds.COCKTAILDB].orEmpty())
        addAll(u.savedOnline)
        if (SourceIds.COMMUNITY in u.settings.sources) addAll(src[SourceIds.COMMUNITY].orEmpty())
        return if (u.settings.showAlcoholic) out else out.filter { !it.isAlcoholic }
    }

    /** Ingredients used by recipes that the catalog does not know, most used first – so every one can be added to the bar. */
    val extraIngredients: StateFlow<List<ExtraIngredient>> = allRecipes.map { list ->
        val counts = HashMap<String, Int>()
        val names = HashMap<String, String>()
        list.forEach { r ->
            r.ingredients.forEach { ing ->
                val id = catalog.idOf(ing)
                if (id.startsWith("x:") && id.length > 3 && !id.startsWith("x:*")) {
                    counts[id] = (counts[id] ?: 0) + 1
                    names.getOrPut(id) { (ing.name ?: id.removePrefix("x:")).trim().replaceFirstChar { it.uppercase() } }
                }
            }
        }
        counts.entries.sortedByDescending { it.value }.map { ExtraIngredient(it.key, names.getValue(it.key), it.value) }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private fun photoKey(name: String) = Catalog.spelling(Catalog.norm(name)).replace(Regex("[^a-z0-9]"), "")

    // ---------- downloadable sources ----------
    /** source id -> progress 0..1, or null if idle */
    private val _downloading = MutableStateFlow<Map<String, Float>>(emptyMap())
    val downloading: StateFlow<Map<String, Float>> = _downloading.asStateFlow()
    private val _downloadMessage = MutableStateFlow<String?>(null)
    val downloadMessage: StateFlow<String?> = _downloadMessage.asStateFlow()
    fun consumeDownloadMessage() { _downloadMessage.value = null }

    fun sourceCount(id: String): Int = sourceData.value[id]?.size ?: 0

    fun setSource(id: String, enabled: Boolean) {
        if (!enabled) {
            updateSettings { it.copy(sources = it.sources - id) }
            return
        }
        if (downloads.isDownloaded(id) && sourceData.value[id].orEmpty().isNotEmpty()) {
            updateSettings { it.copy(sources = it.sources + id) }
            return
        }
        downloadSource(id)
    }

    fun downloadSource(id: String, quiet: Boolean = false) {
        if (id in _downloading.value) return
        _downloading.value = _downloading.value + (id to 0f)
        viewModelScope.launch {
            try {
                val progress: (Float) -> Unit = { p -> _downloading.value = _downloading.value + (id to p) }
                val n = if (id == SourceIds.COCKTAILDB) downloads.downloadCocktailDb(user.value.settings.cocktailDbKey, progress)
                else downloads.downloadCommunity(progress)
                val list = withContext(Dispatchers.IO) { downloads.load(id) }
                sourceData.value = sourceData.value + (id to list)
                updateSettings { it.copy(sources = it.sources + id, communityFormat = if (id == SourceIds.COMMUNITY) 2 else it.communityFormat) }
                if (!quiet) _downloadMessage.value = "OK:$n"
            } catch (e: Exception) {
                if (!quiet) _downloadMessage.value = "ERR:" + (e.message ?: e::class.simpleName.orEmpty())
            } finally {
                _downloading.value = _downloading.value - id
            }
        }
    }

    fun deleteSource(id: String) {
        downloads.delete(id)
        sourceData.value = sourceData.value - id
        updateSettings { it.copy(sources = it.sources - id) }
    }

    val localRecipes: List<Recipe> get() = local.recipes

    fun recipe(id: String): Recipe? = allRecipes.value.firstOrNull { it.id == id } ?: rawRecipe(id)

    private fun rawRecipe(id: String): Recipe? =
        user.value.custom.firstOrNull { it.id == id }
            ?: local.recipes.firstOrNull { it.id == id }
            ?: user.value.savedOnline.firstOrNull { it.id == id }
            ?: onlineCache[id]
            ?: sourceData.value.values.firstNotNullOfOrNull { l -> l.firstOrNull { it.id == id } }

    suspend fun loadRecipe(id: String): Recipe? {
        recipe(id)?.let { if (it.ingredients.isNotEmpty()) return it }
        if (!id.startsWith(CocktailDb.PREFIX)) return null
        return runCatching { cdb.lookup(id) }.getOrNull()?.also { onlineCache[it.id] = it }
    }

    // ---------- local search (background) ----------
    data class SearchQuery(val text: String = "", val type: String = "", val spirit: String = "", val style: String = "", val onlyMakeable: Boolean = false, val lang: String = "en")

    private val searchQuery = MutableStateFlow(SearchQuery())
    fun setSearch(q: SearchQuery) { searchQuery.value = q }

    /** Search text per recipe id, built once in the background whenever the recipe set changes. */
    private val searchIndex: StateFlow<Map<String, String>?> = allRecipes
        .map { list -> HashMap<String, String>(list.size * 2).apply { list.forEach { put(it.id, de.schnubbirunkel.barkeep.ui.screens.haystack(it, catalog)) } } as Map<String, String> }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    val searchResults: StateFlow<List<Recipe>?> = combine(
        searchQuery.debounce(120), searchIndex, allRecipes, user.map { it.available }.distinctUntilChanged(),
    ) { q, index, all, inv ->
        if (index == null) return@combine null
        val words = Catalog.spelling(Catalog.norm(q.text)).split(' ').filter { it.isNotBlank() }
        val group = de.schnubbirunkel.barkeep.data.Finder.SPIRIT_GROUPS[q.spirit].orEmpty()
        val nq = Catalog.norm(q.text)
        all.asSequence()
            .filter { q.type.isEmpty() || it.type == q.type }
            .filter { q.style.isEmpty() || q.style in it.styles }
            .filter { r -> words.isEmpty() || index[r.id].orEmpty().let { h -> words.all { it in h } } }
            .filter { q.spirit.isEmpty() || it.ingredients.any { i -> catalog.idOf(i) in group } }
            .filter { !q.onlyMakeable || de.schnubbirunkel.barkeep.data.Matcher.match(it, inv, catalog).missingCount == 0 }
            .sortedWith(compareBy<Recipe> { if (nq.isNotEmpty() && Catalog.norm(it.displayName(q.lang)).startsWith(nq)) 0 else 1 }
                .thenBy { when (it.source) { "custom" -> 0; "local" -> 1; "online" -> 2; else -> 3 } }
                .thenBy { if (it.imageUrl != null) 0 else 1 }
                .thenBy { it.displayName(q.lang) })
            .toList()
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Lazily, null)

    // ---------- heavy lists for Discover / Mixbar (background) ----------
    val forYou: StateFlow<List<Recipe>> = combine(allRecipes, user.map { it.folders }.distinctUntilChanged(), user.map { it.hidden }.distinctUntilChanged()) { all, folders, hidden ->
        val favs = folders.values.flatten().distinct().mapNotNull { id -> all.firstOrNull { it.id == id } ?: rawRecipe(id) }
        de.schnubbirunkel.barkeep.data.Finder.forYou(favs, all.filter { it.id !in hidden }, catalog)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val becauseOf: StateFlow<List<Pair<Recipe, List<Recipe>>>> = combine(allRecipes, user.map { it.folders }.distinctUntilChanged(), user.map { it.hidden }.distinctUntilChanged()) { allR, folders, hidden ->
        val all = allR.filter { it.id !in hidden }
        val ids = folders.values.flatten().distinct()
        val favs = ids.mapNotNull { id -> all.firstOrNull { it.id == id } ?: rawRecipe(id) }
        favs.shuffled(kotlin.random.Random(java.time.LocalDate.now().toEpochDay())).take(2)
            .map { f -> f to de.schnubbirunkel.barkeep.data.Discovery.similar(f, all, catalog, 10).filter { s -> s.id !in ids } }
            .filter { it.second.isNotEmpty() }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val matches: StateFlow<List<de.schnubbirunkel.barkeep.data.MatchResult>?> =
        combine(allRecipes, user.map { it.available }.distinctUntilChanged(), user.map { it.hidden }.distinctUntilChanged()) { all, inv, hidden ->
            de.schnubbirunkel.barkeep.data.Matcher.all(if (hidden.isEmpty()) all else all.filter { it.id !in hidden }, inv, catalog)
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Lazily, null)

    // ---------- online search ----------
    private val _online = MutableStateFlow<List<Recipe>>(emptyList())
    val onlineResults: StateFlow<List<Recipe>> = _online.asStateFlow()
    private val _onlineError = MutableStateFlow(false)
    val onlineError: StateFlow<Boolean> = _onlineError.asStateFlow()
    private var searchJob: Job? = null

    fun searchOnline(query: String) {
        searchJob?.cancel()
        if (!user.value.settings.useOnline || query.trim().length < 2) { _online.value = emptyList(); return }
        searchJob = viewModelScope.launch {
            delay(400)
            runCatching { cdb.search(query.trim()) }
                .onSuccess { list ->
                    _onlineError.value = false
                    list.forEach { onlineCache[it.id] = it }
                    val known = allRecipes.value.map { Catalog.norm(it.name) }.toSet()
                    _online.value = list.filter { Catalog.norm(it.name) !in known }
                }
                .onFailure { _onlineError.value = true; _online.value = emptyList() }
        }
    }

    suspend fun randomOnline(): Recipe? = runCatching { cdb.random() }.getOrNull()?.also { onlineCache[it.id] = it }

    // ---------- bar inventory ----------
    fun toggleInventory(id: String) = store.update {
        it.copy(inventory = if (id in it.inventory) it.inventory - id else it.inventory + id)
    }

    fun addInventory(ids: Collection<String>) = store.update { it.copy(inventory = it.inventory + ids) }
    fun clearInventory() = store.update { it.copy(inventory = emptySet()) }

    /** Removes an ingredient from the bar, including its bottles. */
    fun removeFromBar(id: String) = store.update { u ->
        u.copy(inventory = u.inventory - id, bottles = u.bottles.filter { it.ingredientId != id })
    }

    // ---------- bottles & barcode ----------
    private val barcodeLookup = BarcodeLookup(catalog)

    /** Mixbar ingredient filter: "k:<key>" for one ingredient, "t:<word>" for everything matching a word (kept while switching tabs). */
    private val makeFilterState = androidx.compose.runtime.mutableStateOf<List<String>>(emptyList())
    var makeFilter: List<String>
        get() = makeFilterState.value
        set(v) { makeFilterState.value = v }
    private val _barcode = MutableStateFlow<BarcodeState>(BarcodeState.Idle)
    val barcode: StateFlow<BarcodeState> = _barcode.asStateFlow()
    fun resetBarcode() { _barcode.value = BarcodeState.Idle }

    fun onBarcode(code: String) {
        _barcode.value = BarcodeState.Looking
        viewModelScope.launch {
            val known = user.value.barcodeMap[code]
            val product = runCatching { barcodeLookup.lookup(code) }
            product.onSuccess { p -> _barcode.value = BarcodeState.Result(code, p, known ?: p?.ingredientId) }
                .onFailure {
                    _barcode.value = if (known != null) BarcodeState.Result(code, null, known)
                    else BarcodeState.Error(it.message ?: it::class.simpleName.orEmpty())
                }
        }
    }

    fun addBottle(name: String, brand: String, ingredientId: String, barcode: String? = null, volumeMl: Int? = null, imageUrl: String? = null) =
        store.update { u ->
            val now = nowMillis()
            u.copy(
                bottles = u.bottles + Bottle(now + u.bottles.size, name.ifBlank { catalog.name(ingredientId, "en") }, brand, ingredientId, barcode, 100, volumeMl, imageUrl, now),
                barcodeMap = if (barcode != null) u.barcodeMap + (barcode to ingredientId) else u.barcodeMap,
            )
        }

    fun updateBottle(b: Bottle) = store.update { u ->
        val old = u.bottles.firstOrNull { it.id == b.id }
        // a new picture means a new cut-out
        val cut = if (old != null && old.imageUrl != b.imageUrl) u.cutouts - ("bottle:" + b.id) else u.cutouts
        if (old != null && old.imageUrl != b.imageUrl) cutoutQueued.remove("bottle:" + b.id)
        u.copy(bottles = u.bottles.map { if (it.id == b.id) b else it }, cutouts = cut)
    }
    /** Category of an ingredient in the bar: the user's choice, else the catalog's. */
    fun categoryOf(id: String, u: UserData = user.value): String = u.categories[id] ?: catalog.category(id)

    fun setCategory(id: String, category: String) = store.update { u ->
        u.copy(categories = if (category == catalog.category(id)) u.categories - id else u.categories + (id to category))
    }

    fun removeBottle(id: Long) = store.update { u -> u.copy(bottles = u.bottles.filter { it.id != id }) }

    /** Marks the bottle empty, removes it and puts a refill on the shopping list. */
    fun bottleEmpty(b: Bottle) {
        removeBottle(b.id)
        addShopping(listOf(b.brand, b.name).filter { it.isNotBlank() }.distinct().joinToString(" "), b.ingredientId)
    }

    // ---------- favourites / folders ----------
    fun folderOf(id: String): List<String> = user.value.folders.filter { id in it.value }.keys.toList()
    fun isFavorite(id: String) = user.value.folders.values.any { id in it }

    fun setInFolder(folder: String, recipe: Recipe, inFolder: Boolean) = store.update { u ->
        val list = u.folders[folder].orEmpty()
        val newList = if (inFolder) (list + recipe.id).distinct() else list - recipe.id
        var saved = u.savedOnline
        if (recipe.source != RecipeSource.LOCAL && recipe.source != RecipeSource.CUSTOM && inFolder && saved.none { it.id == recipe.id }) saved = saved + recipe
        val folders = u.folders + (folder to newList)
        if (recipe.source != RecipeSource.LOCAL && recipe.source != RecipeSource.CUSTOM && folders.values.none { recipe.id in it }) saved = saved.filter { it.id != recipe.id }
        u.copy(folders = folders, savedOnline = saved)
    }

    fun toggleFavorite(recipe: Recipe) = setInFolder(UserData.DEFAULT_FOLDER, recipe, !isFavorite(recipe.id))

    fun createFolder(name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        store.update { if (n in it.folders) it else it.copy(folders = it.folders + (n to emptyList())) }
    }

    fun deleteFolder(name: String) = store.update {
        if (name == UserData.DEFAULT_FOLDER) it.copy(folders = it.folders + (name to emptyList())) else it.copy(folders = it.folders - name)
    }

    fun renameFolder(old: String, new: String) = store.update {
        val n = new.trim()
        if (n.isEmpty() || n in it.folders || old == UserData.DEFAULT_FOLDER) it
        else it.copy(folders = it.folders.entries.associate { (k, v) -> (if (k == old) n else k) to v })
    }

    // ---------- ratings & hidden drinks ----------
    /** 1..5 stars; 0 removes the rating. */
    fun rate(id: String, stars: Int) = store.update { u ->
        u.copy(ratings = if (stars <= 0) u.ratings - id else u.ratings + (id to stars.coerceIn(1, 5)))
    }

    fun setHidden(id: String, hide: Boolean) = store.update { u -> u.copy(hidden = if (hide) u.hidden + id else u.hidden - id) }

    // ---------- own recipe pictures ----------
    private fun replaceRecipeImage(id: String, value: String?) {
        val old = user.value.recipeImages[id]
        store.update { u -> u.copy(recipeImages = if (value == null) u.recipeImages - id else u.recipeImages + (id to value)) }
        if (old != null && old != value) deleteRecipePhoto(app, old)
    }

    /** Own photo (camera/gallery) for a recipe; reports success. */
    suspend fun setRecipePhoto(id: String, photo: Photo): Boolean =
        runCatching { saveRecipePhoto(app, photo, id) }.onSuccess { replaceRecipeImage(id, it) }.isSuccess

    fun setRecipeImageUrl(id: String, url: String) { url.trim().takeIf { it.startsWith("http") }?.let { replaceRecipeImage(id, it) } }
    fun setRecipeDrawing(id: String) = replaceRecipeImage(id, "")
    fun resetRecipeImage(id: String) = replaceRecipeImage(id, null)

    // ---------- custom recipes ----------
    fun saveCustom(recipe: Recipe) = store.update { u ->
        val r = recipe.copy(source = RecipeSource.CUSTOM)
        u.copy(custom = listOf(r) + u.custom.filter { it.id != r.id })
    }

    fun deleteCustom(id: String) {
        user.value.recipeImages[id]?.let { deleteRecipePhoto(app, it) }
        deleteCustomData(id)
    }

    private fun deleteCustomData(id: String) = store.update { u ->
        u.copy(custom = u.custom.filter { it.id != id }, folders = u.folders.mapValues { (_, v) -> v - id }, recipeImages = u.recipeImages - id)
    }

    // ---------- shopping list ----------
    fun addShopping(text: String, ingredientId: String? = null) {
        val t = text.trim()
        if (t.isEmpty()) return
        store.update { u ->
            if (u.shopping.any { (ingredientId != null && it.ingredientId == ingredientId) || it.text.equals(t, true) }) u
            else u.copy(shopping = u.shopping + ShoppingItem(nowMillis() + u.shopping.size, t, false, ingredientId))
        }
    }

    fun addMissingToShopping(ids: List<String>, lang: String) = ids.forEach { addShopping(catalog.name(it, lang), it) }

    fun toggleShopping(id: Long) = store.update { u ->
        u.copy(shopping = u.shopping.map { if (it.id == id) it.copy(done = !it.done) else it })
    }

    fun removeShopping(id: Long) = store.update { u -> u.copy(shopping = u.shopping.filter { it.id != id }) }

    /** Moves checked items into the bar and removes them from the list. */
    fun checkoutShopping() = store.update { u ->
        val bought = u.shopping.filter { it.done }
        val ids = bought.map { it.ingredientId ?: catalog.idForText(it.text) }
        u.copy(
            shopping = u.shopping.filter { !it.done },
            inventory = u.inventory + ids.filter { id -> u.bottles.none { it.ingredientId == id } },
        )
    }

    // ---------- settings ----------
    fun updateSettings(block: (Settings) -> Settings) = store.update { it.copy(settings = block(it.settings)) }
    fun setOnboarded() = store.update { it.copy(onboarded = true) }
    fun exportData(): String = store.export()
    fun importData(text: String): Boolean = runCatching { store.import(text) }.isSuccess

    // ---------- AI photo recognition ----------
    private val _scan = MutableStateFlow<ScanState>(ScanState.Idle)
    val scan: StateFlow<ScanState> = _scan.asStateFlow()

    fun resetScan() { _scan.value = ScanState.Idle }

    fun scanImage(photo: Photo, ingredientsMode: Boolean, lang: String) {
        val s = user.value.settings
        if (s.aiKey.isBlank() && s.aiProvider != "custom") { _scan.value = ScanState.Error("NO_KEY"); return }
        _scan.value = ScanState.Working
        viewModelScope.launch {
            try {
                val b64 = photo.toJpegBase64()
                val client = VisionClient(s.aiProvider, s.aiKey, s.aiModel, s.aiBaseUrl)
                if (ingredientsMode) {
                    val g = client.identifyIngredients(b64)
                    _scan.value = ScanState.Ingredients(g.ingredients.map { catalog.idForText(it) }.distinct())
                } else {
                    val g = client.identifyCocktail(b64, lang)
                    val match = findByName(g.name)
                    _scan.value = ScanState.Cocktail(g, match)
                }
            } catch (e: AiException) {
                _scan.value = ScanState.Error(e.message ?: "?")
            } catch (e: Exception) {
                _scan.value = ScanState.Error(e.message ?: e::class.simpleName.orEmpty())
            }
        }
    }

    /** Free-text wish -> criteria via the user's AI provider. */
    suspend fun parseWish(text: String): Result<de.schnubbirunkel.barkeep.data.Wish> = runCatching {
        val s = user.value.settings
        if (s.aiKey.isBlank() && s.aiProvider != "custom") throw AiException("NO_KEY")
        VisionClient(s.aiProvider, s.aiKey, s.aiModel, s.aiBaseUrl).parseWish(text)
    }

    suspend fun geminiModels(): Result<List<String>> = runCatching { VisionClient.listGeminiModels(user.value.settings.aiKey) }

    fun favoriteRecipes(): List<Recipe> = user.value.folders.values.flatten().distinct().mapNotNull { recipe(it) }

    fun findByName(name: String): Recipe? {
        val n = Catalog.norm(name)
        if (n.isEmpty()) return null
        return allRecipes.value.firstOrNull { Catalog.norm(it.name) == n || Catalog.norm(it.nameDe ?: "") == n }
            ?: allRecipes.value.firstOrNull { n.contains(Catalog.norm(it.name)) && it.name.length > 4 }
    }

    fun guessToRecipe(g: CocktailGuess, lang: String): Recipe = Recipe(
        id = "custom:" + nowMillis(),
        name = g.name.ifBlank { "?" },
        glass = de.schnubbirunkel.barkeep.data.CocktailDb.mapGlass(g.glass),
        ingredients = g.ingredients.map {
            val key = catalog.resolve(it.name)
            RecipeIngredient(key = key, name = if (key == null) it.name else null, amount = it.amount, unit = it.unit.ifBlank { "ml" })
        },
        about = if (g.history.isNotBlank()) LocalizedText(en = g.history, de = g.history) else null,
        steps = mapOf(lang to g.steps),
        source = RecipeSource.CUSTOM,
    )

    init {
        // First start: fetch TheCocktailDB once so recipes get photos and the collection grows.
        val st = user.value.settings
        if (autoDownload && st.useOnline && !st.autoDownloadTried && !downloads.isDownloaded(SourceIds.COCKTAILDB)) {
            updateSettings { it.copy(autoDownloadTried = true) }
            downloadSource(SourceIds.COCKTAILDB, quiet = true)
        }
    }

    // ---------- app updates (GitHub Releases) ----------
    private val _update = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val update: StateFlow<UpdateState> = _update.asStateFlow()

    fun checkForUpdates(manual: Boolean) {
        if (!SUPPORTS_APP_UPDATE || _update.value == UpdateState.Checking) return
        _update.value = UpdateState.Checking
        viewModelScope.launch {
            try {
                val r = de.schnubbirunkel.barkeep.data.Updater.latest()
                updateSettings { it.copy(lastUpdateCheck = nowMillis()) }
                _update.value = if (r.apkUrl != null && de.schnubbirunkel.barkeep.data.Updater.isNewer(r.version, de.schnubbirunkel.barkeep.BuildConfig.VERSION_NAME))
                    UpdateState.Available(r, manual) else UpdateState.UpToDate
            } catch (e: Exception) {
                _update.value = if (manual) UpdateState.Error(e.message ?: "?") else UpdateState.Idle
            }
        }
    }

    fun skipUpdate(version: String) {
        updateSettings { it.copy(skippedVersion = version) }
        _update.value = UpdateState.Idle
    }

    fun dismissUpdate() { _update.value = UpdateState.Idle }

    init {
        val st = user.value.settings
        if (autoDownload && SUPPORTS_APP_UPDATE && st.autoUpdateCheck && nowMillis() - st.lastUpdateCheck > 12 * 3600_000L) checkForUpdates(manual = false)
    }

    // ---------- pictures (cut-outs only, consistent style) ----------
    val images: StateFlow<de.schnubbirunkel.barkeep.data.ProductImages> = user.map { it.cutoutNames }.distinctUntilChanged()
        .map { de.schnubbirunkel.barkeep.data.ProductImages(it, catalog) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, de.schnubbirunkel.barkeep.data.ProductImages(user.value.cutoutNames, catalog))

    /** Own photo for a bottle (camera/gallery), stored on the device. */
    suspend fun saveBottlePhoto(photo: Photo): String? = runCatching { saveRecipePhoto(app, photo, "bottle_" + nowMillis()) }.getOrNull()

    suspend fun searchProducts(query: String): List<de.schnubbirunkel.barkeep.data.ProductInfo> = barcodeLookup.search(query)

    init {
        // 1.9: drop the automatically found photos (Wikipedia / Open Food Facts) – only cut-outs or chosen photos remain.
        if (user.value.imageVersion < 2) store.update { u ->
            u.copy(
                ingredientImages = emptyMap(),
                bottles = u.bottles.map { b -> if (b.imageUrl != null && !de.schnubbirunkel.barkeep.data.ProductImages.isCutout(b.imageUrl)) b.copy(imageUrl = null) else b },
                imageVersion = 2,
            )
        }
        if (autoDownload && user.value.cutoutNames.isEmpty()) viewModelScope.launch {
            runCatching { de.schnubbirunkel.barkeep.data.ProductImages.loadNames(user.value.settings.cocktailDbKey) }
                .onSuccess { names -> if (names.isNotEmpty()) store.update { it.copy(cutoutNames = names) } }
        }
    }

    // ---------- real product pictures, background removed on the device ----------
    private val cutoutQueue = kotlinx.coroutines.channels.Channel<String>(kotlinx.coroutines.channels.Channel.UNLIMITED)
    private val cutoutQueued = HashSet<String>()
    private var lastProductSearch = 0L

    /** Settings → "Search pictures again": forgets all found/failed pictures and the cut-out list. */
    fun resetPictures() {
        cutoutQueued.clear()
        store.update { it.copy(cutouts = emptyMap(), cutoutNames = emptyList()) }
        if (autoDownload) viewModelScope.launch {
            runCatching { de.schnubbirunkel.barkeep.data.ProductImages.loadNames(user.value.settings.cocktailDbKey) }
                .onSuccess { names -> if (names.isNotEmpty()) store.update { it.copy(cutoutNames = names) } }
        }
    }

    /** Asks for a cut-out of "ing:<key>" or "bottle:<id>" (once; result is stored in the user data). */
    fun requestCutout(id: String) {
        if (!SUPPORTS_CUTOUTS || !autoDownload || id in user.value.cutouts || !cutoutQueued.add(id)) return
        cutoutQueue.trySend(id)
    }

    init {
        if (SUPPORTS_CUTOUTS && autoDownload) viewModelScope.launch {
            for (id in cutoutQueue) {
                if (id !in cutoutQueued || id in user.value.cutouts) continue // reset meanwhile / already done
                runCatching { findCutout(id) }
                    // found, or searched successfully without a suitable picture -> remember
                    .onSuccess { result -> store.update { it.copy(cutouts = it.cutouts + (id to (result ?: ""))) } }
                    // network / ML Kit trouble: not final, try again next time the picture is shown
                    .onFailure { cutoutQueued.remove(id) }
            }
        }
    }

    /** Open Food Facts allows ~10 searches a minute: keep at least 7 s between them. */
    private suspend fun throttledProductSearch(q: String): List<de.schnubbirunkel.barkeep.data.ProductInfo> {
        val wait = lastProductSearch + 7000 - nowMillis()
        if (wait > 0) delay(wait)
        lastProductSearch = nowMillis()
        return barcodeLookup.search(q, 20) // errors propagate: a failed search is not "nothing found"
    }

    private fun tokens(s: String) = Catalog.spelling(Catalog.norm(s)).split(' ', '-', '\'').filter { it.length > 2 }

    private suspend fun cutFrom(urls: List<String?>, id: String): String? {
        for (u in urls.filterNotNull().distinct().take(3)) createCutout(app, u, id)?.let { return it }
        return null
    }

    private suspend fun findCutout(id: String): String? {
        if (id.startsWith("bottle:")) {
            val b = user.value.bottles.firstOrNull { "bottle:" + it.id == id } ?: return null
            val own = b.imageUrl?.takeIf { it.isNotBlank() && !de.schnubbirunkel.barkeep.data.ProductImages.isCutout(it) }
            if (own != null) return cutFrom(listOf(own.replace(".200.jpg", ".400.jpg"), own), id)
            if (images.value.forBrand(b.brand, b.name, b.ingredientId) != null) return null
            val brandWords = tokens(b.brand.ifBlank { b.name })
            if (brandWords.isEmpty()) return null
            // Wikimedia Commons first: fast, no tight limit, real bottle photos of brands (single bottles only)
            val q = listOf(b.brand, b.name).filter { it.isNotBlank() }.distinct().joinToString(" ")
            val commons = runCatching { de.schnubbirunkel.barkeep.data.BottlePictures.searchCommons(q, de.schnubbirunkel.barkeep.data.BottlePictures.kindFor(catalog, b.ingredientId)) }
                .getOrDefault(emptyList()).filter { h -> !Regex("(?i)bottles|collection|\\d+ ?[x×]|miniatur|shot").containsMatchIn(h.label) }
            cutFrom(commons.map { it.url }, id)?.let { return it }
            val found = throttledProductSearch(listOf(b.brand, b.name).filter { it.isNotBlank() }.distinct().joinToString(" "))
            // only the right brand AND the right kind of drink – never just the first hit
            val good = found.filter { p ->
                val pw = tokens(p.brand + " " + p.name)
                brandWords.all { it in pw } && (p.ingredientId == null || p.ingredientId == b.ingredientId)
            }.sortedBy { if (it.ingredientId == b.ingredientId) 0 else 1 }
            return cutFrom(good.map { it.imageLarge ?: it.imageUrl }, id)
        }
        val key = id.removePrefix("ing:")
        if (images.value.forIngredient(key) != null) return null
        val c = catalog.get(key) ?: return null
        val fresh = c.category in setOf("fruit", "other", "dairy")
        suspend fun fromProducts(): String? {
            for (q in listOf(c.de, c.en).map { it.replace(Regex("\\(.*?\\)"), "").trim() }.distinct()) {
                val words = tokens(q)
                val found = throttledProductSearch(q)
                val good = found.filter { p -> p.ingredientId == key || (p.ingredientId == null && words.all { it in tokens(p.brand + " " + p.name) }) }
                cutFrom(good.map { it.imageLarge ?: it.imageUrl }, id)?.let { return it }
            }
            return null
        }
        suspend fun fromWikipedia(): String? = de.schnubbirunkel.barkeep.data.ProductImages.wikipediaPhoto(c)?.let { cutFrom(listOf(it), id) }
        return if (fresh) fromWikipedia() ?: fromProducts() else fromProducts() ?: fromWikipedia()
    }

    init {
        // 1.12: community recipes now use the real ingredient column – refresh an older download once.
        val st = user.value.settings
        if (autoDownload && SourceIds.COMMUNITY in st.sources && st.communityFormat < 2) downloadSource(SourceIds.COMMUNITY, quiet = true)
        // own ingredients the catalog has learned meanwhile ("x:italicus" -> bergamot liqueur) keep counting
        if (user.value.inventory.any { it.startsWith("x:") && catalog.resolve(it.removePrefix("x:")) != null }) store.update { u ->
            u.copy(inventory = u.inventory.map { id -> if (id.startsWith("x:")) catalog.resolve(id.removePrefix("x:")) ?: id else id }.toSet())
        }
    }
}
