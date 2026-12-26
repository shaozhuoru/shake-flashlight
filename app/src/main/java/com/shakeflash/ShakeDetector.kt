package com.shakeflash

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 摇晃检测器：识别"快速左右摇三下"手势。
 *
 * 算法参考原生 shake 手势的通行实现：对加速度计合向量幅值围绕重力量
 * （约 9.81 m/s²）的偏离量做带滞回的振荡计数，而非单向冲量计数。
 *
 * 1. 幅值振荡计数：d = |a| - 9.81。d 冲高越过 +[peakThreshold] 记一个
 *    "正峰"，跌穿 -[peakThreshold] 记一个"负谷"，两者天然交替。
 *    连续温和的原地振荡（含手腕转动）也能逐峰数清——不依赖手机姿态不变，
 *    平移和原地晃同样有效。
 * 2. 节奏要求：相邻峰谷间隔在 [minGapMs]~[maxGapMs] 毫秒之间，
 *    连续 [requiredShakes] 次才触发。走路/口袋/单次磕碰是单峰或小幅，
 *    翻转是一次性大瞬态，都凑不齐"交替+紧凑节奏"，天然不误触。
 * 3. 方向弱校验（仅在凑满次数时做一次，不做实时闸门）：统计本次振荡
 *    窗口内线性加速度（扣除重力）的能量分布，左右分量（X 轴）能量占比
 *    不低于 [directionRatio] 才放行，过滤纯上下/前后晃。
 *    用"能量占比"而非瞬时占比，原地转动的切向加速度同样落在 X 轴上。
 * 4. 触发后进入 [cooldownMs] 毫秒冷却期。
 *
 * 灵敏度调整：嫌灵敏调大 peakThreshold / directionRatio；
 * 摇不动调小 peakThreshold。
 */
class ShakeDetector(
    private val peakThreshold: Float = 2.5f,
    private val directionRatio: Float = 0.4f,
    private val requiredShakes: Int = 3,
    private val maxGapMs: Long = 700L,
    private val minGapMs: Long = 60L,
    private val cooldownMs: Long = 1200L,
    private val onShake: () -> Unit
) {
    /** 静止时合加速度 ≈ 当地重力加速度 */
    private val gravityMagnitude = 9.80665f

    // 重力估计值（优先来自重力传感器，否则低通滤波）
    private var gx = 0f
    private var gy = 0f
    private var gz = 0f
    private var gravityReady = false
    private var gravityFromSensor = false

    // 振荡计数状态
    private var lastSign = 0
    private var streak = 0
    private var lastCountAt = 0L
    private var cooldownUntil = 0L

    // 本次振荡窗口内线性加速度的能量累积（方向弱校验用）
    private var sumAbsX = 0f
    private var sumAbsYZ = 0f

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
                    gx += 0.1f * (x - gx)
                    gy += 0.1f * (y - gy)
                    gz += 0.1f * (z - gz)
                }
            }
        }

        // 线性加速度（扣重力），累积方向能量
        if (gravityReady) {
            val lx = x - gx
            val ly = y - gy
            val lz = z - gz
            sumAbsX += abs(lx)
            sumAbsYZ += abs(ly) + abs(lz)
        }

        // 幅值围绕重力量的偏离：正峰 / 负谷交替计数
        val magnitude = sqrt(x * x + y * y + z * z)
        val deviation = magnitude - gravityMagnitude

        val sign = when {
            deviation > peakThreshold -> 1
            deviation < -peakThreshold -> -1
            else -> 0
        }
        if (sign == 0 || sign == lastSign) return

        // 峰谷事件（符号天然交替）
        val gap = eventTimeMs - lastCountAt
        if (gap < minGapMs) return

        streak = if (streak > 0 && gap <= maxGapMs) streak + 1 else 1
        lastSign = sign
        lastCountAt = eventTimeMs

        if (streak >= requiredShakes) {
            // 凑满次数：做一次方向弱校验后触发
            val directionOk = sumAbsYZ <= 0f ||
                sumAbsX >= directionRatio * sumAbsYZ
            resetWindow()
            if (directionOk) {
                cooldownUntil = eventTimeMs + cooldownMs
                onShake()
            }
        }
    }

    /** 清空一次振荡窗口的计数状态（触发后或节奏中断后） */
    private fun resetWindow() {
        lastSign = 0
        streak = 0
        lastCountAt = 0L
        sumAbsX = 0f
        sumAbsYZ = 0f
    }

    /** 服务重启等场景下清空全部状态 */
    fun reset() {
        gravityReady = false
        gravityFromSensor = false
        cooldownUntil = 0L
        resetWindow()
    }
}