package de.schnubbirunkel.barkeep

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import de.schnubbirunkel.barkeep.ui.AppViewModel
import de.schnubbirunkel.barkeep.ui.BarkeepApp
import de.schnubbirunkel.barkeep.ui.BarkeepTheme

/**
 * Client for picture downloads.
 * - Own User-Agent: Wikimedia blocks the library default ("okhttp/…") with HTTP 403.
 * - Few parallel requests per host: upload.wikimedia.org answers bursts of thumbnail requests from apps with
 *   HTTP 503 ("overflow") or 429, which left most tiles of the picture search white.
 * - Busy answers (429/502/503/504) get up to three calm retries with growing pauses (Retry-After is respected).
 */
private val pictureClient by lazy {
    val ua = "Barkeep/${BuildConfig.VERSION_NAME} (https://github.com/Schnubbirunkel/Barkeep; Android app)"
    val dispatcher = okhttp3.Dispatcher().apply { maxRequestsPerHost = 2 }
    okhttp3.OkHttpClient.Builder()
        .dispatcher(dispatcher)
        .addInterceptor { chain ->
            val req = chain.request().newBuilder().header("User-Agent", ua).build()
            var res = chain.proceed(req)
            var wait = 1500L
            var tries = 0
            while (res.code in setOf(429, 502, 503, 504) && tries < 3) {
                val retryAfter = res.header("Retry-After")?.trim()?.toLongOrNull()?.times(1000)
                res.close()
                Thread.sleep((retryAfter ?: wait).coerceIn(500L, 10_000L))
                wait *= 2; tries++
                res = chain.proceed(req)
            }
            res
        }
        .build()
}

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        coil3.SingletonImageLoader.setSafe { ctx ->
            coil3.ImageLoader.Builder(ctx)
                .components { add(coil3.network.okhttp.OkHttpNetworkFetcherFactory(callFactory = { pictureClient })) }
                .build()
        }
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val vm: AppViewModel = viewModel()
            val user by vm.user.collectAsState()
            BarkeepTheme(user.settings.theme, user.settings.accent) {
                BarkeepApp(vm)
            }
        }
    }

    private val vm: AppViewModel get() = androidx.lifecycle.ViewModelProvider(this)[AppViewModel::class.java]

    override fun onStart() {
        super.onStart()
        vm.cloud.onForeground()
    }

    override fun onStop() {
        vm.cloud.onBackground()
        super.onStop()
    }
}
