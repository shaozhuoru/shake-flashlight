package com.shakeflash

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 摇晃检测器：识别"快速左右摇三下"手势。
 *
 * 只响应手机"左右"方向（X 轴）的往复晃动，需同时满足：
 * 1. 方向过滤：扣除重力后，左右分量绝对值超过 [threshold]，
 *    且占总线性加速度的比例不低于 [dominance]（过滤前后/上下晃）
 * 2. 交替过滤：连续 [requiredShakes] 次摇动的左右方向必须交替
 *    （左→右→左…），单向撞动和翻转杂波不满足
 * 3. 旋转闸门：检测到重力方向明显变化（手机正在翻转/转动）时，
 *    立即取消当前计数——翻转产生的切向加速度尖峰一律无效
 * 4. 相邻摇动间隔在 [maxGapMs] 毫秒以内，触发后进入 [cooldownMs] 毫秒冷却期
 *
 * 灵敏度调整：嫌误触多就调大 threshold / dominance；
 * 摇不动就调小 threshold。
 */
class ShakeDetector(
    private val threshold: Float = 8.0f,
    private val dominance: Float = 0.7f,
    private val requiredShakes: Int = 3,
    private val maxGapMs: Long = 900L,
    private val cooldownMs: Long = 1200L,
    private val onShake: () -> Unit
) {
    /** 重力方向相邻两次采样夹角余弦低于此值视为"正在旋转" */
    private val rotationCosGate = 0.99f

    // 重力估计值（优先来自重力传感器，否则低通滤波）
    private var gx = 0f
    private var gy = 0f
    private var gz = 0f
    private var gravityReady = false
    private var gravityFromSensor = false

    private var above = false
    private var lastShakeAt = 0L
    private var streak = 0
    private var lastSign = 0
    private var cooldownUntil = 0L

    /** 重力传感器数据（可选；无该传感器时自动使用低通滤波） */
    fun onGravityChanged(x: Float, y: Float, z: Float) {
        if (gravityReady) {
            // 旋转闸门：重力方向突变 => 手机正在翻转/转动，取消当前计数
            val n1 = sqrt(gx * gx + gy * gy + gz * gz)
            val n2 = sqrt(x * x + y * y + z * z)
            if (n1 > 0.1f && n2 > 0.1f) {
                val cos = (gx * x + gy * y + gz * z) / (n1 * n2)
                if (cos < rotationCosGate) {
                    above = false
                    streak = 0
                    lastSign = 0
                }
            }
        }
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

        // 有效摇动：左右分量够大，且在总运动中占主导
        val isValidShake = ax >= threshold && ax >= dominance * linMag

        if (!above && isValidShake) {
            above = true
            val sign = if (lx > 0) 1 else -1
            if (sign == lastSign) {
                // 与上一次同方向：不是往复运动的新一拍，忽略
                return
            }
            lastSign = sign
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
        lastSign = 0
        cooldownUntil = 0L
    }
}