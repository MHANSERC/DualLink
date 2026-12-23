package com.duallink.app.launcher

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import com.duallink.app.prefs.Prefs.launcherIconLight

/**
 * 桌面图标底色切换（2026-12-22）。
 *
 * 两套 adaptive icon（深色底 / 白色底）各挂一个 activity-alias，桌面入口由 alias 提供：
 * 深色底 = `.LauncherDark`（manifest 默认启用），白色底 = `.LauncherLight`（manifest 默认禁用）。
 * 切换就是启用目标 alias、禁用另一个，`DONT_KILL_APP` 不杀当前页面与前台服务。
 *
 * 注意：应用信息页 / 最近任务里的图标取 application 的默认图标（深色底），
 * 这里只切换桌面入口图标；部分桌面刷新图标可能有几秒延迟，返回桌面即可看到。
 */
object LauncherIcon {

    private const val TAG = "DualLink-LauncherIcon"

    /** 深色底 alias（默认启用）。 */
    const val DARK_ALIAS = "com.duallink.app.LauncherDark"

    /** 白色底 alias（默认禁用）。 */
    const val LIGHT_ALIAS = "com.duallink.app.LauncherLight"

    /** 组件 enabledSetting 在指定 manifest 默认值下是否生效（DEFAULT 跟随默认值）。 */
    internal fun isComponentOn(setting: Int, defaultOn: Boolean): Boolean = when (setting) {
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> defaultOn
        else -> false
    }

    /** 两个 alias 的启用状态 → 当前桌面底色（true=白，false=深）；同开/同关视为异常返回 null。 */
    internal fun variantOf(darkOn: Boolean, lightOn: Boolean): Boolean? = when {
        lightOn && !darkOn -> true
        darkOn && !lightOn -> false
        else -> null
    }

    /** 当前系统里生效的桌面图标底色：true=白色底，false=深色底，null=异常（同开/同关）。 */
    fun current(ctx: Context): Boolean? {
        val pm = ctx.packageManager
        val dark = isComponentOn(
            pm.getComponentEnabledSetting(ComponentName(ctx.packageName, DARK_ALIAS)),
            defaultOn = true,
        )
        val light = isComponentOn(
            pm.getComponentEnabledSetting(ComponentName(ctx.packageName, LIGHT_ALIAS)),
            defaultOn = false,
        )
        return variantOf(dark, light)
    }

    /**
     * 把桌面图标切到指定底色（true=白色底，false=深色底）。
     *
     * 顺序：先启用目标 alias、再禁用另一个（反过来会短暂没有任何桌面入口）。
     * 已是目标状态时不重复调用，避免每次启动都触发桌面刷新。
     * 全部成功返回 true；系统拒绝时返回 false 并打日志（偏好回滚由调用方处理）。
     */
    fun apply(ctx: Context, light: Boolean): Boolean {
        val app = ctx.applicationContext
        val pm = app.packageManager
        val dark = ComponentName(app.packageName, DARK_ALIAS)
        val lightCn = ComponentName(app.packageName, LIGHT_ALIAS)
        val target = if (light) lightCn else dark
        val other = if (light) dark else lightCn
        return try {
            val targetOn = isComponentOn(
                pm.getComponentEnabledSetting(target),
                defaultOn = !light,      // 深色 alias manifest 默认开、白色 alias 默认关
            )
            val otherOn = isComponentOn(
                pm.getComponentEnabledSetting(other),
                defaultOn = light,       // 另一个 alias 的默认值恰好相反
            )
            if (!targetOn) {
                pm.setComponentEnabledSetting(
                    target,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
            if (otherOn) {
                pm.setComponentEnabledSetting(
                    other,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
            true
        } catch (t: Throwable) {
            Log.w(TAG, "切换桌面图标失败（light=$light）：${t.javaClass.simpleName}: ${t.message}")
            false
        }
    }

    /**
     * 设置页切换入口：先应用 alias，成功后再落盘偏好；失败不改偏好，界面状态与磁盘保持一致。
     */
    fun switchTo(ctx: Context, light: Boolean): Boolean {
        val app = ctx.applicationContext
        if (app.launcherIconLight == light && current(app) == light) return true
        if (!apply(app, light)) return false
        app.launcherIconLight = light
        return true
    }

    /**
     * 启动时对齐一次：偏好是白色底但 alias 没切过来（恢复备份 / 覆盖安装 / 上次被系统中断）时补切。
     * 已一致时不做任何系统调用。
     */
    fun syncFromPrefs(ctx: Context) {
        val app = ctx.applicationContext
        val want = app.launcherIconLight
        if (current(app) != want) apply(app, want)
    }
}
