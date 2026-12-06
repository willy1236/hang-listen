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
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : ComponentActivity() {

    private var service by mutableStateOf<PlaybackService?>(null)
    private val history by lazy { ChannelHistory(this) }
    private val twitchAccount by lazy { TwitchAccount.get(this) }
    private val uiPrefs by lazy { getSharedPreferences("ui", MODE_PRIVATE) }
    private var ignoringBatteryOptimization by mutableStateOf(true)
    private var batteryReminderDismissed by mutableStateOf(false)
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
        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        crashReport = CrashLog.pending(this)
        batteryReminderDismissed = uiPrefs.getBoolean(KEY_BATTERY_DISMISSED, false)

        setContent {
            AppTheme {
                HangListenScreens(
                    service = service,
                    history = history,
                    twitchAccount = twitchAccount,
                    reminders = Reminders(
                        battery = !ignoringBatteryOptimization && !batteryReminderDismissed,
                        crash = crashReport != null,
                        onOpenBatterySettings = ::requestBatteryExemption,
                        onDismissBattery = ::dismissBatteryReminder,
                        onShareCrash = ::shareCrashReport,
                        onDismissCrash = ::dismissCrashReport,
                    ),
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

    private fun dismissBatteryReminder() {
        uiPrefs.edit().putBoolean(KEY_BATTERY_DISMISSED, true).apply()
        batteryReminderDismissed = true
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

    private companion object {
        const val KEY_BATTERY_DISMISSED = "battery_reminder_dismissed"
    }
}

private class Reminders(
    val battery: Boolean,
    val crash: Boolean,
    val onOpenBatterySettings: () -> Unit,
    val onDismissBattery: () -> Unit,
    val onShareCrash: () -> Unit,
    val onDismissCrash: () -> Unit,
)

/** 正在聽的台：異常的排最前，其餘維持服務裡的順序。 */
internal fun listeningOrder(streams: List<PlaybackService.StreamState>): List<PlaybackService.StreamState> =
    streams.sortedBy { it.status != PlaybackService.Status.ERROR }

@Composable
private fun HangListenScreens(
    service: PlaybackService?,
    history: ChannelHistory,
    twitchAccount: TwitchAccount,
    reminders: Reminders,
) {
    val account by twitchAccount.state.collectAsState()
    var showPointHistory by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(account.login) {
        if (account.login == null) showPointHistory = false
    }
    val historyOpen = showPointHistory && account.login != null

    var backProgress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(historyOpen) { if (historyOpen) backProgress = 0f }
    PredictiveBackHandler(enabled = historyOpen) { events ->
        try {
            events.collect { backProgress = it.progress }
            showPointHistory = false
        } catch (e: CancellationException) {
            backProgress = 0f
            throw e
        }
    }

    val saveable = rememberSaveableStateHolder()
    AnimatedContent(
        targetState = historyOpen,
        transitionSpec = {
            val forward = targetState
            (slideInHorizontally { if (forward) it / 4 else -it / 4 } + fadeIn()) togetherWith
                (slideOutHorizontally { if (forward) -it / 4 else it / 4 } + fadeOut())
        },
        label = "screen",
    ) { open ->
        if (open) {
            PointHistoryScreen(
                history = twitchAccount.pointRecords,
                onBack = { showPointHistory = false },
                onClear = twitchAccount::clearPointRecords,
                modifier = Modifier.graphicsLayer {
                    val p = backProgress
                    translationX = p * 32.dp.toPx()
                    scaleX = 1f - p * 0.08f
                    scaleY = 1f - p * 0.08f
                    shape = RoundedCornerShape((p * 28).dp)
                    clip = p > 0f
                },
            )
        } else {
            saveable.SaveableStateProvider("main") {
                MainScreen(
                    service = service,
                    history = history,
                    twitchAccount = twitchAccount,
                    reminders = reminders,
                    onOpenPointHistory = { showPointHistory = true },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScreen(
    service: PlaybackService?,
    history: ChannelHistory,
    twitchAccount: TwitchAccount,
    reminders: Reminders,
    onOpenPointHistory: () -> Unit,
) {
    val emptyStreams = remember { MutableStateFlow(emptyList<PlaybackService.StreamState>()) }
    val notPaused = remember { MutableStateFlow(false) }
    val streams by (service?.streams ?: emptyStreams).collectAsState()
    val paused by (service?.pausedByUser ?: notPaused).collectAsState()
    val recent by history.channels.collectAsState()
    val account by twitchAccount.state.collectAsState()

    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    fun offerUndo(message: String, undo: () -> Unit) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(message, actionLabel = "復原", duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) undo()
        }
    }
    LaunchedEffect(account.message) {
        account.message?.let { snackbar.showSnackbar(it) }
    }

    var input by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    // 用 lambda 而不是 local fun：strong skipping 會把 ::submit 記住，拿到 service 還沒綁好時的舊值
    val submit = submit@{
        if (service == null || input.isBlank()) return@submit
        val result = service.addChannel(input)
        if (result == null) {
            StreamSource.parse(input)?.key?.let(history::record)
            input = ""
        } else {
            error = result
        }
    }

    val ordered = listeningOrder(streams)
    val playing = streams.map { it.channel }.toSet()
    val notPlaying = recent.filter { it !in playing }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text("掛聽") },
                actions = {
                    AccountMenu(twitchAccount, account, onOpenPointHistory)
                    StopAllMenu(
                        enabled = streams.isNotEmpty(),
                        onStopAll = {
                            val stopped = streams.map { it.channel to it.volume }
                            service?.stopAll()
                            offerUndo("已停止 ${stopped.size} 台") {
                                stopped.forEach { (channel, volume) -> service?.addChannel(channel, volume) }
                            }
                        },
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
                scrollBehavior = scrollBehavior,
            )
        },
        bottomBar = {
            Dock(
                streams = ordered,
                paused = paused,
                onTogglePause = { if (paused) service?.resumeAll() else service?.pauseAll() },
                input = input,
                onInputChange = {
                    input = it
                    error = null
                },
                error = error,
                canSubmit = service != null && input.isNotBlank(),
                onSubmit = submit,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val direction = LocalLayoutDirection.current
        LazyColumn(
            contentPadding = PaddingValues(
                start = padding.calculateStartPadding(direction),
                top = padding.calculateTopPadding(),
                end = padding.calculateEndPadding(direction),
                bottom = padding.calculateBottomPadding() + 12.dp,
            ),
        ) {
            if (reminders.crash) {
                item(key = "crash") {
                    ReminderBanner(
                        text = "上次閃退了，把紀錄傳給開發者",
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        dismissLabel = "略過",
                        onDismiss = reminders.onDismissCrash,
                        actionLabel = "分享",
                        onAction = reminders.onShareCrash,
                    )
                }
            }
            if (reminders.battery) {
                item(key = "battery") {
                    ReminderBanner(
                        text = "關閉電池最佳化，背景播放比較不會被系統砍掉",
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        dismissLabel = "略過",
                        onDismiss = reminders.onDismissBattery,
                        actionLabel = "前往設定",
                        onAction = reminders.onOpenBatterySettings,
                    )
                }
            }

            item(key = "listening-header") { SectionHeader("正在聽") }
            if (ordered.isEmpty()) {
                item(key = "empty") { EmptyListening() }
            }
            items(ordered, key = { it.id }) { stream ->
                StreamRow(
                    stream = stream,
                    onVolumeChange = { service?.setVolume(stream.id, it) },
                    onRemove = {
                        service?.remove(stream.id)
                        offerUndo("已移除 ${stream.label}") { service?.addChannel(stream.channel, stream.volume) }
                    },
                    onPointsEnabledChange = { service?.setPointsEnabled(stream.id, it) },
                    modifier = Modifier.animateItem(),
                )
            }

            if (notPlaying.isNotEmpty()) {
                item(key = "recent-header") {
                    SectionHeader("最近加過") {
                        if (notPlaying.size > 1) {
                            TextButton(
                                onClick = { notPlaying.forEach { service?.addChannel(it) } },
                                enabled = service != null,
                            ) { Text("全部加回") }
                        }
                    }
                }
                item(key = "recent") {
                    RecentChannels(
                        channels = notPlaying,
                        enabled = service != null,
                        onAdd = { channel ->
                            val result = service?.addChannel(channel)
                            if (result == null) history.record(channel) else error = result
                        },
                        onForget = { channel ->
                            val index = recent.indexOf(channel)
                            history.forget(channel)
                            val label = StreamSource.parse(channel)?.label ?: channel
                            offerUndo("已從最近加過刪除 $label") { history.restore(channel, index) }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, action: @Composable () -> Unit = {}) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        action()
    }
}

@Composable
private fun ReminderBanner(
    text: String,
    containerColor: Color,
    contentColor: Color,
    dismissLabel: String,
    onDismiss: () -> Unit,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(start = 16.dp, top = 14.dp, end = 8.dp, bottom = 4.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.align(Alignment.End)) {
                TextButton(onClick = onDismiss) { Text(dismissLabel, color = contentColor) }
                TextButton(onClick = onAction) { Text(actionLabel, color = contentColor) }
            }
        }
    }
}

@Composable
private fun EmptyListening() {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(3) { Bulb(Lamp.OFF, 12.dp) }
        }
        Spacer(Modifier.height(16.dp))
        Text("還沒有在聽的台", style = MaterialTheme.typography.titleMedium)
        Text(
            "在下方輸入 Twitch 或 YouTube 頻道，或從最近加過點一台加回來。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StreamRow(
    stream: PlaybackService.StreamState,
    onVolumeChange: (Float) -> Unit,
    onRemove: () -> Unit,
    onPointsEnabledChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val status = stream.status
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Bulb(status.lamp, 14.dp, Modifier.padding(top = 5.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SignboardTag(stream.channel)
                Spacer(Modifier.width(8.dp))
                Text(
                    stream.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (status == PlaybackService.Status.OFFLINE) colors.onSurfaceVariant else colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                listOfNotNull(status.label, stream.message).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = when (status) {
                    PlaybackService.Status.PLAYING -> LocalLampColors.current.litText
                    PlaybackService.Status.ERROR -> colors.error
                    else -> colors.onSurfaceVariant
                },
            )
            stream.pointsEnabled?.let { enabled ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val points = stream.pointsBalance
                    Text(
                        if (points != null) {
                            String.format(Locale.TAIWAN, "%s %,d · 這次 +%,d", points.name, points.balance, points.earned)
                        } else {
                            "領取忠誠點數"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = enabled,
                        onCheckedChange = onPointsEnabledChange,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = colors.secondary,
                            checkedTrackColor = colors.surfaceContainerHighest,
                            checkedBorderColor = colors.outline,
                        ),
                        modifier = Modifier
                            .scale(0.8f)
                            .semantics { contentDescription = "${stream.label} 領取忠誠點數" },
                    )
                }
            }
            if (status != PlaybackService.Status.OFFLINE && status != PlaybackService.Status.ERROR) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        AppIcons.VolumeUp,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    VolumeSlider(
                        value = stream.volume,
                        onValueChange = onVolumeChange,
                        description = "${stream.label} 音量",
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        IconButton(onClick = onRemove) {
            Icon(Icons.Filled.Close, contentDescription = "移除 ${stream.label}", tint = colors.outline)
        }
    }
}

/** 預設 Slider 的 16dp 粗軌太搶眼；燈泡才是每列唯一的重點，音量軌只留 4dp 細線。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VolumeSlider(value: Float, onValueChange: (Float) -> Unit, description: String, modifier: Modifier = Modifier) {
    val active = MaterialTheme.colorScheme.secondary
    val inactive = MaterialTheme.colorScheme.outlineVariant
    Slider(
        value = value,
        onValueChange = onValueChange,
        thumb = { Box(Modifier.size(16.dp).background(active, CircleShape)) },
        track = { state ->
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(4.dp),
            ) {
                val radius = CornerRadius(size.height / 2)
                drawRoundRect(inactive, cornerRadius = radius)
                drawRoundRect(active, size = size.copy(width = size.width * state.value), cornerRadius = radius)
            }
        },
        modifier = modifier.semantics { contentDescription = description },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecentChannels(
    channels: List<String>,
    enabled: Boolean,
    onAdd: (String) -> Unit,
    onForget: (String) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(channels, key = { it }) { channel ->
            val label = StreamSource.parse(channel)?.label ?: channel
            Row(
                modifier = Modifier
                    .animateItem()
                    .minimumInteractiveComponentSize()
                    .height(36.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .combinedClickable(
                        enabled = enabled,
                        onClickLabel = "加入",
                        onLongClickLabel = "從最近加過刪除",
                        onLongClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onForget(channel)
                        },
                        onClick = { onAdd(channel) },
                    )
                    .padding(start = 10.dp, end = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(label, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun Dock(
    streams: List<PlaybackService.StreamState>,
    paused: Boolean,
    onTogglePause: () -> Unit,
    input: String,
    onInputChange: (String) -> Unit,
    error: String?,
    canSubmit: Boolean,
    onSubmit: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.surfaceContainer,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
    ) {
        Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))) {
            if (streams.isNotEmpty()) MiniPlayer(streams, paused, onTogglePause)
            TextField(
                value = input,
                onValueChange = onInputChange,
                placeholder = { Text("Twitch／YouTube 頻道或網址") },
                singleLine = true,
                isError = error != null,
                supportingText = error?.let { { Text(it) } },
                shape = RoundedCornerShape(26.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = colors.surfaceContainerHigh,
                    unfocusedContainerColor = colors.surfaceContainerHigh,
                    disabledContainerColor = colors.surfaceContainerHigh,
                    errorContainerColor = colors.surfaceContainerHigh,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                    errorIndicatorColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSubmit() }),
                trailingIcon = {
                    FilledIconButton(
                        onClick = onSubmit,
                        enabled = canSubmit,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = colors.surfaceContainerHighest,
                            contentColor = colors.onSurface,
                        ),
                        modifier = Modifier.padding(end = 4.dp),
                    ) { Icon(Icons.Filled.Add, contentDescription = "加入") }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        top = if (streams.isEmpty()) 14.dp else 0.dp,
                        bottom = 12.dp,
                    ),
            )
        }
    }
}

@Composable
private fun MiniPlayer(streams: List<PlaybackService.StreamState>, paused: Boolean, onTogglePause: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val lamps = LocalLampColors.current
    val playing = streams.count { it.status == PlaybackService.Status.PLAYING }
    val faulty = streams.count { it.status == PlaybackService.Status.ERROR }
    Row(
        modifier = Modifier.padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            streams.take(MINI_BULBS).forEach { Bulb(it.status.lamp, 8.dp, glow = false) }
        }
        Spacer(Modifier.width(12.dp))
        Text(
            buildAnnotatedString {
                append(if (paused) "已暫停 · ${streams.size} 台" else "$playing 台播放中")
                if (faulty > 0) {
                    append(" · ")
                    withStyle(SpanStyle(color = colors.error)) { append("$faulty 台異常") }
                }
            },
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        FilledIconButton(
            onClick = onTogglePause,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = if (paused) colors.surfaceContainerHighest else lamps.lit,
                contentColor = if (paused) colors.onSurface else colors.onTertiary,
            ),
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                if (paused) Icons.Filled.PlayArrow else AppIcons.Pause,
                contentDescription = if (paused) "全部繼續" else "全部暫停",
            )
        }
    }
}

private const val MINI_BULBS = 10

@Composable
private fun StopAllMenu(enabled: Boolean, onStopAll: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = "更多選項")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("全部停止") },
                enabled = enabled,
                onClick = {
                    open = false
                    onStopAll()
                },
            )
        }
    }
}

@Composable
private fun AccountMenu(account: TwitchAccount, state: TwitchAccount.State, onOpenPointHistory: () -> Unit) {
    val login = state.login
    var open by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }
    if (login == null) {
        TextButton(onClick = account::signIn) { Text("登入 Twitch") }
    } else {
        Box {
            IconButton(onClick = { open = true }) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
                        .semantics { contentDescription = "Twitch 帳號 $login" },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        login.take(1).uppercase(Locale.ROOT),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(login, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "已登入 Twitch",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("忠誠點數紀錄") },
                    leadingIcon = { Icon(AppIcons.Redeem, contentDescription = null) },
                    onClick = {
                        open = false
                        onOpenPointHistory()
                    },
                )
                DropdownMenuItem(
                    text = { Text("登出") },
                    onClick = {
                        open = false
                        confirmSignOut = true
                    },
                )
            }
        }
    }

    if (confirmSignOut && login != null) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("登出 Twitch？") },
            text = { Text("登出 $login 會清除這台裝置上的忠誠點數紀錄，重新登入也找不回來。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmSignOut = false
                        account.signOut()
                    },
                ) { Text("登出並清除紀錄", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text("取消") } },
        )
    }

    SignInDialog(account, state)
}

@Composable
private fun SignInDialog(account: TwitchAccount, state: TwitchAccount.State) {
    val context = LocalContext.current
    val code = state.code
    if (!state.requestingCode && code == null) return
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
