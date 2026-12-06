package dev.lackluster.mihelper.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation3.runtime.NavEntry
import dev.lackluster.hyperx.core.HyperXActivity
import dev.lackluster.hyperx.ui.layout.HyperXAppLayout
import dev.lackluster.mihelper.data.Route
import dev.lackluster.mihelper.app.screen.MainPage
import dev.lackluster.mihelper.app.screen.EmptyPage
import dev.lackluster.mihelper.app.screen.settings.ModuleSettingsPage
import dev.lackluster.mihelper.app.state.GlobalUIViewModel
import dev.lackluster.hyperx.ui.preference.core.LocalPreferenceActions
import dev.lackluster.mihelper.app.provider.AppPreferenceActions
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import dev.lackluster.mihelper.data.preference.Preferences
import dev.lackluster.mihelper.app.utils.TelegramMediaHider
import androidx.compose.runtime.LaunchedEffect
import dev.lackluster.mihelper.app.provider.LocalPreferenceReady
import dev.lackluster.mihelper.app.screen.MenuPage
import dev.lackluster.mihelper.app.screen.others.intentresolver.RerankShareTargetsPage
import dev.lackluster.mihelper.app.screen.systemui.SystemUIPage
import dev.lackluster.mihelper.app.screen.systemui.icon.detail.IconDetailPage
import dev.lackluster.mihelper.app.screen.systemui.icon.position.IconPositionPage
import dev.lackluster.mihelper.app.screen.systemui.icon.IconTunerPage
import dev.lackluster.mihelper.app.screen.systemui.media.MediaControlPage
import dev.lackluster.mihelper.app.screen.systemui.NotifLayoutOptPage
import dev.lackluster.mihelper.app.screen.systemui.notif.pinned.NotifPinnedAppsPage
import dev.lackluster.mihelper.app.screen.systemui.statusbar.StatusBarClockPage
import dev.lackluster.mihelper.app.screen.plus.PlusCorePatchPage
import dev.lackluster.mihelper.app.screen.plus.PlusFileTransferPage
import dev.lackluster.mihelper.app.screen.plus.PlusSecurityGuardPage
import dev.lackluster.mihelper.app.screen.plus.PlusShareTargetsPage
import dev.lackluster.mihelper.app.screen.systemui.statusbar.StatusBarFontPage
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

class MainActivity : HyperXActivity() {

    @Composable
    override fun AppContent() {
        val globalUiVm: GlobalUIViewModel = koinViewModel()
        val uiConfig by globalUiVm.configFlow.collectAsState()

        val appPreferenceActions: AppPreferenceActions = koinInject()

        val preferenceReady by appPreferenceActions.readyFlow.collectAsState()

        // 开关开着但 .nomedia 被清掉（比如重装 Telegram）时自动补回
        LaunchedEffect(preferenceReady) {
            if (!preferenceReady) return@LaunchedEffect
            withContext(Dispatchers.IO) {
                TelegramMediaHider.ensureState(appPreferenceActions.get(Preferences.Plus.HIDE_TELEGRAM_MEDIA))
            }
        }

        CompositionLocalProvider(
            LocalPreferenceActions provides appPreferenceActions,
            LocalPreferenceReady provides preferenceReady
        ) {
            HyperXAppLayout(
                config = uiConfig,
                primaryContent = { MainPage() },
                emptyContent = { EmptyPage() },
                customEntryProvider = { key ->
                    NavEntry(key) {
                        when (key) {
                            is Route.ModuleSettings -> ModuleSettingsPage()
                            is Route.SystemUI -> SystemUIPage()
                            is Route.Menu -> MenuPage()
//                            is Route.DevUITest -> UITestPage(navigator, adjustPadding, mode)
                            is Route.StatusBarFont -> StatusBarFontPage()
                            is Route.StatusBarClock -> StatusBarClockPage()
                            is Route.IconTuner -> IconTunerPage()
                            is Route.IconDetail -> IconDetailPage()
                            is Route.NotifMediaControl -> MediaControlPage(false)
                            is Route.IslandMediaControl -> MediaControlPage(true)
                            is Route.StatusBarIconPosition -> IconPositionPage()
//                            is Route.DevUITest2 -> MediaActionResizePage(navigator, adjustPadding, "MediaActionResizePage", mode = mode)
                            is Route.RerankShareTargets -> RerankShareTargetsPage()
                            is Route.PlusCorePatch -> PlusCorePatchPage()
                            is Route.PlusSecurityGuard -> PlusSecurityGuardPage()
                            is Route.PlusShareTargets -> PlusShareTargetsPage()
                            is Route.PlusFileTransfer -> PlusFileTransferPage()
                            is Route.NotifLayoutOpt -> NotifLayoutOptPage()
                            is Route.NotifPinnedApps -> NotifPinnedAppsPage()
                            else -> {}
                        }
                    }
                }
            )
        }
    }
}
