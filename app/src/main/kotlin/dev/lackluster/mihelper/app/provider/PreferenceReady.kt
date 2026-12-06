package dev.lackluster.mihelper.app.provider

import androidx.compose.runtime.compositionLocalOf

/**
 * XposedProvider 连通、remotePreferences 可用之后置 true。
 * 页面在为 false 时不渲染开关，避免首帧用 PreferenceKey.default 渲染再跳回真实值。
 */
val LocalPreferenceReady = compositionLocalOf { true }
