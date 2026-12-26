package com.shakeflash

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 摇晃手势检测器（v3.1，简化版，微信"摇一摇"同款脉冲检测思路）。
 *
 * 触发动作：手拿手机，快速甩动 2 下（0.5 秒内完成）。
 *
 * 原理：
 * - 每帧传感器数据计算与上一帧的差值 delta = |Δx|+|Δy|+|Δz|。
 *   快速甩动时手机速度在极短时间内剧烈变化，delta 会瞬间冲高
 *   （典型 3~16）；走路、口袋、慢速摆手、缓慢翻转的 delta 都很小
 *   （典型 <1）——"快不快"直接由这个信号体现，幅度门槛一卡，
 *   弱动作全部排除。
 * - delta 超过 [eventDelta] 记为一下"甩动"；相邻两下用 [minGapMs]
 *   毫秒去抖（单次磕碰的连续高帧只算一下）。
 * - [windowMs] 毫秒内凑满 [requiredFlicks] 下即触发。
 * - 翻转保护：第一下时记录重力方向，第二下时若朝向相对扫过超过
 *   约 70°（cos < [maxOrientationCos]）判为翻转/翻搅，本下作废
 *   并作为新序列起点。正常甩两下的手腕转角远小于 70°。
 * - 触发后进入 [cooldownMs] 毫秒冷却期。
 *
 * 注意：本机制与手机朝向无关（微信摇一摇亦如此），任何方向的
 * 快速两甩都会触发；如需严格"仅左右"可再加方向校验。
 *
 * 调节：甩动没反应 → 调小 eventDelta（如 1.5）或调大 windowMs；
 * 太灵敏 → 调大 eventDelta 或调小 windowMs。
 */
class ShakeDetector(
    private val eventDelta: Float = 2.0f,
    private val requiredFlicks: Int = 2,
    private val windowMs: Long = 500L,
    private val minGapMs: Long = 100L,
    private val maxOrientationCos: Float = 0.34f,
    private val cooldownMs: Long = 1200L,
    private val onShake: () -> Unit
) {
    // 上一帧原始加速度（脉冲检测基准）
    private var prevX = 0f
    private var prevY = 0f
    private var prevZ = 0f
    private var prevReady = false

    // 重力估计（翻转保护用朝向对比；优先重力传感器，否则低通滤波）
    private var gx = 0f
    private var gy = 0f
    private var gz = 0f
    private var gravityReady = false
    private var gravityFromSensor = false

    // 甩动计数状态
    private var flicks = 0          // 当前序列已记的"下"数
    private var firstFlickAt = 0L   // 序列第一下时刻
    private var lastFlickAt = 0L    // 最近一下时刻
    private var refGx = 0f          // 第一下的重力方向（翻转保护基准）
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

        // 首帧只建立基准
        if (!prevReady) {
            prevX = x; prevY = y; prevZ = z
            prevReady = true
            return
        }

        // 脉冲检测：本帧与上一帧的差值
        val delta = abs(x - prevX) + abs(y - prevY) + abs(z - prevZ)
        prevX = x; prevY = y; prevZ = z
        if (delta < eventDelta) return

        // 记到一下甩动；去抖间隔内的连续高帧不重复计数
        if (lastFlickAt > 0L && eventTimeMs - lastFlickAt < minGapMs) return

        if (flicks == 0 || eventTimeMs - firstFlickAt > windowMs) {
            // 序列第一下（或上一序列已超时）：开新序列
            startSequence(eventTimeMs)
            return
        }

        // 窗口内的第二下：翻转保护——朝向扫过过大则作废
        if (refReady && gravityReady) {
            val n1 = sqrt(refGx * refGx + refGy * refGy + refGz * refGz)
            val n2 = sqrt(gx * gx + gy * gy + gz * gz)
            if (n1 > 0.1f && n2 > 0.1f) {
                val cos = (refGx * gx + refGy * gy + refGz * gz) / (n1 * n2)
                if (cos < maxOrientationCos) {
                    startSequence(eventTimeMs)
                    return
                }
            }
        }

        // 凑满：触发
        flicks++
        lastFlickAt = eventTimeMs
        if (flicks >= requiredFlicks) {
            cooldownUntil = eventTimeMs + cooldownMs
            resetSequence()
            onShake()
        }
    }

    /** 开启新甩动序列 */
    private fun startSequence(eventTimeMs: Long) {
        flicks = 1
        firstFlickAt = eventTimeMs
        lastFlickAt = eventTimeMs
        refGx = gx; refGy = gy; refGz = gz
        refReady = gravityReady
    }

    /** 清空当前序列（触发或翻转作废后） */
    private fun resetSequence() {
        flicks = 0
        firstFlickAt = 0L
        lastFlickAt = 0L
        refReady = false
    }

    /** 服务重启等场景下清空全部状态 */
    fun reset() {
        prevReady = false
        gravityReady = false
        gravityFromSensor = false
        cooldownUntil = 0L
        resetSequence()
    }
}