package shiori.android

import android.app.Application
import shiori.android.di.AppContainer
import shiori.android.di.createContainer

class ShioriApplication : Application() {
    val container: AppContainer by lazy { createContainer(this) }
}
