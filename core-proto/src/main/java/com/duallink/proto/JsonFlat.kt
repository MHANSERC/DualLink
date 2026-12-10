package com.duallink.proto

/**
 * 极简 JSON —— 只支持**扁平对象**（字符串/数字/布尔/null 值）。
 *
 * 为什么不直接上 kotlinx.serialization：
 *  - 会让 :core-proto 多一个编译器插件 + 运行时依赖，M0 阶段不值得
 *  - 方案 §5.3 明确「初期用 JSON 易调试，后期换 Protobuf」
 *  - 通知载荷本身是扁平的，嵌套结构（actions 数组）等到做「快捷回复」时再引入
 *
 * 遇到嵌套对象/数组会直接抛异常，而不是静默出错 —— 免得后面加字段时踩坑。
 */
object JsonFlat {

    fun encode(values: Map<String, Any?>): String {
        val sb = StringBuilder("{")
        var first = true
        for ((k, v) in values) {
            if (!first) sb.append(',')
            first = false
            sb.append(quote(k)).append(':').append(valueToJson(v))
        }
        return sb.append('}').toString()
    }

    fun decode(json: String): Map<String, Any?> = Parser(json).parseObject()

    // ---------------------------------------------------------------- 编码

    private fun valueToJson(v: Any?): String = when (v) {
        null -> "null"
        is Boolean -> v.toString()
        is Int, is Long, is Short, is Byte -> v.toString()
        is Float, is Double -> v.toString()
        else -> quote(v.toString())
    }

    private fun quote(s: String): String {
        val sb = StringBuilder(s.length + 2).append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> if (c.code < 0x20) sb.append("\\u%04x".format(c.code)) else sb.append(c)
            }
        }
        return sb.append('"').toString()
    }

    // ---------------------------------------------------------------- 解码

    private class Parser(private val s: String) {
        var pos = 0

        fun parseObject(): Map<String, Any?> {
            skipWs()
            expect('{')
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (peek() == '}') { pos++; return map }
            while (true) {
                skipWs()
                val key = readString()
                skipWs()
                expect(':')
                skipWs()
                map[key] = readValue()
                skipWs()
                when (next()) {
                    ',' -> Unit
                    '}' -> return map
                    else -> fail("对象分隔符非法")
                }
            }
        }

        fun skipWs() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        fun peek(): Char {
            if (pos >= s.length) fail("意外结束")
            return s[pos]
        }

        fun next(): Char {
            if (pos >= s.length) fail("意外结束")
            return s[pos++]
        }

        fun expect(c: Char) {
            if (next() != c) fail("期望 '$c'")
        }

        fun readString(): String {
            expect('"')
            val sb = StringBuilder()
            while (true) {
                val c = next()
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' -> {
                        when (val e = next()) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'u' -> {
                                val hex = s.substring(pos, pos + 4)
                                pos += 4
                                sb.append(hex.toInt(16).toChar())
                            }
                            else -> fail("非法转义 \\$e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        fun readValue(): Any? {
            val c = peek()
            return when {
                c == '"' -> readString()
                c == 't' -> { readLiteral("true"); true }
                c == 'f' -> { readLiteral("false"); false }
                c == 'n' -> { readLiteral("null"); null }
                c == '-' || c.isDigit() -> readNumber()
                c == '{' || c == '[' -> fail("不支持嵌套结构（$c）—— 需要时请升级到 kotlinx.serialization")
                else -> fail("非法值起始字符 '$c'")
            }
        }

        private fun readLiteral(lit: String) {
            if (!s.startsWith(lit, pos)) fail("期望 $lit")
            pos += lit.length
        }

        private fun readNumber(): Any {
            val start = pos
            if (peek() == '-') pos++
            while (pos < s.length && (s[pos].isDigit() || s[pos] == '.' || s[pos] == 'e' || s[pos] == 'E' || s[pos] == '+' || s[pos] == '-')) pos++
            val text = s.substring(start, pos)
            return if (text.contains('.') || text.contains('e') || text.contains('E')) {
                text.toDoubleOrNull() ?: fail("非法数字 $text")
            } else {
                text.toLongOrNull() ?: fail("非法数字 $text")
            }
        }

        fun fail(msg: String): Nothing =
            throw IllegalArgumentException("JSON 解析失败 @$pos：$msg")
    }
}
