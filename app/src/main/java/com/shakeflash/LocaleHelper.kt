package com.shakeflash

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * 应用内语言切换：把用户选择的语言（跟随系统/中文/英文）应用到
 * Activity 与 Service 的资源上下文。Activity 需在 attachBaseContext
 * 中调用 [wrap]；Service 在取字符串前调用 [wrap]。
 */
object LocaleHelper {

    const val PREF_LOCALE = "app_locale"

    /** "system" / "zh" / "en" */
    fun selectedLanguage(context: Context): String =
        MainActivity.prefs(context).getString(PREF_LOCALE, "system") ?: "system"

    /** 返回按所选语言配置过的 Context；选"跟随系统"时原样返回 */
    fun wrap(context: Context): Context {
        val lang = selectedLanguage(context)
        if (lang == "system") return context
        val config = Configuration(context.resources.configuration)
        config.setLocale(Locale(lang))
        return context.createConfigurationContext(config)
    }
}