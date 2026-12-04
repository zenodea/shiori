@file:OptIn(ExperimentalWindowApi::class)

package shiori.android.backcover

import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.os.BatteryManager
import android.os.Binder
import android.os.PowerManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.area.WindowAreaCapability
import androidx.window.area.WindowAreaController
import androidx.window.area.WindowAreaInfo
import androidx.window.area.WindowAreaPresentationSessionCallback
import androidx.window.area.WindowAreaSessionPresenter
import androidx.window.core.ExperimentalWindowApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import shiori.android.R
import shiori.android.catalog.MangaRef
import shiori.android.catalog.coverSource
import shiori.android.design.motion.Motion
import shiori.android.design.parts.CoverLoader
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import java.security.MessageDigest

/** Whether this phone lets an app show something on its outer screen while the inner one is in use. */
enum class BackScreen { NOT_OFFERED, FOLDED, READY, ACTIVE }

/** One for the app: a controller only lets in what it has seen become available itself. */
private val controller by lazy { WindowAreaController.getOrCreate() }

private class Rear(val area: WindowAreaInfo?, val state: BackScreen)

/** Around launching and folding the system reports wrong states for some milliseconds. */
private const val SETTLE_MS = 300L

/** Why the outer screen could not be used the last time; null when it could. For Settings. */
var backScreenFailure by mutableStateOf<String?>(null)
    private set

// The state is read at once: the library changes the same object later.
@OptIn(ExperimentalCoroutinesApi::class)
private val rear: Flow<Rear> = flow { emitAll(controller.windowAreaInfos) }
    .map { areas -> areas.firstOrNull { it.type == WindowAreaInfo.Type.TYPE_REAR_FACING }.let { Rear(it, it.backScreen()) } }
    .catch { emit(Rear(null, BackScreen.NOT_OFFERED)) }
    .mapLatest {
        delay(SETTLE_MS)
        it
    }

@Composable
private fun rememberRear(): Rear {
    val current by rear.collectAsStateWithLifecycle(Rear(null, BackScreen.NOT_OFFERED))
    return current
}

private fun WindowAreaInfo?.backScreen(): BackScreen = when (this?.getCapability(WindowAreaCapability.Operation.OPERATION_PRESENT_ON_AREA)?.status) {
    WindowAreaCapability.Status.WINDOW_AREA_STATUS_AVAILABLE -> BackScreen.READY
    WindowAreaCapability.Status.WINDOW_AREA_STATUS_ACTIVE -> BackScreen.ACTIVE
    WindowAreaCapability.Status.WINDOW_AREA_STATUS_UNAVAILABLE -> BackScreen.FOLDED
    else -> BackScreen.NOT_OFFERED
}

@Composable
fun rememberBackScreen(): BackScreen = rememberRear().state

/** What a manga is called in the list of private ones: says nothing to whoever reads the settings file. */
fun MangaRef.privateKey(): String =
    MessageDigest.getInstance("SHA-256").digest("$sourceId|$id|$url".toByteArray()).take(12).joinToString("") { "%02x".format(it) }

/**
 * While it is composed and [on], the outer screen shows the cover, or a plain Shiori cover when [private]. It stops
 * when the phone is folded, the screen is left or the battery is low, and does not come back by itself once the
 * user ended it, until the phone has been folded.
 */
@Composable
fun BackCover(manga: MangaRef, covers: CoverLoader, on: Boolean, private: Boolean, modifier: Modifier = Modifier) {
    val activity = LocalActivity.current ?: return
    val rear = rememberRear()
    val area = rear.area
    val state = rear.state
    var ended by remember { mutableStateOf(false) }
    var started by remember { mutableStateOf(false) }
    var resumed by remember { mutableIntStateOf(0) }
    var session by remember { mutableStateOf<WindowAreaSessionPresenter?>(null) }
    var cover by remember(manga) { mutableStateOf<Bitmap?>(null) }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    LaunchedEffect(manga, on) { if (on) cover = covers.load(manga.toManga().coverSource(), WIDTH)?.asAndroidBitmap() }
    // Set when Shiori ends it: only the user's own end keeps it from coming back.
    val ours = remember { BooleanArray(1) }
    fun close() {
        ours[0] = true
        session?.close()
    }
    LaunchedEffect(on) {
        ended = false
        started = false
    }
    LaunchedEffect(state) {
        if (state == BackScreen.FOLDED || state == BackScreen.NOT_OFFERED) {
            ended = false
            started = false
        }
    }
    // Not a key: it is set in here.
    LaunchedEffect(on, state, ended, resumed) {
        if (!on || state != BackScreen.READY || ended || started || area == null || lowBattery(activity)) return@LaunchedEffect
        // Unfolding settles first.
        delay(600)
        started = true
        ours[0] = false
        try {
            controller.presentContentOnWindowArea(
                area.token as Binder, activity, ContextCompat.getMainExecutor(context),
                object : WindowAreaPresentationSessionCallback {
                    override fun onSessionStarted(session_: WindowAreaSessionPresenter) {
                        session = session_
                        backScreenFailure = null
                    }

                    override fun onSessionEnded(t: Throwable?) {
                        session = null
                        if (!ours[0]) ended = true
                        if (t != null) backScreenFailure = t.message ?: t.javaClass.simpleName
                    }

                    override fun onContainerVisibilityChanged(isVisible: Boolean) = Unit
                },
            )
        } catch (error: Exception) {
            backScreenFailure = error.message ?: error.javaClass.simpleName
            ended = true
        }
    }
    // Every change is drawn anew; the pictures fade into each other.
    LaunchedEffect(session, cover, private) { session?.let { show(it, cover.takeUnless { private }) } }
    LaunchedEffect(on, session) { if (!on) close() }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) close()
            if (event == Lifecycle.Event.ON_START) {
                started = false
                if (backScreenFailure != null) ended = false
                resumed++
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            close()
        }
    }

    var note by remember { mutableStateOf(false) }
    LaunchedEffect(session != null) {
        note = session != null
        if (note) delay(3_000)
        note = false
    }
    AnimatedVisibility(note, modifier, enter = fadeIn(Motion.spec(Motion.FADE_MS)), exit = fadeOut(Motion.spec(Motion.FADE_MS))) {
        Text(
            if (private) "Plain cover shown on the back" else "Cover shown on the back",
            Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(top = 72.dp)
                .background(Shiori.colors.surface, RoundedCornerShape(50)).padding(horizontal = 16.dp, vertical = 9.dp),
            color = Shiori.colors.text,
            style = ShioriType.label,
        )
    }
}

private const val WIDTH = 1_248
private const val LOW_BATTERY = 15

private fun lowBattery(activity: Activity): Boolean {
    val level = activity.getSystemService(BatteryManager::class.java)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 100
    return activity.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true || level in 1 until LOW_BATTERY
}

private fun show(session: WindowAreaSessionPresenter, cover: Bitmap?) {
    val context = session.context
    val frame = FrameLayout(context)
    frame.setBackgroundColor(if (cover == null) ROSE else Color.BLACK)
    val image = ImageView(context)
    if (cover != null) {
        image.scaleType = ImageView.ScaleType.CENTER_CROP
        image.setImageBitmap(cover)
        frame.addView(image, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    } else {
        image.setImageResource(R.drawable.shiori_icon)
        val size = context.resources.displayMetrics.widthPixels * 2 / 5
        frame.addView(image, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
    }
    // Dimmed: nobody reads on it, and dark pixels cost little.
    frame.addView(View(context).apply { setBackgroundColor(Color.argb(70, 0, 0, 0)) }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    // The hand that holds the phone rests here.
    session.window?.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
    frame.alpha = 0f
    session.setContentView(frame)
    frame.animate().alpha(1f).setDuration(400).start()
}

private val ROSE = Color.rgb(0xB4, 0x43, 0x6A)
