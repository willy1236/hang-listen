package dev.willy1236.hanglisten

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.InputChip
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.size
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.Locale

class MainActivity : ComponentActivity() {

    private var service by mutableStateOf<PlaybackService?>(null)
    private val history by lazy { ChannelHistory(this) }
    private val twitchAccount by lazy { TwitchAccount.get(this) }
    private var ignoringBatteryOptimization by mutableStateOf(true)
    private var crashReport by mutableStateOf<String?>(null)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = (binder as PlaybackService.LocalBinder).service().also {
                it.restoreLastSession()
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
        }
    }

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        crashReport = CrashLog.pending(this)

        setContent {
            AppTheme {
                MainScreen(
                    service = service,
                    history = history,
                    twitchAccount = twitchAccount,
                    ignoringBatteryOptimization = ignoringBatteryOptimization,
                    onRequestBatteryExemption = ::requestBatteryExemption,
                    hasCrashReport = crashReport != null,
                    onShareCrashReport = ::shareCrashReport,
                    onDismissCrashReport = ::dismissCrashReport,
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        bindService(Intent(this, PlaybackService::class.java), connection, Context.BIND_AUTO_CREATE)
    }

    override fun onResume() {
        super.onResume()
        ignoringBatteryOptimization =
            getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
    }

    override fun onStop() {
        unbindService(connection)
        service = null
        super.onStop()
    }

    private fun requestBatteryExemption() {
        startActivity(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                .setData(Uri.parse("package:$packageName")),
        )
    }

    private fun shareCrashReport() {
        val report = crashReport ?: return
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "掛聽閃退紀錄")
            .putExtra(Intent.EXTRA_TEXT, report)
        startActivity(Intent.createChooser(send, "分享閃退紀錄"))
        dismissCrashReport()
    }

    private fun dismissCrashReport() {
        CrashLog.clear(this)
        crashReport = null
    }
}

@Composable
private fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun MainScreen(
    service: PlaybackService?,
    history: ChannelHistory,
    twitchAccount: TwitchAccount,
    ignoringBatteryOptimization: Boolean,
    onRequestBatteryExemption: () -> Unit,
    hasCrashReport: Boolean,
    onShareCrashReport: () -> Unit,
    onDismissCrashReport: () -> Unit,
) {
    val emptyStreams = remember { MutableStateFlow(emptyList<PlaybackService.StreamState>()) }
    val notPaused = remember { MutableStateFlow(false) }
    val streams by (service?.streams ?: emptyStreams).collectAsState()
    val paused by (service?.pausedByUser ?: notPaused).collectAsState()
    val recent by history.channels.collectAsState()
    val account by twitchAccount.state.collectAsState()

    var input by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var showPointHistory by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(account.login) {
        if (account.login == null) showPointHistory = false
    }
    if (showPointHistory && account.login != null) {
        PointHistoryScreen(twitchAccount.pointRecords, { showPointHistory = false }, twitchAccount::clearPointRecords)
        return
    }

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .padding(16.dp)
                .fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("掛聽", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                TwitchAccountControl(twitchAccount)
            }

            if (hasCrashReport) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "上次閃退了，把紀錄傳給開發者",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(onClick = onDismissCrashReport) { Text("略過") }
                        TextButton(onClick = onShareCrashReport) { Text("分享") }
                    }
                }
            }

            if (!ignoringBatteryOptimization) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "建議關閉電池最佳化，避免背景播放被系統砍掉",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(onClick = onRequestBatteryExemption) { Text("前往設定") }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        error = null
                    },
                    label = { Text("Twitch／YouTube 頻道或網址") },
                    singleLine = true,
                    isError = error != null,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        val result = service?.addChannel(input)
                        if (result == null) {
                            StreamSource.parse(input)?.key?.let(history::record)
                            input = ""
                        } else {
                            error = result
                        }
                    },
                    enabled = service != null && input.isNotBlank(),
                ) { Text("加入") }
            }

            val currentError = error
            if (currentError != null) {
                Text(
                    currentError,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            val playing = streams.map { it.channel }.toSet()
            val notPlaying = recent.filter { it !in playing }
            if (notPlaying.isNotEmpty()) {
                RecentChannels(
                    channels = notPlaying,
                    enabled = service != null,
                    onAdd = { channel ->
                        val result = service?.addChannel(channel)
                        if (result == null) history.record(channel) else error = result
                    },
                    onAddAll = {
                        notPlaying.forEach { service?.addChannel(it) }
                    },
                    onForget = history::forget,
                )
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { if (paused) service?.resumeAll() else service?.pauseAll() },
                    enabled = streams.isNotEmpty(),
                ) { Text(if (paused) "全部繼續" else "全部暫停") }
                OutlinedButton(
                    onClick = { service?.stopAll() },
                    enabled = streams.isNotEmpty(),
                ) { Text("全部停止") }
                if (account.login != null) {
                    OutlinedButton(onClick = { showPointHistory = true }) { Text("忠誠點數紀錄") }
                }
            }

            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(streams, key = { it.id }) { stream ->
                    StreamCard(
                        stream = stream,
                        onVolumeChange = { service?.setVolume(stream.id, it) },
                        onRemove = { service?.remove(stream.id) },
                        onPointsEnabledChange = { service?.setPointsEnabled(stream.id, it) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TwitchAccountControl(account: TwitchAccount) {
    val state by account.state.collectAsState()
    val context = LocalContext.current
    val login = state.login
    if (login == null) {
        Column(horizontalAlignment = Alignment.End) {
            TextButton(onClick = account::signIn) { Text("登入 Twitch") }
            state.message?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    } else {
        Text(login, style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = account::signOut) { Text("登出") }
    }

    val code = state.code
    if (state.requestingCode || code != null) {
        AlertDialog(
            onDismissRequest = account::cancelSignIn,
            title = { Text("登入 Twitch") },
            text = {
                if (code == null) {
                    Text("正在取得登入代碼")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("請前往 twitch.tv/activate 輸入代碼")
                        Text(code, style = MaterialTheme.typography.headlineMedium)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = code != null,
                    onClick = {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(TwitchAccount.ACTIVATE_URL)))
                        } catch (_: ActivityNotFoundException) {
                            // The displayed address and code also work on another device.
                        }
                    },
                ) { Text("開啟啟用頁") }
            },
            dismissButton = { TextButton(onClick = account::cancelSignIn) { Text("取消") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecentChannels(
    channels: List<String>,
    enabled: Boolean,
    onAdd: (String) -> Unit,
    onAddAll: () -> Unit,
    onForget: (String) -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "最近加過",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            if (channels.size > 1) {
                TextButton(onClick = onAddAll, enabled = enabled) { Text("全部加回") }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            channels.forEach { channel ->
                val label = StreamSource.parse(channel)?.label ?: channel
                InputChip(
                    selected = false,
                    onClick = { onAdd(channel) },
                    enabled = enabled,
                    label = { Text(label) },
                    trailingIcon = {
                        IconButton(onClick = { onForget(channel) }, modifier = Modifier.size(18.dp)) {
                            Icon(Icons.Filled.Close, contentDescription = "從紀錄刪除 $label")
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun StreamCard(
    stream: PlaybackService.StreamState,
    onVolumeChange: (Float) -> Unit,
    onRemove: () -> Unit,
    onPointsEnabledChange: (Boolean) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stream.label, style = MaterialTheme.typography.titleMedium)
                    val detail = stream.message?.let { "（$it）" }.orEmpty()
                    Text(
                        stream.status.label + detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    stream.pointsBalance?.let { points ->
                        Text(
                            String.format(Locale.TAIWAN, "%s %,d（+%,d）", points.name, points.balance, points.earned),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                TextButton(onClick = onRemove) { Text("移除") }
            }
            stream.pointsEnabled?.let { enabled ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("領取忠誠點數", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = enabled,
                        onCheckedChange = onPointsEnabledChange,
                        modifier = Modifier.semantics { contentDescription = "領取忠誠點數" },
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("音量", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = stream.volume,
                    onValueChange = onVolumeChange,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp),
                )
            }
        }
    }
}
