package shiori.sourceapi

import android.app.Application
import android.content.Context
import eu.kanade.tachiyomi.AppInfo
import eu.kanade.tachiyomi.network.JavaScriptEngine
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope

/** Sets up what extensions look up at run time. Call [init] before any extension class is touched. */
object SourceApi {
    @Volatile
    private var networkHelper: NetworkHelper? = null

    /** Idempotent. Returns the network stack shared by every extension. */
    @Synchronized
    fun init(context: Context): NetworkHelper {
        networkHelper?.let { return it }
        val application = context.applicationContext as Application
        val info = application.packageManager.getPackageInfo(application.packageName, 0)
        AppInfo.versionName = info.versionName ?: AppInfo.versionName
        @Suppress("DEPRECATION")
        AppInfo.versionCode = info.versionCode
        val helper = NetworkHelper(application)
        val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }
        val javaScript by lazy { JavaScriptEngine(application) }
        Injekt = InjektScope(
            ReadOnlyInjektRegistrar(
                mapOf(
                    Application::class.java to { application },
                    Context::class.java to { application },
                    Json::class.java to { json },
                    ProtoBuf::class.java to { ProtoBuf },
                    NetworkHelper::class.java to { helper },
                    JavaScriptEngine::class.java to { javaScript },
                ),
            ),
        )
        networkHelper = helper
        return helper
    }
}
