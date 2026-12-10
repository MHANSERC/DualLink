package com.duallink.app.m0

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.util.Log

/**
 * M0 第 12 项：RSSI 读数可用性自检。
 *
 * 背景：compileSdk 37 下 BluetoothDevice.getRemoteRssi() 已不可用（编译期 Unresolved），
 * 经典蓝牙唯一可用来源是扫描广播 ACTION_FOUND 里的 EXTRA_RSSI。因此本自检走真实扫描，
 * 采样一段时间后输出每个设备的 RSSI，回答「能不能读到合理数值」。
 *
 * 结果走 logcat，tag = DualLink-RSSI。
 * 触发：adb shell am broadcast -n com.duallink.app/.m0.RssiProbeReceiver
 */
object RssiProbe {

    const val TAG = "DualLink-RSSI"
    private const val SCAN_MS = 12_000L

    private fun verdict(rssi: Int): String = when {
        rssi == Short.MIN_VALUE.toInt() -> "MISSING_EXTRA"
        rssi in -100..0 -> "OK"
        else -> "SUSPICIOUS"
    }

    @SuppressLint("MissingPermission")
    fun probe(ctx: Context) {
        Thread {
            val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter
            if (adapter == null) {
                Log.d(TAG, "result=FAIL reason=adapter_null")
                return@Thread
            }
            Log.d(TAG, "sdk=${Build.VERSION.SDK_INT} enabled=${adapter.isEnabled} state=${adapter.state}")
            if (!adapter.isEnabled) {
                Log.d(TAG, "result=FAIL reason=adapter_disabled")
                return@Thread
            }

            val found = LinkedHashMap<String, String>()
            val rcv = object : BroadcastReceiver() {
                override fun onReceive(c: Context?, intent: Intent?) {
                    if (intent?.action != BluetoothDevice.ACTION_FOUND) return
                    val dev = try {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE) as? BluetoothDevice
                    } catch (t: Throwable) {
                        null
                    } ?: return
                    val rssi = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE).toInt()
                    val name = try { dev.name } catch (t: Throwable) { null } ?: "?"
                    val line = "dev=${dev.address} name=$name bond=${dev.bondState} rssi=$rssi ${verdict(rssi)}"
                    Log.d(TAG, "found $line")
                    found[dev.address] = line
                }
            }

            ctx.registerReceiver(rcv, IntentFilter(BluetoothDevice.ACTION_FOUND))
            val started = try {
                adapter.startDiscovery()
            } catch (t: Throwable) {
                Log.d(TAG, "result=FAIL reason=start_discovery_exception ${t.javaClass.simpleName}")
                false
            }
            Log.d(TAG, "discovery_started=$started scan_ms=$SCAN_MS")

            if (started) {
                // 扫描是异步的，这里给足采样窗口，期间不断收 ACTION_FOUND
                Thread.sleep(SCAN_MS)
                try { adapter.cancelDiscovery() } catch (t: Throwable) { /* ignore */ }
            }
            try { ctx.unregisterReceiver(rcv) } catch (t: Throwable) { /* ignore */ }

            val good = found.values.count { it.contains(" OK") }
            Log.d(TAG, "summary discovered=${found.size} readable_ok=$good")
            if (found.isEmpty()) {
                Log.d(TAG, "result=FAIL reason=no_device_found")
            } else if (good == 0) {
                Log.d(TAG, "result=FAIL reason=rssi_not_readable")
            } else {
                Log.d(TAG, "result=PASS")
            }
            Log.d(TAG, "result=DONE")
        }.apply { name = "RssiProbe" }.start()
    }
}
