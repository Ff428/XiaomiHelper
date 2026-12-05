package dev.lackluster.mihelper.app.screen.systemui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.toColorInt
import dev.lackluster.hyperx.navigation.LocalNavigator
import dev.lackluster.hyperx.ui.layout.HyperXPage
import dev.lackluster.hyperx.ui.preference.ItemPosition
import dev.lackluster.hyperx.ui.preference.SeekBarPreference
import dev.lackluster.hyperx.ui.preference.SwitchPreference
import dev.lackluster.hyperx.ui.preference.TextPreference
import dev.lackluster.hyperx.ui.preference.core.rememberPreferenceState
import dev.lackluster.hyperx.ui.preference.itemPreferenceGroup
import dev.lackluster.mihelper.R
import dev.lackluster.mihelper.app.component.RebootActionItem
import dev.lackluster.mihelper.app.widget.preference.DropDownOption
import dev.lackluster.mihelper.app.widget.preference.DropDownPreference
import dev.lackluster.mihelper.data.Route
import dev.lackluster.mihelper.data.Scope
import dev.lackluster.mihelper.data.preference.Preferences
import top.yukonga.miuix.kmp.theme.MiuixTheme

private sealed interface SystemUIAction {
    data class NavigateTo(val route: Route) : SystemUIAction
}

private val autoExpandNotifOptions = listOf(
    DropDownOption(0, R.string.systemui_notif_expand_notif_def, summaryRes = R.string.systemui_notif_expand_notif_def_tips),
    DropDownOption(1, R.string.systemui_notif_expand_notif_first, summaryRes = R.string.systemui_notif_expand_notif_first_tips),
    DropDownOption(2, R.string.systemui_notif_expand_notif_ungrouped, summaryRes = R.string.systemui_notif_expand_notif_ungrouped_tips),
)

private val regionSamplingOptions = listOf(
    DropDownOption(0, R.string.systemui_statusbar_region_sampling_def, summaryRes = R.string.systemui_statusbar_region_sampling_def_tips),
    DropDownOption(1, R.string.systemui_statusbar_region_sampling_enable, summaryRes = R.string.systemui_statusbar_region_sampling_enable_tips),
    DropDownOption(2, R.string.systemui_statusbar_region_sampling_disable, summaryRes = R.string.systemui_statusbar_region_sampling_disable_tips),
)

private val forceColorSchemeOptions = listOf(
    DropDownOption(0, R.string.weather_card_color_default),
    DropDownOption(1, R.string.weather_card_color_light),
    DropDownOption(2, R.string.weather_card_color_dark),
)

@Composable
fun SystemUIPage() {
    val navigator = LocalNavigator.current

    val onAction: (SystemUIAction) -> Unit = { action ->
        when (action) {
            is SystemUIAction.NavigateTo -> navigator.push(action.route)
        }
    }

    SystemUIPageContent(
        onAction = onAction
    )
}

@Composable
private fun SystemUIPageContent(
    onAction: (SystemUIAction) -> Unit
) {
    val tintColor = MiuixTheme.colorScheme.onSurfaceSecondary

    val statusBarGestureActionOptions = remember(tintColor) {
        listOf(
            DropDownOption(0, R.string.common_default, iconRes = R.drawable.ic_quick_switch_default, iconTint = tintColor),
            DropDownOption(11, R.string.common_disabled, iconRes = R.drawable.ic_quick_switch_disabled, iconTint = tintColor),
            DropDownOption(1, R.string.action_notifications, iconRes = R.drawable.ic_quick_switch_notifications, iconTint = tintColor),
            DropDownOption(2, R.string.action_quick_settings, iconRes = R.drawable.ic_quick_switch_quick_settings, iconTint = tintColor),
            DropDownOption(3, R.string.action_lock_screen, iconRes = R.drawable.ic_quick_switch_lock_screen, iconTint = tintColor),
            DropDownOption(4, R.string.action_screenshot, iconRes = R.drawable.ic_quick_switch_screenshot, iconTint = tintColor),
            DropDownOption(12, R.string.action_back, iconRes = R.drawable.ic_quick_switch_back, iconTint = tintColor),
            DropDownOption(5, R.string.action_home, iconRes = R.drawable.ic_quick_switch_home, iconTint = tintColor),
            DropDownOption(6, R.string.action_recents, iconRes = R.drawable.ic_quick_switch_recents, iconTint = tintColor),
            DropDownOption(7, R.string.action_recognize_screen, iconRes = R.drawable.ic_quick_switch_recognize_screen, iconTint = tintColor),
            DropDownOption(8, R.string.action_xiaoai, iconRes = R.drawable.ic_quick_switch_xiaoai, iconTint = tintColor),
            DropDownOption(9, R.string.action_floating_window, iconRes = R.drawable.ic_quick_switch_floating_window, iconTint = tintColor),
            DropDownOption(10, R.string.action_scroll_to_top, iconRes = R.drawable.ic_quick_switch_scroll_top, iconTint = tintColor),
        )
    }

    HyperXPage(
        title = stringResource(R.string.page_systemui),
        actions = {
            RebootActionItem(
                appName = stringResource(R.string.scope_systemui),
                appPkg = arrayOf(Scope.SYSTEM_UI, Scope.SYSTEM_UI_PLUGIN),
            )
        }
    ) {
        itemPreferenceGroup(
            titleRes = R.string.ui_title_systemui_statusbar,
            position = ItemPosition.First
        ) {
            TextPreference(
                title = stringResource(R.string.systemui_statusbar_icon_tuner),
                onClick = { onAction(SystemUIAction.NavigateTo(Route.IconTuner)) }
            )
            TextPreference(
                title = stringResource(R.string.systemui_statusbar_icon_detail),
                onClick = { onAction(SystemUIAction.NavigateTo(Route.IconDetail)) }
            )
        }
        itemPreferenceGroup(
            titleRes = R.string.ui_title_systemui_lock_screen,
        ) {
            SwitchPreference(
                key = Preferences.SystemUI.LockScreen.HIDE_CARRIER_ONE,
                title = stringResource(R.string.systemui_lock_hide_carrier_one),
            )
            SwitchPreference(
                key = Preferences.SystemUI.LockScreen.HIDE_CARRIER_TWO,
                title = stringResource(R.string.systemui_lock_hide_carrier_two),
            )
        }
        itemPreferenceGroup(
            titleRes = R.string.ui_title_systemui_control_center,
            position = ItemPosition.Last
        ) {
            SwitchPreference(
                key = Preferences.SystemUI.ControlCenter.HIDE_CARRIER_ONE,
                title = stringResource(R.string.systemui_control_hide_carrier_one),
            )
            SwitchPreference(
                key = Preferences.SystemUI.ControlCenter.HIDE_CARRIER_TWO,
                title = stringResource(R.string.systemui_control_hide_carrier_two),
            )
            SwitchPreference(
                key = Preferences.SystemUI.ControlCenter.HIDE_CARRIER_HD,
                title = stringResource(R.string.systemui_control_hide_carrier_hd),
                summary = stringResource(R.string.systemui_control_hide_carrier_hd_tips),
            )
            SwitchPreference(
                key = Preferences.SystemUI.Plugin.CONTROL_CENTER_HIDE_EDIT,
                title = stringResource(R.string.systemui_control_hide_edit),
            )
        }
    }
}

@Composable
private fun MonetColorPreferenceItem() {
    val showDialog = remember { mutableStateOf(false) }
    val holdDown = remember { mutableStateOf(false) }

    val monetColorState = rememberPreferenceState(Preferences.SystemUI.NotifCenter.MONET_OVERLAY_COLOR)

    TextPreference(
        title = stringResource(R.string.systemui_others_monet_color),
        summary = stringResource(R.string.systemui_others_monet_color_tips),
        holdDownState = holdDown.value,
        value = monetColorState.value,
        onClick = {
            holdDown.value = true
            showDialog.value = true
        }
    )

    ColorPickerDialog(
        visible = showDialog.value,
        title = stringResource(R.string.systemui_others_monet_color),
        initialColor = Color(monetColorState.value.toColorInt()),
        onConfirm = { finalColor ->
            val finalHexString = String.format("#%08X", finalColor.toArgb())
            monetColorState.value = finalHexString
        },
        onDismissRequest = { showDialog.value = false },
        onDismissFinished = { holdDown.value = false },
        supportAlpha = false,
        message = stringResource(R.string.systemui_others_monet_color_tips),
    )
}
