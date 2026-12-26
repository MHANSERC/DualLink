package com.duallink.app.ui

import android.app.Activity
import android.app.ActivityManager
import android.content.Context

/**
 * 后台隐藏：把 DualLink 在系统「最近任务」里的卡片藏起来。
 *
 * 用 `AppTask.setExcludeFromRecents` 只改任务列表的可见性 —— 不 finish 任务、不杀进程，
 * 前台服务、通知监听、蓝牙链路、镜像通知都照常运行，只是多任务界面里看不到这张卡片。
 *
 * 注意：部分 ROM 依赖「最近任务」卡片才能给应用加锁后台，隐藏后卡片没了就点不到锁；
 * 所以设置入口在开启前会用弹窗提示「建议先加锁后再隐藏」。这是系统侧行为，本类无法绕过。
 */
object RecentsHide {

    /**
     * 设置当前 Activity 所属任务是否从最近任务隐藏。
     *
     * @return true 表示系统接受本次设置；false 表示拿不到任务或系统拒绝（调用方不要改本地偏好）。
     */
    fun setHidden(activity: Activity, hidden: Boolean): Boolean {
        val am = activity.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return false
        val tasks = runCatching { am.appTasks }.getOrNull().orEmpty()
        val task = tasks.firstOrNull { it.taskInfo?.taskId == activity.taskId }
            ?: tasks.firstOrNull()
            ?: return false
        return runCatching {
            @Suppress("DEPRECATION")
            task.setExcludeFromRecents(hidden)
        }.isSuccess
    }
}
