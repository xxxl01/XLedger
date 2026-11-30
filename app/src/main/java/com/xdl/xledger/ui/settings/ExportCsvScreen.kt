package com.xdl.xledger.ui.settings

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.composables.icons.lucide.R as LucideR
import com.xdl.xledger.ui.common.SubPageScaffold
import com.xdl.xledger.ui.theme.xledgerColors
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** 导出账单页：选日期范围，导出为 CSV，可保存到文件或通过系统分享面板发送。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportCsvScreen(
    onBack: () -> Unit,
    viewModel: ExportCsvViewModel = viewModel(factory = ExportCsvViewModel.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = MaterialTheme.xledgerColors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pickingStart by remember { mutableStateOf(false) }
    var pickingEnd by remember { mutableStateOf(false) }

    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) viewModel.saveTo(context.contentResolver, uri)
    }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        viewModel.consumeMessage()
    }

    val count = state.count
    val canExport = !state.isWorking && count != null && count > 0

    SubPageScaffold(title = "导出账单", onBack = onBack) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "选择要导出的日期范围（含起止两天）",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DateField(
                    label = "开始",
                    date = state.startDate,
                    onClick = { pickingStart = true },
                    modifier = Modifier.weight(1f),
                )
                Text(text = "至", color = colors.textSecondary)
                DateField(
                    label = "结束",
                    date = state.endDate,
                    onClick = { pickingEnd = true },
                    modifier = Modifier.weight(1f),
                )
            }

            // 常用范围
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val today = LocalDate.now()
                RangeChip("本月") { viewModel.setRange(today.withDayOfMonth(1), today) }
                RangeChip("上月") {
                    val lastMonth = today.minusMonths(1)
                    viewModel.setRange(lastMonth.withDayOfMonth(1), lastMonth.withDayOfMonth(lastMonth.lengthOfMonth()))
                }
                RangeChip("今年") { viewModel.setRange(today.withDayOfYear(1), today) }
            }

            Text(
                text = when {
                    count == null -> "正在统计…"
                    count == 0 -> "这个日期范围内没有记录"
                    else -> "共 $count 条记录"
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (count == 0) colors.expense else colors.textPrimary,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionButton(
                    text = "保存到文件",
                    filled = true,
                    enabled = canExport,
                    onClick = { saveLauncher.launch(viewModel.fileName()) },
                    modifier = Modifier.weight(1f),
                )
                ActionButton(
                    text = "发送",
                    filled = false,
                    enabled = canExport,
                    onClick = {
                        scope.launch {
                            val file = viewModel.writeShareFile(context.cacheDir) ?: return@launch
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/csv"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                putExtra(Intent.EXTRA_SUBJECT, file.name)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(send, "发送账单"))
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }

            Text(
                text = "CSV 为 UTF-8 编码，可直接用 Excel 或表格应用打开。包含日期、时间、类型、金额、分类、描述。",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
            )
        }
    }

    if (pickingStart) {
        DatePickDialog(initial = state.startDate, onDismiss = { pickingStart = false }) {
            viewModel.setStartDate(it)
            pickingStart = false
        }
    }
    if (pickingEnd) {
        DatePickDialog(initial = state.endDate, onDismiss = { pickingEnd = false }) {
            viewModel.setEndDate(it)
            pickingEnd = false
        }
    }
}

@Composable
private fun DateField(label: String, date: LocalDate, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.xledgerColors
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, colors.inputBorder, RoundedCornerShape(8.dp))
            .background(colors.card, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            painter = painterResource(LucideR.drawable.lucide_ic_calendar),
            contentDescription = label,
            tint = colors.textSecondary,
            modifier = Modifier.size(16.dp),
        )
        Text(text = date.toString(), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
    }
}

@Composable
private fun RangeChip(text: String, onClick: () -> Unit) {
    val colors = MaterialTheme.xledgerColors
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, colors.inputBorder, RoundedCornerShape(8.dp))
            .background(colors.card, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(text = text, fontSize = 13.sp, color = colors.textPrimary)
    }
}

@Composable
private fun ActionButton(
    text: String,
    filled: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.xledgerColors
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .then(
                if (filled) {
                    Modifier.background(if (enabled) colors.textPrimary else colors.disabled, shape)
                } else {
                    Modifier.border(1.dp, if (enabled) colors.inputBorder else colors.disabled, shape)
                },
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontWeight = FontWeight.Bold,
            color = when {
                filled -> colors.card
                enabled -> colors.textPrimary
                else -> colors.disabled
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatePickDialog(initial: LocalDate, onDismiss: () -> Unit, onConfirm: (LocalDate) -> Unit) {
    // DatePicker 的选中毫秒按 UTC 零点解释，避免时区偏移导致日期错一天
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    pickerState.selectedDateMillis?.let { millis ->
                        onConfirm(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate())
                    } ?: onDismiss()
                },
            ) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    ) {
        DatePicker(state = pickerState)
    }
}
