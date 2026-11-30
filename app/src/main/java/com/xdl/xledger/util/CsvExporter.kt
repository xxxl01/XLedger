package com.xdl.xledger.util

import com.xdl.xledger.data.db.entity.CategoryEntity
import com.xdl.xledger.data.db.entity.TransactionEntity
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 把账单导出为 CSV 文本。
 *
 * - 开头带 UTF-8 BOM，Windows 上的 Excel 才不会把中文显示成乱码
 * - 行结束符 CRLF，字段含逗号 / 引号 / 换行时按 RFC 4180 加引号并转义
 * - 文本字段以 `= + - @` 开头时前面补一个 `'`，防止用 Excel 打开时被当成公式执行
 * - 日期时间按本地时区；按时间正序，同一时刻按 id 正序
 */
object CsvExporter {

    private const val BOM = "﻿"
    private const val EOL = "\r\n"

    private val HEADER = listOf("日期", "时间", "类型", "金额", "分类", "描述")
    private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm")
    private val FILE_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd")

    fun build(
        transactions: List<TransactionEntity>,
        categories: List<CategoryEntity>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val categoryById = categories.associateBy { it.categoryId }
        return buildString {
            append(BOM)
            append(HEADER.joinToString(",")).append(EOL)
            transactions
                .sortedWith(compareBy({ it.occurredAt }, { it.transactionId }))
                .forEach { transaction ->
                    val local = DateTimeFormat.parseToLocal(transaction.occurredAt)?.withZoneSameInstant(zone)
                    val row = listOf(
                        local?.format(DATE_FORMAT) ?: transaction.occurredAt,
                        local?.format(TIME_FORMAT).orEmpty(),
                        if (transaction.transactionType == TransactionEntity.TYPE_INCOME) "收入" else "支出",
                        transaction.amount,
                        categoryLabel(transaction.categoryId, categoryById),
                        transaction.description.orEmpty(),
                    )
                    // 金额是程序生成的数字，不做公式防护；其余文本字段都要
                    append(row.mapIndexed { index, field -> escape(field, guardFormula = index != 3) }.joinToString(","))
                    append(EOL)
                }
        }
    }

    /** 文件名：xledger-账单-20261101-20261130.csv */
    fun fileName(start: LocalDate, end: LocalDate): String =
        "xledger-账单-${start.format(FILE_DATE_FORMAT)}-${end.format(FILE_DATE_FORMAT)}.csv"

    /** 二级分类显示为“一级/二级”，没有分类或分类已被删除为“未分类”。 */
    private fun categoryLabel(categoryId: Int?, categoryById: Map<Int, CategoryEntity>): String {
        val category = categoryId?.let(categoryById::get) ?: return "未分类"
        val parent = category.parentId?.let(categoryById::get)
        return if (parent != null) "${parent.categoryName}/${category.categoryName}" else category.categoryName
    }

    internal fun escape(field: String, guardFormula: Boolean = true): String {
        val safe = if (guardFormula && field.isNotEmpty() && field[0] in FORMULA_PREFIXES) "'$field" else field
        return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + safe.replace("\"", "\"\"") + "\""
        } else {
            safe
        }
    }

    private val FORMULA_PREFIXES = charArrayOf('=', '+', '-', '@', '\t', '\r')
}
