package com.duallink.app.notif

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.util.Base64
import android.util.LruCache

/**
 * 来源 App 图标：发送端把来源应用的图标压成 96px WebP 有损（Base64）随通知载荷发给对端。
 *
 * 为什么需要它：接收端本机不一定装了来源 App（例如备用机没装微信），
 * 此时 `PackageManager.getApplicationIcon(pkg)` 取不到图标，只能回退成 DualLink 自己的图标，
 * 通知卡上就分不清来源 App 了。本地有安装时仍然优先用本机图标，收不到 appIcon 字段（旧版对端）
 * 时也照旧回退，保证兼容。
 *
 * 2026-12-20：PNG → WebP 有损（q=85），压缩后体积通常只有原来的 1/3~1/5，直接削减蓝牙传输字节。
 */
object NotifAppIcon {

    /** 源图标压缩边长（px）。 */
    const val MAX_EDGE_PX = 96

    /** 编码后原始字节上限。 */
    const val MAX_BYTES = 24 * 1024

    /** Base64 字符串长度上限（接收端防异常大字段）。 */
    const val MAX_B64_CHARS = 40 * 1024

    /** WebP 有损质量：96px 图标在 q=85 下视觉与 PNG 无明显差异。 */
    private const val WEBP_QUALITY = 85

    /** 接收端解码后的图片边长上限，防压缩炸弹。 */
    private const val MAX_DECODE_EDGE = 512

    /** 按包名缓存编码结果：`pkg -> Base64(WebP)`；App 图标基本不变，避免每条通知都重编码。 */
    private val cache = LruCache<String, String>(8)

    /** Base64 字符串长度是否在安全上限内。 */
    fun withinLimit(b64: String): Boolean = b64.length <= MAX_B64_CHARS

    /** 取来源 App 图标并编码为 Base64(PNG)；包名为空 / 取不到图标 / 异常均返回空串。 */
    fun encode(ctx: Context, pkg: String): String {
        if (pkg.isBlank()) return ""
        cache.get(pkg)?.let { return it }
        val encoded = runCatching {
            val d = ctx.packageManager.getApplicationIcon(pkg)
            encodeBitmap(drawableToBitmap(d))
        }.getOrDefault("")
        if (encoded.isNotEmpty()) cache.put(pkg, encoded)
        return encoded
    }

    /** 接收端解码来源图标；空串 / 超长 / 非法 / 尺寸异常均返回 null。 */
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

    /** Drawable（含自适应图标）画到 96×96 正方形位图。 */
    private fun drawableToBitmap(d: Drawable): Bitmap {
        val edge = MAX_EDGE_PX
        val bmp = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        d.setBounds(0, 0, edge, edge)
        d.draw(c)
        return bmp
    }

    private fun encodeBitmap(bmp: Bitmap): String {
        val webp = compress(bmp)
        if (webp.size <= MAX_BYTES) return toBase64(webp)
        // 极端情况（高细节图标仍超限）：降一档尺寸再试
        val small = Bitmap.createScaledBitmap(bmp, 64, 64, true)
        val smallWebp = compress(small)
        return if (smallWebp.size <= MAX_BYTES) toBase64(smallWebp) else ""
    }

    private fun compress(bmp: Bitmap): ByteArray = bmp.compressWebp(WEBP_QUALITY)

    private fun toBase64(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.NO_WRAP)
}
