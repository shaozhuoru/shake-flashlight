package com.shakeflash

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 摇晃手势检测器（v3.2，手腕"左右切动"专用）。
 *
 * 目标手势：竖屏持机，手腕像切菜一样快速左右切动两下
 * （轻快利落，半秒内完成）。
 *
 * 原理——只看"左右轴"（设备 X 轴）的线性加速度脉冲：
 * - 每帧计算线性加速度 lx = x - 重力X 分量（重力传感器扣除）。
 *   左右切动的发力全部落在这个轴上；敲台面、走路、拿放手机
 *   主要是垂直轴动作，X 轴分量很小，天然被排除。
 * - 每一次发力（甩出去 / 刹回来）形成一个 |lx| 超过 [pulseThreshold]
 *   的脉冲。一下"切"包含两个脉冲（加速去 + 刹车回），左右切两下
 *   产生"正-负-负-正"的脉冲序列，按折返计数得到 3 拍。
 * - [windowMs] 毫秒内凑满 [requiredBeats] 个交替拍即触发；
 *   只切一下只有 2 拍，不会触发。
 * - 翻转保护：第一拍时记录重力方向，后续拍朝向扫过超过约 70°
 *   （cos < [maxOrientationCos]）即作废序列。正常左右切的手腕
 *   转角远小于 70°；翻转/翻搅会让朝向大幅扫过。
 * - 触发后进入 [cooldownMs] 毫秒冷却期。
 *
 * 误触源对照：
 * - 拍台面：敲击是垂直冲量，X 轴无脉冲 → 不触发
 * - 走路/口袋：横向摆动幅度约 0.5~1.5，低于阈值 2.5；且步频
 *   （约 500ms/步）凑不进 700ms 窗口的 3 拍
 * - 拿起/放下/随手摆弄：动作缓而弱，X 轴脉冲到不了阈值
 * - 翻转/翻搅：朝向扫过保护拒绝
 *
 * 调节：切不动没反应 → 调小 pulseThreshold（试 2.0）或调大
 * windowMs（试 900）；太灵敏 → 调大 pulseThreshold（试 3.5）。
 */
class ShakeDetector(
    private val pulseThreshold: Float = 2.5f,
    private val requiredBeats: Int = 3,
    private val windowMs: Long = 700L,
    private val maxOrientationCos: Float = 0.34f,
    private val cooldownMs: Long = 1200L,
    private val onShake: () -> Unit
) {
    /** 重力估计（优先来自重力传感器，否则低通滤波） */
    private var gx = 0f
    private var gy = 0f
    private var gz = 0f
    private var gravityReady = false
    private var gravityFromSensor = false

    // X 轴脉冲状态机
    private var pulseSign = 0      // 0=空闲，±1=脉冲进行中
    private var pulsePeak = 0f

    // 拍计数
    private var beats = 0          // 当前序列已计的拍数
    private var firstBeatAt = 0L   // 序列第一拍时刻
    private var lastBeatSign = 0   // 上一拍方向
    private var refGx = 0f         // 第一拍的重力方向（翻转保护基准）
    private var refGy = 0f
    private var refGz = 0f
    private var refReady = false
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
                    gx += 0.1f * (x - gx)
                    gy += 0.1f * (y - gy)
                    gz += 0.1f * (z - gz)
                }
            }
        }

        // 左右轴（X）线性加速度（扣重力）
        val lx = if (gravityReady) x - gx else 0f

        // X 轴脉冲状态机：超过阈值开始/跟踪一个脉冲，回落或换向即结束
        if (pulseSign == 0) {
            if (lx > pulseThreshold) {
                pulseSign = 1
                pulsePeak = lx
            } else if (lx < -pulseThreshold) {
                pulseSign = -1
                pulsePeak = -lx
            }
        } else {
            val sameSide = lx * pulseSign > 0f
            if (sameSide && abs(lx) > pulsePeak) pulsePeak = abs(lx)
            if (!sameSide || abs(lx) < pulseThreshold * 0.4f) {
                val sign = pulseSign
                pulseSign = 0
                pulsePeak = 0f
                onPulseComplete(sign, eventTimeMs)
            }
        }
    }

    /** 一个 X 轴脉冲结束：折返判定与拍计数 */
    private fun onPulseComplete(sign: Int, eventTimeMs: Long) {
        if (beats == 0 || eventTimeMs - firstBeatAt > windowMs) {
            // 第一拍（或上一序列已超时）：开新序列
            startSequence(sign, eventTimeMs)
            return
        }
        if (sign == lastBeatSign) {
            // 连续同向（未折返）：不计拍
            return
        }

        // 翻转保护：相对第一拍朝向扫过过大 → 作废序列
        if (refReady && gravityReady) {
            val n1 = sqrt(refGx * refGx + refGy * refGy + refGz * refGz)
            val n2 = sqrt(gx * gx + gy * gy + gz * gz)
            if (n1 > 0.1f && n2 > 0.1f) {
                val cos = (refGx * gx + refGy * gy + refGz * gz) / (n1 * n2)
                if (cos < maxOrientationCos) {
                    resetSequence()
                    return
                }
            }
        }

        beats++
        lastBeatSign = sign
        if (beats >= requiredBeats) {
            cooldownUntil = eventTimeMs + cooldownMs
            resetSequence()
            onShake()
        }
    }

    /** 开启新拍序列 */
    private fun startSequence(sign: Int, eventTimeMs: Long) {
        resetSequence()
        beats = 1
        firstBeatAt = eventTimeMs
        lastBeatSign = sign
        refGx = gx; refGy = gy; refGz = gz
        refReady = gravityReady
    }

    /** 清空当前序列（触发或翻转作废后） */
    private fun resetSequence() {
        beats = 0
        firstBeatAt = 0L
        lastBeatSign = 0
        refReady = false
    }

    /** 服务重启等场景下清空全部状态 */
    fun reset() {
        gravityReady = false
        gravityFromSensor = false
        cooldownUntil = 0L
        pulseSign = 0
        pulsePeak = 0f
        resetSequence()
    }
}