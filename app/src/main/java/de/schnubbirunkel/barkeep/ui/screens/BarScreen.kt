@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package de.schnubbirunkel.barkeep.ui.screens

import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.OutlinedButton
import de.schnubbirunkel.barkeep.data.Recipe
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.GridView
import de.schnubbirunkel.barkeep.ui.BottleImage
import de.schnubbirunkel.barkeep.ui.IngredientImage
import de.schnubbirunkel.barkeep.ui.bouncyClick
import de.schnubbirunkel.barkeep.ui.glass
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddShoppingCart
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import de.schnubbirunkel.barkeep.R
import de.schnubbirunkel.barkeep.data.Bottle
import de.schnubbirunkel.barkeep.data.Catalog
import de.schnubbirunkel.barkeep.data.CatalogIngredient
import de.schnubbirunkel.barkeep.data.Matcher
import de.schnubbirunkel.barkeep.data.MatchResult
import de.schnubbirunkel.barkeep.ui.AppViewModel
import de.schnubbirunkel.barkeep.ui.BarcodeState
import de.schnubbirunkel.barkeep.ui.EmptyHint
import de.schnubbirunkel.barkeep.ui.BottleDrawing
import de.schnubbirunkel.barkeep.ui.Labels
import de.schnubbirunkel.barkeep.ui.LocalSnackbar
import de.schnubbirunkel.barkeep.ui.Pill
import de.schnubbirunkel.barkeep.ui.RecipeRow
import de.schnubbirunkel.barkeep.ui.Routes
import de.schnubbirunkel.barkeep.ui.SectionTitle
import de.schnubbirunkel.barkeep.ui.appLang
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.graphics.Color

@Composable
fun BarScreen(vm: AppViewModel, nav: NavController, initialTab: Int) {
    var tab by rememberSaveable { mutableIntStateOf(if (initialTab >= 2) 1 else 0) }
    Column(Modifier.statusBarsPadding()) {
        Row(Modifier.padding(start = 20.dp, top = 16.dp, end = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.nav_bar), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            if (tab == 0) {
                val grid = vm.user.collectAsState().value.settings.barGrid
                IconButton(onClick = { vm.updateSettings { it.copy(barGrid = !grid) } }) {
                    Icon(if (grid) Icons.AutoMirrored.Filled.ViewList else Icons.Filled.GridView,
                        stringResource(if (grid) R.string.bar_view_list else R.string.bar_view_grid))
                }
            }
            de.schnubbirunkel.barkeep.ui.SettingsButton(nav)
        }
        PrimaryTabRow(selectedTabIndex = tab) {
            listOf(R.string.tab_stock, R.string.tab_make).forEachIndexed { i, t ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(stringResource(t), maxLines = 1, overflow = TextOverflow.Ellipsis) })
            }
        }
        if (tab == 0) StockTab(vm, nav) else MakeTab(vm, nav)
    }
}

// ------------------------------------------------------------------ stock (bottles + ingredients in one list)
@Composable
private fun StockTab(vm: AppViewModel, nav: NavController) {
    val lang = appLang()
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val user by vm.user.collectAsState()
    val barcode by vm.barcode.collectAsState()
    val extraIngredients by vm.extraIngredients.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var manualFor by remember { mutableStateOf<String?>(null) } // "" = any ingredient
    var editing by remember { mutableStateOf<Bottle?>(null) }
    var removing by remember { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf<String?>(null) }
    val grid = user.settings.barGrid
    val unavailable = stringResource(R.string.barcode_unavailable)
    val catalog = vm.catalog

    val scanner = de.schnubbirunkel.barkeep.ui.rememberBarcodeScanner(
        onCode = { vm.onBarcode(it) },
        onError = { scope.launch { snackbar.showSnackbar(unavailable) } },
    )
    fun startScan() = scanner()

    val matches = remember(query) { catalog.search(query) }
    val q = Catalog.spelling(Catalog.norm(query))
    val owned = (user.inventory + user.bottles.map { it.ingredientId })
        .filter { q.isEmpty() || it in matches || (it.startsWith("x:") && q in Catalog.spelling(it)) }
    val bottlesBy = user.bottles.groupBy { it.ingredientId }

    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp + de.schnubbirunkel.barkeep.ui.LocalBottomBarSpace.current)) {
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionCard(Icons.Filled.QrCodeScanner, stringResource(R.string.scan_barcode), "EAN / UPC", Modifier.weight(1f)) { startScan() }
                ActionCard(Icons.Filled.Add, stringResource(R.string.add_bottle), stringResource(R.string.bar_search), Modifier.weight(1f)) { manualFor = "" }
                ActionCard(Icons.Filled.CameraAlt, stringResource(R.string.scan_ingredients), "AI", Modifier.weight(1f)) { nav.navigate(Routes.scan("ingredients")) }
            }
            OutlinedTextField(
                query, { query = it }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                leadingIcon = { Icon(Icons.Filled.Search, null) }, placeholder = { Text(stringResource(R.string.bar_search)) },
                singleLine = true, shape = RoundedCornerShape(18.dp),
            )
        }
        // ---- what I have ----
        item(key = "have") { SectionTitle(stringResource(R.string.stock_have, user.available.size)) }
        if (user.available.isEmpty()) item { EmptyHint(stringResource(R.string.bar_empty)) }
        val ownedByCat = owned.sortedBy { catalog.name(it, lang) }.groupBy { vm.categoryOf(it, user) }
        Catalog.CATEGORY_ORDER.forEach { cat ->
            val ids = ownedByCat[cat] ?: return@forEach
            item(key = "oc$cat") {
                Text(stringResource(Labels.cat.getValue(cat)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 20.dp, top = 8.dp))
            }
            if (grid) {
                items(ids.chunked(3), key = { "g" + it.joinToString() }) { row ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { id -> StockCell(vm, id, bottlesBy[id].orEmpty(), lang, Modifier.weight(1f)) { detail = id } }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            } else items(ids, key = { "o$it" }) { id ->
                Column {
                    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IngredientImage(vm, id, Modifier.size(44.dp).clickable { detail = id })
                        Spacer(Modifier.width(12.dp))
                        Text(catalog.name(id, lang), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).clickable { detail = id })
                        IconButton(onClick = { removing = id }) { Icon(Icons.Filled.CheckCircle, stringResource(R.string.delete), tint = MaterialTheme.colorScheme.secondary) }
                        TextButton(onClick = { manualFor = id }) { Icon(Icons.Filled.Add, null, Modifier.size(16.dp)); Text(stringResource(R.string.stock_add_bottle_for)) }
                    }
                    bottlesBy[id].orEmpty().forEach { b -> BottleRow(vm, b, catalog, lang) { editing = b } }
                }
            }
        }
        // ---- add more ----
        item(key = "add") { SectionTitle(stringResource(R.string.stock_add_more)) }
        // plus ingredients from recipes the catalog does not know: the most used ones, or all that match the search
        val extras = extraIngredients.asSequence().filter { it.id !in user.available }
            .filter { q.isEmpty() || Catalog.spelling(Catalog.norm(it.name)).contains(q) }
            .take(if (q.isEmpty()) 40 else 80)
            .map { CatalogIngredient(it.id, it.name, it.name, vm.categoryOf(it.id, user)) }.toList()
        val notOwned = catalog.ingredients.filter { it.key !in Catalog.PANTRY && it.key !in user.available && it.key in matches } + extras
        if (query.isNotBlank() && notOwned.isEmpty() && owned.isEmpty()) item {
            Text(stringResource(R.string.stock_no_match, query.trim()), modifier = Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (query.isNotBlank() && catalog.resolve(query) == null && extras.none { Catalog.norm(it.en) == Catalog.norm(query) }) item {
            TextButton(onClick = { vm.toggleInventory(catalog.freeId(query.trim())); query = "" }, modifier = Modifier.padding(horizontal = 8.dp)) {
                Icon(Icons.Filled.Add, null); Text(stringResource(R.string.bar_add_custom, query.trim()))
            }
        }
        val notOwnedByCat = notOwned.groupBy { it.category.takeIf { _ -> it.key.startsWith("x:") } ?: vm.categoryOf(it.key, user) }
        Catalog.CATEGORY_ORDER.forEach { cat ->
            val list = notOwnedByCat[cat]?.sortedBy { if (lang == "de") it.de else it.en } ?: return@forEach
            item(key = "nc$cat") {
                Text(stringResource(Labels.cat.getValue(cat)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 4.dp))
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    list.forEach { c ->
                        val hint = catalog.matchedAlias(c.key, query)
                        FilterChip(false, { vm.toggleInventory(c.key) }, { Text((if (lang == "de") c.de else c.en) + (hint?.let { " · $it" } ?: "")) },
                            leadingIcon = { Icon(Icons.Filled.Add, null, Modifier.size(16.dp)) })
                    }
                }
            }
        }
    }

    when (val s = barcode) {
        BarcodeState.Idle -> {}
        BarcodeState.Looking -> AlertDialog(
            onDismissRequest = { vm.resetBarcode() },
            text = { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(24.dp)); Spacer(Modifier.width(16.dp)); Text(stringResource(R.string.barcode_looking)) } },
            confirmButton = {},
        )
        is BarcodeState.Result -> BottleDialog(
            vm, title = stringResource(if (s.product != null) R.string.barcode_found else R.string.add_bottle),
            info = if (s.product == null) stringResource(R.string.barcode_unknown, s.barcode) else if (s.ingredientId == null) stringResource(R.string.barcode_pick_hint) else null,
            initialName = s.product?.name.orEmpty(), initialBrand = s.product?.brand.orEmpty(), initialIngredient = s.ingredientId,
            imageUrl = null,
            onDismiss = { vm.resetBarcode() },
        ) { name, brand, ing, img ->
            vm.addBottle(name, brand, ing, s.barcode, s.product?.quantityMl, img); vm.resetBarcode()
        }
        is BarcodeState.Error -> {
            val msg = stringResource(R.string.barcode_error, s.message)
            androidx.compose.runtime.LaunchedEffect(s) { snackbar.showSnackbar(msg); vm.resetBarcode(); manualFor = "" }
        }
    }
    manualFor?.let { forId ->
        BottleDialog(vm, stringResource(R.string.add_bottle), null, "", "", forId.ifEmpty { null }, null, { manualFor = null }) { n, b, i, img ->
            vm.addBottle(n, b, i, imageUrl = img); manualFor = null
        }
    }
    editing?.let { b -> EditBottleDialog(vm, b) { editing = null } }
    detail?.let { id ->
        StockItemDialog(vm, id, bottlesBy[id].orEmpty(), lang,
            onBottle = { detail = null; editing = it }, onAddBottle = { detail = null; manualFor = id },
            onRemove = { detail = null; removing = id }, onDismiss = { detail = null })
    }
    removing?.let { id ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.stock_remove_q, catalog.name(id, lang))) },
            text = if (bottlesBy[id].isNullOrEmpty()) null else ({ Text(stringResource(R.string.stock_remove_bottles)) }),
            confirmButton = { TextButton(onClick = { vm.removeFromBar(id); removing = null }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun BottleRow(vm: AppViewModel, b: Bottle, catalog: Catalog, lang: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 68.dp, end = 16.dp, top = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        BottleImage(vm, b, Modifier.size(44.dp), corner = 12.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(listOf(b.brand, b.name).filter { it.isNotBlank() }.distinct().joinToString(" · "), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(catalog.name(b.ingredientId, lang), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Pill("${b.fill}%", de.schnubbirunkel.barkeep.ui.glassFill(true), if (b.fill <= 15) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface)
    }
}

/** Grid tile for one ingredient in the bar (shows its bottle's photo if there is one). */
@Composable
private fun StockCell(vm: AppViewModel, id: String, bottles: List<Bottle>, lang: String, modifier: Modifier, onClick: () -> Unit) {
    val withPhoto = bottles.firstOrNull { !it.imageUrl.isNullOrBlank() } ?: bottles.firstOrNull()
    Column(modifier.bouncyClick(onClick = onClick).glass(RoundedCornerShape(20.dp)).padding(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            if (withPhoto != null) BottleImage(vm, withPhoto, Modifier.fillMaxSize(), corner = 15.dp)
            else IngredientImage(vm, id, Modifier.fillMaxSize(), corner = 15.dp)
            if (bottles.isNotEmpty()) Pill(
                if (bottles.size == 1) "${bottles[0].fill}%" else "${bottles.size}×",
                Color.Black.copy(alpha = 0.55f), Color.White, Modifier.align(Alignment.BottomEnd).padding(4.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(vm.catalog.name(id, lang), style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp))
        withPhoto?.let {
            Text(listOf(it.brand, it.name).filter { s -> s.isNotBlank() }.distinct().joinToString(" "), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp))
        }
    }
}

/** Tapping an item in the grid: its bottles, add a bottle, remove. */
@Composable
private fun StockItemDialog(
    vm: AppViewModel, id: String, bottles: List<Bottle>, lang: String,
    onBottle: (Bottle) -> Unit, onAddBottle: () -> Unit, onRemove: () -> Unit, onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(vm.catalog.name(id, lang)) },
        text = {
            Column {
                IngredientImage(vm, id, Modifier.size(96.dp).align(Alignment.CenterHorizontally), corner = 20.dp)
                Spacer(Modifier.height(8.dp))
                val user by vm.user.collectAsState()
                val current = vm.categoryOf(id, user)
                var changing by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.stock_category) + ": " + stringResource(Labels.cat.getValue(current)),
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { changing = !changing }) { Text(stringResource(R.string.edit)) }
                }
                if (changing) {
                    Text(stringResource(R.string.stock_category_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Catalog.CATEGORY_ORDER.forEach { cat ->
                            FilterChip(cat == current, { vm.setCategory(id, cat); changing = false }, { Text(stringResource(Labels.cat.getValue(cat))) })
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                bottles.forEach { b ->
                    Row(Modifier.fillMaxWidth().clickable { onBottle(b) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        BottleImage(vm, b, Modifier.size(44.dp), corner = 12.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(listOf(b.brand, b.name).filter { it.isNotBlank() }.distinct().joinToString(" · "), style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Pill("${b.fill}%", de.schnubbirunkel.barkeep.ui.glassFill(true), MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onAddBottle) { Icon(Icons.Filled.Add, null, Modifier.size(16.dp)); Text(stringResource(R.string.stock_add_bottle_for)) } },
        dismissButton = { TextButton(onClick = onRemove) { Text(stringResource(R.string.delete)) } },
    )
}

private fun fillColor(fill: Int) = when {
    fill <= 15 -> Color(0xFFFF6F61)
    fill <= 40 -> Color(0xFFF4C542)
    else -> Color(0xFF5ED6B0)
}

@Composable
private fun EditBottleDialog(vm: AppViewModel, b: Bottle, onDismiss: () -> Unit) {
    val lang = appLang()
    var fill by remember { mutableFloatStateOf(b.fill.toFloat()) }
    var confirm by remember { mutableStateOf(false) }
    var image by remember { mutableStateOf(b.imageUrl) }
    var changeImage by remember { mutableStateOf(false) }
    var ing by remember { mutableStateOf(b.ingredientId) }
    var pickIng by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { vm.updateBottle(b.copy(fill = fill.toInt(), imageUrl = image, ingredientId = ing)); onDismiss() },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(listOf(b.brand, b.name).filter { it.isNotBlank() }.distinct().joinToString(" "), modifier = Modifier.weight(1f))
                Button(onClick = { vm.updateBottle(b.copy(fill = fill.toInt(), imageUrl = image, ingredientId = ing)); onDismiss() }) { Text(stringResource(R.string.save)) }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BottleImage(vm, b.copy(imageUrl = image, ingredientId = ing), Modifier.size(64.dp), corner = 14.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.bottle_counts_as) + ": " + vm.catalog.name(ing, lang), modifier = Modifier.weight(1f))
                    TextButton(onClick = { pickIng = !pickIng }) { Text(stringResource(R.string.edit)) }
                }
                if (pickIng) IngredientPicker(vm, initialQuery = listOf(b.brand, b.name).filter { it.isNotBlank() }.distinct().joinToString(" ")) { ing = it; pickIng = false }
                TextButton(onClick = { changeImage = !changeImage }) { Text(stringResource(R.string.product_change_image)) }
                if (changeImage) ProductPicker(vm, listOf(b.brand, b.name).filter { it.isNotBlank() }.distinct().joinToString(" "), image, ing) { image = it.imageUrl }
                if (!image.isNullOrBlank()) TextButton(onClick = { image = null }) { Text(stringResource(R.string.product_reset_image)) }
                Spacer(Modifier.padding(6.dp))
                Text(stringResource(R.string.bottle_fill, fill.toInt()))
                Slider(fill, { fill = it }, valueRange = 0f..100f, steps = 19)
                FilledTonalButton(onClick = { vm.bottleEmpty(b); onDismiss() }) {
                    Icon(Icons.Filled.AddShoppingCart, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.bottle_empty_action))
                }
            }
        },
        confirmButton = {},
        dismissButton = { IconButton(onClick = { confirm = true }) { Icon(Icons.Filled.Delete, stringResource(R.string.delete)) } },
    )
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.bottle_remove_q)) },
        confirmButton = { TextButton(onClick = { vm.removeBottle(b.id); confirm = false; onDismiss() }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun BottleDialog(
    vm: AppViewModel, title: String, info: String?, initialName: String, initialBrand: String, initialIngredient: String?, imageUrl: String?,
    onDismiss: () -> Unit, onSave: (name: String, brand: String, ingredientId: String, imageUrl: String?) -> Unit,
) {
    val lang = appLang()
    var name by remember { mutableStateOf(initialName) }
    var brand by remember { mutableStateOf(initialBrand) }
    var ing by remember { mutableStateOf(initialIngredient) }
    var image by remember { mutableStateOf(imageUrl) }
    var picking by remember { mutableStateOf(initialIngredient == null && info != null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        // Save sits at the top: the picture and ingredient lists can make the dialog taller than the screen
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, modifier = Modifier.weight(1f))
                Button(enabled = ing != null, onClick = { ing?.let { onSave(name.trim(), brand.trim(), it, image) } }) { Text(stringResource(R.string.save)) }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                info?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.padding(4.dp)) }
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.bottle_name)) }, singleLine = true)
                OutlinedTextField(brand, { brand = it }, label = { Text(stringResource(R.string.bottle_brand)) }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                ProductPicker(vm, listOf(brand, name).filter { it.isNotBlank() }.distinct().joinToString(" "), image, ing) { pick ->
                    image = pick.imageUrl
                    if (pick.name.isNotBlank() && (name.isBlank() || name == initialName)) name = pick.name
                    if (brand.isBlank() && pick.brand.isNotBlank()) brand = pick.brand
                    if (ing == null && pick.ingredientId != null) { ing = pick.ingredientId; picking = false }
                }
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.bottle_counts_as), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                if (picking || ing == null) {
                    IngredientPicker(vm, initialQuery = name) { ing = it; picking = false }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IngredientImage(vm, ing!!, Modifier.size(36.dp), corner = 10.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(vm.catalog.name(ing!!, lang), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { picking = true }) { Text(stringResource(R.string.edit)) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** A picture picked for a bottle (cut-out or product photo) plus what it tells about the bottle. */
data class PickedPicture(val imageUrl: String, val name: String, val brand: String, val ingredientId: String?)

/**
 * Pictures for what was typed: matching cut-outs (same style as the rest of the app), then bottle photos
 * from Wikimedia Commons (+ Open Food Facts, exact brand and alcoholic drinks only), searched automatically
 * 0.6 s after typing stops. Your own photo is always possible.
 */
@Composable
fun ProductPicker(vm: AppViewModel, query: String, selected: String?, ingredientId: String? = null, onPick: (PickedPicture) -> Unit) {
    val images by vm.images.collectAsState()
    val cutouts = remember(query, images) { images.search(query) }
    val scope = rememberCoroutineScope()
    var photos by remember { mutableStateOf<List<de.schnubbirunkel.barkeep.data.PictureHit>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    val kind = remember(ingredientId) { de.schnubbirunkel.barkeep.data.BottlePictures.kindFor(vm.catalog, ingredientId) }
    androidx.compose.runtime.LaunchedEffect(query, kind, attempt) {
        photos = emptyList(); failed = null
        if (query.trim().length < 3) { loading = false; return@LaunchedEffect }
        kotlinx.coroutines.delay(600)
        loading = true
        try {
            photos = de.schnubbirunkel.barkeep.data.BottlePictures.search(query.trim(), kind)
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e // typing on: the next search takes over
        } catch (e: Exception) {
            failed = de.schnubbirunkel.barkeep.data.BottlePictures.reason(e)
        }
        loading = false
    }
    val own = de.schnubbirunkel.barkeep.ui.rememberPhotoPicker { photo ->
        scope.launch { vm.saveBottlePhoto(photo)?.let { onPick(PickedPicture(it, "", "", null)) } }
    }
    Text(stringResource(R.string.product_which), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    if (query.trim().length < 2) {
        Text(stringResource(R.string.product_type_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    LazyRow(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "own") { OwnPhotoTile(own.takePhoto, own.pickPhoto) }
        items(cutouts, key = { "c" + it.second }) { (cdbName, url) ->
            PictureTile(url, cdbName, url == selected, cutout = true) {
                val key = vm.catalog.resolve(cdbName)
                // a generic name ("Gin") is not a brand; a specific one ("Campari") is
                val isGeneric = key != null && Catalog.norm(vm.catalog.name(key, "en")).startsWith(Catalog.norm(cdbName))
                onPick(PickedPicture(url, if (isGeneric) "" else cdbName, if (isGeneric) "" else cdbName.substringBefore(' '), key))
            }
        }
        items(photos, key = { "p" + it.url }) { p ->
            PictureTile(p.url, p.label, p.url == selected, cutout = false) { onPick(PickedPicture(p.url, "", "", null)) }
        }
        if (loading) item(key = "loading") {
            Box(Modifier.width(92.dp).aspectRatio(0.8f), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(22.dp)) }
        }
    }
    when {
        loading -> Text(stringResource(R.string.product_searching), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        failed != null -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.product_failed) + "\n(" + failed + ")", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.retry)) }
        }
        query.trim().length >= 3 && photos.isEmpty() && cutouts.isEmpty() ->
            Text(stringResource(R.string.product_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        photos.isNotEmpty() -> Text(
            stringResource(R.string.product_sources, photos.map { it.source }.distinct().joinToString(" · ")),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun OwnPhotoTile(takePhoto: () -> Unit, pickPhoto: () -> Unit) {
    Column(Modifier.width(92.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(Icons.Filled.CameraAlt to takePhoto, Icons.Filled.PhotoLibrary to pickPhoto).forEach { (icon, action) ->
            Box(
                Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(12.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
                    .background(de.schnubbirunkel.barkeep.ui.glassFill(true)).clickable(onClick = action),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) }
        }
        Text(stringResource(R.string.product_own_photo), style = MaterialTheme.typography.labelSmall, maxLines = 2)
    }
}

@Composable
private fun PictureTile(url: String, label: String, selected: Boolean, cutout: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.width(92.dp).clip(RoundedCornerShape(14.dp))
            .border(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.15f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick).padding(6.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.8f).clip(RoundedCornerShape(10.dp))
                .background(if (cutout) de.schnubbirunkel.barkeep.ui.glassFill(true) else Color.White),
            contentAlignment = Alignment.Center,
        ) {
            // A failed download used to leave just the white tile. Now: spinner while loading, one automatic
            // retry a moment later, and after that a retry symbol – tapping the tile then loads it again.
            var attempt by remember(url) { mutableIntStateOf(0) }
            var state by remember(url) { mutableIntStateOf(0) } // 0 loading, 1 shown, 2 failed
            androidx.compose.runtime.key(attempt) {
                AsyncImage(
                    url, label,
                    contentScale = if (cutout) ContentScale.Fit else ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().padding(if (cutout) 4.dp else 0.dp),
                    onState = { s ->
                        state = when (s) {
                            is coil3.compose.AsyncImagePainter.State.Success -> 1
                            is coil3.compose.AsyncImagePainter.State.Error -> 2
                            else -> 0
                        }
                    },
                )
            }
            androidx.compose.runtime.LaunchedEffect(url, state, attempt) {
                if (state == 2 && attempt == 0) { kotlinx.coroutines.delay(2500); attempt++ }
            }
            when (state) {
                0 -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.Gray)
                2 -> if (attempt > 0) Icon(
                    Icons.Filled.Refresh, stringResource(R.string.retry), tint = Color.Gray,
                    modifier = Modifier.fillMaxSize().clickable { state = 0; attempt++ }.padding(28.dp),
                )
            }
        }
        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
    }
}

/** Searchable catalogue list; also allows free text. */
@Composable
fun IngredientPicker(vm: AppViewModel, initialQuery: String = "", onPick: (String) -> Unit) {
    val lang = appLang()
    var q by remember { mutableStateOf("") }
    val list = remember(q) {
        val m = vm.catalog.search(q)
        vm.catalog.ingredients.filter { it.key in m }.take(60)
    }
    Column {
        OutlinedTextField(q, { q = it }, leadingIcon = { Icon(Icons.Filled.Search, null) }, placeholder = { Text(stringResource(R.string.bar_search)) }, singleLine = true)
        LazyColumn(Modifier.heightIn(max = 220.dp)) {
            items(list, key = { it.key }) { c ->
                Text((if (lang == "de") c.de else c.en) + (vm.catalog.matchedAlias(c.key, q)?.let { " · $it" } ?: ""),
                    modifier = Modifier.fillMaxWidth().clickable { onPick(c.key) }.padding(vertical = 10.dp, horizontal = 4.dp))
            }
            if (q.isNotBlank() && list.none { Catalog.norm(it.en) == Catalog.norm(q) || Catalog.norm(it.de) == Catalog.norm(q) }) item {
                Text(stringResource(R.string.bar_add_custom, q.trim()), color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth().clickable { onPick(vm.catalog.freeId(q.trim())) }.padding(vertical = 10.dp, horizontal = 4.dp))
            }
        }
    }
}

// ------------------------------------------------------------------ what can I make
@Composable
private fun MakeTab(vm: AppViewModel, nav: NavController) {
    val lang = appLang()
    val user by vm.user.collectAsState()
    val all by vm.allRecipes.collectAsState()
    val inv = user.available
    val matchesOrNull by vm.matches.collectAsState()
    if (matchesOrNull == null && inv.isNotEmpty()) {
        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val allMatches = matchesOrNull.orEmpty()
    // ingredient filter: every chosen ingredient (or word) must appear in the drink
    val filter = vm.makeFilter
    val filterSets = remember(filter) {
        filter.map { f -> if (f.startsWith("k:")) setOf(f.removePrefix("k:")) else vm.catalog.searchWord(f.removePrefix("t:")).ifEmpty { setOf(vm.catalog.freeId(f.removePrefix("t:"))) } }
    }
    val matches = remember(allMatches, filterSets) {
        if (filterSets.isEmpty()) allMatches
        else allMatches.filter { m -> val ids = m.recipe.ingredients.map { vm.catalog.idOf(it) }.toSet(); filterSets.all { set -> ids.any { it in set } } }
    }
    val ready = matches.filter { it.missingCount == 0 }
    val swaps = matches.filter { it.missingCount > 0 && it.missingAfterSwaps == 0 }
    val one = matches.filter { it.missingCount == 1 && it.missingAfterSwaps == 1 }
    val two = matches.filter { it.missingCount == 2 && it.missingAfterSwaps == 2 }
    val bestBuys = remember(matches) {
        matches.filter { it.missingCount == 1 }.groupingBy { it.missing.first() }.eachCount()
            .entries.sortedByDescending { it.value }.take(8)
    }
    if (inv.isEmpty()) { EmptyHint(stringResource(R.string.bar_empty)); return }
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    var menuFor by remember { mutableStateOf<Recipe?>(null) }
    var showHidden by remember { mutableStateOf(false) }
    val sort = user.settings.makeSort
    val ratings = user.ratings
    val order: (List<MatchResult>) -> List<MatchResult> = { l ->
        if (sort == 1) l.sortedBy { it.recipe.displayName(lang).lowercase() } else l.sortedByDescending { ratings[it.recipe.id] ?: 0 }
    }
    val hiddenMsg = stringResource(R.string.recipe_hidden, menuFor?.displayName(lang) ?: "")
    val undoLabel = stringResource(R.string.undo)
    val onMenu: (Recipe) -> Unit = { menuFor = it }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp + de.schnubbirunkel.barkeep.ui.LocalBottomBarSpace.current)) {
        item(key = "sortbar") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(sort == 0, { vm.updateSettings { it.copy(makeSort = 0) } }, { Text(stringResource(R.string.sort_rating)) },
                    leadingIcon = { Icon(Icons.Filled.Star, null, Modifier.size(16.dp)) })
                FilterChip(sort == 1, { vm.updateSettings { it.copy(makeSort = 1) } }, { Text(stringResource(R.string.sort_az)) })
                Spacer(Modifier.weight(1f))
                if (user.hidden.isNotEmpty()) TextButton(onClick = { showHidden = true }) {
                    Icon(Icons.Filled.VisibilityOff, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.hidden_count, user.hidden.size))
                }
            }
        }
        item(key = "filter") { MakeFilter(vm, lang, user.available, if (filter.isEmpty()) null else matches.size) }
        if (filter.isNotEmpty() && matches.isEmpty()) item(key = "filter_none") {
            Text(stringResource(R.string.make_filter_none), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        }
        if (bestBuys.isNotEmpty() && filter.isEmpty()) item {
            SectionTitle(stringResource(R.string.best_buy))
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(bestBuys, key = { it.key }) { (id, n) ->
                    Card(border = de.schnubbirunkel.barkeep.ui.glassBorder(),onClick = { vm.addShopping(vm.catalog.name(id, lang), id) }, colors = CardDefaults.cardColors(containerColor = de.schnubbirunkel.barkeep.ui.glassFill())) {
                        Column(Modifier.padding(12.dp).width(140.dp)) {
                            Text(vm.catalog.name(id, lang), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(stringResource(R.string.best_buy_sub, n), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            Icon(Icons.Filled.AddShoppingCart, null, modifier = Modifier.size(18.dp).align(Alignment.End))
                        }
                    }
                }
            }
        }
        section(R.string.make_now, order(ready), vm, nav, lang, null, ratings, onMenu)
        section(R.string.make_with_swaps, order(swaps), vm, nav, lang, MaterialTheme_primary, ratings, onMenu)
        section(R.string.make_one_missing, order(one), vm, nav, lang, MaterialTheme_tertiary, ratings, onMenu)
        section(R.string.make_two_missing, order(two), vm, nav, lang, MaterialTheme_tertiary, ratings, onMenu)
    }

    menuFor?.let { r ->
        AlertDialog(
            onDismissRequest = { menuFor = null },
            title = { Text(r.displayName(lang)) },
            text = {
                Column {
                    Text(stringResource(R.string.rating), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    de.schnubbirunkel.barkeep.ui.StarRating(ratings[r.id] ?: 0, { vm.rate(r.id, it) })
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = {
                        vm.setHidden(r.id, true); menuFor = null
                        scope.launch {
                            if (snackbar.showSnackbar(hiddenMsg, undoLabel, duration = androidx.compose.material3.SnackbarDuration.Short) == androidx.compose.material3.SnackbarResult.ActionPerformed)
                                vm.setHidden(r.id, false)
                        }
                    }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.VisibilityOff, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.hide_recipe))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { menuFor = null }) { Text(stringResource(R.string.close)) } },
        )
    }
    if (showHidden) {
        val hidden = remember(user.hidden, all) { user.hidden.mapNotNull { id -> all.firstOrNull { it.id == id } ?: vm.recipe(id) }.sortedBy { it.displayName(lang) } }
        AlertDialog(
            onDismissRequest = { showHidden = false },
            title = { Text(stringResource(R.string.hidden_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.hidden_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    if (hidden.isEmpty()) Text(stringResource(R.string.hidden_none))
                    hidden.forEach { r ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            de.schnubbirunkel.barkeep.ui.DrinkArt(r, Modifier.size(40.dp), corner = 10.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(r.displayName(lang), modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            TextButton(onClick = { vm.setHidden(r.id, false) }) { Text(stringResource(R.string.unhide_recipe)) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showHidden = false }) { Text(stringResource(R.string.close)) } },
        )
    }
}

private const val MaterialTheme_primary = 1
private const val MaterialTheme_tertiary = 2

private fun androidx.compose.foundation.lazy.LazyListScope.section(
    title: Int, list: List<MatchResult>, vm: AppViewModel, nav: NavController, lang: String, badgeStyle: Int?,
    ratings: Map<String, Int>, onMenu: (Recipe) -> Unit,
) {
    if (list.isEmpty()) return
    item(key = "s$title") { SectionTitle(stringResource(title, list.size)) }
    items(list.take(150), key = { "$title-" + it.recipe.id }) { m ->
        RecipeRow(m.recipe, vm.catalog, lang, { nav.navigate(Routes.recipe(m.recipe.id)) }, Modifier.animateItem(), "make$title", rating = ratings[m.recipe.id] ?: 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (badgeStyle != null) {
                    val text = if (badgeStyle == MaterialTheme_primary) m.swaps.values.joinToString { vm.catalog.name(it, lang) }
                    else m.missing.joinToString { vm.catalog.name(it, lang) }
                    Pill(text, if (badgeStyle == MaterialTheme_primary) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.tertiaryContainer,
                        if (badgeStyle == MaterialTheme_primary) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onTertiaryContainer,
                        Modifier.width(100.dp))
                }
                IconButton(onClick = { onMenu(m.recipe) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Filled.MoreVert, stringResource(R.string.rate_or_hide), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Search field + chips to narrow the Mixbar down to drinks with certain ingredients. */
@Composable
private fun MakeFilter(vm: AppViewModel, lang: String, available: Set<String>, count: Int?) {
    var text by remember { mutableStateOf("") }
    val filter = vm.makeFilter
    fun add(f: String) { if (f !in filter) vm.makeFilter = filter + f; text = "" }
    val suggestions = remember(text, available) {
        if (text.isBlank()) emptyList()
        else vm.catalog.search(text).sortedWith(compareBy<String>({ it !in available }, { vm.catalog.name(it, lang).length })).take(12)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        OutlinedTextField(
            value = text, onValueChange = { text = it }, singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            placeholder = { Text(stringResource(R.string.make_filter_hint)) },
            trailingIcon = { if (text.isNotEmpty()) IconButton(onClick = { text = "" }) { Icon(Icons.Filled.Close, null) } },
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { if (text.isNotBlank()) add("t:" + text.trim()) }),
            modifier = Modifier.fillMaxWidth(),
        )
        if (text.isNotBlank()) LazyRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item(key = "any") {
                androidx.compose.material3.SuggestionChip(onClick = { add("t:" + text.trim()) }, label = { Text(stringResource(R.string.make_filter_any, text.trim())) },
                    icon = { Icon(Icons.Filled.Search, null, Modifier.size(16.dp)) })
            }
            items(suggestions, key = { it }) { k ->
                androidx.compose.material3.SuggestionChip(onClick = { add("k:$k") }, label = { Text((if (k in available) "✓ " else "") + vm.catalog.name(k, lang)) })
            }
        }
        if (filter.isNotEmpty()) {
            FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                filter.forEach { f ->
                    val label = if (f.startsWith("k:")) vm.catalog.name(f.removePrefix("k:"), lang) else stringResource(R.string.make_filter_any, f.removePrefix("t:"))
                    androidx.compose.material3.InputChip(
                        selected = true, onClick = { vm.makeFilter = filter - f }, label = { Text(label) },
                        trailingIcon = { Icon(Icons.Filled.Close, null, Modifier.size(16.dp)) },
                    )
                }
                TextButton(onClick = { vm.makeFilter = emptyList() }) { Text(stringResource(R.string.make_filter_clear)) }
            }
            count?.let { Text(stringResource(R.string.make_filter_count, it), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary) }
        }
    }
}

