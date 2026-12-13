package com.duallink.app.module.builtin

import com.duallink.app.module.DualLinkModule
import com.duallink.app.module.ModuleFrameHandler
import com.duallink.app.module.ModuleRenderSpec
import com.duallink.app.module.ModuleSetting
import com.duallink.app.module.ModuleSettingType
import com.duallink.app.module.ModuleSettings
import com.duallink.app.module.ModuleSource

/**
 * 内置空模块（模块化方案 §4 P-1 的验收样张）。
 *
 * 它**不承载任何真实功能**，存在的意义是把「注册表 → 列表 → 详情 → 设置 KV → 声明式渲染 →
 * 帧分发」这条链路整条跑通一次：只要它可见、开关能改、设置能存、自检帧能被分发到，
 * 就说明宿主侧的模块化骨架是活的，后面的真实模块只是往里填内容。
 *
 * 刻意不做的事：不发真实业务帧、不申请任何能力、不读任何用户数据。
 */
object EmptyBuiltinModule : DualLinkModule {

    /** 稳定 id：改它等于换模块，历史设置与授权都会随之失效。id 只许字母数字下划线短横线，不能带点。 */
    override val id: String = "builtin_empty"

    override val name: String = "内置空模块"

    override val version: String = "1.0.0"

    override val source: ModuleSource = ModuleSource.BUILTIN

    /**
     * 三项设置覆盖了 P-1 声明式渲染器的三种控件类型，
     * 这样「设置 KV + 渲染器」不用等第二个模块才验得到。
     */
    override val settings: List<ModuleSetting> = listOf(
        ModuleSetting(
            key = "echo_enabled",
            title = "回显日志",
            type = ModuleSettingType.SWITCH,
            defaultValue = "true",
            summary = "开启后，模块收到自检帧会把一行日志写进「日志」页",
        ),
        ModuleSetting(
            key = "greeting_text",
            title = "问候语",
            type = ModuleSettingType.TEXT,
            defaultValue = "hello DualLink",
            summary = "纯文本设置项，用来验证文本类 KV 的读写与默认值兜底",
        ),
        ModuleSetting(
            key = "probe_mode",
            title = "自检强度",
            type = ModuleSettingType.CHOICE,
            defaultValue = "标准",
            summary = "单选类设置项，用来验证 CHOICE 的渲染与非法值回退",
            options = listOf("轻量", "标准", "详细"),
        ),
    )

    /**
     * 不做自定义界面：`supported = false` 时宿主走声明式渲染，
     * 详情页会自动说明「该模块未提供自定义界面」，而不是给一片空白。
     */
    override val render: ModuleRenderSpec = ModuleRenderSpec(
        title = "内置空模块",
        supported = false,
    )

    /**
     * 只声明一个自检路由 `/m/builtin_empty/ping`。
     *
     * 处理里刻意读一次自身设置：这样「改开关 → 自检」就能看出 KV 真的被模块用上了，
     * 而不是只存在盘上没人看。读设置也要按声明走 [ModuleSettings]，
     * 模块自己不去碰 Context 的存储函数。
     */
    override fun frames(): Map<String, ModuleFrameHandler> = mapOf(
        "ping" to ModuleFrameHandler { host, frame ->
            val echo = ModuleSettings.readBool(host.context, id, settings[0])
            val mode = ModuleSettings.read(host.context, id, settings[2])
            if (echo) {
                // 日志必须走宿主出口：脱敏口径只在 CapabilityGateway.redact 一处
                host.log("内置空模块收到自检帧：${frame.path}（${frame.body.size}B，强度=$mode）")
            } else {
                host.log("内置空模块收到自检帧，但回显已关闭：${frame.path}")
            }
        }
    )
}
