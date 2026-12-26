package com.duallink.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 主页卡片顺序（「设置 → 主页编辑」）的纯逻辑边界用例。
 *
 * 重点钉四件事：
 * 1. 没配置 / 脏配置读出来永远是「恰好包含全部卡片、无重复」的合法顺序；
 * 2. 用户已保存的相对顺序不因为个别脏段或缺失卡片而丢；
 * 3. 上移 / 下移只在合法范围内生效，越界原样返回、不抛异常；
 * 4. 移动后卡片集合不变、不修改入参。
 *
 * 2026-12-26 新增「历史消息」卡（[HomeCard.HISTORY]）：默认补在末尾；旧配置里没有它的 id 时
 * 由 [HomeLayout.normalize] 自动补上，已有卡片的相对顺序不变。
 */
class HomeLayoutTest {

    @Test
    fun 默认顺序_与主页原有排列一致() {
        assertEquals(
            listOf(
                HomeCard.BATTERY,
                HomeCard.CONNECT,
                HomeCard.ROLE,
                HomeCard.MIRROR,
                HomeCard.MEDIA,
                HomeCard.HISTORY,
            ),
            HomeLayout.defaultOrder,
        )
        assertEquals(HomeCard.entries.toList(), HomeLayout.defaultOrder)
        // id 必须唯一：重复 id 会让落盘顺序无法回读
        assertEquals(HomeCard.entries.size, HomeCard.entries.map { it.id }.toSet().size)
    }

    @Test
    fun 空配置_回退默认顺序() {
        assertEquals(HomeLayout.defaultOrder, HomeLayout.normalize(null))
        assertEquals(HomeLayout.defaultOrder, HomeLayout.normalize(""))
        assertEquals(HomeLayout.defaultOrder, HomeLayout.normalize("   "))
    }

    @Test
    fun 已保存顺序_原样保留() {
        val saved = listOf(
            HomeCard.MIRROR,
            HomeCard.CONNECT,
            HomeCard.MEDIA,
            HomeCard.HISTORY,
            HomeCard.ROLE,
            HomeCard.BATTERY,
        )
        val raw = saved.joinToString(",") { it.id }
        assertEquals(saved, HomeLayout.normalize(raw))
    }

    @Test
    fun 旧版配置无历史消息卡_自动补在末尾且原顺序不变() {
        val oldSaved = listOf(
            HomeCard.MIRROR,
            HomeCard.CONNECT,
            HomeCard.MEDIA,
            HomeCard.ROLE,
            HomeCard.BATTERY,
        )
        val raw = oldSaved.joinToString(",") { it.id }
        assertEquals(oldSaved + HomeCard.HISTORY, HomeLayout.normalize(raw))
    }

    @Test
    fun 未知id与空段_忽略且不影响合法项() {
        val raw = "unknown,,${HomeCard.MEDIA.id}, ,${HomeCard.CONNECT.id},bogus"
        assertEquals(
            listOf(
                HomeCard.MEDIA,
                HomeCard.CONNECT,
                // 缺失的按默认顺序补在末尾
                HomeCard.BATTERY,
                HomeCard.ROLE,
                HomeCard.MIRROR,
                HomeCard.HISTORY,
            ),
            HomeLayout.normalize(raw),
        )
    }

    @Test
    fun 重复id_只保留第一次出现的位置() {
        val raw = "${HomeCard.ROLE.id},${HomeCard.CONNECT.id},${HomeCard.ROLE.id}"
        assertEquals(
            listOf(
                HomeCard.ROLE,
                HomeCard.CONNECT,
                HomeCard.BATTERY,
                HomeCard.MIRROR,
                HomeCard.MEDIA,
                HomeCard.HISTORY,
            ),
            HomeLayout.normalize(raw),
        )
    }

    @Test
    fun id两侧空白_按去空白识别() {
        val raw = " ${HomeCard.MEDIA.id} , ${HomeCard.BATTERY.id} "
        assertEquals(
            listOf(
                HomeCard.MEDIA,
                HomeCard.BATTERY,
                HomeCard.CONNECT,
                HomeCard.ROLE,
                HomeCard.MIRROR,
                HomeCard.HISTORY,
            ),
            HomeLayout.normalize(raw),
        )
    }

    @Test
    fun 缺失卡片_按默认顺序补在末尾且不改变已有相对顺序() {
        val raw = listOf(HomeCard.MEDIA, HomeCard.ROLE).joinToString(",") { it.id }
        assertEquals(
            listOf(
                HomeCard.MEDIA,
                HomeCard.ROLE,
                HomeCard.BATTERY,
                HomeCard.CONNECT,
                HomeCard.MIRROR,
                HomeCard.HISTORY,
            ),
            HomeLayout.normalize(raw),
        )
    }

    @Test
    fun 上移下移_相邻交换() {
        val order = HomeLayout.defaultOrder
        val up = HomeLayout.move(order, 2, -1)
        assertEquals(
            listOf(
                HomeCard.BATTERY,
                HomeCard.ROLE,
                HomeCard.CONNECT,
                HomeCard.MIRROR,
                HomeCard.MEDIA,
                HomeCard.HISTORY,
            ),
            up,
        )
        val down = HomeLayout.move(order, 0, 1)
        assertEquals(
            listOf(
                HomeCard.CONNECT,
                HomeCard.BATTERY,
                HomeCard.ROLE,
                HomeCard.MIRROR,
                HomeCard.MEDIA,
                HomeCard.HISTORY,
            ),
            down,
        )
        // 新卡也能被上移：垫底的历史消息卡上移一格到音乐控制之前
        assertEquals(
            listOf(
                HomeCard.BATTERY,
                HomeCard.CONNECT,
                HomeCard.ROLE,
                HomeCard.MIRROR,
                HomeCard.HISTORY,
                HomeCard.MEDIA,
            ),
            HomeLayout.move(order, 5, -1),
        )
        // 入参不能被就地修改
        assertEquals(HomeLayout.defaultOrder, order)
    }

    @Test
    fun 越界移动_原样返回不抛异常() {
        val order = HomeLayout.defaultOrder
        assertEquals(order, HomeLayout.move(order, 0, -1))
        assertEquals(order, HomeLayout.move(order, order.lastIndex, 1))
        assertEquals(order, HomeLayout.move(order, -1, 1))
        assertEquals(order, HomeLayout.move(order, order.size, -1))
        assertEquals(order, HomeLayout.move(order, 2, 0))
        assertTrue(HomeLayout.move(order, 0, -1) == order)
    }

    @Test
    fun 移动后_始终包含全部卡片且无重复() {
        var order = HomeLayout.defaultOrder
        // 从首张一路下移到底，再一路上移回顶
        repeat(order.lastIndex) { order = HomeLayout.move(order, order.indexOf(HomeCard.BATTERY), 1) }
        assertEquals(HomeCard.BATTERY, order.last())
        repeat(order.lastIndex) { order = HomeLayout.move(order, order.indexOf(HomeCard.BATTERY), -1) }
        assertEquals(HomeLayout.defaultOrder, order)

        // 中间位置上下移动也不重复、不丢卡：先下移一格、再把同一张移回原位
        val moved = HomeLayout.move(HomeLayout.move(order, 1, 1), 2, -1)
        assertEquals(HomeCard.entries.toSet(), moved.toSet())
        assertEquals(moved.size, moved.toSet().size)
        assertEquals(HomeLayout.defaultOrder, moved)
    }

    @Test
    fun 绝对落点_向上拖到任意行都能落下() {
        val order = HomeLayout.defaultOrder
        // 索引 4 的「音乐控制」上移到第 2 槽
        assertEquals(
            listOf(
                HomeCard.BATTERY,
                HomeCard.MEDIA,
                HomeCard.CONNECT,
                HomeCard.ROLE,
                HomeCard.MIRROR,
                HomeCard.HISTORY,
            ),
            HomeLayout.moveTo(order, 4, 1),
        )
        // 向上移一格
        assertEquals(
            listOf(
                HomeCard.BATTERY,
                HomeCard.CONNECT,
                HomeCard.MIRROR,
                HomeCard.ROLE,
                HomeCard.MEDIA,
                HomeCard.HISTORY,
            ),
            HomeLayout.moveTo(order, 3, 2),
        )
        // 向下拖多格
        assertEquals(
            listOf(
                HomeCard.CONNECT,
                HomeCard.ROLE,
                HomeCard.MIRROR,
                HomeCard.BATTERY,
                HomeCard.MEDIA,
                HomeCard.HISTORY,
            ),
            HomeLayout.moveTo(order, 0, 3),
        )
        // 末张「历史消息」直接拖到最前
        assertEquals(
            listOf(
                HomeCard.HISTORY,
                HomeCard.BATTERY,
                HomeCard.CONNECT,
                HomeCard.ROLE,
                HomeCard.MIRROR,
                HomeCard.MEDIA,
            ),
            HomeLayout.moveTo(order, 5, 0),
        )
        assertEquals(order, HomeLayout.defaultOrder)
    }

    @Test
    fun 绝对落点_越界与原地返回入参且不抛异常() {
        val order = HomeLayout.defaultOrder
        assertEquals(order, HomeLayout.moveTo(order, 2, 2))
        assertEquals(order, HomeLayout.moveTo(order, -1, 2))
        // 6 张卡时下标 0..5 都合法，越界从 6 起
        assertEquals(order, HomeLayout.moveTo(order, 2, 6))
        assertEquals(order, HomeLayout.moveTo(order, 6, 0))
        assertEquals(emptyList<HomeCard>(), HomeLayout.moveTo(emptyList(), 0, 0))
        // 反向理解成位移时会变成另一结果，钉住「moveTo 是落点不是位移」
        assertEquals(
            HomeLayout.moveTo(order, 3, 2),
            HomeLayout.move(order, 3, -1),
        )
    }

    @Test
    fun 落位动画反推旧位置_向下向上与原地() {
        // 向下：0 → 2，新序 [1,2,0,3,4,5]
        assertEquals(listOf(1, 2, 0, 3, 4, 5), (0..5).map { HomeLayout.previousIndex(it, 0, 2) })
        // 向上：4 → 1，新序 [0,4,1,2,3,5]
        assertEquals(listOf(0, 4, 1, 2, 3, 5), (0..5).map { HomeLayout.previousIndex(it, 4, 1) })
        // 向上相邻：3 → 1，新序 [0,3,1,2,4,5]
        assertEquals(listOf(0, 3, 1, 2, 4, 5), (0..5).map { HomeLayout.previousIndex(it, 3, 1) })
        // 原地：from == to 不换位
        assertEquals(listOf(0, 1, 2, 3, 4, 5), (0..5).map { HomeLayout.previousIndex(it, 2, 2) })
    }

    @Test
    fun 落位动画反推旧位置_对所有移动组合都是合法置换且与卡片一一对应() {
        val old = HomeLayout.defaultOrder
        for (from in old.indices) {
            for (to in old.indices) {
                val newOrder = HomeLayout.moveTo(old, from, to)
                val prev = old.indices.map { HomeLayout.previousIndex(it, from, to) }
                // 反推出的旧位置必须恰好覆盖 0..last，不能有重复或越界
                assertEquals(old.indices.toSet(), prev.toSet())
                prev.forEach { assertTrue(it in old.indices) }
                // 新序第 i 位的卡片，必须正是旧序第 previousIndex(i) 位的同一张卡
                newOrder.forEachIndexed { i, card ->
                    assertEquals(card, old[prev[i]])
                }
            }
        }
    }

    @Test
    fun 归一化每次返回新列表_不与全局默认共享引用() {
        val first = HomeLayout.normalize(null)
        val second = HomeLayout.normalize(null)
        assertEquals(first, second)
        assertNotSame(HomeLayout.defaultOrder, first)
    }
}
