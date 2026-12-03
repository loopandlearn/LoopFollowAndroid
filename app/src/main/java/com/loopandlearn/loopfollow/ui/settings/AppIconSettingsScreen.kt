package com.loopandlearn.loopfollow.ui.settings

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.loopandlearn.loopfollow.LoopFollowApplication
import com.loopandlearn.loopfollow.R
import com.loopandlearn.loopfollow.helpers.LogManager
import com.loopandlearn.loopfollow.storage.Observable
import com.loopandlearn.loopfollow.ui.components.NavScreen
import com.loopandlearn.loopfollow.ui.theme.LocalAppColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

// ANDROID-DEVIATION: one preview per icon, the light one, since that is what the launcher shows in either appearance.
enum class AppIconOption(val displayName: String, @DrawableRes val preview: Int) {
    CLASSIC("Classic", R.drawable.app_icon_preview_classic),
    PINK("Pink", R.drawable.app_icon_preview_pink),
    LAVENDER("Lavender", R.drawable.app_icon_preview_lavender),
    MINT("Mint", R.drawable.app_icon_preview_mint),
    MIDNIGHT("Midnight", R.drawable.app_icon_preview_midnight),
    SPRING("Spring", R.drawable.app_icon_preview_spring),
    SUMMER("Summer", R.drawable.app_icon_preview_summer),
    AUTUMN("Autumn", R.drawable.app_icon_preview_autumn),
    WINTER("Winter", R.drawable.app_icon_preview_winter);

    /** The launcher activity-alias in AndroidManifest.xml that shows this icon. */
    val aliasClassName: String get() = if (this == CLASSIC) "$NAMESPACE.ui.MainActivity" else "$NAMESPACE.AppIcon$displayName"

    companion object {
        /** The manifest namespace, which alias names are resolved against; the application ID can carry a suffix. */
        val NAMESPACE: String = LoopFollowApplication::class.java.`package`!!.name

        /** Classic's alias is enabled in the manifest and the others are disabled, so the default state follows that. */
        fun isEnabled(option: AppIconOption, state: Int): Boolean =
            state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && option == CLASSIC)

        /** The option whose alias is enabled, given each alias's component enabled state. */
        fun fromEnabledStates(stateOf: (String) -> Int): AppIconOption =
            entries.firstOrNull { isEnabled(it, stateOf(it.aliasClassName)) } ?: CLASSIC

        /** How many aliases are enabled; anything but one means no launcher entry or several. */
        fun enabledCount(stateOf: (String) -> Int): Int =
            entries.count { isEnabled(it, stateOf(it.aliasClassName)) }
    }
}

/**
 * The chosen icon is the enabled launcher alias.
 *
 * ANDROID-DEVIATION: A new choice is applied when LoopFollow leaves the foreground. Android removes the task that
 * was started from a launcher alias when that alias is disabled, which would close the open app.
 */
object AppIconManager {
    private val context: Context get() = LoopFollowApplication.instance
    private val _current = MutableStateFlow(read())
    val current: StateFlow<AppIconOption> = _current
    private var pending = false
    private var observing = false

    private fun stateOf(className: String): Int =
        context.packageManager.getComponentEnabledSetting(ComponentName(context, className))

    private fun read(): AppIconOption = AppIconOption.fromEnabledStates(::stateOf)

    /**
     * Run at app start: with no launcher entry, Classic is enabled at once (enabling removes no task); with
     * several, the first is applied on the next background.
     */
    fun reconcile() {
        when (AppIconOption.enabledCount(::stateOf)) {
            1 -> Unit
            0 -> {
                LogManager.log(LogManager.Category.GENERAL, "No app icon enabled; enabling Classic")
                runCatching { setState(AppIconOption.CLASSIC, PackageManager.COMPONENT_ENABLED_STATE_ENABLED) }
                _current.value = read()
            }
            else -> schedule(read())
        }
    }

    fun select(option: AppIconOption) {
        if (option == _current.value && !pending) return
        schedule(option)
    }

    private fun schedule(option: AppIconOption) {
        _current.value = option
        pending = true
        if (!observing) {
            observing = true
            ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
                override fun onStop(owner: LifecycleOwner) {
                    // Left for a later background while an alarm is up, so its Snoozer stays over the lock screen.
                    if (pending && Observable.currentAlarm.value == null) apply(_current.value)
                }
            })
        }
    }

    private fun setState(option: AppIconOption, state: Int) =
        context.packageManager.setComponentEnabledSetting(ComponentName(context, option.aliasClassName), state, PackageManager.DONT_KILL_APP)

    private fun apply(option: AppIconOption) {
        pending = false
        val pm = context.packageManager
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.setComponentEnabledSettings(
                    AppIconOption.entries.map {
                        PackageManager.ComponentEnabledSetting(
                            ComponentName(context, it.aliasClassName),
                            if (it == option) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                            PackageManager.DONT_KILL_APP,
                        )
                    },
                )
            } else {
                // The chosen alias is enabled first, so there is always a launcher entry.
                setState(option, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
                for (other in AppIconOption.entries) {
                    if (other != option) setState(other, PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
                }
            }
        } catch (e: Exception) {
            LogManager.log(LogManager.Category.GENERAL, "Failed to change app icon: ${e.message}")
            _current.value = read()
        }
    }
}

@Composable
fun AppIconImage(option: AppIconOption, size: Dp, modifier: Modifier = Modifier) {
    val colors = LocalAppColors.current
    val shape = RoundedCornerShape(size * 0.225f)
    Image(
        painterResource(option.preview),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size)
            .clip(shape)
            .border(0.5.dp, colors.primaryText.copy(alpha = 0.1f), shape),
    )
}

@Composable
fun AppIconSettingsScreen(onBack: () -> Unit) {
    val colors = LocalAppColors.current
    val current by AppIconManager.current.collectAsStateWithLifecycle()

    NavScreen("App Icon", onBack = onBack) {
        Column(
            Modifier
                .fillMaxSize()
                .background(colors.groupedBackground)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(12.dp))
            AppIconImage(current, 110.dp, Modifier.shadow(8.dp, RoundedCornerShape(110.dp * 0.225f)))
            Spacer(Modifier.height(10.dp))
            Text(current.displayName, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = colors.primaryText)
            Spacer(Modifier.height(24.dp))

            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.cell)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                AppIconOption.entries.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { option ->
                            IconCell(option, option == current, Modifier.weight(1f)) { AppIconManager.select(option) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            // ANDROID-DEVIATION: The launcher icon changes once LoopFollow leaves the foreground, and Android shows no
            // confirmation; launchers differ in how they treat a home screen icon whose launcher entry changes.
            Text(
                "The icon on the home screen changes when you leave LoopFollow. Some launchers take a moment to show it " +
                    "or remove it from the home screen, so you may need to add it there again. The watch app keeps the classic icon.",
                fontSize = 13.sp,
                color = colors.secondaryText,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun IconCell(option: AppIconOption, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalAppColors.current
    Column(
        modifier
            .selectable(selected = selected, onClick = onClick)
            .semantics { contentDescription = option.displayName },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            AppIconImage(
                option,
                72.dp,
                Modifier
                    .border(3.dp, if (selected) colors.blue else Color.Transparent, RoundedCornerShape(20.dp))
                    .padding(4.dp),
            )
            if (selected) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 6.dp, y = (-6).dp)
                        .size(22.dp)
                        .background(Color.White, CircleShape),
                ) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = colors.blue, modifier = Modifier.size(22.dp))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            option.displayName,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) colors.primaryText else colors.secondaryText,
        )
    }
}
