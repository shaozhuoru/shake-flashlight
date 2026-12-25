package com.shakeflash

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 摇晃检测器：识别"快速左右摇三下"手势。
 *
 * 只响应手机"左右"方向（X 轴）的晃动：
 * 1. 从加速度计读数中扣除重力，得到线性加速度
 *    （优先使用系统重力传感器；设备不支持时退回低通滤波估计）
 * 2. 当左右分量的绝对值超过 [threshold]，且该分量占总线性加速度
 *    的比例不低于 [dominance] 时，记为一次"摇动"。
 *    前后晃、上下晃时左右分量占比很小，会被过滤掉。
 * 3. 连续 [requiredShakes] 次摇动、相邻间隔都在 [maxGapMs] 毫秒以内才触发回调。
 * 4. 触发后进入 [cooldownMs] 毫秒冷却期，防止同一段动作重复触发。
 *
 * 灵敏度调整：threshold 越小越灵敏；嫌误触多就调大 threshold 或 dominance。
 */
class ShakeDetector(
    private val threshold: Float = 8.0f,
    private val dominance: Float = 0.6f,
    private val requiredShakes: Int = 3,
    private val maxGapMs: Long = 900L,
    private val cooldownMs: Long = 1200L,
    private val onShake: () -> Unit
) {
    // 重力估计值（优先来自重力传感器，否则低通滤波）
    private var gx = 0f
    private var gy = 0f
    private var gz = 0f
    private var gravityReady = false
    private var gravityFromSensor = false

    private var above = false
    private var lastShakeAt = 0L
    private var streak = 0
    private var cooldownUntil = 0L

    /** 重力传感器数据（可选；无该传感器时自动使用低通滤波） */
    fun onGravityChanged(x: Float, y: Float, z: Float) {
        gx = x
        gy = y
        gz = z
        gravityReady = true
        gravityFromSensor = true
    }

    fun onAccelerationChanged(x: Float, y: Float, z: Float, eventTimeMs: Long) {
        if (eventTimeMs < cooldownUntil) return

        // 无重力传感器时，用低通滤波估计重力方向
        if (!gravityFromSensor) {
            when {
                !gravityReady -> {
                    gx = x; gy = y; gz = z
                    gravityReady = true
                }
                else -> {
                    gx += 0.15f * (x - gx)
                    gy += 0.15f * (y - gy)
                    gz += 0.15f * (z - gz)
                }
            }
        }
        if (!gravityReady) return

        // 线性加速度 = 原始读数 - 重力
        val lx = x - gx
        val ly = y - gy
        val lz = z - gz
        val ax = abs(lx)
        val linMag = sqrt(lx * lx + ly * ly + lz * lz)

        // 有效摇动：左右分量够大，且在总运动中占主导（过滤前后/上下晃）
        val isValidShake = ax >= threshold && ax >= dominance * linMag

        if (!above && isValidShake) {
            // 上升沿：一次摇动（迟滞防止同一次晃动重复计数）
            above = true
            streak = if (eventTimeMs - lastShakeAt <= maxGapMs) streak + 1 else 1
            lastShakeAt = eventTimeMs
            if (streak >= requiredShakes) {
                streak = 0
                cooldownUntil = eventTimeMs + cooldownMs
                onShake()
            }
        } else if (above && ax < threshold * 0.5f) {
            // 回落到半阈值以下，准备检测下一次上升沿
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