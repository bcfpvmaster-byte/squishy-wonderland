package com.example.squishywonderland.p7f3a9c2e.platform

import android.os.Bundle
import androidx.core.app.ActivityCompat
import com.example.squishywonderland.p7f3a9c2e.game.SquishyEngine
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity

/**
 * 应用启动 Activity。
 * 负责在进入 Stage 时请求手部追踪运行时权限（彩色透视 VST 与手势识别均基于 Full Space Stage 实现）。
 */
class LaunchActivity : SpatialLaunchActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (checkSelfPermission(SquishyEngine.HAND_PERMISSION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(SquishyEngine.HAND_PERMISSION, SquishyEngine.EYE_PERMISSION), 1001)
        }
    }
}
