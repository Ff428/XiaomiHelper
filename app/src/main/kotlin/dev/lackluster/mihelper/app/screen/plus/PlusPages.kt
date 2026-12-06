package dev.lackluster.mihelper.app.screen.plus

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.lackluster.hyperx.ui.layout.HyperXPage
import dev.lackluster.hyperx.ui.preference.ItemPosition
import dev.lackluster.hyperx.ui.preference.EditTextPreference
import dev.lackluster.hyperx.ui.preference.SwitchPreference
import dev.lackluster.hyperx.ui.preference.ValuePosition
import dev.lackluster.hyperx.ui.preference.itemPreferenceGroup
import dev.lackluster.mihelper.R
import kotlinx.coroutines.launch
import dev.lackluster.mihelper.app.utils.TelegramMediaHider
import androidx.compose.runtime.rememberCoroutineScope
import dev.lackluster.mihelper.app.component.RebootActionItem
import dev.lackluster.mihelper.data.Scope
import dev.lackluster.mihelper.app.provider.LocalPreferenceReady
import dev.lackluster.mihelper.data.preference.Preferences

@Composable
fun PlusCorePatchPage() {
    if (!LocalPreferenceReady.current) return
    val title = stringResource(R.string.page_plus_core)
    HyperXPage(
        title = title,
        actions = {
            RebootActionItem(appName = title, appPkg = arrayOf(Scope.SYSTEM))
        }
    ) {
        itemPreferenceGroup(
            key = R.string.page_plus_core,
            title = title,
            position = ItemPosition.First
        ) {
            SwitchPreference(key = Preferences.Plus.BYPASS_VERIFICATION, title = stringResource(R.string.plus_bypass_verification))
            SwitchPreference(key = Preferences.Plus.BYPASS_EXACT_SIG_MATCH, title = stringResource(R.string.plus_bypass_exact_sig_match))
            SwitchPreference(key = Preferences.Plus.ALLOW_DOWNGRADE, title = stringResource(R.string.plus_allow_downgrade))
            SwitchPreference(key = Preferences.Plus.BYPASS_MIN_SDK, title = stringResource(R.string.plus_bypass_min_sdk))
            SwitchPreference(key = Preferences.Plus.BYPASS_DIGEST, title = stringResource(R.string.plus_bypass_digest))
            SwitchPreference(key = Preferences.Plus.BYPASS_SHARED_USER, title = stringResource(R.string.plus_bypass_shared_user))
            SwitchPreference(key = Preferences.Plus.BYPASS_ARSC_ALIGN, title = stringResource(R.string.plus_bypass_arsc_align))
            SwitchPreference(key = Preferences.Plus.BYPASS_BLOCK, title = stringResource(R.string.plus_bypass_block))
            SwitchPreference(key = Preferences.Plus.BYPASS_ISOLATION, title = stringResource(R.string.plus_bypass_isolation))
            SwitchPreference(key = Preferences.Plus.USE_PREVIOUS_SIGNATURES, title = stringResource(R.string.plus_use_previous_signatures))
            SwitchPreference(key = Preferences.Plus.HIDDEN_API_SYSTEM_APPS, title = stringResource(R.string.plus_hidden_api_system_apps))
        }
    }
}

@Composable
fun PlusSecurityGuardPage() {
    if (!LocalPreferenceReady.current) return
    val title = stringResource(R.string.page_plus_guard)
    HyperXPage(
        title = title,
        actions = {
            RebootActionItem(appName = title, appPkg = arrayOf(Scope.SECURITY_CENTER, Scope.SECURITY_ADD, Scope.PACKAGE_INSTALLER))
        }
    ) {
        itemPreferenceGroup(
            key = R.string.page_plus_guard,
            title = title,
            position = ItemPosition.First
        ) {
            SwitchPreference(key = Preferences.Plus.GUARD_INSTALL_INTERCEPT, title = stringResource(R.string.plus_guard_install_intercept))
            SwitchPreference(key = Preferences.Plus.GUARD_ADB_VERIFY, title = stringResource(R.string.plus_guard_adb_verify))
        }
    }
}

@Composable
fun PlusShareTargetsPage() {
    if (!LocalPreferenceReady.current) return
    val title = stringResource(R.string.page_plus_share)
    HyperXPage(
        title = title,
        actions = {
            RebootActionItem(appName = title, appPkg = arrayOf(Scope.MI_INTENT_RESOLVER))
        }
    ) {
        itemPreferenceGroup(
            key = R.string.page_plus_share,
            title = title,
            position = ItemPosition.First
        ) {
            SwitchPreference(key = Preferences.Plus.SHARE_PIN, title = stringResource(R.string.plus_share_pin))
            SwitchPreference(key = Preferences.Plus.SHARE_HIDE, title = stringResource(R.string.plus_share_hide))
            SwitchPreference(key = Preferences.Plus.SHARE_COLLAPSE, title = stringResource(R.string.plus_share_collapse))
            EditTextPreference(
                key = Preferences.Plus.SHARE_COLLAPSE_LIMIT,
                title = stringResource(R.string.plus_share_collapse_limit),
                dialogMessage = stringResource(R.string.plus_share_collapse_limit_tips),
                isValueValid = { it.toIntOrNull()?.let { v -> v in 1..20 } == true },
                valuePosition = ValuePosition.Summary
            )
        }
    }
}

@Composable
fun PlusFileTransferPage() {
    if (!LocalPreferenceReady.current) return
    val title = stringResource(R.string.page_plus_file)
    HyperXPage(
        title = title,
        actions = {
            RebootActionItem(appName = title, appPkg = arrayOf(Scope.FILE_EXPLORER, Scope.GOOGLE_DOCUMENTS_UI, Scope.MISHARE_CONNECTIVITY))
        }
    ) {
        itemPreferenceGroup(
            key = R.string.page_plus_file,
            title = title,
            position = ItemPosition.First
        ) {
            SwitchPreference(key = Preferences.Plus.FILE_PICKER, title = stringResource(R.string.plus_file_picker))
            SwitchPreference(key = Preferences.Plus.MISHARE_MT, title = stringResource(R.string.plus_mishare_mt))
            val hideTelegramScope = rememberCoroutineScope()
            SwitchPreference(
                key = Preferences.Plus.HIDE_TELEGRAM_MEDIA,
                title = stringResource(R.string.plus_hide_telegram_media),
                summary = stringResource(R.string.plus_hide_telegram_media_tips),
                onCheckedChange = { enabled ->
                    hideTelegramScope.launch { TelegramMediaHider.apply(enabled) }
                }
            )
        }
    }
}
