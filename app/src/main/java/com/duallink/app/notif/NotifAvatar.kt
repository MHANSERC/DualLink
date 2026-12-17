package com.duallink.app.notif

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.os.Bundle
import android.util.Base64
import java.io.ByteArrayOutputStream

/**
 * 聊天会话头像：从发送端通知的 `EXTRA_LARGE_ICON` 提取，压成小图后随通知载荷发给对端。
 *
 * 为什么只对聊天软件提取：QQ / 微信 / 短信的 largeIcon 就是会话头像（群头像或对方头像），
 * 非聊天软件的大图标多是宣传图 / 封面 / 应用自身图标，拿来当角标只会造成误解，
 * 所以非聊天软件不带头像，接收端只显示来源 App 图标本身（不额外叠角标）。
 */
object NotifAvatar {

    /** 参与「头像角标」的聊天软件包名；以后要支持别的聊天 App 往这里加。 */
    val CHAT_PKGS: Set<String> = setOf(
        "com.tencent.mobileqq", // QQ
        "com.tencent.mm",       // 微信
        "com.android.mms",      // 信息
    )

    /** 头像压缩后的边长（px）。接收端徽标显示约 30dp，96px 在 3x 屏也够用。 */
    const val MAX_EDGE_PX = 96

    /** 编码后原始字节上限（PNG 超了退 JPEG，仍超则降尺寸，最后放弃）。 */
    const val MAX_BYTES = 24 * 1024

    /** Base64 字符串长度上限（接收端防异常大字段；24KB 原文约 32KB Base64，留余量）。 */
    const val MAX_B64_CHARS = 40 * 1024

    /** 接收端解码后的图片边长上限，防压缩炸弹。 */
    private const val MAX_DECODE_EDGE = 512

    /** 纯判断：这个包名是否属于需要带头像的聊天软件。 */
    fun isChatPkg(pkg: String): Boolean = pkg in CHAT_PKGS

    /** Base64 字符串长度是否在安全上限内。 */
    fun withinLimit(b64: String): Boolean = b64.length <= MAX_B64_CHARS

    /**
     * 从通知 extras 取会话头像并编码为 Base64(PNG/JPEG)。
     * 非聊天包、没有 largeIcon、解析异常一律返回空串（调用方按「无头像」处理）。
     */
    fun encodeFromExtras(ctx: Context, pkg: String, extras: Bundle): String {
        if (!isChatPkg(pkg)) return ""
        return runCatching {
            val raw = extras.get(Notification.EXTRA_LARGE_ICON) ?: return@runCatching ""
            val src: Bitmap = when (raw) {
                is Bitmap -> raw
                is Icon -> raw.loadDrawable(ctx)?.let { drawableToBitmap(it) } ?: return@runCatching ""
                else -> return@runCatching ""
            }
            encodeBitmap(src)
        }.getOrDefault("")
    }

    /** 接收端解码头像；空串 / 超长 / 非法 / 尺寸异常均返回 null。 */
    fun decodeBitmap(b64: String): Bitmap? {
        if (b64.isBlank() || !withinLimit(b64)) return null
        return runCatching {
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            if (bytes.isEmpty()) return@runCatching null
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return@runCatching null
            if (opts.outWidth > MAX_DECODE_EDGE || opts.outHeight > MAX_DECODE_EDGE) return@runCatching null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
    }

    /** Drawable（Icon 包装的位图）→ 正方形位图。 */
    private fun drawableToBitmap(d: Drawable): Bitmap {
        val iw = d.intrinsicWidth
        val ih = d.intrinsicHeight
        val edge = when {
            iw <= 0 || ih <= 0 -> MAX_EDGE_PX
            else -> minOf(maxOf(iw, ih), 256)
        }
        val bmp = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        d.setBounds(0, 0, edge, edge)
        d.draw(c)
        return bmp
    }

    /** 居中裁成正方形 → 缩到 [MAX_EDGE_PX] → PNG；超限退白底 JPEG；再超限降 64px；仍超放弃。 */
    private fun encodeBitmap(src: Bitmap): String {
        if (src.width <= 0 || src.height <= 0) return ""
        val side = minOf(src.width, src.height)
        val sx = (src.width - side) / 2
        val sy = (src.height - side) / 2

        fun render(edge: Int): Bitmap {
            val out = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            c.drawBitmap(src, Rect(sx, sy, sx + side, sy + side), Rect(0, 0, edge, edge), paint)
            return out
        }

        val big = render(MAX_EDGE_PX)
        val png = compress(big, Bitmap.CompressFormat.PNG, 100)
        if (png.size <= MAX_BYTES) return toBase64(png)

        // PNG 超限：铺白底转 JPEG（头像角标在接收端按圆形裁剪，角落底色不影响观感）
        val opaque = Bitmap.createBitmap(big.width, big.height, Bitmap.Config.ARGB_8888)
        val oc = Canvas(opaque)
        oc.drawColor(Color.WHITE)
        oc.drawBitmap(big, 0f, 0f, null)
        val jpg = compress(opaque, Bitmap.CompressFormat.JPEG, 85)
        if (jpg.size <= MAX_BYTES) return toBase64(jpg)

        val small = render(64)
        val smallJpg = compress(small, Bitmap.CompressFormat.JPEG, 80)
        return if (smallJpg.size <= MAX_BYTES) toBase64(smallJpg) else ""
    }

    private fun compress(bmp: Bitmap, format: Bitmap.CompressFormat, quality: Int): ByteArray {
        val bos = ByteArrayOutputStream()
        bmp.compress(format, quality, bos)
        return bos.toByteArray()
    }

    private fun toBase64(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.NO_WRAP)
}
