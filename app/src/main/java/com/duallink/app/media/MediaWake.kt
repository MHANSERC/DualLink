package com.duallink.app.media

import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * 唤醒对端音乐软件的本机启动器（2026-12-27）。
 *
 * ## 为什么需要它
 *
 * 现有的音乐控制（[MediaBridge]）依赖「已存在的活跃 MediaSession」：对端根本没打开音乐 App 时
 * 没有会话，`/media/cmd` 的 PLAY 无处可发，用户只看到「没有正在播放的音乐」。
 * 这里负责把对端配置好的音乐软件用 LAUNCHER 意图拉到前台，等它自己建立 MediaSession 后，
 * 现有 [MediaBridge] 的会话监听就会接管，后续播放/暂停/音量照常可用。
 *
 * ## 为什么不用 startActivity 以外的办法
 *
 * 真机探针（2026-12-27，ColorOS 17 / HyperOS 4.0，targetSdk 37）实测：DualLink 持有
 * connectedDevice 前台服务时，从后台进程调 `getLaunchIntentForPackage` + `startActivity`
 * 两台都不被拦（含熄屏 6s 场景），拉起后网易云会自动建立 MediaSession。
 * 因此不需要无障碍、Shizuku、root 等任何额外权限。
 *
 * ## 安全边界
 *
 * 本对象只负责「启动指定包」这一件事；能不能启动由调用方（LinkHub）先用
 * `mediaWakeRejectReason` 判定：必须已获对端控制授权、且请求包名与本机配置的唤醒目标一致。
 */
object MediaWake {

    private const val TAG = "DualLink-Media"

    /** 启动结果：成功 / 本机未安装（或不可启动）/ 启动抛异常。 */
    sealed class LaunchResult {
        object Ok : LaunchResult()
        object NotInstalled : LaunchResult()
        data class Failed(val detail: String) : LaunchResult()
    }

    /**
     * 解析包名在本机的应用名；解析不到（未安装 / 不可见）时退回 [fallback]，再不行退回包名。
     * 空包名返回空串。
     */
    fun resolveLabel(ctx: Context, pkg: String, fallback: String = ""): String {
        val p = pkg.trim()
        if (p.isEmpty()) return ""
        return try {
            val pm = ctx.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString()
        } catch (t: Throwable) {
            fallback.trim().ifEmpty { p }
        }
    }

    /**
     * 目标包的 LAUNCHER 启动意图（已带 NEW_TASK）；空包名 / 未安装 / 没有启动入口时返回 null。
     * 普通唤醒（[launch]）与熄屏全屏通知（[WakeAlert]）共用同一份意图。
     */
    fun launchIntent(ctx: Context, pkg: String): Intent? {
        val p = pkg.trim()
        if (p.isEmpty()) return null
        return try {
            ctx.packageManager.getLaunchIntentForPackage(p)?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        } catch (t: Throwable) {
            Log.w(TAG, "查询 $p 的启动意图失败：${t.javaClass.simpleName}: ${t.message}")
            null
        }
    }

    /**
     * 用 LAUNCHER 意图启动 [pkg]（等价于用户点桌面图标）。
     *
     * 包可见性由 Manifest 的 `<queries>`（MAIN + LAUNCHER）保障；
     * 调用方必须已用 `mediaWakeRejectReason` 确认该包就是本机配置的唤醒目标。
     */
    fun launch(ctx: Context, pkg: String): LaunchResult {
        val p = pkg.trim()
        if (p.isEmpty()) return LaunchResult.Failed("包名为空")
        // 没有启动意图 = 未安装 / 没有 LAUNCHER 入口（被禁用等），统一按「未安装」回报
        val intent = launchIntent(ctx, p) ?: return LaunchResult.NotInstalled
        return try {
            ctx.startActivity(intent)
            LaunchResult.Ok
        } catch (t: Throwable) {
            Log.w(TAG, "启动 $p 失败：${t.javaClass.simpleName}: ${t.message}")
            LaunchResult.Failed(t.javaClass.simpleName ?: "未知异常")
        }
    }
}
