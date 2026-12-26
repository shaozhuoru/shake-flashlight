package com.shakeflash

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 摇晃手势检测器（v3.3，手腕"左右切动"专用）。
 *
 * 目标手势：竖屏持机，手腕像切菜一样沿手机平面**左右侧边方向**
 * 快速切动两下（轻快利落，半秒内完成）。
 *
 * 原理——X 轴（左右轴）脉冲 + 方向能量优势双重校验：
 * - 每帧计算线性加速度 lx = x - 重力X 分量（重力传感器扣除）。
 *   每一次发力（甩出去 / 刹车回）形成一个 |lx| 超过 [pulseThreshold]
 *   且持续不少于 [pulseMinMs] 毫秒的脉冲（手腕惯性决定真实发力的
 *   脉冲通常持续 80~200ms；袋口磕碰、撞击类单帧尖峰被时长过滤
 *   挡掉）。一下"切"包含两个脉冲，左右切两下按折返计数得到
 *   [requiredBeats] 拍，须在 [windowMs] 毫秒内凑满。
 * - 方向能量优势校验（触发前最后一关）：统计整个序列内三个轴的
 *   线性加速度能量，要求 X 轴能量 ≥ [directionRatio] ×（Y+Z 轴
 *   合计能量）。左右切动 X 轴占绝对主导；沿手机平面上下切动、
 *   带手腕转动的动作 Y/Z 能量占优，会被拒绝。
 * - 翻转保护：第一拍时记录重力方向，后续拍朝向扫过超过约 70°
 *   （cos < [maxOrientationCos]）即作废序列。
 * - 触发后进入 [cooldownMs] 毫秒冷却期。
 *
 * 误触源对照：
 * - 沿手机平面上下切动：Y 轴能量主导，X 占比不足 → 方向校验拒绝
 * - 敲台面：垂直冲量，X 轴无脉冲 → 不触发
 * - 口袋插入/拔出：力度门槛已提至 15 m/s²（约 1.5g），布料缓冲后
 *   的拉力脉冲达不到；袋口磕碰类单帧尖峰又被时长过滤挡掉 → 不触发
 * - 走路：横向摆幅低；步频（约 500ms/步）凑不进窗口
 * - 拿起/放下/随手摆弄：动作缓而弱，脉冲到不了阈值
 * - 翻转/翻搅：朝向扫过保护拒绝
 *
 * 调节：切不动没反应 → 调小 pulseThreshold（试 12.0）、放宽
 * pulseMinMs（试 30）或 directionRatio（试 0.4），或调大 windowMs
 * （试 700）；太灵敏 → 调大 pulseThreshold / pulseMinMs /
 * directionRatio 或调小 windowMs。
 */
class ShakeDetector(
    private val pulseThreshold: Float = 15.0f,
    private val requiredBeats: Int = 3,
    private val windowMs: Long = 500L,
    private val pulseMinMs: Long = 50L,
    private val directionRatio: Float = 0.6f,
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
    private var pulseStartAt = 0L  // 当前脉冲起始时刻（时长过滤用）

    // 拍计数
    private var beats = 0          // 当前序列已计的拍数
    private var firstBeatAt = 0L   // 序列第一拍时刻
    private var lastBeatSign = 0   // 上一拍方向
    private var refGx = 0f         // 第一拍的重力方向（翻转保护基准）
    private var refGy = 0f
    private var refGz = 0f
    private var refReady = false
    private var cooldownUntil = 0L

    // 序列内三轴线性加速度能量累积（方向优势校验用）
    private var sumAbsX = 0f
    private var sumAbsY = 0f
    private var sumAbsZ = 0f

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

        // 线性加速度（扣重力）
        val lx = if (gravityReady) x - gx else 0f
        val ly = if (gravityReady) y - gy else 0f
        val lz = if (gravityReady) z - gz else 0f

        // 序列进行中累积三轴能量（方向优势校验用）
        if (beats > 0 && gravityReady) {
            sumAbsX += abs(lx)
            sumAbsY += abs(ly)
            sumAbsZ += abs(lz)
        }

        // X 轴脉冲状态机：超过阈值开始/跟踪一个脉冲，回落或换向即结束
        if (pulseSign == 0) {
            if (lx > pulseThreshold) {
                pulseSign = 1
                pulsePeak = lx
                pulseStartAt = eventTimeMs
            } else if (lx < -pulseThreshold) {
                pulseSign = -1
                pulsePeak = -lx
                pulseStartAt = eventTimeMs
            }
        } else {
            val sameSide = lx * pulseSign > 0f
            if (sameSide && abs(lx) > pulsePeak) pulsePeak = abs(lx)
            if (!sameSide || abs(lx) < pulseThreshold * 0.4f) {
                val sign = pulseSign
                val startedAt = pulseStartAt
                pulseSign = 0
                pulsePeak = 0f
                // 时长过滤：单帧撞击尖峰（磕碰、袋口撞击等）不计拍
                if (eventTimeMs - startedAt >= pulseMinMs) {
                    onPulseComplete(sign, eventTimeMs, lx, ly, lz)
                }
            }
        }
    }

    /** 一个 X 轴脉冲结束：折返判定与拍计数 */
    private fun onPulseComplete(
        sign: Int,
        eventTimeMs: Long,
        lx: Float,
        ly: Float,
        lz: Float
    ) {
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
            // 方向优势校验：X 轴能量须占绝对主导（左右切动特征）
            val sumYZ = sumAbsY + sumAbsZ
            val directionOk = sumYZ <= 0f ||
                sumAbsX >= directionRatio * sumYZ
            resetSequence()
            if (directionOk) {
                cooldownUntil = eventTimeMs + cooldownMs
                onShake()
            }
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

    /** 清空当前序列（触发或作废后） */
    private fun resetSequence() {
        beats = 0
        firstBeatAt = 0L
        lastBeatSign = 0
        refReady = false
        sumAbsX = 0f
        sumAbsY = 0f
        sumAbsZ = 0f
    }

    /** 服务重启等场景下清空全部状态 */
    fun reset() {
        gravityReady = false
        gravityFromSensor = false
        cooldownUntil = 0L
        pulseSign = 0
        pulsePeak = 0f
        pulseStartAt = 0L
        resetSequence()
    }
}