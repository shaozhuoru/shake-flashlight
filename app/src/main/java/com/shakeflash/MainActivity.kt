package com.shakeflash

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    companion object {
        const val PREFS_NAME = "shakeflash_prefs"
        const val PREF_ENABLED = "service_enabled"

        fun prefs(context: Context) =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        fun prefsEnabled(context: Context): Boolean =
            prefs(context).getBoolean(PREF_ENABLED, false)
    }

    private lateinit var statusText: TextView
    private lateinit var toggleButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusText = findViewById(R.id.statusText)
        toggleButton = findViewById(R.id.buttonToggle)

        toggleButton.setOnClickListener { onToggleClicked() }
        findViewById<Button>(R.id.buttonAutoStart).setOnClickListener { openAutoStartSettings() }
        findViewById<Button>(R.id.buttonBattery).setOnClickListener { requestIgnoreBattery() }
        setupLanguageSpinner()

        if (!hasTorchSupport()) {
            Toast.makeText(this, R.string.toast_no_torch, Toast.LENGTH_LONG).show()
        }
    }

    override fun onResume() {
        super.onResume()
        updateUi()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_NOTIFICATION &&
            grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED
        ) {
            // 授权后直接继续启动
            if (!ShakeService.isRunning) startService()
        } else {
            Toast.makeText(this, R.string.toast_permission_needed, Toast.LENGTH_SHORT).show()
        }
    }

    /** 语言选择：跟随系统 / 中文 / 英文，切换后立即重建界面 */
    private fun setupLanguageSpinner() {
        val spinner = findViewById<Spinner>(R.id.languageSpinner)
        val options = listOf(
            getString(R.string.lang_system),
            getString(R.string.lang_zh),
            getString(R.string.lang_en)
        )
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, options)
        spinner.setSelection(
            when (LocaleHelper.selectedLanguage(this)) {
                "zh" -> 1
                "en" -> 2
                else -> 0
            }
        )
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?, view: View?, position: Int, id: Long
            ) {
                val value = when (position) {
                    1 -> "zh"
                    2 -> "en"
                    else -> "system"
                }
                if (LocaleHelper.selectedLanguage(this@MainActivity) != value) {
                    prefs(this@MainActivity).edit()
                        .putString(LocaleHelper.PREF_LOCALE, value).apply()
                    recreate()
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    private fun updateUi() {
        val running = ShakeService.isRunning
        statusText.text = getString(
            if (running) R.string.status_running else R.string.status_stopped
        )
        toggleButton.text = getString(
            if (running) R.string.action_stop else R.string.action_start
        )
    }

    private fun onToggleClicked() {
        if (ShakeService.isRunning) {
            ShakeService.stop(this)
            prefs(this).edit().putBoolean(PREF_ENABLED, false).apply()
            updateUi()
            Toast.makeText(this, R.string.toast_stopped, Toast.LENGTH_SHORT).show()
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATION)
            return
        }

        if (!isIgnoringBatteryOptimizations()) {
            requestIgnoreBattery()
        }
        startService()
    }

    private fun startService() {
        prefs(this).edit().putBoolean(PREF_ENABLED, true).apply()
        runCatching { ShakeService.start(this) }
        updateUi()
        Toast.makeText(this, R.string.toast_started, Toast.LENGTH_LONG).show()
    }

    private fun hasTorchSupport(): Boolean {
        val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        return runCatching {
            cm.cameraIdList.any { id ->
                cm.getCameraCharacteristics(id)
                    .get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrDefault(false)
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun requestIgnoreBattery() {
        val intent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:$packageName")
        )
        runCatching { startActivity(intent) }
    }

    /** 打开小米"自启动管理"页面；打不开时退回应用详情页 */
    private fun openAutoStartSettings() {
        val miuiIntent = Intent().apply {
            component = ComponentName(
                "com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity"
            )
        }
        val ok = runCatching { startActivity(miuiIntent) }.isSuccess
        if (!ok) {
            startActivity(Intent().apply {
                action = Settings.ACTION_APPLICATION_DETAILS_SETTINGS
                data = Uri.parse("package:$packageName")
            })
        }
        Toast.makeText(this, R.string.toast_autostart_opened, Toast.LENGTH_LONG).show()
    }
}