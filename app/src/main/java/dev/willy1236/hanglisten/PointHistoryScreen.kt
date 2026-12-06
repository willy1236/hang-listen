package dev.willy1236.hanglisten

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 依當地日期分組，保留紀錄原本新到舊的順序。 */
internal fun groupByDay(records: List<TwitchPointRecord>, zone: ZoneId): List<Pair<LocalDate, List<TwitchPointRecord>>> =
    records.groupBy { Instant.ofEpochMilli(it.timeMillis).atZone(zone).toLocalDate() }.toList()

internal fun dayLabel(day: LocalDate, today: LocalDate): String = when {
    day == today -> "今天"
    day == today.minusDays(1) -> "昨天"
    day.year == today.year -> DAY_THIS_YEAR.format(day)
    else -> DAY_OTHER_YEAR.format(day)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PointHistoryScreen(
    history: StateFlow<List<TwitchPointRecord>>,
    onBack: () -> Unit,
    onClear: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    val records by history.collectAsState()
    var menuOpen by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text("忠誠點數紀錄") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "更多選項")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("清除紀錄") },
                                enabled = records.isNotEmpty(),
                                onClick = {
                                    menuOpen = false
                                    confirmClear = true
                                },
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
                scrollBehavior = scrollBehavior,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (records.isEmpty()) {
            EmptyHistory(Modifier.padding(padding))
        } else {
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            LazyColumn(contentPadding = padding) {
                groupByDay(records, zone).forEach { (day, dayRecords) ->
                    item(key = "day-$day") {
                        Text(
                            dayLabel(day, today),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp)
                                .semantics { heading() },
                        )
                    }
                    items(dayRecords) { record -> PointRecordRow(record, zone) }
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清除忠誠點數紀錄？") },
            text = { Text("這台裝置上的 ${records.size} 筆紀錄都會刪除，無法復原。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        if (!onClear()) scope.launch { snackbar.showSnackbar("無法清除紀錄，請再試一次") }
                    },
                ) { Text("清除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun EmptyHistory(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 32.dp),
        ) {
            Icon(
                AppIcons.Redeem,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(32.dp),
            )
            Spacer(Modifier.height(16.dp))
            Text("目前沒有紀錄", style = MaterialTheme.typography.titleMedium)
            Text(
                "清單前兩台 Twitch 台的觀看點數與寶箱會記在這裡。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private class RecordLine(val icon: ImageVector, val detail: String, val amount: String?, val failed: Boolean)

private fun TwitchPointRecord.line(): RecordLine = when (val event = event) {
    is TwitchPointEvent.BalanceChanged -> {
        val bonus = event.change.reason == TwitchPointsLedger.Reason.BONUS
        RecordLine(
            icon = if (bonus) AppIcons.Redeem else AppIcons.Visibility,
            detail = String.format(Locale.TAIWAN, "%s · %s %,d", if (bonus) "寶箱" else "觀看", pointsName, event.change.new),
            amount = String.format(Locale.TAIWAN, "%+,d", event.change.delta),
            failed = false,
        )
    }
    TwitchPointEvent.BonusClaimed -> RecordLine(AppIcons.Redeem, "領取寶箱", null, failed = false)
    is TwitchPointEvent.WatchFailed ->
        RecordLine(AppIcons.ErrorOutline, "觀看回報失敗 · HTTP ${event.status}", null, failed = true)
}

@Composable
private fun PointRecordRow(record: TwitchPointRecord, zone: ZoneId) {
    val colors = MaterialTheme.colorScheme
    val line = record.line()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            line.icon,
            contentDescription = null,
            tint = if (line.failed) colors.error else colors.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SignboardTag(record.channel)
                Spacer(Modifier.width(8.dp))
                Text(
                    record.channel,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                TIME.format(Instant.ofEpochMilli(record.timeMillis).atZone(zone)) + " · " + line.detail,
                style = MaterialTheme.typography.bodyMedium,
                color = if (line.failed) colors.error else colors.onSurfaceVariant,
            )
        }
        line.amount?.let {
            Spacer(Modifier.width(12.dp))
            Text(it, style = MaterialTheme.typography.titleMedium)
        }
    }
}

private val TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.TAIWAN)
private val DAY_THIS_YEAR = DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.TAIWAN)
private val DAY_OTHER_YEAR = DateTimeFormatter.ofPattern("yyyy年M月d日", Locale.TAIWAN)
