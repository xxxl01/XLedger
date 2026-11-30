package com.xdl.xledger.util

import com.xdl.xledger.data.db.entity.CategoryEntity
import com.xdl.xledger.data.db.entity.TransactionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class CsvExporterTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    private val categories = listOf(
        CategoryEntity(categoryId = 1, categoryName = "餐饮", transactionType = 0, parentId = null, sortOrder = 1),
        CategoryEntity(categoryId = 2, categoryName = "早餐", transactionType = 0, parentId = 1, sortOrder = 1),
        CategoryEntity(categoryId = 3, categoryName = "工资", transactionType = 1, parentId = null, sortOrder = 1),
    )

    private fun tx(
        id: Int,
        type: Int,
        amount: String,
        at: String,
        description: String?,
        categoryId: Int?,
    ) = TransactionEntity(
        transactionId = id,
        transactionType = type,
        amount = amount,
        occurredAt = at,
        description = description,
        categoryId = categoryId,
        dedupeKey = "${at}_${amount}_$type",
    )

    private fun lines(csv: String) = csv.removePrefix("﻿").split("\r\n").filter { it.isNotEmpty() }

    @Test
    fun `带 BOM 和表头 CRLF 换行`() {
        val csv = CsvExporter.build(emptyList(), categories, zone)
        assertTrue(csv.startsWith("﻿日期,时间,类型,金额,分类,描述\r\n"))
        assertEquals(1, lines(csv).size)
    }

    @Test
    fun `日期时间按本地时区 分类显示一级斜杠二级`() {
        // 04:30 UTC = 12:30 东八区；2026-11-03T17:00Z = 11-04 01:00 东八区（跨天）
        val csv = CsvExporter.build(
            listOf(
                tx(1, 0, "28.50", "2026-11-03T04:30:00.000Z", "包子", 2),
                tx(2, 1, "8000.00", "2026-11-03T17:00:00.000Z", "十一月工资", 3),
            ),
            categories,
            zone,
        )
        assertEquals(
            listOf(
                "日期,时间,类型,金额,分类,描述",
                "2026-11-03,12:30,支出,28.50,餐饮/早餐,包子",
                "2026-11-04,01:00,收入,8000.00,工资,十一月工资",
            ),
            lines(csv),
        )
    }

    @Test
    fun `按时间正序 同一时刻按 id`() {
        val csv = CsvExporter.build(
            listOf(
                tx(3, 0, "3.00", "2026-11-03T04:30:00.000Z", "c", null),
                tx(1, 0, "1.00", "2026-11-03T04:30:00.000Z", "a", null),
                tx(2, 0, "2.00", "2026-11-02T04:30:00.000Z", "b", null),
            ),
            categories,
            zone,
        )
        assertEquals(listOf("b", "a", "c"), lines(csv).drop(1).map { it.substringAfterLast(',') })
    }

    @Test
    fun `没有分类或分类已删除为未分类 描述为空留空`() {
        val csv = CsvExporter.build(
            listOf(
                tx(1, 0, "1.00", "2026-11-03T04:30:00.000Z", null, null),
                tx(2, 0, "2.00", "2026-11-03T05:30:00.000Z", "x", 999),
            ),
            categories,
            zone,
        )
        assertEquals("2026-11-03,12:30,支出,1.00,未分类,", lines(csv)[1])
        assertEquals("2026-11-03,13:30,支出,2.00,未分类,x", lines(csv)[2])
    }

    @Test
    fun `逗号引号换行按 RFC4180 转义`() {
        assertEquals("\"a,b\"", CsvExporter.escape("a,b"))
        assertEquals("\"say \"\"hi\"\"\"", CsvExporter.escape("say \"hi\""))
        assertEquals("\"line1\nline2\"", CsvExporter.escape("line1\nline2"))
        assertEquals("plain", CsvExporter.escape("plain"))
    }

    @Test
    fun `公式开头的文本补单引号 金额不处理`() {
        assertEquals("'=SUM(A1)", CsvExporter.escape("=SUM(A1)"))
        assertEquals("'+1", CsvExporter.escape("+1"))
        assertEquals("'-1", CsvExporter.escape("-1"))
        assertEquals("'@cmd", CsvExporter.escape("@cmd"))
        assertEquals("-5.00", CsvExporter.escape("-5.00", guardFormula = false))

        val csv = CsvExporter.build(
            listOf(tx(1, 0, "9.90", "2026-11-03T04:30:00.000Z", "=HYPERLINK(\"http://x\")", null)),
            categories,
            zone,
        )
        assertEquals("2026-11-03,12:30,支出,9.90,未分类,\"'=HYPERLINK(\"\"http://x\"\")\"", lines(csv)[1])
    }

    @Test
    fun `文件名带起止日期`() {
        assertEquals(
            "xledger-账单-20261101-20261130.csv",
            CsvExporter.fileName(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)),
        )
    }
}
