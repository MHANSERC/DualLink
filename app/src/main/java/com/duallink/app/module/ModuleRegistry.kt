package com.duallink.app.module

import android.content.Context
import com.duallink.app.module.builtin.EmptyBuiltinModule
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
     * P-0 为空：内置功能仍在 LinkHub 的静态路由表里，一个都还没迁过来（P-1 起逐个迁入，
     * 一次一个模块、各自单独构建验证）。这张表就是「留窗口」的那个窗口。
     *
     * P-1 起非空：先只放内置空模块 [EmptyBuiltinModule]。它不带任何真实功能，
     * 作用是让「列表可见、详情可进、设置可存、帧可分发」这条链路有东西可跑，
     * 真实模块从 P-3 开始按「一次一个」往这里追加。
     */
    private val BUILTIN_FACTORIES: List<() -> DualLinkModule> = listOf(
        { EmptyBuiltinModule },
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
}
