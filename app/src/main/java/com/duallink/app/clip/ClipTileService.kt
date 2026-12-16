package com.duallink.app.clip

import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.duallink.app.R
import com.duallink.app.link.LinkHub
import com.duallink.app.link.LinkState
import com.duallink.app.module.ModuleRegistry
import com.duallink.app.module.builtin.ClipModule

/**
 * P2 的主入口：快捷设置磁贴「同步剪贴板」。
 *
 * 磁贴自己读不到剪贴板（后台进程 + 无焦点窗口，见 [ClipGrabActivity] 的说明），
 * 所以 onClick 只做一件事：拉起透明页去拿焦点。真正的读 + 发都在页面里。
 *
 * 状态语义：链路连上显示 ACTIVE（点一下就有意义），没连显示 INACTIVE 并写清原因 ——
 * 让用户在拉面板之前就知道点了会失败，而不是点完才看到 Toast。
 */
class ClipTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }

    override fun onTileAdded() {
        super.onTileAdded()
        refresh()
    }

    override fun onClick() {
        super.onClick()
        // 模块被停用时不去拉透明页：拉起来也只会被立刻拒绝，还会闪一下黑屏
        if (!ModuleRegistry.isEnabled(this, ClipModule.MODULE_ID)) {
            Toast.makeText(this, "剪贴板同步已关闭：先在模块页打开", Toast.LENGTH_SHORT).show()
            return
        }
        // 未连接也照样拉起：由 Activity 统一给「链路未连接」的提示，
        // 磁贴这边再判一次会出现「磁贴说连不上、页面又没反应」的两套口径。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Android 14 起只认 PendingIntent 版本；Intent 版本在 Q+ 已被系统忽略
            startActivityAndCollapse(ClipEntrances.grabPendingIntent(this, REQUEST_CODE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(ClipEntrances.grabIntent(this))
        }
    }

    private companion object {
        /** 与常驻通知按钮的 PendingIntent 区分开，避免被判为同一个对象互相覆盖。 */
        const val REQUEST_CODE = 1
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val enabled = ModuleRegistry.isEnabled(this, ClipModule.MODULE_ID)
        val connected = LinkHub.state == LinkState.CONNECTED
        tile.label = "同步剪贴板"
        tile.icon = Icon.createWithResource(this, R.drawable.ic_content_copy)
        // 模块关闭优先于连接状态：链路通着也不该显示「可点」，否则用户点了只看到拒绝
        tile.state = if (enabled && connected) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                !enabled -> "模块已关闭"
                connected -> "点一下发送本机剪贴板"
                else -> "等待对端连接"
            }
        }
        tile.updateTile()
    }
}
