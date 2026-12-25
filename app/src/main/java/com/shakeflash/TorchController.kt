package com.shakeflash

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager

/**
 * 手电筒控制器：通过 CameraManager.setTorchMode 开关手电筒。
 * 不需要 CAMERA 权限，屏幕熄灭时同样可用。
 *
 * 注意：若相机正被其他应用占用，setTorchMode 会抛异常，此时 [toggle] 返回 false。
 */
class TorchController(context: Context) {

    private val cameraManager =
        context.getSystemService(Context.CAMERA_SERVICE) as CameraManager

    /** 第一个带闪光灯的摄像头 ID */
    private val cameraId: String? = runCatching {
        cameraManager.cameraIdList.firstOrNull { id ->
            cameraManager.getCameraCharacteristics(id)
                .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    }.getOrNull()

    @Volatile
    var isEnabled = false
        private set

    val isSupported: Boolean get() = cameraId != null

    /** 切换手电筒状态；返回切换后的状态，失败返回 null */
    fun toggle(): Boolean? {
        val id = cameraId ?: return null
        val target = !isEnabled
        return try {
            cameraManager.setTorchMode(id, target)
            isEnabled = target
            target
        } catch (e: Exception) {
            // 相机被占用 / 摄像头服务异常等
            null
        }
    }
}