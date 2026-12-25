package com.shakeflash

import kotlin.math.sqrt

/**
 * 摇晃检测器：识别"快速摇三下"手势。
 *
 * 原理：监听加速度计，计算合加速度（含重力约 9.8 m/s²）。
 * 当合加速度冲高越过 [threshold] 记为一次"摇动"（只记上升沿，避免重复计数）；
 * 连续 [requiredShakes] 次摇动、相邻间隔都在 [maxGapMs] 毫秒以内才触发回调。
 * 触发后进入 [cooldownMs] 毫秒冷却期，防止同一段动作重复触发。
 *
 * 灵敏度调整：threshold 越小越灵敏（正常手持静止时合加速度约 9.8，
 * 用力晃手机通常会冲到 15~25）。误触多就调大，摇不动就调小。
 */
class ShakeDetector(
    private val threshold: Float = 13.5f,
    private val requiredShakes: Int = 3,
    private val maxGapMs: Long = 900L,
    private val cooldownMs: Long = 1200L,
    private val onDoubleShake: () -> Unit
) {
    private var above = false
    private var lastShakeAt = 0L
    private var streak = 0
    private var cooldownUntil = 0L

    fun onAccelerationChanged(x: Float, y: Float, z: Float, eventTimeMs: Long) {
        if (eventTimeMs < cooldownUntil) return

        val magnitude = sqrt(x * x + y * y + z * z)

        if (!above && magnitude >= threshold) {
            // 上升沿：一次摇动
            above = true
            streak = if (eventTimeMs - lastShakeAt <= maxGapMs) streak + 1 else 1
            lastShakeAt = eventTimeMs
            if (streak >= requiredShakes) {
                streak = 0
                cooldownUntil = eventTimeMs + cooldownMs
                onDoubleShake()
            }
        } else if (above && magnitude < threshold - 2.0f) {
            // 回落到阈值以下，准备检测下一次上升沿
            above = false
        }
    }

    /** 服务重启等场景下清空状态 */
    fun reset() {
        above = false
        lastShakeAt = 0L
        streak = 0
        cooldownUntil = 0L
    }
}