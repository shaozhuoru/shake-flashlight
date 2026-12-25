package com.shakeflash

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 摇晃检测器：识别"快速左右摇三下"手势（局部极值计数，接近原生手感）。
 *
 * 只响应手机"左右"方向（X 轴）的往复晃动：
 * 1. 扣除重力得到线性加速度（优先重力传感器，无则低通滤波估计）
 * 2. 对左右分量 lx 做**局部极值计数**：信号由升转降（波峰）或由降转升（波谷）
 *    即记一次"摇动"，只要该极值幅度超过 [threshold] 且当时左右分量占总
 *    线性加速度比例不低于 [dominance]。连续温和的振荡也能逐峰数清，
 *    不要求"冲高后跌回低电平"，因此轻摇、连摇都灵敏顺滑；
 *    前后/上下晃的左右分量极值小或占比低，天然被过滤。
 * 3. 极值符号必须交替（波峰→波谷→波峰…），同向漂移/单向撞动不计数
 * 4. 旋转闸门：重力方向突变（手机正在翻转/转动）时立即取消当前计数
 * 5. 相邻摇动间隔在 [maxGapMs] 毫秒以内，凑满 [requiredShakes] 次触发回调，
 *    触发后进入 [cooldownMs] 毫秒冷却期
 *
 * 灵敏度调整：嫌误触多就调大 threshold / dominance；摇不动就调小 threshold。
 */
class ShakeDetector(
    private val threshold: Float = 6.5f,
    private val dominance: Float = 0.7f,
    private val requiredShakes: Int = 3,
    private val maxGapMs: Long = 900L,
    private val cooldownMs: Long = 1200L,
    private val onShake: () -> Unit
) {
    /** 重力方向相邻两次采样夹角余弦低于此值视为"正在旋转" */
    private val rotationCosGate = 0.99f

    /** 两次计数之间的最小间隔，滤除噪声抖动产生的假极值 */
    private val minSwingGapMs = 80L

    // 重力估计值（优先来自重力传感器，否则低通滤波）
    private var gx = 0f
    private var gy = 0f
    private var gz = 0f
    private var gravityReady = false
    private var gravityFromSensor = false

    // 局部极值追踪
    private var prevLx = 0f
    private var prevDominant = false
    private var prevIncreasing = false
    private var prevInitialized = false

    private var lastShakeAt = 0L
    private var lastCountAt = 0L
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
        val linMag = sqrt(lx * lx + ly * ly + lz * lz)
        val dominant = abs(lx) >= dominance * linMag

        if (prevInitialized) {
            val increasing = lx > prevLx
            if (increasing != prevIncreasing) {
                // prevLx 是一个局部极值点（波峰或波谷）= 一次摇动
                val amp = abs(prevLx)
                if (amp >= threshold && prevDominant &&
                    eventTimeMs - lastCountAt >= minSwingGapMs
                ) {
                    val sign = if (prevLx > 0) 1 else -1
                    if (sign != lastSign) {
                        lastSign = sign
                        lastCountAt = eventTimeMs
                        streak =
                            if (eventTimeMs - lastShakeAt <= maxGapMs) streak + 1 else 1
                        lastShakeAt = eventTimeMs
                        if (streak >= requiredShakes) {
                            streak = 0
                            cooldownUntil = eventTimeMs + cooldownMs
                            onShake()
                        }
                    }
                }
            }
            prevIncreasing = increasing
        }

        prevLx = lx
        prevDominant = dominant
        prevInitialized = true
    }

    /** 服务重启等场景下清空状态 */
    fun reset() {
        prevInitialized = false
        lastShakeAt = 0L
        lastCountAt = 0L
        streak = 0
        lastSign = 0
        cooldownUntil = 0L
    }
}