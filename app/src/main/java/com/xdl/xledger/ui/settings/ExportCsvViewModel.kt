package com.xdl.xledger.ui.settings

import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.xdl.xledger.XLedgerApplication
import com.xdl.xledger.data.db.entity.TransactionEntity
import com.xdl.xledger.data.repository.CategoryRepository
import com.xdl.xledger.data.repository.TransactionRepository
import com.xdl.xledger.util.CsvExporter
import com.xdl.xledger.util.TimeFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/** 导出账单页 UI 状态。 */
data class ExportCsvUiState(
    val startDate: LocalDate,
    val endDate: LocalDate,
    /** 当前日期范围内的记录条数；null 表示正在统计。 */
    val count: Int? = null,
    val isWorking: Boolean = false,
    val message: String? = null,
)

/** 按日期范围把账单导出为 CSV：保存到用户选的位置，或写到缓存目录后交给系统分享。 */
class ExportCsvViewModel(
    private val transactionRepository: TransactionRepository,
    private val categoryRepository: CategoryRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        LocalDate.now().let { today ->
            ExportCsvUiState(startDate = today.withDayOfMonth(1), endDate = today)
        },
    )
    val uiState: StateFlow<ExportCsvUiState> = _uiState.asStateFlow()

    private var countJob: Job? = null

    init {
        refreshCount()
    }

    fun setStartDate(date: LocalDate) {
        // 起始晚于结束时，把结束一并挪到起始，保持范围有效
        _uiState.update { it.copy(startDate = date, endDate = maxOf(it.endDate, date)) }
        refreshCount()
    }

    fun setEndDate(date: LocalDate) {
        _uiState.update { it.copy(endDate = date, startDate = minOf(it.startDate, date)) }
        refreshCount()
    }

    fun setRange(start: LocalDate, end: LocalDate) {
        _uiState.update { it.copy(startDate = start, endDate = end) }
        refreshCount()
    }

    /** 默认文件名，给系统“另存为”选择器预填。 */
    fun fileName(): String = _uiState.value.let { CsvExporter.fileName(it.startDate, it.endDate) }

    /** 保存到用户在系统选择器里选好的位置。 */
    fun saveTo(contentResolver: ContentResolver, uri: Uri) {
        runExport("导出失败") {
            val (csv, count) = buildCsv()
            withContext(Dispatchers.IO) {
                contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(csv) }
                    ?: error("无法创建导出文件")
            }
            "已导出 $count 条记录"
        }
    }

    /**
     * 写到缓存目录下的 exports/，返回文件交给系统分享。每次先清掉旧的导出文件。
     * 失败时返回 null，原因在 [ExportCsvUiState.message]。
     */
    suspend fun writeShareFile(cacheDir: File): File? {
        _uiState.update { it.copy(isWorking = true, message = null) }
        return try {
            val (csv, _) = buildCsv()
            val file = withContext(Dispatchers.IO) {
                val dir = File(cacheDir, SHARE_DIR).apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                File(dir, fileName()).apply { writeText(csv, Charsets.UTF_8) }
            }
            _uiState.update { it.copy(isWorking = false) }
            file
        } catch (error: Exception) {
            Log.w(TAG, "生成导出文件失败", error)
            _uiState.update { it.copy(isWorking = false, message = error.message ?: "生成导出文件失败") }
            null
        }
    }

    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }

    private fun runExport(failure: String, block: suspend () -> String) {
        _uiState.update { it.copy(isWorking = true, message = null) }
        viewModelScope.launch {
            try {
                val message = block()
                _uiState.update { it.copy(isWorking = false, message = message) }
            } catch (error: Exception) {
                Log.w(TAG, failure, error)
                _uiState.update { it.copy(isWorking = false, message = error.message ?: failure) }
            }
        }
    }

    private suspend fun buildCsv(): Pair<String, Int> {
        val transactions = loadRange()
        val csv = CsvExporter.build(transactions, categoryRepository.getAll())
        return csv to transactions.size
    }

    private suspend fun loadRange(): List<TransactionEntity> {
        val state = _uiState.value
        val zone = ZoneId.systemDefault()
        // 本地日期的 [起始日 0 点, 结束日次日 0 点)，转成存储用的 UTC 字符串
        val startAt = TimeFormat.toIsoString(state.startDate.atStartOfDay(zone).toInstant())
        val endAt = TimeFormat.toIsoString(state.endDate.plusDays(1).atStartOfDay(zone).toInstant())
        return transactionRepository.getByDateRange(startAt, endAt)
    }

    private fun refreshCount() {
        countJob?.cancel()
        _uiState.update { it.copy(count = null) }
        countJob = viewModelScope.launch {
            try {
                val count = loadRange().size
                _uiState.update { it.copy(count = count) }
            } catch (error: Exception) {
                Log.w(TAG, "统计记录条数失败", error)
                _uiState.update { it.copy(count = 0, message = error.message ?: "无法读取记录") }
            }
        }
    }

    companion object {
        private const val TAG = "ExportCsvViewModel"

        /** 缓存目录下存放待分享文件的子目录，需与 res/xml/file_paths.xml 一致。 */
        const val SHARE_DIR = "exports"

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
                    as XLedgerApplication
                ExportCsvViewModel(
                    transactionRepository = application.transactionRepository,
                    categoryRepository = application.categoryRepository,
                )
            }
        }
    }
}
