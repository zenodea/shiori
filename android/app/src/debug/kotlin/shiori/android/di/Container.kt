package shiori.android.di

import android.content.Context
import shiori.android.BuildConfig
import shiori.android.fake.FakeContainer

/** Made-up sources and downloads unless built with -PshioriFakes=false. Settings are always real. */
fun createContainer(context: Context): AppContainer {
    val real = RealContainer(context.applicationContext)
    return if (BuildConfig.USE_FAKES) FakeContainer.forApp(context.applicationContext, real.settings) else real
}
