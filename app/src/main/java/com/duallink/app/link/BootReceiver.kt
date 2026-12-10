package com.duallink.app.link

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * 开机自启（保活的第 0 步：进程都不在了，什么保活都没用）。
 *
 * 重启后把前台服务拉起来，服务内部会读上次的对端 MAC 自动重连。
 * 注意：Android 15+ 对部分 FGS 类型从 BOOT_COMPLETED 启动有限制，
 * connectedDevice 属于允许的类型；但国产 ROM 仍可能拦截，需要用户开「自启动」。
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(ctx: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != "android.intent.action.QUICKBOOT_POWERON" &&
            action != "com.htc.intent.action.QUICKBOOT_POWERON"
        ) return

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                LinkService.ensureRunning(ctx)
            }
        } catch (t: Throwable) {
            // 开机阶段系统可能还没准备好，静默失败即可，用户打开 App 也会拉起
        }
    }
}
