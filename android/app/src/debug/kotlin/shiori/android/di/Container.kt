package shiori.android.di

import kotlinx.coroutines.launch
import kotlinx.coroutines.MainScope
import android.content.Context
import shiori.android.BuildConfig
import shiori.android.downloadcheck.DownloadCheck
import shiori.android.fake.FakeContainer

/** Made-up sources and downloads unless built with -PshioriFakes=false. Settings are always real. */
fun createContainer(context: Context): AppContainer {
    val app = context.applicationContext
    DownloadCheck.container(app)?.let { return it }
    val real = RealContainer(app)
    return if (BuildConfig.USE_FAKES) FakeContainer.forApp(app, real.settings).also { fake -> MainScope().launch { fake.shelf.follow(fake.downloads) } } else real
}
