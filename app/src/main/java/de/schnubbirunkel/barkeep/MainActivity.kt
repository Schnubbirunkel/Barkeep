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

/** User-Agent for picture downloads: Wikimedia blocks the library default ("okhttp/…") with HTTP 403. */
private val pictureClient by lazy {
    val ua = "Barkeep/${BuildConfig.VERSION_NAME} (https://github.com/Schnubbirunkel/Barkeep; Android app)"
    okhttp3.OkHttpClient.Builder()
        .addInterceptor { chain ->
            val req = chain.request().newBuilder().header("User-Agent", ua).build()
            var res = chain.proceed(req)
            // thumbnails are sometimes generated on the fly and the first request answers 429/503: one calm retry
            if (res.code == 429 || res.code == 503) {
                res.close()
                Thread.sleep(1200)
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
}
