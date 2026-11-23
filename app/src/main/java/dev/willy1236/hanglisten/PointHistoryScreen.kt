package dev.willy1236.hanglisten

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun PointHistoryScreen(
    history: StateFlow<List<TwitchPointRecord>>,
    onBack: () -> Unit,
    onClear: () -> Boolean,
) {
    val records by history.collectAsState()
    var confirmClear by remember { mutableStateOf(false) }
    var clearFailed by remember { mutableStateOf(false) }
    BackHandler(onBack = onBack)
    Scaffold { insets ->
        Column(
            modifier = Modifier.padding(insets).padding(horizontal = 16.dp).fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack) { Text("返回") }
                Text("忠誠點數紀錄", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = { confirmClear = true }, enabled = records.isNotEmpty()) { Text("清除紀錄") }
            }
            if (clearFailed) Text("無法清除紀錄，請再試一次", color = MaterialTheme.colorScheme.error)
            if (records.isEmpty()) {
                Text("目前沒有紀錄", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val localZone = ZoneId.systemDefault()
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(records) { record ->
                        PointRecordRow(record, localZone)
                    }
                }
            }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清除忠誠點數紀錄？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        clearFailed = !onClear()
                        confirmClear = false
                    },
                ) { Text("清除") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun PointRecordRow(record: TwitchPointRecord, localZone: ZoneId) {
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(record.channel, style = MaterialTheme.typography.titleMedium)
            Text(
                HISTORY_TIME.format(Instant.ofEpochMilli(record.timeMillis).atZone(localZone)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val detail = when (val event = record.event) {
                is TwitchPointEvent.BalanceChanged -> {
                    val reason = if (event.change.reason == TwitchPointsLedger.Reason.BONUS) "寶箱" else "觀看"
                    String.format(
                        Locale.TAIWAN, "%s %,d → %,d（%+,d） · %s",
                        record.pointsName, event.change.old, event.change.new, event.change.delta, reason,
                    )
                }
                TwitchPointEvent.BonusClaimed -> "${record.pointsName} · 已領取寶箱"
                is TwitchPointEvent.WatchFailed -> "${record.pointsName} · 觀看回報失敗 · HTTP ${event.status}"
            }
            Text(detail, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private val HISTORY_TIME = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss", Locale.TAIWAN)
