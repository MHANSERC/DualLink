package com.duallink.app.notif

import android.graphics.Bitmap
import android.graphics.Bitmap.CompressFormat
import android.os.Build
import java.io.ByteArrayOutputStream

/**
 * 通知载荷图片的统一压缩入口：WebP 有损替代 PNG（2026-12-20）。
 *
 * 为什么换 WebP：真机 batterystats 实测 DualLink 耗电 99.6% 来自蓝牙传输
 * （ColorOS 3h46m 接收 3.97MB），载荷里占大头的是每条通知都随帧携带的
 * appIcon 与聊天头像（96px PNG，单张上限 24KB）。同样 96px、q=85 的 WebP
 * 通常只有 PNG 的 1/3~1/5，接收端 BitmapFactory 原生可解，协议字段不变。
 *
 * API 26~29 没有 WEBP_LOSSY 常量，用已废弃的 WEBP（quality < 100 即 lossy）；
 * API 30+ 显式用 WEBP_LOSSY，避免编译告警。
 */
internal fun Bitmap.compressWebp(quality: Int): ByteArray {
    val bos = ByteArrayOutputStream()
    val fmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        CompressFormat.WEBP_LOSSY
    } else {
        @Suppress("DEPRECATION")
        CompressFormat.WEBP
    }
    compress(fmt, quality.coerceIn(0, 100), bos)
    return bos.toByteArray()
}
