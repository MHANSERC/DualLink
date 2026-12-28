package com.duallink.app.module

import android.content.Context
import com.duallink.app.module.builtin.ArtModule
import com.duallink.app.module.builtin.AudioModule
import com.duallink.app.module.builtin.BatteryModule
import com.duallink.app.module.builtin.ClipModule
import com.duallink.app.module.builtin.FindModule
import com.duallink.app.module.builtin.LostModule
import com.duallink.app.module.builtin.NearMuteModule
import com.duallink.app.module.builtin.OtpModule
import com.duallink.app.prefs.Prefs.isModuleEnabled
import com.duallink.app.prefs.Prefs.setModuleEnabled
import com.duallink.proto.Frame
import com.duallink.proto.Paths

/**
 * 模块注册表（模块化方案 §3「模块注册表」/ §4 P-0）。
 *
 * 职责只有三件：登记、查询、分发。启停状态落 Prefs，模块清单每次启动现场重建，
 * 所以盘上不会残留「已删模块」的脏数据。
 *
 * 帧分发的边界划在 [Paths.MODULE_PREFIX] 上：只有 `/m/` 开头的帧才会进这里，
 * 内置路径永远由 LinkHub 的静态路由表先接走，两边互不干扰。
 */
object ModuleRegistry {

    /** id 只允许字母/数字/下划线/短横线：`/` 是模块内路径分隔符，留在 id 里会歧义。 */
    private val ID_PATTERN = Regex("^[A-Za-z0-9_-]{1,32}$")

    private val modules = LinkedHashMap<String, DualLinkModule>()

    @Volatile
    private var host: ModuleHost? = null

    /**
     * 内置模块工厂。
     *
     * 内置模块按「一次一个」往这里追加；P-1 的验收样张「内置空模块」已按用户要求删除，
     * 现列出的全部是承载真实功能的内置模块。
     *
     * #17：第一个真实内置模块 [BatteryModule]（电量看板）已追加，
     * 它同时验证了「真实业务帧走 /m/」与「历史内置路径由模块接管」两条路。
     */
    /**
     * 全新安装时默认停用的内置模块（2026-12-24）。
     *
     * 防丢报警会在链路意外断开时自动响铃/震动，新装用户还没配对或没理解用途时容易打扰；
     * 默认停用，需要时在「模块」页手动开启。已有旧配置的升级用户由
     * [com.duallink.app.prefs.Prefs.applyModuleDefaultsOnce] 保留原先选择，不会被改。
     */
    val FRESH_INSTALL_DISABLED_MODULES: Set<String> = setOf(LostModule.MODULE_ID)

    private val BUILTIN_FACTORIES: List<() -> DualLinkModule> = listOf(
        { BatteryModule },
        // #18：剪贴板同步（P2）收进模块体系。带上 legacyPaths 认领 `/clip/text`，
        // 于是它的启停开关同时管住「对端发来的帧」与界面上的入口说明
        { ClipModule },
        // #20：防丢报警。不带任何帧路由——它只用链路上下线事件，
        // 开关与全部设置都声明在模块自己身上，宿主只管按声明渲染
        { LostModule },
        // 阶段四 #21：靠近自动静音。同样不带帧路由，只跟随链路 / 监听器 / 镜像配置事件，
        // 通过监听器 hints 让本机通知在连接期间不响不震
        { NearMuteModule },
        // 美术：一层可整体开关的视觉皮肤。不发业务帧，只声明开关与设置；
        // 启停与设置变更由它自己推给界面（ArtState），宿主不参与
        { ArtModule },
        // 阶段四 #18：找手机。收发沿用方案预留的 /find/ring、/find/stop（legacyPaths 认领），
        // 另开 /m/builtin_find/ping 自检；对端帧到本机即同步「提音量 + 响铃 + 震动 + 通知」
        { FindModule },
        // 2026-12-26：验证码复制（独立模块）。不发任何帧，只在镜像通知渲染时识别验证码并挂
        // 「复制验证码」动作 / 自动写入本机剪贴板；与「剪贴板同步」互不依赖
        { OtpModule },
        // 2026-12-27：蓝牙耳机流转（手动一键流转）。帧走宿主静态路由 /audio/handover/*，
        // 模块自身只声明「允许耳机流转」开关（默认关）、说明与自检 ping
        { AudioModule },
    )

    /** 挂宿主视图。由 LinkHub 初始化时调用一次，用于发帧、打日志、查能力。 */
    fun bindHost(host: ModuleHost) {
        this.host = host
    }

    fun hostOrNull(): ModuleHost? = host

    /** 登记内置模块。重复调用只是覆盖同名 id 的旧实例，不会重复堆叠。 */
    fun installBuiltins() {
        BUILTIN_FACTORIES.forEach { register(it()) }
    }

    /**
     * 登记一个模块。返回 false 表示被拒，原因已写进日志。
     *
     * 三个拒收条件：id 不合法、宿主 API 版本比本机新、id 重复。
     */
    fun register(module: DualLinkModule): Boolean {
        val id = module.id.trim()
        if (!ID_PATTERN.matches(id)) {
            host?.log("模块 id 非法，拒绝登记：${module.id}")
            return false
        }
        if (module.hostApi > ModuleApi.VERSION) {
            host?.log("模块 $id 需要宿主 API ${module.hostApi}，本机仅 ${ModuleApi.VERSION}，拒绝登记")
            return false
        }
        if (modules.containsKey(id)) {
            host?.log("模块 id 重复，拒绝登记：$id")
            return false
        }
        modules[id] = module
        host?.log("已登记模块：$id（${module.name} ${module.version}，来源=${module.source}）")
        return true
    }

    /** 注销一个模块（P-2 的模块卸载会用到；P-0 无人调用）。 */
    fun unregister(id: String): Boolean = modules.remove(id.trim()) != null

    fun all(): List<DualLinkModule> = modules.values.toList()

    fun find(id: String): DualLinkModule? = modules[id.trim()]

    fun count(): Int = modules.size

    /** 模块是否启用。未登记的模块一律视为停用。 */
    fun isEnabled(ctx: Context?, moduleId: String): Boolean {
        val module = find(moduleId) ?: return false
        // 上下文还没就绪时按「默认开」处理，与 Prefs 的缺省一致
        if (ctx == null) return true
        return ctx.isModuleEnabled(module.id)
    }

    fun setEnabled(ctx: Context, moduleId: String, enabled: Boolean) {
        val module = find(moduleId) ?: return
        ctx.setModuleEnabled(module.id, enabled)
        // 系统侧入口（磁贴、常驻通知按钮）不会自己感知开关变化，落盘后立刻让模块同步一次。
        // 走接口而不是在 UI 里写死模块 id：宿主始终不认识具体模块
        if (module is ModuleSwitchAware) {
            runCatching { module.onEnabledChanged(ctx, enabled) }
                .onFailure { host?.log("模块 ${module.id} 处理启停变更失败：${it.message}") }
        }
    }

    /**
     * 设置已经落盘后通知模块一次。
     *
     * 宿主不解释设置的含义，也不判断哪些键需要即时生效——那是模块自己的事，
     * 这里只负责把「谁、哪个键、改成了什么」送过去。
     */
    fun notifySettingChanged(ctx: Context, module: DualLinkModule, key: String, value: String) {
        if (module !is ModuleSettingAware) return
        runCatching { module.onSettingChanged(ctx, key, value) }
            .onFailure { host?.log("模块 ${module.id} 处理设置变更失败：${it.message}") }
    }

    /**
     * 分发一帧模块帧。
     *
     * 返回 true 表示这帧已被模块命名空间接管（不管模块存不存在、处理有没有成功），
     * 调用方不必再打「未处理的路径」；返回 false 只发生在「不是模块路径」或「宿主未挂上」，
     * 这两种情况交回调用方按原逻辑兜底，保证行为与改造前一致。
     */
    fun dispatch(frame: Frame): Boolean {
        if (!Paths.isModulePath(frame.path)) return false
        val h = host ?: return false
        val moduleId = Paths.moduleIdOf(frame.path)
        val subPath = Paths.moduleSubPath(frame.path)
        if (moduleId == null || subPath == null) {
            h.log("模块帧路径不合法，已丢弃：${frame.path}")
            return true
        }
        val module = modules[moduleId]
        if (module == null) {
            h.log("未登记的模块，已丢弃：$moduleId（${frame.path}）")
            return true
        }
        if (!isEnabled(h.context, moduleId)) {
            h.log("模块已停用，已丢弃：$moduleId（${frame.path}）")
            return true
        }
        val handler = module.frames()[subPath]
        if (handler == null) {
            h.log("模块 $moduleId 未声明路径 /$subPath，已丢弃：${frame.path}")
            return true
        }
        handler.onFrame(h, frame)
        return true
    }

    /**
     * 分发一条「历史内置路径」帧（没有 `/m/` 前缀，例如 #17 的 `/battery`）。
     *
     * 归属由模块自己的 `legacyPaths` 声明，注册表只做查表和转交，
     * 因此宿主既不用为每个老路径改静态路由表，也不用认识任何具体模块。
     *
     * 返回 true 表示这条路径已被某个模块认领（无论该模块当前是否停用），
     * 调用方不必再打「未处理的路径」；返回 false 才由调用方按原逻辑兜底。
     */
    fun dispatchLegacy(frame: Frame): Boolean {
        val h = host ?: return false
        val owner = modules.values.firstOrNull { frame.path in it.legacyPaths.keys } ?: return false
        val subPath = owner.legacyPaths[frame.path] ?: return false
        if (!isEnabled(h.context, owner.id)) {
            h.log("模块已停用，已丢弃：${owner.id}（${frame.path}）")
            return true
        }
        val handler = owner.frames()[subPath]
        if (handler == null) {
            h.log("模块 ${owner.id} 认领了 ${frame.path} 但未声明路径 /$subPath，已丢弃")
            return true
        }
        handler.onFrame(h, frame)
        return true
    }

    /**
     * 通知监听器已连接广播（#21 靠近自动静音）。
     *
     * 监听器重绑后，系统侧此前申请的 hints 已被清空，关心的模块需要重新申请。
     * 与链路广播同样按接口转发、单个模块异常不影响其它模块。
     */
    fun broadcastListenerConnected() {
        val h = host ?: return
        modules.values.forEach { module ->
            if (module !is ListenerEventAwareModule) return@forEach
            if (!isEnabled(h.context, module.id)) return@forEach
            runCatching { module.onListenerConnected(h) }
                .onFailure { h.log("模块 ${module.id} 处理监听器连接事件失败：${it.message}") }
        }
    }

    /** 镜像配置变化广播（总开关 / 角色 / 同步方向）。宿主不认识具体模块，只按接口转发。 */
    fun broadcastMirrorConfigChanged() {
        val h = host ?: return
        modules.values.forEach { module ->
            if (module !is MirrorConfigAwareModule) return@forEach
            if (!isEnabled(h.context, module.id)) return@forEach
            runCatching { module.onMirrorConfigChanged(h) }
                .onFailure { h.log("模块 ${module.id} 处理镜像配置变化失败：${it.message}") }
        }
    }

    /**
     * 链路上下线广播。宿主不认识任何模块，只按接口转发。
     *
     * 单个模块抛异常不影响其它模块，也不影响链路本身——这条广播只做锦上添花，
     * 不能让某个模块的 bug 把连接流程带崩。
     *
     * @param expectedByUser 断开是否由本机用户主动发起（#20 防丢报警据此决定要不要报警）。
     *   连上时无意义，固定传 false。
     */
    fun broadcastLinkState(connected: Boolean, expectedByUser: Boolean = false) {
        val h = host ?: return
        modules.values.forEach { module ->
            if (module !is LinkEventAwareModule) return@forEach
            if (!isEnabled(h.context, module.id)) return@forEach
            runCatching {
                if (connected) {
                    module.onLinkConnected(h)
                } else {
                    // 带因版本：默认实现会转发到 onLinkDisconnected(host)，老模块行为不变
                    module.onLinkDisconnected(h, expectedByUser)
                }
            }.onFailure {
                h.log("模块 ${module.id} 处理链路事件失败：${it.message}")
            }
        }
    }
}
