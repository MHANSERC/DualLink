package com.duallink.app.m0

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * M0 #12 自检触发口，仅用于 adb 验证 RSSI 可读性。
 * 用法：adb shell am broadcast -n com.duallink.app/.m0.RssiProbeReceiver
 */
class RssiProbeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        RssiProbe.probe(context.applicationContext)
    }
}
