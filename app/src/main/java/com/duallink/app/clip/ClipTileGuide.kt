package com.duallink.app.clip

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import androidx.core.content.ContextCompat
import com.duallink.app.R

/**
 * 「同步剪贴板」快捷设置磁贴的添加引导（纯逻辑，文案与结果码判定可单测）。
 *
 * 为什么要在 App 里做引导：磁贴不会被系统主动摆到面板上，用户得自己进编辑里翻出来拖进去，
 * 第一次基本找不到；Android 13（API 33）起系统提供了 [StatusBarManager.requestAddTileService]，
 * 可以让前台页面直接弹系统确认框一键添加。更老的系统或个别 ROM 不实现时，退回到手动步骤文案。
 *
 * 一键添加只负责「请系统去加」，不改任何权限；结果码统一由 [resultMessage] 翻译成用户能看懂的话。
 */
object ClipTileGuide {

    /** 与 Manifest 里 ClipTileService 的 android:label 保持一致。 */
    const val LABEL = "同步剪贴板"

    /** 系统一键添加从 Android 13（API 33）开始提供。 */
    fun canOneTap(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /**
     * 把 [StatusBarManager.requestAddTileService] 的结果码翻成给用户看的说明。
     *
     * 结果码：1 已在面板、2 已添加、0 未添加；错误码 1000~1005 是负数之外的独立值。
     * 未知值一律按失败处理并带上原始码，方便用户回报（个别 ROM 可能回非标准值）。
     */
    fun resultMessage(code: Int): String = when (code) {
        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ->
            "已添加到快捷设置面板：下拉面板点「同步剪贴板」就能发"
        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
            "「同步剪贴板」已经在快捷设置面板里了，下拉面板直接点"
        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED ->
            "没有添加：可以按下面的步骤手动加到面板"
        StatusBarManager.TILE_ADD_REQUEST_ERROR_APP_NOT_IN_FOREGROUND ->
            "添加失败：需要在这个页面里点按钮，回来再试一次"
        StatusBarManager.TILE_ADD_REQUEST_ERROR_REQUEST_IN_PROGRESS ->
            "上一次添加还没结束，稍等一下再点"
        StatusBarManager.TILE_ADD_REQUEST_ERROR_BAD_COMPONENT,
        StatusBarManager.TILE_ADD_REQUEST_ERROR_MISMATCHED_PACKAGE,
        StatusBarManager.TILE_ADD_REQUEST_ERROR_NOT_CURRENT_USER,
        StatusBarManager.TILE_ADD_REQUEST_ERROR_NO_STATUS_BAR_SERVICE ->
            "这台手机没能一键添加（系统回调 $code），按下面的步骤手动加一下"
        else ->
            "这台手机没能一键添加（系统回调 $code），按下面的步骤手动加一下"
    }

    /**
     * 请系统弹「添加磁贴」确认（必须在前台 Activity 里调用，否则回调 1004）。
     *
     * @return false 表示系统版本不够、取不到 StatusBarManager 或调用直接抛异常，
     *         调用方应展示手动步骤；true 只是「请求已发出」，最终结果看 [onResult]。
     */
    fun requestAdd(ctx: Context, onResult: (Int) -> Unit): Boolean {
        if (!canOneTap()) return false
        return runCatching {
            val sbm = ctx.getSystemService(StatusBarManager::class.java) ?: return false
            val component = ComponentName(ctx, ClipTileService::class.java)
            val icon = Icon.createWithResource(ctx, R.drawable.ic_content_copy)
            sbm.requestAddTileService(component, LABEL, icon, ContextCompat.getMainExecutor(ctx)) { code ->
                onResult(code)
            }
            true
        }.getOrDefault(false)
    }
}
