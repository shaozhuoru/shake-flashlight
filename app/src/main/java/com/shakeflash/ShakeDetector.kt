package com.shakeflash

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 摇晃手势检测器（v3.0）。
 *
 * 参考手机原厂"摇一摇"与微信"摇一摇"的通行做法：
 * 用与手机朝向无关的标量信号 d = |加速度| - 9.81（合向量幅值
 * 偏离重力量的量）做"甩动折返计数"，再叠加速度、幅度、姿态、
 * 方向四道关卡，只有"快速、连续、来回甩动"才触发。
 *
 * 有效触发需同时满足：
 * 1. 折返计数：d 交替穿越 +[swingThreshold] / -[swingThreshold]
 *    共 [requiredSwings] 下（左右左，每穿越一次记一下）。
 * 2. 速度要求（"只有快甩才算"的核心）：相邻两下间隔 ≤ [maxSwingMs]
 *    毫秒，整链总时长 ≤ [windowMs] 毫秒。走路步频（约 500ms/下）
 *    和慢速摆手直接被速度关淘汰。
 * 3. 幅度要求：链内 |d| 峰值 ≥ [swingPeakMin]，过滤口袋布料摩擦、
 *    包里磕碰等弱动作（走路/口袋幅度通常 2~3 m/s² 以下，
 *    用力甩手腕可达 5~15 m/s²）。
 * 4. 姿态稳定闸门：维护慢速跟随的姿态基准（时间常数约 1 秒），
 *    重力方向相对基准偏转超过约 60° 即判定为翻转扫动，清零计数
 *    并暂停至姿态回稳。翻转是持续的方向扫动，慢基准跟不上；
 *    原地晃手腕的平均姿态基准跟得上，不受影响。
 *
 * 凑满次数后再做一次方向弱校验：链内左右轴（X）线性加速度能量
 * 占 Y/Z 轴合计能量的比例 ≥ [directionRatio]，过滤纯上下/前后晃。
 *
 * 触发后进入 [cooldownMs] 毫秒冷却期。
 *
 * 调节：嫌更灵敏就调大 swingThreshold / swingPeakMin 或调小
 * maxSwingMs；摇不动就调小 swingThreshold 或调大 maxSwingMs。
 */
class ShakeDetector(
    private val swingThreshold: Float = 3.0f,
    private val swingPeakMin: Float = 4.0f,
    private val requiredSwings: Int = 3,
    private val maxSwingMs: Long = 350L,
    private val windowMs: Long = 1000L,
    private val directionRatio: Float = 0.4f,
    private val cooldownMs: Long = 1500L,
    private val onShake: () -> Unit
) {
    /** 静止时合加速度 ≈ 当地重力加速度 */
    private val gravityMagnitude = 9.80665f

    /** 姿态稳定闸门：慢速跟随姿态基准，最大偏转 cos 0.5 ≈ 60° */
    private val maxTiltCos = 0.5f
    private val poseAlpha = 0.02f
    private var poseGx = 0f
    private var poseGy = 0f
    private var poseGz = 0f
    private var poseReady = false

    /** 重力估计（优先来自重力传感器，否则低通滤波） */
    private var gx = 0f
    private var gy = 0f
    private var gz = 0f
    private var gravityReady = false
    private var gravityFromSensor = false

    // 甩动计数状态
    private var phase = 0          // 0=空闲，+1=已越正峰等负谷折返，-1=镜像
    private var swings = 0         // 当前链已完成的甩动数
    private var phaseStartAt = 0L  // 最近一次甩动时刻
    private var chainStartAt = 0L  // 链首甩动时刻
    private var chainPeak = 0f     // 链内 |d| 最大值（幅度校验用）
    private var cooldownUntil = 0L

    // 链内方向能量累积（方向弱校验用）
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

        // 姿态稳定闸门：重力方向相对慢基准偏转过大 → 翻转扫动，
        // 清零计数并暂停（姿态回稳后自动恢复）
        if (gravityReady) {
            if (!poseReady) {
                poseGx = gx; poseGy = gy; poseGz = gz
                poseReady = true
            } else {
                poseGx += poseAlpha * (gx - poseGx)
                poseGy += poseAlpha * (gy - poseGy)
                poseGz += poseAlpha * (gz - poseGz)
                val n1 = sqrt(poseGx * poseGx + poseGy * poseGy + poseGz * poseGz)
                val n2 = sqrt(gx * gx + gy * gy + gz * gz)
                if (n1 > 0.1f && n2 > 0.1f) {
                    val cos = (poseGx * gx + poseGy * gy + poseGz * gz) / (n1 * n2)
                    if (cos < maxTiltCos) {
                        resetChain()
                        return
                    }
                }
            }
        }

        // 标量信号：合加速度幅值围绕重力量的偏离（与手机朝向无关）
        val magnitude = sqrt(x * x + y * y + z * z)
        val d = magnitude - gravityMagnitude

        // 链进行中持续跟踪 |d| 峰值（幅度校验用，取真实极值而非穿越点）
        if (phase != 0 && abs(d) > chainPeak) chainPeak = abs(d)

        // 甩动状态机：d 交替穿越 ±阈值，每折返一次记一下
        val crossed = when {
            d > swingThreshold -> 1
            d < -swingThreshold -> -1
            else -> 0
        }
        if (crossed == 0 || crossed == phase) return

        if (phase == 0) {
            // 第一下：开新链
            startChain(crossed, eventTimeMs, abs(d))
        } else {
            // 折返：校验速度（相邻间隔与整链窗口）
            val tooSlow = eventTimeMs - phaseStartAt > maxSwingMs ||
                eventTimeMs - chainStartAt > windowMs
            if (tooSlow) {
                // 太慢串不上：断链，本下作为新链起点
                startChain(crossed, eventTimeMs, abs(d))
            } else {
                swings++
                phaseStartAt = eventTimeMs

                if (swings >= requiredSwings) {
                    // 凑满：方向弱校验 + 幅度校验
                    val directionOk = sumAbsYZ <= 0f ||
                        sumAbsX >= directionRatio * sumAbsYZ
                    val amplitudeOk = chainPeak >= swingPeakMin
                    resetChain()
                    if (directionOk && amplitudeOk) {
                        cooldownUntil = eventTimeMs + cooldownMs
                        onShake()
                    }
                }
            }
        }

        // 计数进行中累积方向能量（供方向弱校验）
        if (gravityReady && phase != 0) {
            sumAbsX += abs(x - gx)
            sumAbsYZ += abs(y - gy) + abs(z - gz)
        }
    }

    /** 开启/重启一条甩动链 */
    private fun startChain(crossed: Int, eventTimeMs: Long, absD: Float) {
        resetChain()
        phase = crossed
        swings = 1
        phaseStartAt = eventTimeMs
        chainStartAt = eventTimeMs
        chainPeak = absD
    }

    /** 清空当前甩动链（触发后、断链或翻转拦截时） */
    private fun resetChain() {
        phase = 0
        swings = 0
        phaseStartAt = 0L
        chainStartAt = 0L
        chainPeak = 0f
        sumAbsX = 0f
        sumAbsYZ = 0f
    }

    /** 服务重启等场景下清空全部状态 */
    fun reset() {
        gravityReady = false
        gravityFromSensor = false
        poseReady = false
        cooldownUntil = 0L
        resetChain()
    }
}