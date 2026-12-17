package com.duallink.app.notif

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.LruCache

/**
 * 镜像通知的 largeIcon 彩色合成图（方案 B）。
 *
 * 为什么走 largeIcon 而不是 smallIcon / RemoteViews：
 *  - smallIcon 被系统强制单色模板渲染，彩色全丢；
 *  - 自定义 RemoteViews 会吃掉系统原生 InboxStyle 的「更多 / 展开」入口（踩过的坑）。
 * 所以保留 smallIcon 与 InboxStyle 原样，只给通知补一个 setLargeIcon。
 *
 * 构图：
 *  - 底图：来源 App 图标（本机装了该 App 用本机图标；没装则用载荷里发送端带来的来源图标；
 *    都没有时回退 DualLink 自身图标）；
 *  - 角标：仅当载荷带会话头像（聊天软件）时，右下角叠一个白边圆形头像；
 *  - 非聊天软件 / 旧版对端不带头像 / 头像解析失败：只画来源 App 图标，不叠任何角标。
 */
object NotifIcon {

    private const val SIZE_DP = 64

    /** 角标直径占整图比例。 */
    private const val BADGE_RATIO = 0.46f

    /** 缓存上限（按位图 KB 计）；QQ/微信一条消息一帧，不能每帧重新取图标重画。 */
    private const val CACHE_KB = 4096

    private val cache = object : LruCache<String, Bitmap>(CACHE_KB) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    /**
     * 按当前来源包名与会话头像合成 largeIcon；取不到任何图标（自身图标也异常）时返回 null。
     *
     * @param avatarB64 载荷里的会话头像（Base64），空串表示无头像
     */
    fun largeIcon(
        ctx: Context,
        pkg: String,
        avatarB64: String,
        appIconB64: String = "",
    ): Bitmap? {
        val density = ctx.resources.displayMetrics.density
        val size = (SIZE_DP * density).toInt().coerceAtLeast(48)
        // 用长度+哈希拼缓存键，避免把 30KB 的 Base64 整串当 key 常驻内存
        val key = "$pkg|${avatarB64.length}|${avatarB64.hashCode()}|" +
            "${appIconB64.length}|${appIconB64.hashCode()}|$size"
        cache.get(key)?.let { return it }

        val self = loadIcon(ctx, ctx.packageName)
        val srcDrawable = loadIcon(ctx, pkg)?.takeIf { pkg.isNotBlank() && pkg != ctx.packageName }
        // 本机没装来源 App：用发送端带来的来源图标兜底（比如备用机没装微信）
        val srcBitmap = if (srcDrawable == null) NotifAppIcon.decodeBitmap(appIconB64) else null
        if (srcDrawable == null && srcBitmap == null && self == null) return null
        val avatar = if (avatarB64.isEmpty()) null else NotifAvatar.decodeBitmap(avatarB64)

        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        when {
            srcDrawable != null -> drawBase(canvas, size, srcDrawable)
            srcBitmap != null -> drawBaseBitmap(canvas, size, srcBitmap)
            else -> drawBase(canvas, size, self!!)
        }
        if (avatar != null) drawAvatarBadge(canvas, size, avatar)

        cache.put(key, bmp)
        return bmp
    }

    /** 底图：四周留 4% 边距，圆角矩形裁剪后铺满。 */
    private fun drawBase(canvas: Canvas, size: Int, base: Drawable) {
        val f = size.toFloat()
        val inset = f * 0.04f
        val rect = RectF(inset, inset, f - inset, f - inset)
        val path = Path()
        path.addRoundRect(rect, f * 0.22f, f * 0.22f, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(path)
        base.setBounds(inset.toInt(), inset.toInt(), (f - inset).toInt(), (f - inset).toInt())
        base.draw(canvas)
        canvas.restore()
    }

    /** 与 [drawBase] 同一裁剪区域，底图换成位图（发送端带来的来源图标）居中裁方铺满。 */
    private fun drawBaseBitmap(canvas: Canvas, size: Int, bmp: Bitmap) {
        val f = size.toFloat()
        val inset = f * 0.04f
        val rect = RectF(inset, inset, f - inset, f - inset)
        val path = Path()
        path.addRoundRect(rect, f * 0.22f, f * 0.22f, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(path)
        val side = minOf(bmp.width, bmp.height)
        val sx = (bmp.width - side) / 2
        val sy = (bmp.height - side) / 2
        val src = Rect(sx, sy, sx + side, sy + side)
        val dst = Rect(inset.toInt(), inset.toInt(), (f - inset).toInt(), (f - inset).toInt())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(bmp, src, dst, paint)
        canvas.restore()
    }

    /** 右下角圆形头像角标：外圈白边把头像和底图隔开，头像按中心正方形裁切后画进圆内。 */
    private fun drawAvatarBadge(canvas: Canvas, size: Int, avatar: Bitmap) {
        val f = size.toFloat()
        val d = f * BADGE_RATIO
        val margin = f * 0.02f
        val right = f - margin
        val bottom = f - margin
        val badgeRect = RectF(right - d, bottom - d, right, bottom)
        val ringW = f * 0.045f

        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            style = Paint.Style.FILL
        }
        val cx = badgeRect.centerX()
        val cy = badgeRect.centerY()
        canvas.drawCircle(cx, cy, d / 2f + ringW, ringPaint)

        val badgePath = Path()
        badgePath.addCircle(cx, cy, d / 2f, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(badgePath)

        // 居中裁成正方形再铺满圆形区域，避免非正方形头像被拉伸
        val side = minOf(avatar.width, avatar.height)
        val sx = (avatar.width - side) / 2
        val sy = (avatar.height - side) / 2
        val srcRect = Rect(sx, sy, sx + side, sy + side)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(avatar, srcRect, badgeRect, paint)
        canvas.restore()
    }

    /** 按包名取应用图标；未安装 / 无图标返回 null。 */
    private fun loadIcon(ctx: Context, pkg: String): Drawable? {
        if (pkg.isBlank()) return null
        return try {
            ctx.packageManager.getApplicationIcon(pkg)
        } catch (e: Exception) {
            null
        }
    }
}
