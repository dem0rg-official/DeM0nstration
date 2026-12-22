package com.archremote.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.archremote.app.*
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import kotlin.math.abs

enum class NavTab(val label: String, val icon: ImageVector) {
    DEVICE("Устройство", Icons.Rounded.Devices),
    SCREEN("Экран", Icons.Rounded.Monitor),
    COMMANDS("Команды", Icons.Rounded.Bolt),
    TERMINAL("Терминал", Icons.Rounded.Terminal),
}

enum class PcPowerState(val label: String) {
    CHECKING("Проверка..."),
    ONLINE("Включён"),
    BOOTING("Запускается..."),
    OFFLINE("Выключен"),
}

// --- Expressive Visual Primitives: Aurora Ambient Glow, Frosted Glass, Spring Bounce ---

val LocalAppSettings = compositionLocalOf { AppSettings() }
val LocalHazeState = compositionLocalOf<HazeState?> { null }

@Composable
private fun SurfaceBackdrop(modifier: Modifier = Modifier) {
    val style = LocalAppSettings.current.surfaceStyle
    val bg = MaterialTheme.colorScheme.background
    val surfaceLow = MaterialTheme.colorScheme.surfaceContainerLow
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val isDark = bg.luminance() < 0.5f

    when (style) {
        SurfaceStyle.SOLID -> {
            Box(modifier = modifier.fillMaxSize().background(bg))
        }

        SurfaceStyle.FROSTED -> {
            val topTint = if (isDark) primaryContainer.copy(alpha = 0.16f) else primaryContainer.copy(alpha = 0.24f)
            val bottomTint = if (isDark) surfaceLow.copy(alpha = 0.65f) else surfaceLow.copy(alpha = 0.50f)
            Canvas(modifier = modifier.fillMaxSize()) {
                drawRect(color = bg)
                drawRect(
                    brush = Brush.verticalGradient(
                        0.0f to topTint,
                        0.32f to Color.Transparent,
                        0.76f to Color.Transparent,
                        1.0f to bottomTint,
                    )
                )
            }
        }
    }
}

@Composable
private fun FrostedGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.large,
    alpha: Float = 0.78f,
    hazeOverride: HazeState? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val surfaceStyle = LocalAppSettings.current.surfaceStyle
    val hazeState = hazeOverride ?: LocalHazeState.current
    val bg = MaterialTheme.colorScheme.background
    val isDark = bg.luminance() < 0.5f
    val base = if (isDark) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLowest
    val onSurface = MaterialTheme.colorScheme.onSurface

    when (surfaceStyle) {
        SurfaceStyle.SOLID -> {
            Surface(
                modifier = modifier,
                shape = shape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                contentColor = onSurface,
                tonalElevation = 2.dp,
            ) {
                Box(content = content)
            }
        }

        SurfaceStyle.FROSTED -> {
            // Чистое матовое стекло (Haze blur) без бликов и с аккуратным ровным контуром
            val tintAlpha = if (isDark) {
                (alpha * 0.78f).coerceIn(0.54f, 0.78f)
            } else {
                (alpha * 0.86f).coerceIn(0.66f, 0.84f)
            }
            val hazeModifier = if (hazeState != null) {
                Modifier.hazeEffect(
                    state = hazeState,
                    style = HazeStyle(
                        backgroundColor = base,
                        tint = HazeTint(base.copy(alpha = tintAlpha)),
                        blurRadius = 26.dp,
                        noiseFactor = 0.06f,
                    ),
                )
            } else {
                Modifier.background(base.copy(alpha = (tintAlpha + 0.12f).coerceAtMost(0.95f)))
            }
            Surface(
                modifier = modifier,
                shape = shape,
                color = Color.Transparent,
                contentColor = onSurface,
                border = BorderStroke(1.dp, onSurface.copy(alpha = if (isDark) 0.10f else 0.08f)),
                tonalElevation = 0.dp,
            ) {
                Box(
                    modifier = Modifier
                        .clip(shape)
                        .then(hazeModifier),
                    content = content,
                )
            }
        }
    }
}

private fun Modifier.springPressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.95f,
): Modifier = composed {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessHigh,
        ),
        label = "pressScale",
    )
    this.graphicsLayer(scaleX = scale, scaleY = scale)
}

@Composable
private fun PulsingStatusDot(active: Boolean, activeColor: Color = Color(0xFF4ADE80)) {
    val color = if (active) activeColor else MaterialTheme.colorScheme.error
    Box(
        modifier = Modifier
            .size(12.dp)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.22f)),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
    }
}

/** Auto-reconnecting wrapper around /ws/input so touchpad & keyboard never stall. */
class InputChannel(private val api: ApiClient) {
    @Volatile
    private var ws: WebSocket? = null
    @Volatile
    private var closed = false
    @Volatile
    private var open = false
    @Volatile
    private var lastConnectAttemptMs = 0L

    var connectedState by mutableStateOf(false)
        private set

    @Synchronized
    fun ensureConnected(force: Boolean = false) {
        if (closed) return
        if (open && ws != null && !force) return
        val now = System.currentTimeMillis()
        if (!force && now - lastConnectAttemptMs < 1200L) return
        lastConnectAttemptMs = now
        open = false
        connectedState = false
        val old = ws
        ws = null
        old?.cancel()

        ws = api.openWebSocket("/ws/input", object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (ws === webSocket) {
                    open = true
                    connectedState = true
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (ws === webSocket) {
                    open = false
                    connectedState = false
                    ws = null
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                if (ws === webSocket) {
                    open = false
                    connectedState = false
                    ws = null
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (ws === webSocket) {
                    open = false
                    connectedState = false
                    ws = null
                }
            }
        })
    }

    fun send(payload: String) {
        if (closed || payload.isEmpty()) return
        val current = ws
        if (current != null && current.send(payload)) {
            return
        }
        ensureConnected(force = true)
        ws?.send(payload)
    }

    @Synchronized
    fun close() {
        closed = true
        open = false
        connectedState = false
        ws?.close(1000, "dispose")
        ws = null
    }
}

@Composable
fun DeM0nstrationApp(
    rustCore: RustCore,
    store: DeviceStore,
    appSettings: AppSettings,
    onSettingsChange: (AppSettings) -> Unit,
) {
    val context = LocalContext.current
    var devices by remember { mutableStateOf(store.loadDevices()) }
    var activeDeviceId by remember { mutableStateOf<String?>(null) }
    var showSettings by remember { mutableStateOf(false) }

    fun updateDevices(next: List<DeviceProfile>) {
        devices = next
        store.saveDevices(next)
    }

    val activeDevice = devices.firstOrNull { it.id == activeDeviceId }

    BackHandler(enabled = showSettings) {
        showSettings = false
    }

    val rootHazeState = remember { HazeState() }
    CompositionLocalProvider(
        LocalAppSettings provides appSettings,
        LocalHazeState provides rootHazeState,
    ) {
        Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            SurfaceBackdrop(modifier = Modifier.hazeSource(rootHazeState))

            if (showSettings) {
                SettingsScreen(
                    settings = appSettings,
                    onUpdate = onSettingsChange,
                    onBack = { showSettings = false },
                )
            } else {
                Crossfade(
                    targetState = activeDevice,
                    animationSpec = tween(150),
                    label = "rootTransition",
                ) { targetDevice ->
                    if (targetDevice == null) {
                        DevicesHubScreen(
                            devices = devices,
                            rustCore = rustCore,
                            onSaveDevice = { profile ->
                                val exists = devices.any { it.id == profile.id }
                                val next = if (exists) devices.map { if (it.id == profile.id) profile else it } else devices + profile
                                updateDevices(next)
                            },
                            onDeleteDevice = { id -> updateDevices(devices.filterNot { it.id == id }) },
                            onToggleRoute = { id -> updateDevices(devices.map { if (it.id == id) it.copy(useWan = !it.useWan) else it }) },
                            onConnectSuccess = { updated ->
                                updateDevices(devices.map { if (it.id == updated.id) updated else it })
                                activeDeviceId = updated.id
                            },
                            onOpenSettings = { showSettings = true },
                        )
                    } else {
                        val api = remember(
                            targetDevice.id,
                            targetDevice.activeUrl(),
                            targetDevice.token,
                            targetDevice.allowSelfSigned,
                            appSettings.bypassVpnForLan,
                        ) {
                            ApiClient(
                                targetDevice.activeUrl(),
                                targetDevice.token,
                                targetDevice.allowSelfSigned,
                                context,
                                appSettings.bypassVpnForLan,
                            )
                        }
                        MainDashboardShell(
                            device = targetDevice,
                            api = api,
                            rustCore = rustCore,
                            onSwitchRoute = {
                                updateDevices(devices.map { if (it.id == targetDevice.id) it.copy(useWan = !it.useWan) else it })
                            },
                            onBackToDevices = { activeDeviceId = null },
                            onOpenSettings = { showSettings = true },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DevicesHubScreen(
    devices: List<DeviceProfile>,
    rustCore: RustCore,
    onSaveDevice: (DeviceProfile) -> Unit,
    onDeleteDevice: (String) -> Unit,
    onToggleRoute: (String) -> Unit,
    onConnectSuccess: (DeviceProfile) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val settings = LocalAppSettings.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var editingDevice by remember { mutableStateOf<DeviceProfile?>(null) }
    var isAddingNew by remember { mutableStateOf(false) }
    var authTarget by remember { mutableStateOf<DeviceProfile?>(null) }
    var authPassword by remember { mutableStateOf("") }
    var authError by remember { mutableStateOf<String?>(null) }
    var authLoading by remember { mutableStateOf(false) }

    // Live PC power status map: deviceId -> PcPowerState
    val powerStates = remember { mutableStateMapOf<String, PcPowerState>() }
    val bootingUntil = remember { mutableStateMapOf<String, Long>() }

    LaunchedEffect(devices, settings.bypassVpnForLan) {
        while (true) {
            val now = System.currentTimeMillis()
            devices.forEach { dev ->
                val url = dev.activeUrl()
                if (url.isNotEmpty()) {
                    launch {
                        val client = ApiClient(url, dev.token, dev.allowSelfSigned, context, settings.bypassVpnForLan)
                        val online = client.probeOnline()
                        if (online) {
                            bootingUntil.remove(dev.id)
                            powerStates[dev.id] = PcPowerState.ONLINE
                        } else {
                            val until = bootingUntil[dev.id] ?: 0L
                            powerStates[dev.id] = if (now < until) PcPowerState.BOOTING else PcPowerState.OFFLINE
                        }
                    }
                } else {
                    powerStates[dev.id] = PcPowerState.OFFLINE
                }
            }
            delay(5000)
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    isAddingNew = true
                    editingDevice = DeviceProfile()
                },
                shape = CircleShape,
                icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                text = { Text("Добавить ПК", maxLines = 1, softWrap = false) },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(46.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Devices, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                    Column {
                        Text("DeM0nstration", style = MaterialTheme.typography.headlineMedium, maxLines = 1)
                        Text(
                            "Ваши устройства",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                FilledTonalIconButton(onClick = onOpenSettings) {
                    Icon(Icons.Rounded.Settings, contentDescription = "Настройки")
                }
            }

            if (devices.isEmpty()) {
                FrostedGlassSurface(
                    shape = MaterialTheme.shapes.extraLarge,
                    modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Computer,
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text("Нет добавленных ПК", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "Запустите ./dem0 install на ПК — он выдаст готовую строку подключения (LAN, WAN и MAC для Wake-on-LAN).",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 84.dp),
                ) {
                    items(devices, key = { it.id }) { dev ->
                        DeviceCard(
                            device = dev,
                            powerState = powerStates[dev.id] ?: PcPowerState.CHECKING,
                            onConnect = {
                                val url = dev.activeUrl()
                                if (url.isEmpty()) {
                                    scope.launch { snackbarHostState.showSnackbar("Укажите адрес LAN или WAN") }
                                } else if (dev.token.isNotEmpty()) {
                                    onConnectSuccess(dev)
                                } else {
                                    authTarget = dev
                                    authPassword = ""
                                    authError = null
                                }
                            },
                            onWake = {
                                if (dev.macAddress.isBlank()) {
                                    scope.launch { snackbarHostState.showSnackbar("Укажите MAC-адрес в настройках устройства") }
                                } else {
                                    scope.launch {
                                        bootingUntil[dev.id] = System.currentTimeMillis() + 75_000L
                                        powerStates[dev.id] = PcPowerState.BOOTING
                                        WolSender.wake(rustCore, dev.macAddress, dev.wolHost, dev.wolPort)
                                            .onSuccess { snackbarHostState.showSnackbar(it) }
                                            .onFailure { snackbarHostState.showSnackbar("Ошибка WOL: ${it.message}") }
                                    }
                                }
                            },
                            onToggleRoute = { onToggleRoute(dev.id) },
                            onEdit = {
                                isAddingNew = false
                                editingDevice = dev
                            },
                            onDelete = { onDeleteDevice(dev.id) },
                        )
                    }
                }
            }
        }
    }

    editingDevice?.let { current ->
        DeviceEditorDialog(
            initial = current,
            isNew = isAddingNew,
            onSave = { saved ->
                onSaveDevice(saved)
                editingDevice = null
            },
            onDismiss = { editingDevice = null },
        )
    }

    authTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { if (!authLoading) authTarget = null },
            title = { Text("Вход: ${target.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "${target.activeRouteLabel()}: ${target.activeUrl()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = authPassword,
                        onValueChange = { authPassword = it },
                        label = { Text("Пароль доступа") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    authError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !authLoading && authPassword.isNotEmpty(),
                    onClick = {
                        authLoading = true
                        authError = null
                        scope.launch {
                            val client = ApiClient(target.activeUrl(), "", target.allowSelfSigned, context, settings.bypassVpnForLan)
                            client.login(authPassword)
                                .onSuccess { tok ->
                                    authLoading = false
                                    authTarget = null
                                    onConnectSuccess(target.copy(token = tok))
                                }
                                .onFailure { err ->
                                    authLoading = false
                                    authError = err.message ?: "Не удалось подключиться"
                                }
                        }
                    },
                ) {
                    if (authLoading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text("Войти")
                }
            },
            dismissButton = {
                TextButton(onClick = { if (!authLoading) authTarget = null }) { Text("Отмена") }
            },
        )
    }
}

@Composable
private fun DeviceCard(
    device: DeviceProfile,
    powerState: PcPowerState,
    onConnect: () -> Unit,
    onWake: () -> Unit,
    onToggleRoute: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val canSwitchRoute = device.lanUrl.isNotBlank() && device.wanUrl.isNotBlank()
    val statusColor = when (powerState) {
        PcPowerState.ONLINE -> Color(0xFF4ADE80)
        PcPowerState.BOOTING -> Color(0xFFFBBF24)
        PcPowerState.CHECKING -> MaterialTheme.colorScheme.onSurfaceVariant
        PcPowerState.OFFLINE -> Color(0xFFF87171)
    }
    FrostedGlassSurface(
        shape = MaterialTheme.shapes.extraLarge,
        alpha = 0.72f,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(device.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Surface(
                            shape = CircleShape,
                            color = statusColor.copy(alpha = 0.16f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(statusColor))
                                Text(
                                    powerState.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = statusColor,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                    Text(
                        device.activeUrl().ifEmpty { "Адрес не задан" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row {
                    IconButton(onClick = onEdit) { Icon(Icons.Rounded.Edit, "Редактировать") }
                    IconButton(onClick = onDelete) { Icon(Icons.Rounded.DeleteOutline, "Удалить") }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                FilterChip(
                    selected = !device.useWan,
                    onClick = { if (canSwitchRoute && device.useWan) onToggleRoute() },
                    label = { Text("Локальная (LAN)", maxLines = 1, softWrap = false) },
                    enabled = device.lanUrl.isNotBlank(),
                )
                FilterChip(
                    selected = device.useWan,
                    onClick = { if (canSwitchRoute && !device.useWan) onToggleRoute() },
                    label = { Text("Другая сеть (WAN)", maxLines = 1, softWrap = false) },
                    enabled = device.wanUrl.isNotBlank(),
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onConnect,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Подключиться", maxLines = 1, softWrap = false)
                }
                FilledTonalButton(
                    onClick = onWake,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Icon(Icons.Rounded.PowerSettingsNew, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("WOL", maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
private fun DeviceEditorDialog(
    initial: DeviceProfile,
    isNew: Boolean,
    onSave: (DeviceProfile) -> Unit,
    onDismiss: () -> Unit,
) {
    var importText by remember { mutableStateOf("") }
    var name by remember { mutableStateOf(initial.name) }
    var lanUrl by remember { mutableStateOf(initial.lanUrl) }
    var wanUrl by remember { mutableStateOf(initial.wanUrl) }
    var mac by remember { mutableStateOf(initial.macAddress) }
    var wolHost by remember { mutableStateOf(initial.wolHost) }
    var wolPort by remember { mutableStateOf(initial.wolPort.toString()) }
    var allowSelfSigned by remember { mutableStateOf(initial.allowSelfSigned) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "Новое устройство" else "Настройка ПК") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = importText,
                    onValueChange = { text ->
                        importText = text
                        DeviceStore.parseImportString(text)?.let { parsed ->
                            name = parsed.name
                            lanUrl = parsed.lanUrl
                            wanUrl = parsed.wanUrl
                            mac = parsed.macAddress
                            wolHost = parsed.wolHost
                            wolPort = parsed.wolPort.toString()
                            allowSelfSigned = parsed.allowSelfSigned
                        }
                    },
                    label = { Text("Быстрый импорт (dem0:// из ./dem0 info)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                HorizontalDivider()
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Имя ПК") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = lanUrl, onValueChange = { lanUrl = it }, label = { Text("Локальный адрес (LAN)") }, placeholder = { Text("https://192.168.1.50:8765") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = wanUrl, onValueChange = { wanUrl = it }, label = { Text("Внешний адрес (WAN / Tailscale)") }, placeholder = { Text("https://arch.tailnet.ts.net") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = mac, onValueChange = { mac = it }, label = { Text("MAC-адрес (для Wake-on-LAN)") }, placeholder = { Text("AA:BB:CC:DD:EE:FF") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = wolHost, onValueChange = { wolHost = it }, label = { Text("WOL Broadcast / Роутер") }, singleLine = true, modifier = Modifier.weight(1.6f))
                    OutlinedTextField(value = wolPort, onValueChange = { wolPort = it }, label = { Text("Порт") }, singleLine = true, modifier = Modifier.weight(0.7f))
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { allowSelfSigned = !allowSelfSigned },
                ) {
                    Checkbox(checked = allowSelfSigned, onCheckedChange = { allowSelfSigned = it })
                    Text("Самоподписанный сертификат (для LAN без Tailscale)", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    initial.copy(
                        name = name.trim().ifEmpty { "Arch Linux" },
                        lanUrl = lanUrl.trim(),
                        wanUrl = wanUrl.trim(),
                        macAddress = mac.trim().uppercase(),
                        wolHost = wolHost.trim().ifEmpty { "255.255.255.255" },
                        wolPort = wolPort.toIntOrNull() ?: 9,
                        allowSelfSigned = allowSelfSigned,
                    )
                )
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

@Composable
private fun SettingsScreen(
    settings: AppSettings,
    onUpdate: (AppSettings) -> Unit,
    onBack: () -> Unit,
) {
    val settingsHaze = remember { HazeState() }
    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .hazeSource(settingsHaze)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 76.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SettingsSectionCard(title = "Оформление", icon = Icons.Rounded.Palette) {
                    Text("Режим темы", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        ThemeMode.entries.forEach { m ->
                            FilterChip(
                                selected = settings.theme.mode == m,
                                onClick = { onUpdate(settings.copy(theme = settings.theme.copy(mode = m))) },
                                label = { Text(m.label, maxLines = 1, softWrap = false) },
                            )
                        }
                    }
                    Text("Цветовая палитра", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        ThemePalette.entries.forEach { pal ->
                            FilterChip(
                                selected = settings.theme.palette == pal,
                                onClick = { onUpdate(settings.copy(theme = settings.theme.copy(palette = pal))) },
                                leadingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .size(12.dp)
                                            .clip(CircleShape)
                                            .background(Color(pal.previewColor))
                                    )
                                },
                                label = { Text(pal.label, maxLines = 1, softWrap = false) },
                            )
                        }
                    }
                    Text("Стиль поверхностей", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        SurfaceStyle.entries.forEach { st ->
                            FilterChip(
                                selected = settings.surfaceStyle == st,
                                onClick = { onUpdate(settings.copy(surfaceStyle = st)) },
                                label = { Text(st.label, maxLines = 1, softWrap = false) },
                            )
                        }
                    }
                }

                SettingsSectionCard(title = "Ввод и тачпад", icon = Icons.Rounded.TouchApp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Чувствительность курсора", style = MaterialTheme.typography.labelLarge)
                        StatusPill("${String.format("%.1f", settings.defaultSensitivity)}x")
                    }
                    Slider(
                        value = settings.defaultSensitivity,
                        onValueChange = { onUpdate(settings.copy(defaultSensitivity = it)) },
                        valueRange = 0.5f..3.0f,
                    )
                    SettingsSwitchRow(
                        title = "Натуральный скролл",
                        subtitle = "Инвертировать направление прокрутки 2 пальцами",
                        checked = settings.naturalScroll,
                        onCheckedChange = { onUpdate(settings.copy(naturalScroll = it)) },
                    )
                    SettingsSwitchRow(
                        title = "Виброотклик клавиш и кликов",
                        subtitle = "Тактильная отдача при нажатиях",
                        checked = settings.hapticFeedback,
                        onCheckedChange = { onUpdate(settings.copy(hapticFeedback = it)) },
                    )
                    Text("Размер мини-тачпада на экране", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        MiniPadSize.entries.forEach { sz ->
                            FilterChip(
                                selected = settings.miniPadSize == sz,
                                onClick = { onUpdate(settings.copy(miniPadSize = sz)) },
                                label = { Text(sz.label, maxLines = 1, softWrap = false) },
                            )
                        }
                    }
                }

                SettingsSectionCard(title = "Экран и сеть", icon = Icons.Rounded.Monitor) {
                    SettingsSwitchRow(
                        title = "Не выключать экран телефона",
                        subtitle = "Экран остаётся активным, пока открыто приложение",
                        checked = settings.keepScreenOn,
                        onCheckedChange = { onUpdate(settings.copy(keepScreenOn = it)) },
                    )
                    SettingsSwitchRow(
                        title = "Показывать FPS / KB/s поверх экрана",
                        subtitle = "Стеклянный индикатор телеметрии в углу стрима",
                        checked = settings.showStreamHud,
                        onCheckedChange = { onUpdate(settings.copy(showStreamHud = it)) },
                    )
                    SettingsSwitchRow(
                        title = "Обход VPN для локальной сети (LAN)",
                        subtitle = "Привязка LAN-соединений напрямую к Wi-Fi",
                        checked = settings.bypassVpnForLan,
                        onCheckedChange = { onUpdate(settings.copy(bypassVpnForLan = it)) },
                    )
                    Text("Обновление статуса ПК (CPU/GPU/RAM)", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(2 to "2 сек", 5 to "5 сек", 10 to "10 сек").forEach { (sec, label) ->
                            FilterChip(
                                selected = settings.pollIntervalSec == sec,
                                onClick = { onUpdate(settings.copy(pollIntervalSec = sec)) },
                                label = { Text(label, maxLines = 1, softWrap = false) },
                            )
                        }
                    }
                }

                SettingsSectionCard(title = "Терминал", icon = Icons.Rounded.Terminal) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Размер шрифта терминала", style = MaterialTheme.typography.labelLarge)
                        StatusPill("${settings.terminalFontSize} px")
                    }
                    Slider(
                        value = settings.terminalFontSize.toFloat(),
                        onValueChange = { onUpdate(settings.copy(terminalFontSize = it.toInt())) },
                        valueRange = 10f..18f,
                        steps = 7,
                    )
                }

                Spacer(Modifier.height(16.dp))
            }

            FrostedGlassSurface(
                shape = RoundedCornerShape(24.dp),
                alpha = 0.78f,
                hazeOverride = settingsHaze,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledTonalIconButton(onClick = onBack, modifier = Modifier.size(38.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Назад")
                        }
                        Text("Настройки", style = MaterialTheme.typography.titleLarge)
                    }
                    TextButton(onClick = { onUpdate(AppSettings()) }) {
                        Text("Сбросить", maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    icon: ImageVector,
    content: @Composable ColumnScope.() -> Unit,
) {
    FrostedGlassSurface(shape = MaterialTheme.shapes.large, alpha = 0.76f, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onCheckedChange(!checked) }.padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun MainDashboardShell(
    device: DeviceProfile,
    api: ApiClient,
    rustCore: RustCore,
    onSwitchRoute: () -> Unit,
    onBackToDevices: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val settings = LocalAppSettings.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var activeTab by remember { mutableStateOf(NavTab.DEVICE) }
    var screenPanelMode by remember { mutableStateOf("touchpad") }
    var showAppsScreen by remember { mutableStateOf(false) }
    var deviceInfo by remember { mutableStateOf(DeviceInfo(hostname = device.name)) }
    var mediaStatus by remember { mutableStateOf(MediaStatus()) }
    var actions by remember { mutableStateOf<List<QuickAction>>(emptyList()) }

    // Proper Android Back gesture / button hierarchy:
    // Apps -> Dashboard -> Other tabs -> Dashboard -> Devices Hub
    BackHandler {
        when {
            showAppsScreen -> showAppsScreen = false
            activeTab != NavTab.DEVICE -> activeTab = NavTab.DEVICE
            else -> onBackToDevices()
        }
    }

    val inputChannel = remember(api) { InputChannel(api) }
    DisposableEffect(inputChannel) {
        inputChannel.ensureConnected(force = true)
        onDispose { inputChannel.close() }
    }
    LaunchedEffect(inputChannel) {
        while (true) {
            if (!inputChannel.connectedState) {
                inputChannel.ensureConnected()
            }
            delay(2000)
        }
    }

    LaunchedEffect(api, settings.pollIntervalSec) {
        api.getActions().onSuccess { actions = it }
        while (true) {
            api.getDeviceInfo().onSuccess { deviceInfo = it }
            api.getMediaStatus().onSuccess { mediaStatus = it }
            delay(settings.pollIntervalSec * 1000L)
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val name = resolveDisplayName(context, uri) ?: "file.bin"
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                if (bytes != null) {
                    api.uploadFile(name, bytes)
                        .onSuccess { path -> snackbarHostState.showSnackbar("Файл отправлен: $path") }
                        .onFailure { err -> snackbarHostState.showSnackbar("Ошибка: ${err.message}") }
                }
            }
        }
    }

    if (showAppsScreen) {
        AppsLauncherScreen(
            api = api,
            isLan = !device.useWan,
            onBack = { showAppsScreen = false },
        )
        return
    }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            // Frosted Glass Floating Material 3 Expressive Pill Navigation Bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                FrostedGlassSurface(
                    shape = CircleShape,
                    alpha = 0.80f,
                ) {
                    Row(
                        modifier = Modifier
                            .padding(horizontal = 6.dp, vertical = 5.dp)
                            .animateContentSize(spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMedium)),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        NavTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            val pillColor by animateColorAsState(
                                targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                animationSpec = tween(220),
                                label = "navPillBg",
                            )
                            Surface(
                                shape = CircleShape,
                                color = pillColor,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { activeTab = tab },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = if (selected) 12.dp else 10.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        tab.icon,
                                        contentDescription = tab.label,
                                        tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(21.dp),
                                    )
                                    AnimatedVisibility(
                                        visible = selected,
                                        enter = fadeIn(tween(180)) + expandHorizontally(spring(stiffness = Spring.StiffnessMedium)),
                                        exit = fadeOut(tween(120)) + shrinkHorizontally(tween(140)),
                                    ) {
                                        Text(
                                            tab.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            Crossfade(
                targetState = activeTab,
                animationSpec = tween(130),
                label = "tabTransition",
            ) { tab ->
                when (tab) {
                    NavTab.DEVICE -> KdeConnectDashboardTab(
                        profile = device,
                        device = deviceInfo,
                        media = mediaStatus,
                        onPing = { scope.launch { api.sendPing().onSuccess { snackbarHostState.showSnackbar(it) } } },
                        onSwitchRoute = onSwitchRoute,
                        onOpenSettings = onOpenSettings,
                        onMediaAction = { act ->
                            scope.launch {
                                api.controlMedia(act)
                                delay(250)
                                api.getMediaStatus().onSuccess { mediaStatus = it }
                            }
                        },
                        onVolumeChange = { vol ->
                            mediaStatus = mediaStatus.copy(volume = vol)
                            scope.launch { api.setVolume(level = vol) }
                        },
                        onToggleMute = {
                            scope.launch { api.setVolume(toggleMute = true).onSuccess { mediaStatus = it } }
                        },
                        onSendClipboard = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val text = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                            scope.launch {
                                if (text.isEmpty()) snackbarHostState.showSnackbar("Буфер телефона пуст")
                                else api.setClipboard(text).onSuccess { snackbarHostState.showSnackbar("Буфер отправлен на ПК") }
                            }
                        },
                        onPullClipboard = {
                            scope.launch {
                                api.getClipboard().onSuccess { text ->
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("DeM0nstration", text))
                                    snackbarHostState.showSnackbar("Скопировано с ПК (${text.length} симв.)")
                                }
                            }
                        },
                        onSendFile = { filePicker.launch("*/*") },
                        onOpenApps = { showAppsScreen = true },
                        onNavigate = { tab, panel ->
                            if (panel != null) screenPanelMode = panel
                            activeTab = tab
                        },
                        onBackToDevices = onBackToDevices,
                    )

                    NavTab.SCREEN -> ScreenStreamTab(
                        api = api,
                        rustCore = rustCore,
                        inputChannel = inputChannel,
                        initialQuality = if (device.useWan) "wan" else "lan",
                        panelMode = screenPanelMode,
                        onPanelModeChange = { screenPanelMode = it },
                    )

                    NavTab.COMMANDS -> CommandsTab(
                        api = api,
                        actions = actions,
                        onReload = { scope.launch { api.getActions().onSuccess { actions = it } } },
                    )

                    NavTab.TERMINAL -> TerminalAndLogsTab(api = api)
                }
            }
        }
    }
}

@Composable
private fun KdeConnectDashboardTab(
    profile: DeviceProfile,
    device: DeviceInfo,
    media: MediaStatus,
    onPing: () -> Unit,
    onSwitchRoute: () -> Unit,
    onOpenSettings: () -> Unit,
    onMediaAction: (String) -> Unit,
    onVolumeChange: (Int) -> Unit,
    onToggleMute: () -> Unit,
    onSendClipboard: () -> Unit,
    onPullClipboard: () -> Unit,
    onSendFile: () -> Unit,
    onOpenApps: () -> Unit,
    onNavigate: (NavTab, String?) -> Unit,
    onBackToDevices: () -> Unit,
) {
    val canSwitch = profile.lanUrl.isNotBlank() && profile.wanUrl.isNotBlank()
    val playBtnRadius: Dp by animateDpAsState(
        targetValue = if (media.status == "Playing") 16.dp else 26.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "playShape",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Frosted Glass Device Header Card
        FrostedGlassSurface(
            shape = MaterialTheme.shapes.large,
            alpha = 0.72f,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        IconButton(onClick = onBackToDevices, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "К устройствам")
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                PulsingStatusDot(active = true)
                                Text(profile.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(
                                "${device.hostname} • ${device.sessionType.uppercase()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (canSwitch) {
                            AssistChip(onClick = onSwitchRoute, label = { Text(profile.activeRouteLabel(), maxLines = 1, softWrap = false) })
                        }
                        FilledTonalIconButton(onClick = onPing, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.NotificationsActive, "Пинг", modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = onOpenSettings, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.Settings, "Настройки", modifier = Modifier.size(20.dp))
                        }
                    }
                }

                // Scroll-safe telemetry pills row (never breaks or overflows!)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                ) {
                    StatusPill("CPU ${device.cpuPercent}%")
                    device.gpuPercent?.let { StatusPill("GPU $it%") }
                    StatusPill("RAM ${device.ramUsedGb}/${device.ramTotalGb}G")
                    device.cpuTempC?.let { StatusPill("${it}°C") }
                    device.batteryPercent?.let { StatusPill("BAT $it%") }
                }
            }
        }

        // Frosted Glass Media & Volume Card with Expressive morphing Play/Pause button
        FrostedGlassSurface(
            shape = MaterialTheme.shapes.large,
            alpha = 0.76f,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.MusicNote, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(20.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(media.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (media.artist.isNotEmpty()) {
                            Text(media.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalIconButton(onClick = { onMediaAction("previous") }, modifier = Modifier.size(42.dp)) {
                        Icon(Icons.Rounded.SkipPrevious, "Назад")
                    }
                    FilledIconButton(
                        onClick = { onMediaAction("play-pause") },
                        shape = RoundedCornerShape(playBtnRadius),
                        modifier = Modifier.width(80.dp).height(46.dp),
                    ) {
                        Icon(
                            if (media.status == "Playing") Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            "Play/Pause",
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    FilledTonalIconButton(onClick = { onMediaAction("next") }, modifier = Modifier.size(42.dp)) {
                        Icon(Icons.Rounded.SkipNext, "Далее")
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(onClick = onToggleMute, modifier = Modifier.size(34.dp)) {
                        Icon(
                            if (media.muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                            "Звук",
                            tint = if (media.muted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        )
                    }
                    Slider(
                        value = media.volume.toFloat(),
                        onValueChange = { onVolumeChange(it.toInt()) },
                        valueRange = 0f..100f,
                        modifier = Modifier.weight(1f).height(30.dp),
                    )
                    Text("${media.volume}%", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, modifier = Modifier.width(38.dp))
                }
            }
        }

        // Bouncy Expressive 2-column Plugin Grid fitting 100% on one screen
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().weight(1f)) {
                PluginExpressiveCard("Клавиатура и ввод", "Тачпад и клавиши", Icons.Rounded.Keyboard, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer, Modifier.weight(1f).fillMaxHeight()) { onNavigate(NavTab.SCREEN, "keyboard") }
                PluginExpressiveCard("Экран ПК", "Экран и тачпад", Icons.Rounded.Monitor, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer, Modifier.weight(1f).fillMaxHeight()) { onNavigate(NavTab.SCREEN, "touchpad") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().weight(1f)) {
                PluginExpressiveCard("Буфер → ПК", "Отправить текст", Icons.Rounded.ContentPasteGo, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer, Modifier.weight(1f).fillMaxHeight(), onSendClipboard)
                PluginExpressiveCard("Буфер ← ПК", "Скопировать с ПК", Icons.Rounded.ContentCopy, MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurface, Modifier.weight(1f).fillMaxHeight(), onPullClipboard)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().weight(1f)) {
                PluginExpressiveCard("Отправить файл", "В ~/Downloads", Icons.Rounded.UploadFile, MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.primary, Modifier.weight(1f).fillMaxHeight(), onSendFile)
                PluginExpressiveCard("Приложения", "Запуск и закрытие", Icons.Rounded.Apps, MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.tertiary, Modifier.weight(1f).fillMaxHeight(), onOpenApps)
            }
        }
    }
}

@Composable
private fun StatusPill(text: String) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f)) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun PluginExpressiveCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    container: Color,
    onContainer: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Card(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = container.copy(alpha = 0.90f)),
        modifier = modifier.springPressScale(interactionSource, 0.94f),
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Icon(icon, contentDescription = null, tint = onContainer, modifier = Modifier.size(24.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium, color = onContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = onContainer.copy(alpha = 0.78f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun ScreenStreamTab(
    api: ApiClient,
    rustCore: RustCore,
    inputChannel: InputChannel,
    initialQuality: String,
    panelMode: String,
    onPanelModeChange: (String) -> Unit,
) {
    val settings = LocalAppSettings.current
    val scope = rememberCoroutineScope()
    var qualityMode by remember { mutableStateOf(initialQuality) }
    var paused by remember { mutableStateOf(false) }
    var hideScreen by remember { mutableStateOf(false) }
    var frameBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var statsText by remember { mutableStateOf("Подключение...") }
    var screenWs by remember { mutableStateOf<WebSocket?>(null) }

    LaunchedEffect(inputChannel) {
        inputChannel.ensureConnected()
    }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var sensitivity by remember(settings.defaultSensitivity) { mutableFloatStateOf(settings.defaultSensitivity) }

    DisposableEffect(api) {
        val ws = api.openWebSocket("/ws/screen?mode=$qualityMode", object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                webSocket.send("""{"type":"ack"}""")
                val arr = bytes.toByteArray()
                statsText = rustCore.recordFrame(System.currentTimeMillis(), arr.size)
                scope.launch(Dispatchers.Default) {
                    val bmp = BitmapFactory.decodeByteArray(arr, 0, arr.size)
                    if (bmp != null) frameBitmap = bmp
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                statsText = "Ошибка: ${t.message}"
            }
        })
        screenWs = ws
        onDispose {
            ws.close(1000, "tab-closed")
            screenWs = null
        }
    }

    var directTapEnabled by remember { mutableStateOf(true) }
    var tapIndicator by remember { mutableStateOf<Pair<Offset, Boolean>?>(null) }
    val haptic = LocalHapticFeedback.current
    val uiScope = rememberCoroutineScope()

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Compact top bar: Quality + Direct Tap + Pause + Toggle Screen Visibility
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.weight(1f)) {
                SegmentedButton(
                    selected = qualityMode == "lan",
                    onClick = {
                        qualityMode = "lan"
                        screenWs?.send("""{"type":"mode","mode":"lan"}""")
                    },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                ) { Text("Высокое", maxLines = 1, softWrap = false, fontSize = 12.sp) }
                SegmentedButton(
                    selected = qualityMode == "wan",
                    onClick = {
                        qualityMode = "wan"
                        screenWs?.send("""{"type":"mode","mode":"wan"}""")
                    },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                ) { Text("Экономия", maxLines = 1, softWrap = false, fontSize = 12.sp) }
            }

            FilledTonalIconToggleButton(
                checked = directTapEnabled,
                onCheckedChange = { directTapEnabled = it },
                modifier = Modifier.size(38.dp),
            ) {
                Icon(Icons.Rounded.AdsClick, "Тап по экрану", modifier = Modifier.size(19.dp))
            }

            FilledTonalIconButton(
                onClick = {
                    paused = !paused
                    screenWs?.send("""{"type":"pause","paused":$paused}""")
                },
                modifier = Modifier.size(38.dp),
            ) {
                Icon(if (paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, "Пауза", modifier = Modifier.size(19.dp))
            }

            FilledTonalIconToggleButton(
                checked = !hideScreen,
                onCheckedChange = { show ->
                    hideScreen = !show
                    if (!show && panelMode == "none") onPanelModeChange("touchpad")
                },
                modifier = Modifier.size(38.dp),
            ) {
                Icon(
                    if (hideScreen) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    "Показать/скрыть экран",
                    modifier = Modifier.size(19.dp),
                )
            }
        }

        val screenHazeState = remember { HazeState() }

        fun sendScreenTap(tapPos: Offset, viewW: Float, viewH: Float, button: String) {
            val bmp = frameBitmap ?: return
            if (!directTapEnabled || viewW <= 0f || viewH <= 0f || bmp.width <= 0 || bmp.height <= 0) return

            val cx = viewW / 2f
            val cy = viewH / 2f
            val px = cx + (tapPos.x - cx - panOffset.x) / zoomScale
            val py = cy + (tapPos.y - cy - panOffset.y) / zoomScale

            val imgAspect = bmp.width.toFloat() / bmp.height.toFloat()
            val viewAspect = viewW / viewH
            val renderedW: Float
            val renderedH: Float
            if (imgAspect > viewAspect) {
                renderedW = viewW
                renderedH = viewW / imgAspect
            } else {
                renderedH = viewH
                renderedW = viewH * imgAspect
            }
            val offX = (viewW - renderedW) / 2f
            val offY = (viewH - renderedH) / 2f

            val nx = (px - offX) / renderedW
            val ny = (py - offY) / renderedH
            if (nx !in 0f..1f || ny !in 0f..1f) return

            inputChannel.send(
                """{"type":"tap_screen","x":${String.format(java.util.Locale.US, "%.5f", nx)},"y":${String.format(java.util.Locale.US, "%.5f", ny)},"button":"$button","action":"click"}"""
            )
            if (settings.hapticFeedback) {
                haptic.performHapticFeedback(
                    if (button == "right") HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove
                )
            }
            val marker = tapPos to (button == "right")
            tapIndicator = marker
            uiScope.launch {
                delay(320)
                if (tapIndicator == marker) tapIndicator = null
            }
        }

        // Screen viewport (automatically shares space with Touchpad or Full Keyboard)
        if (!hideScreen) {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = Color(0xFF05070A)),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clipToBounds()
                    .pointerInput(directTapEnabled) {
                        detectTapGestures(
                            onTap = { pos ->
                                sendScreenTap(pos, size.width.toFloat(), size.height.toFloat(), "left")
                            },
                            onLongPress = { pos ->
                                sendScreenTap(pos, size.width.toFloat(), size.height.toFloat(), "right")
                            },
                            onDoubleTap = {
                                if (zoomScale > 1.05f) {
                                    zoomScale = 1f
                                    panOffset = Offset.Zero
                                } else {
                                    zoomScale = 2.2f
                                }
                            }
                        )
                    }
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (zoomScale * zoom).coerceIn(1f, 4.5f)
                            zoomScale = nextScale
                            if (nextScale <= 1.01f) {
                                panOffset = Offset.Zero
                            } else {
                                val maxX = (size.width * (nextScale - 1f)) / 2f
                                val maxY = (size.height * (nextScale - 1f)) / 2f
                                panOffset = Offset(
                                    x = (panOffset.x + pan.x).coerceIn(-maxX, maxX),
                                    y = (panOffset.y + pan.y).coerceIn(-maxY, maxY),
                                )
                            }
                        }
                    },
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    val bmp = frameBitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Экран ПК",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .hazeSource(screenHazeState)
                                .graphicsLayer(
                                    scaleX = zoomScale,
                                    scaleY = zoomScale,
                                    translationX = panOffset.x,
                                    translationY = panOffset.y,
                                ),
                        )
                    } else {
                        Text(
                            statsText,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }

                    // Visual ripple ring where user tapped on screen
                    tapIndicator?.let { (pos, isRight) ->
                        val ringColor = if (isRight) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawCircle(
                                color = ringColor.copy(alpha = 0.28f),
                                radius = 22.dp.toPx(),
                                center = pos,
                            )
                            drawCircle(
                                color = ringColor,
                                radius = 6.dp.toPx(),
                                center = pos,
                            )
                        }
                    }

                    // Frosted HUD overlay (top-right)
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AnimatedVisibility(visible = zoomScale > 1.05f) {
                            FrostedGlassSurface(
                                shape = CircleShape,
                                alpha = 0.68f,
                                hazeOverride = screenHazeState,
                                modifier = Modifier.clip(CircleShape).clickable { zoomScale = 1f; panOffset = Offset.Zero },
                            ) {
                                Text(
                                    "${String.format("%.1f", zoomScale)}x ↺",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                        if (settings.showStreamHud || paused) {
                            FrostedGlassSurface(
                                shape = CircleShape,
                                alpha = 0.62f,
                                hazeOverride = screenHazeState,
                            ) {
                                Text(
                                    if (paused) "ПАУЗА" else statsText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Control Panel Mode Switcher: Touchpad | Full Keyboard | Hide
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PulsingStatusDot(active = inputChannel.connectedState)
            FilterChip(
                selected = panelMode == "touchpad",
                onClick = { onPanelModeChange(if (panelMode == "touchpad" && !hideScreen) "none" else "touchpad") },
                leadingIcon = { Icon(Icons.Rounded.TouchApp, null, modifier = Modifier.size(16.dp)) },
                label = { Text("Тачпад", maxLines = 1, softWrap = false, fontSize = 12.sp) },
                modifier = Modifier.weight(1f),
            )
            FilterChip(
                selected = panelMode == "keyboard",
                onClick = { onPanelModeChange(if (panelMode == "keyboard" && !hideScreen) "none" else "keyboard") },
                leadingIcon = { Icon(Icons.Rounded.Keyboard, null, modifier = Modifier.size(16.dp)) },
                label = { Text("Клавиатура", maxLines = 1, softWrap = false, fontSize = 12.sp) },
                modifier = Modifier.weight(1f),
            )
            if (panelMode != "none" && !hideScreen) {
                FilledTonalIconButton(
                    onClick = { onPanelModeChange("none") },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(Icons.Rounded.ExpandMore, "Скрыть панель", modifier = Modifier.size(18.dp))
                }
            }
        }

        // Bottom Dock: Touchpad OR Full Virtual Keyboard
        when (panelMode) {
            "touchpad" -> {
                Column(
                    modifier = if (hideScreen) Modifier.fillMaxWidth().weight(1f) else Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TouchpadSurface(
                        rustCore = rustCore,
                        inputChannel = inputChannel,
                        label = "Тачпад • тап = ЛКМ • 2 пальца = ПКМ / скролл",
                        modifier = if (hideScreen) {
                            Modifier.fillMaxWidth().weight(1f)
                        } else {
                            Modifier.fillMaxWidth().height(settings.miniPadSize.heightDp.dp)
                        },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(
                            onClick = { inputChannel.send(rustCore.encodeMouse("left", "click")) },
                            shape = MaterialTheme.shapes.small,
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            modifier = Modifier.weight(1f).height(36.dp),
                        ) { Text("ЛКМ", maxLines = 1, softWrap = false, fontSize = 12.sp) }
                        FilledTonalButton(
                            onClick = { inputChannel.send(rustCore.encodeMouse("middle", "click")) },
                            shape = MaterialTheme.shapes.small,
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            modifier = Modifier.weight(0.65f).height(36.dp),
                        ) { Text("СКМ", maxLines = 1, softWrap = false, fontSize = 12.sp) }
                        FilledTonalButton(
                            onClick = { inputChannel.send(rustCore.encodeMouse("right", "click")) },
                            shape = MaterialTheme.shapes.small,
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            modifier = Modifier.weight(1f).height(36.dp),
                        ) { Text("ПКМ", maxLines = 1, softWrap = false, fontSize = 12.sp) }
                    }
                    if (hideScreen) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Чувств.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Slider(
                                value = sensitivity,
                                onValueChange = {
                                    sensitivity = it
                                    rustCore.setSensitivity(it)
                                },
                                valueRange = 0.5f..3.0f,
                                modifier = Modifier.weight(1f).height(28.dp),
                            )
                            StatusPill("${String.format("%.1f", sensitivity)}x")
                        }
                    }
                }
            }

            "keyboard" -> {
                FullVirtualKeyboard(
                    rustCore = rustCore,
                    inputChannel = inputChannel,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun FullVirtualKeyboard(
    rustCore: RustCore,
    inputChannel: InputChannel,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val hapticOn = LocalAppSettings.current.hapticFeedback
    var activeMods by remember { mutableStateOf(setOf<String>()) }
    var heldMods by remember { mutableStateOf(setOf<String>()) }
    var kbdLayer by remember { mutableStateOf("en") } // en, ru, sym, fn, sys
    var shiftOnce by remember { mutableStateOf(false) }
    var capsLock by remember { mutableStateOf(false) }
    var textToSend by remember { mutableStateOf("") }

    DisposableEffect(inputChannel) {
        onDispose {
            heldMods.forEach { m -> inputChannel.send(rustCore.encodeKeyAction(m, "up")) }
        }
    }

    val isUpper = shiftOnce || capsLock || ("Shift" in activeMods) || ("Shift" in heldMods)

    val sendSpecialKey: (String) -> Unit = { k ->
        val extraMods = activeMods - heldMods
        inputChannel.send(rustCore.encodeKey(k, extraMods))
        if (activeMods.isNotEmpty()) activeMods = emptySet()
        if (shiftOnce) shiftOnce = false
    }

    val sendCharKey: (String) -> Unit = { raw ->
        val hasComboMod = (activeMods + heldMods).any { it == "Ctrl" || it == "Alt" || it == "Super" }
        if (hasComboMod && raw.length == 1 && raw[0].code < 128) {
            val extraMods = activeMods - heldMods
            inputChannel.send(rustCore.encodeKey(raw.lowercase(), extraMods))
        } else {
            val out = if (isUpper) raw.uppercase() else raw
            inputChannel.send(rustCore.encodeText(out))
        }
        if (activeMods.isNotEmpty()) activeMods = emptySet()
        if (shiftOnce) shiftOnce = false
    }

    FrostedGlassSurface(
        shape = MaterialTheme.shapes.large,
        alpha = 0.82f,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // Row 0: Layer tabs + quick Esc/Tab
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                val layers = listOf(
                    "en" to "EN",
                    "ru" to "RU",
                    "sym" to "123",
                    "fn" to "F1–12",
                    "sys" to "Sys",
                )
                layers.forEach { (id, label) ->
                    val sel = kbdLayer == id
                    Surface(
                        onClick = {
                            if (hapticOn) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            kbdLayer = id
                        },
                        shape = MaterialTheme.shapes.small,
                        color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.weight(1f).height(30.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }

            // Row 1: Holdable modifiers (tap = 1-shot, long-press = physical HOLD) + Esc + Tab
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                listOf("Ctrl", "Alt", "Super", "Shift").forEach { mod ->
                    val isHeld = mod in heldMods
                    val isSticky = mod in activeMods
                    val bg by animateColorAsState(
                        targetValue = when {
                            isHeld -> MaterialTheme.colorScheme.primary
                            isSticky -> MaterialTheme.colorScheme.primaryContainer
                            else -> MaterialTheme.colorScheme.surfaceContainerHighest
                        },
                        label = "kbdModBg",
                    )
                    val fg = when {
                        isHeld -> MaterialTheme.colorScheme.onPrimary
                        isSticky -> MaterialTheme.colorScheme.onPrimaryContainer
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = bg,
                        modifier = Modifier
                            .weight(1f)
                            .height(30.dp)
                            .clip(MaterialTheme.shapes.small)
                            .pointerInput(mod, isHeld, isSticky) {
                                detectTapGestures(
                                    onTap = {
                                        if (hapticOn) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        if (isHeld) {
                                            heldMods = heldMods - mod
                                            inputChannel.send(rustCore.encodeKeyAction(mod, "up"))
                                        } else {
                                            activeMods = if (isSticky) activeMods - mod else activeMods + mod
                                        }
                                    },
                                    onLongPress = {
                                        if (hapticOn) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        if (isHeld) {
                                            heldMods = heldMods - mod
                                            inputChannel.send(rustCore.encodeKeyAction(mod, "up"))
                                        } else {
                                            activeMods = activeMods - mod
                                            heldMods = heldMods + mod
                                            inputChannel.send(rustCore.encodeKeyAction(mod, "down"))
                                        }
                                    },
                                )
                            },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                if (isHeld) "$mod•" else mod,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isHeld || isSticky) FontWeight.Bold else FontWeight.Medium,
                                color = fg,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
                CompactKey("Esc", Modifier.weight(0.8f), height = 30.dp) { sendSpecialKey("Esc") }
                CompactKey("Tab", Modifier.weight(0.8f), height = 30.dp) { sendSpecialKey("Tab") }
            }

            // Main keyboard body
            when (kbdLayer) {
                "en" -> {
                    CharKeyRow(listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"), false, sendCharKey)
                    CharKeyRow(listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"), isUpper, sendCharKey)
                    CharKeyRow(listOf("a", "s", "d", "f", "g", "h", "j", "k", "l"), isUpper, sendCharKey, horizontalPad = 14.dp)
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.fillMaxWidth()) {
                        CompactKey(
                            label = if (capsLock) "⇪" else "⇧",
                            modifier = Modifier.weight(1.4f),
                            highlight = isUpper,
                            onLongClick = { capsLock = !capsLock; shiftOnce = false },
                            onClick = { if (capsLock) capsLock = false else shiftOnce = !shiftOnce },
                        )
                        listOf("z", "x", "c", "v", "b", "n", "m").forEach { ch ->
                            CompactKey(if (isUpper) ch.uppercase() else ch, Modifier.weight(1f)) { sendCharKey(ch) }
                        }
                        HoldKeyPill("⌫", "Backspace", rustCore, inputChannel, Modifier.weight(1.4f), height = 35.dp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.fillMaxWidth()) {
                        CompactKey("RU", Modifier.weight(1.2f)) { kbdLayer = "ru" }
                        CompactKey(",", Modifier.weight(0.8f)) { sendCharKey(",") }
                        HoldKeyPill("Пробел", "Space", rustCore, inputChannel, Modifier.weight(3.2f), height = 35.dp)
                        CompactKey(".", Modifier.weight(0.8f)) { sendCharKey(".") }
                        CompactKey("↵", Modifier.weight(1.4f), highlight = true) { sendSpecialKey("Enter") }
                    }
                }

                "ru" -> {
                    CharKeyRow(listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"), false, sendCharKey)
                    CharKeyRow(listOf("й", "ц", "у", "к", "е", "н", "г", "ш", "щ", "з", "х", "ъ"), isUpper, sendCharKey, spacing = 2.dp, fontSize = 12.sp)
                    CharKeyRow(listOf("ф", "ы", "в", "а", "п", "р", "о", "л", "д", "ж", "э"), isUpper, sendCharKey, spacing = 2.dp, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.fillMaxWidth()) {
                        CompactKey(
                            label = if (capsLock) "⇪" else "⇧",
                            modifier = Modifier.weight(1.3f),
                            highlight = isUpper,
                            fontSize = 12.sp,
                            onLongClick = { capsLock = !capsLock; shiftOnce = false },
                            onClick = { if (capsLock) capsLock = false else shiftOnce = !shiftOnce },
                        )
                        listOf("я", "ч", "с", "м", "и", "т", "ь", "б", "ю").forEach { ch ->
                            CompactKey(if (isUpper) ch.uppercase() else ch, Modifier.weight(1f), fontSize = 12.sp) { sendCharKey(ch) }
                        }
                        HoldKeyPill("⌫", "Backspace", rustCore, inputChannel, Modifier.weight(1.3f), height = 35.dp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.fillMaxWidth()) {
                        CompactKey("EN", Modifier.weight(1.2f)) { kbdLayer = "en" }
                        CompactKey(",", Modifier.weight(0.8f)) { sendCharKey(",") }
                        HoldKeyPill("Пробел", "Space", rustCore, inputChannel, Modifier.weight(3.2f), height = 35.dp)
                        CompactKey(".", Modifier.weight(0.8f)) { sendCharKey(".") }
                        CompactKey("↵", Modifier.weight(1.4f), highlight = true) { sendSpecialKey("Enter") }
                    }
                }

                "sym" -> {
                    CharKeyRow(listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"), false, sendCharKey)
                    CharKeyRow(listOf("-", "/", ":", ";", "(", ")", "$", "&", "@", "\""), false, sendCharKey)
                    CharKeyRow(listOf("_", "\\", "|", "~", "<", ">", "[", "]", "{", "}"), false, sendCharKey)
                    CharKeyRow(listOf(".", ",", "?", "!", "'", "#", "%", "^", "*", "+", "="), false, sendCharKey, spacing = 2.dp, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.fillMaxWidth()) {
                        CompactKey("ABC", Modifier.weight(1.3f)) { kbdLayer = "en" }
                        CompactKey("`", Modifier.weight(0.8f)) { sendCharKey("`") }
                        HoldKeyPill("Пробел", "Space", rustCore, inputChannel, Modifier.weight(3f), height = 35.dp)
                        HoldKeyPill("⌫", "Backspace", rustCore, inputChannel, Modifier.weight(1.3f), height = 35.dp)
                        CompactKey("↵", Modifier.weight(1.3f), highlight = true) { sendSpecialKey("Enter") }
                    }
                }

                "fn" -> {
                    listOf(
                        listOf("F1", "F2", "F3", "F4", "F5", "F6"),
                        listOf("F7", "F8", "F9", "F10", "F11", "F12"),
                    ).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                            row.forEach { fnKey -> CompactKey(fnKey, Modifier.weight(1f)) { sendSpecialKey(fnKey) } }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                        CompactKey("Home", Modifier.weight(1f)) { sendSpecialKey("Home") }
                        CompactKey("End", Modifier.weight(1f)) { sendSpecialKey("End") }
                        HoldKeyPill("PgUp", "PageUp", rustCore, inputChannel, Modifier.weight(1f), height = 35.dp)
                        HoldKeyPill("PgDn", "PageDown", rustCore, inputChannel, Modifier.weight(1f), height = 35.dp)
                        CompactKey("Ins", Modifier.weight(0.9f)) { sendSpecialKey("Insert") }
                        HoldKeyPill("Del", "Delete", rustCore, inputChannel, Modifier.weight(0.9f), height = 35.dp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                        HoldKeyPill("←", "ArrowLeft", rustCore, inputChannel, Modifier.weight(1f), height = 35.dp)
                        HoldKeyPill("↑", "ArrowUp", rustCore, inputChannel, Modifier.weight(1f), height = 35.dp)
                        HoldKeyPill("↓", "ArrowDown", rustCore, inputChannel, Modifier.weight(1f), height = 35.dp)
                        HoldKeyPill("→", "ArrowRight", rustCore, inputChannel, Modifier.weight(1f), height = 35.dp)
                    }
                }

                "sys" -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                        CompactKey("Super", Modifier.weight(1f)) { sendSpecialKey("Super") }
                        CompactKey("PrtSc", Modifier.weight(1f)) { sendSpecialKey("PrintScreen") }
                        CompactKey("Caps", Modifier.weight(1f)) { sendSpecialKey("CapsLock") }
                        CompactKey("Menu", Modifier.weight(1f)) { sendSpecialKey("Menu") }
                        CompactKey("Pause", Modifier.weight(1f)) { sendSpecialKey("Pause") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                        HoldKeyPill("Vol-", "VolumeDown", rustCore, inputChannel, Modifier.weight(1f), height = 35.dp)
                        CompactKey("Mute", Modifier.weight(1f)) { sendSpecialKey("VolumeMute") }
                        HoldKeyPill("Vol+", "VolumeUp", rustCore, inputChannel, Modifier.weight(1f), height = 35.dp)
                        HoldKeyPill("Ярк-", "BrightnessDown", rustCore, inputChannel, Modifier.weight(1f), height = 35.dp)
                        HoldKeyPill("Ярк+", "BrightnessUp", rustCore, inputChannel, Modifier.weight(1f), height = 35.dp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = textToSend,
                            onValueChange = { textToSend = it },
                            placeholder = { Text("Ввод с системной клавиатуры...", maxLines = 1, fontSize = 12.sp) },
                            singleLine = true,
                            shape = CircleShape,
                            modifier = Modifier.weight(1f),
                        )
                        FilledIconButton(
                            onClick = {
                                if (textToSend.isNotEmpty()) {
                                    inputChannel.send(rustCore.encodeText(textToSend))
                                    textToSend = ""
                                }
                            },
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Send, "Отправить")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CharKeyRow(
    keys: List<String>,
    upper: Boolean,
    onChar: (String) -> Unit,
    spacing: Dp = 3.dp,
    horizontalPad: Dp = 0.dp,
    fontSize: androidx.compose.ui.unit.TextUnit = 13.sp,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(spacing),
        modifier = Modifier.fillMaxWidth().padding(horizontal = horizontalPad),
    ) {
        keys.forEach { ch ->
            CompactKey(
                label = if (upper) ch.uppercase() else ch,
                modifier = Modifier.weight(1f),
                fontSize = fontSize,
            ) { onChar(ch) }
        }
    }
}

@Composable
private fun CompactKey(
    label: String,
    modifier: Modifier = Modifier,
    height: Dp = 35.dp,
    fontSize: androidx.compose.ui.unit.TextUnit = 13.sp,
    highlight: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val hapticOn = LocalAppSettings.current.hapticFeedback
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (highlight) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(8.dp))
            .pointerInput(label, onLongClick, onClick) {
                detectTapGestures(
                    onTap = {
                        if (hapticOn) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClick()
                    },
                    onLongPress = if (onLongClick != null) {
                        {
                            if (hapticOn) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onLongClick()
                        }
                    } else null,
                )
            },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                label,
                fontSize = fontSize,
                fontWeight = FontWeight.SemiBold,
                color = if (highlight) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun KeyPill(label: String, modifier: Modifier = Modifier, highlight: Boolean = false, onClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val hapticOn = LocalAppSettings.current.hapticFeedback
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = {
            if (hapticOn) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        interactionSource = interactionSource,
        shape = MaterialTheme.shapes.small,
        color = if (highlight) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.height(42.dp).springPressScale(interactionSource, 0.92f),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (highlight) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun HoldKeyPill(
    label: String,
    keyName: String,
    rustCore: RustCore,
    inputChannel: InputChannel,
    modifier: Modifier = Modifier,
    height: Dp = 42.dp,
) {
    var pressed by remember { mutableStateOf(false) }
    val currentChannel by rememberUpdatedState(inputChannel)
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "holdKeyScale",
    )
    val bg by animateColorAsState(
        targetValue = if (pressed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
        label = "holdKeyBg",
    )
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = bg,
        modifier = modifier
            .height(height)
            .graphicsLayer(scaleX = scale, scaleY = scale)
            .clip(RoundedCornerShape(8.dp))
            .pointerInput(keyName, rustCore) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    currentChannel.send(rustCore.encodeKeyAction(keyName, "down"))
                    waitForUpOrCancellation()
                    pressed = false
                    currentChannel.send(rustCore.encodeKeyAction(keyName, "up"))
                }
            },
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (pressed) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun TouchpadSurface(
    rustCore: RustCore,
    inputChannel: InputChannel,
    label: String,
    modifier: Modifier = Modifier,
) {
    val currentChannel by rememberUpdatedState(inputChannel)
    val settings by rememberUpdatedState(LocalAppSettings.current)
    val haptic = LocalHapticFeedback.current
    FrostedGlassSurface(
        shape = MaterialTheme.shapes.large,
        alpha = 0.65f,
        modifier = modifier.pointerInput(rustCore) {
            awaitEachGesture {
                val firstDown = awaitFirstDown(requireUnconsumed = false)
                val startTime = System.currentTimeMillis()
                var maxPointers = 1
                var moved = false
                var scrollAcc = 0f
                var lastY2 = firstDown.position.y

                while (true) {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.filter { it.pressed }
                    if (pressed.isEmpty()) break
                    maxPointers = maxOf(maxPointers, pressed.size)

                    if (pressed.size == 1 && maxPointers == 1) {
                        val c = pressed[0]
                        val delta = c.position - c.previousPosition
                        if (abs(delta.x) > 0.25f || abs(delta.y) > 0.25f) {
                            moved = true
                            val payload = rustCore.processTouchDelta(delta.x, delta.y)
                            if (payload.isNotEmpty()) currentChannel.send(payload)
                        }
                        c.consume()
                    } else if (pressed.size >= 2) {
                        val avgY = (pressed[0].position.y + pressed[1].position.y) / 2f
                        val dy = avgY - lastY2
                        lastY2 = avgY
                        if (abs(dy) > 2f) moved = true
                        scrollAcc += dy
                        if (abs(scrollAcc) >= 22f) {
                            val rawStep = if (scrollAcc > 0) 1 else -1
                            val step = if (settings.naturalScroll) -rawStep else rawStep
                            scrollAcc = 0f
                            currentChannel.send(rustCore.encodeScroll(step, 0))
                        }
                        pressed.forEach { it.consume() }
                    }
                }

                val elapsed = System.currentTimeMillis() - startTime
                if (!moved && elapsed < 300) {
                    if (settings.hapticFeedback) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    val btn = if (maxPointers >= 2) "right" else "left"
                    currentChannel.send(rustCore.encodeMouse(btn, "click"))
                }
            }
        },
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(16.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private fun resolveActionIcon(action: QuickAction): ImageVector = when (action.id.lowercase()) {
    "lock" -> Icons.Rounded.Lock
    "suspend", "sleep" -> Icons.Rounded.DarkMode
    "reboot", "restart" -> Icons.Rounded.RestartAlt
    "poweroff", "shutdown" -> Icons.Rounded.PowerSettingsNew
    "sys_stats", "stats" -> Icons.Rounded.Speed
    else -> when (action.icon.lowercase()) {
        "lock" -> Icons.Rounded.Lock
        "suspend", "sleep" -> Icons.Rounded.DarkMode
        "reboot", "restart" -> Icons.Rounded.RestartAlt
        "poweroff", "shutdown" -> Icons.Rounded.PowerSettingsNew
        "stats", "status" -> Icons.Rounded.Speed
        "wifi" -> Icons.Rounded.Wifi
        "audio", "volume" -> Icons.AutoMirrored.Rounded.VolumeUp
        "display", "screen" -> Icons.Rounded.Monitor
        "folder", "files" -> Icons.Rounded.Folder
        "play" -> Icons.Rounded.PlayArrow
        "refresh" -> Icons.Rounded.Refresh
        else -> Icons.Rounded.Terminal
    }
}

@Composable
private fun actionIconColors(action: QuickAction): Pair<Color, Color> = when (action.id.lowercase()) {
    "poweroff", "shutdown" -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    "reboot", "restart" -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
    "suspend", "sleep" -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    else -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
}

@Composable
private fun CommandsTab(api: ApiClient, actions: List<QuickAction>, onReload: () -> Unit) {
    val scope = rememberCoroutineScope()
    var outputText by remember { mutableStateOf("Выберите ярлык или введите команду внизу...") }
    var customCmd by remember { mutableStateOf("") }
    var customSudo by remember { mutableStateOf(false) }

    var sudoAction by remember { mutableStateOf<QuickAction?>(null) }
    var sudoCustomCmd by remember { mutableStateOf<String?>(null) }
    var sudoPassword by remember { mutableStateOf("") }

    var showCreateDialog by remember { mutableStateOf(false) }
    var deleteCandidate by remember { mutableStateOf<QuickAction?>(null) }

    fun executeAction(action: QuickAction, pwd: String? = null) {
        outputText = "Выполнение «${action.name}»..."
        scope.launch {
            api.runAction(action.id, pwd).onSuccess { res ->
                if (res.optBoolean("needs_sudo_password", false)) {
                    sudoAction = action
                } else {
                    val ok = res.optBoolean("ok", false)
                    val out = res.optString("output", "")
                    outputText = "${if (ok) "[OK]" else "[ERR]"} ${action.name}\n$out"
                }
            }.onFailure { outputText = "Соединение закрыто (${it.message})" }
        }
    }

    fun executeCustom(cmd: String, asSudo: Boolean, pwd: String? = null) {
        val trimmed = cmd.trim()
        if (trimmed.isEmpty()) return
        outputText = "$ ${if (asSudo) "sudo " else ""}$trimmed\nВыполнение..."
        scope.launch {
            api.execCustomCommand(trimmed, asSudo, pwd).onSuccess { res ->
                if (res.optBoolean("needs_sudo_password", false)) {
                    sudoCustomCmd = trimmed
                } else {
                    val ok = res.optBoolean("ok", false)
                    val out = res.optString("output", "")
                    outputText = "$ ${if (asSudo) "sudo " else ""}$trimmed\n${if (ok) "" else "[ERR]\n"}$out"
                }
            }.onFailure { outputText = "Ошибка: ${it.message}" }
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Команды", style = MaterialTheme.typography.titleLarge, maxLines = 1)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(
                    onClick = { showCreateDialog = true },
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.height(38.dp),
                ) {
                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Ярлык", maxLines = 1, softWrap = false)
                }
                FilledTonalIconButton(onClick = onReload, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Rounded.Refresh, "Обновить")
                }
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1.0f),
        ) {
            items(actions, key = { it.id }) { act ->
                val iconVec = resolveActionIcon(act)
                val (badgeBg, badgeFg) = actionIconColors(act)
                FrostedGlassSurface(
                    shape = MaterialTheme.shapes.large,
                    alpha = if (act.requiresSudo) 0.78f else 0.68f,
                    modifier = Modifier
                        .height(94.dp)
                        .clip(MaterialTheme.shapes.large)
                        .pointerInput(act) {
                            detectTapGestures(
                                onTap = { executeAction(act) },
                                onLongPress = { deleteCandidate = act },
                            )
                        },
                ) {
                    Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = badgeBg,
                                modifier = Modifier.size(38.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(iconVec, contentDescription = null, tint = badgeFg, modifier = Modifier.size(21.dp))
                                }
                            }
                            if (act.requiresSudo) {
                                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.errorContainer) {
                                    Text(
                                        "SUDO",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                        Text(act.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        FrostedGlassSurface(
            shape = MaterialTheme.shapes.large,
            alpha = 0.82f,
            modifier = Modifier.fillMaxWidth().weight(1.0f),
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Консоль", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FilterChip(
                        selected = customSudo,
                        onClick = { customSudo = !customSudo },
                        label = { Text("sudo", fontSize = 11.sp, maxLines = 1, softWrap = false) },
                        modifier = Modifier.height(28.dp),
                    )
                }

                Text(
                    outputText,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = customCmd,
                        onValueChange = { customCmd = it },
                        placeholder = { Text("$ bash-команда...", fontSize = 13.sp, maxLines = 1) },
                        singleLine = true,
                        shape = CircleShape,
                        modifier = Modifier.weight(1f),
                    )
                    FilledIconButton(
                        onClick = {
                            val toRun = customCmd
                            customCmd = ""
                            executeCustom(toRun, customSudo)
                        },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, "Выполнить")
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateShortcutDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { name, cmd, icon, reqSudo ->
                showCreateDialog = false
                scope.launch {
                    api.createAction(name, cmd, icon, reqSudo).onSuccess {
                        onReload()
                        outputText = "[OK] Ярлык «$name» создан."
                    }.onFailure {
                        outputText = "[ERR] Не удалось создать ярлык: ${it.message}"
                    }
                }
            },
        )
    }

    deleteCandidate?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text("Удалить ярлык?") },
            text = { Text("Удалить «${target.name}» из списка быстрых команд?") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        val id = target.id
                        deleteCandidate = null
                        scope.launch { api.deleteAction(id).onSuccess { onReload() } }
                    },
                ) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { deleteCandidate = null }) { Text("Отмена") } },
        )
    }

    if (sudoAction != null || sudoCustomCmd != null) {
        val label = sudoAction?.name ?: sudoCustomCmd.orEmpty()
        AlertDialog(
            onDismissRequest = { sudoPassword = ""; sudoAction = null; sudoCustomCmd = null },
            title = { Text("Подтверждение Sudo") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Введите пароль sudo для «$label». Пароль не сохраняется.")
                    OutlinedTextField(
                        value = sudoPassword,
                        onValueChange = { sudoPassword = it },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        label = { Text("Пароль sudo") },
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val p = sudoPassword
                    val act = sudoAction
                    val cmd = sudoCustomCmd
                    sudoPassword = ""
                    sudoAction = null
                    sudoCustomCmd = null
                    if (act != null) executeAction(act, p)
                    else if (cmd != null) executeCustom(cmd, true, p)
                }) { Text("Выполнить") }
            },
            dismissButton = {
                TextButton(onClick = { sudoPassword = ""; sudoAction = null; sudoCustomCmd = null }) { Text("Отмена") }
            },
        )
    }
}

@Composable
private fun CreateShortcutDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, command: String, icon: String, requiresSudo: Boolean) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var command by remember { mutableStateOf("") }
    var selectedIcon by remember { mutableStateOf("terminal") }
    var requiresSudo by remember { mutableStateOf(false) }

    val iconChoices = listOf(
        "terminal" to Icons.Rounded.Terminal,
        "play" to Icons.Rounded.PlayArrow,
        "refresh" to Icons.Rounded.Refresh,
        "wifi" to Icons.Rounded.Wifi,
        "audio" to Icons.AutoMirrored.Rounded.VolumeUp,
        "display" to Icons.Rounded.Monitor,
        "folder" to Icons.Rounded.Folder,
        "stats" to Icons.Rounded.Speed,
        "lock" to Icons.Rounded.Lock,
        "poweroff" to Icons.Rounded.PowerSettingsNew,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Новый ярлык команды") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Название") }, placeholder = { Text("Например: Reload Hyprland") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = command, onValueChange = { command = it }, label = { Text("Bash-команда") }, placeholder = { Text("hyprctl reload") }, maxLines = 3, modifier = Modifier.fillMaxWidth())
                Text("Иконка", style = MaterialTheme.typography.labelLarge)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    iconChoices.chunked(5).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            row.forEach { (key, vec) ->
                                val active = selectedIcon == key
                                Surface(
                                    onClick = { selectedIcon = key },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.weight(1f).height(42.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(vec, contentDescription = key, tint = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { requiresSudo = !requiresSudo }) {
                    Checkbox(checked = requiresSudo, onCheckedChange = { requiresSudo = it })
                    Text("Выполнять от root (sudo)", style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            Button(enabled = name.isNotBlank() && command.isNotBlank(), onClick = { onCreate(name.trim(), command.trim(), selectedIcon, requiresSudo) }) { Text("Создать") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

private fun Color.toHexRgb(): String = String.format("#%06X", 0xFFFFFF and this.toArgb())

private class OfflineTerminalBridge(
    private val api: ApiClient,
    private val webView: WebView,
) {
    @Volatile
    private var ws: WebSocket? = null

    private fun openPty(cols: Int, rows: Int) {
        ws?.close(1000, "reconnect")
        ws = api.openWebSocket("/ws/terminal?cols=$cols&rows=$rows", object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val b64 = Base64.encodeToString(text.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                webView.post {
                    webView.evaluateJavascript("window.onPtyBase64('$b64');", null)
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val msg = (t.message ?: "разрыв соединения").replace("'", "")
                webView.post {
                    webView.evaluateJavascript("window.onPtyStatus('Ошибка: $msg');", null)
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                webView.post {
                    webView.evaluateJavascript("window.onPtyStatus('Сессия завершена. Нажмите ↻');", null)
                }
            }
        })
    }

    @JavascriptInterface
    fun onReady(cols: Int, rows: Int) {
        openPty(cols, rows)
    }

    @JavascriptInterface
    fun onReconnect(cols: Int, rows: Int) {
        openPty(cols, rows)
    }

    @JavascriptInterface
    fun onInput(data: String) {
        val esc = org.json.JSONObject.quote(data)
        ws?.send("""{"type":"input","data":$esc}""")
    }

    @JavascriptInterface
    fun onResize(cols: Int, rows: Int) {
        ws?.send("""{"type":"resize","cols":$cols,"rows":$rows}""")
    }

    fun close() {
        ws?.close(1000, "dispose")
        ws = null
    }
}

@Composable
private fun TerminalAndLogsTab(api: ApiClient) {
    var mode by remember { mutableStateOf("pty") }
    var logFilter by remember { mutableStateOf("system") }
    val logLines = remember { mutableStateListOf<String>() }

    val appSettings = LocalAppSettings.current
    val bgHex = MaterialTheme.colorScheme.surfaceContainerLowest.toHexRgb()
    val surfaceHex = MaterialTheme.colorScheme.surfaceContainerHigh.toHexRgb()
    val fgHex = MaterialTheme.colorScheme.onSurface.toHexRgb()
    val accentHex = MaterialTheme.colorScheme.primary.toHexRgb()

    DisposableEffect(api, mode, logFilter) {
        if (mode != "logs") return@DisposableEffect onDispose {}
        logLines.clear()
        val query = when (logFilter) {
            "errors" -> "/ws/logs?scope=system&priority=3"
            "kernel" -> "/ws/logs?kernel=1"
            "user" -> "/ws/logs?scope=user"
            else -> "/ws/logs?scope=system"
        }
        val ws = api.openWebSocket(query, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                logLines.add(text)
                if (logLines.size > 400) logLines.removeRange(0, 100)
            }
        })
        onDispose { ws.close(1000, "dispose") }
    }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(selected = mode == "pty", onClick = { mode = "pty" }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Терминал", maxLines = 1, softWrap = false) }
            SegmentedButton(selected = mode == "logs", onClick = { mode = "logs" }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Системные логи", maxLines = 1, softWrap = false) }
        }

        if (mode == "pty") {
            var bridgeHolder by remember { mutableStateOf<OfflineTerminalBridge?>(null) }
            DisposableEffect(Unit) {
                onDispose {
                    bridgeHolder?.close()
                    bridgeHolder = null
                }
            }
            Card(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxSize()) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            setBackgroundColor(android.graphics.Color.parseColor(bgHex))
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            webViewClient = WebViewClient()
                            val bridge = OfflineTerminalBridge(api, this)
                            bridgeHolder = bridge
                            addJavascriptInterface(bridge, "AndroidTerm")
                            val url = Uri.parse("file:///android_asset/terminal/index.html")
                                .buildUpon()
                                .appendQueryParameter("bg", bgHex)
                                .appendQueryParameter("surface", surfaceHex)
                                .appendQueryParameter("fg", fgHex)
                                .appendQueryParameter("accent", accentHex)
                                .appendQueryParameter("fontSize", appSettings.terminalFontSize.toString())
                                .build()
                                .toString()
                            loadUrl(url)
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            ) {
                listOf(
                    "system" to "Система",
                    "errors" to "Ошибки",
                    "kernel" to "Ядро",
                    "user" to "Юзер",
                ).forEach { (id, label) ->
                    FilterChip(
                        selected = logFilter == id,
                        onClick = { logFilter = id },
                        label = { Text(label, maxLines = 1, softWrap = false) },
                    )
                }
            }
            FrostedGlassSurface(
                shape = MaterialTheme.shapes.large,
                alpha = 0.82f,
                modifier = Modifier.fillMaxSize(),
            ) {
                if (logLines.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Загрузка логов...", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize().padding(10.dp)) {
                        items(logLines) { line ->
                            Text(line, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        }
    }
}

private fun resolveDisplayName(context: Context, uri: Uri): String? {
    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (idx >= 0 && cursor.moveToFirst()) return cursor.getString(idx)
    }
    return uri.lastPathSegment
}

@Composable
private fun AppsLauncherScreen(
    api: ApiClient,
    isLan: Boolean,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var snapshot by remember { mutableStateOf(AppsSnapshot()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }

    // In-memory PNG icon cache (only fetched over LAN to save WAN traffic)
    val iconCache = remember(api) { mutableStateMapOf<String, Bitmap?>() }

    fun refresh() {
        scope.launch {
            loading = true
            api.getApps().onSuccess { snapshot = it }
            loading = false
        }
    }

    LaunchedEffect(api) { refresh() }

    val filteredInstalled = remember(snapshot.installed, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) snapshot.installed
        else snapshot.installed.filter { it.name.lowercase().contains(q) || it.id.lowercase().contains(q) }
    }

    val appsHaze = remember { HazeState() }
    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (loading && snapshot.installed.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 142.dp, bottom = 20.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .hazeSource(appsHaze),
                ) {
                    // Category 1: Running Applications with Close button
                    if (snapshot.running.isNotEmpty()) {
                        item(key = "hdr_running") {
                            Text(
                                "Запущенные (${snapshot.running.size})",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
                            )
                        }
                        items(snapshot.running, key = { "run_${it.address}_${it.pid}" }) { runApp ->
                            FrostedGlassSurface(shape = MaterialTheme.shapes.medium, alpha = 0.80f, modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AppIconThumb(api, runApp.icon, isLan, iconCache)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(runApp.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            runApp.title,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (runApp.workspace.isNotBlank()) {
                                        StatusPill("WS ${runApp.workspace}")
                                    }
                                    FilledTonalIconButton(
                                        onClick = {
                                            scope.launch {
                                                api.closeApp(runApp.address, runApp.pid)
                                                    .onSuccess { msg ->
                                                        snackbarHostState.showSnackbar(msg)
                                                        delay(350)
                                                        refresh()
                                                    }
                                            }
                                        },
                                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                                            containerColor = MaterialTheme.colorScheme.errorContainer,
                                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                        ),
                                        modifier = Modifier.size(36.dp),
                                    ) {
                                        Icon(Icons.Rounded.Close, "Закрыть", modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }

                    // Category 2: All Installed Applications
                    item(key = "hdr_installed") {
                        Text(
                            "Все приложения (${filteredInstalled.size})",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                        )
                    }
                    items(filteredInstalled, key = { "inst_${it.id}" }) { app ->
                        FrostedGlassSurface(
                            shape = MaterialTheme.shapes.medium,
                            alpha = 0.68f,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .clickable {
                                    scope.launch {
                                        api.launchApp(app.id).onSuccess { msg ->
                                            snackbarHostState.showSnackbar(msg)
                                            delay(600)
                                            refresh()
                                        }
                                    }
                                },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                AppIconThumb(api, app.icon, isLan, iconCache)
                                Text(
                                    app.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            Icons.Rounded.PlayArrow,
                                            contentDescription = "Запустить",
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            FrostedGlassSurface(
                shape = RoundedCornerShape(24.dp),
                alpha = 0.78f,
                hazeOverride = appsHaze,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalIconButton(onClick = onBack, modifier = Modifier.size(38.dp)) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Назад")
                            }
                            Column {
                                Text("Приложения", style = MaterialTheme.typography.titleLarge)
                                Text(
                                    if (isLan) "Иконки загружаются по LAN" else "WAN режим (без иконок)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        FilledTonalIconButton(onClick = { refresh() }, modifier = Modifier.size(38.dp)) {
                            Icon(Icons.Rounded.Refresh, "Обновить")
                        }
                    }
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Поиск приложений...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, null) },
                        singleLine = true,
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun AppIconThumb(
    api: ApiClient,
    iconName: String,
    isLan: Boolean,
    cache: MutableMap<String, Bitmap?>,
) {
    LaunchedEffect(iconName, isLan) {
        if (isLan && iconName.isNotBlank() && !cache.containsKey(iconName)) {
            cache[iconName] = null
            val bytes = api.fetchAppIcon(iconName)
            if (bytes != null) {
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp != null) cache[iconName] = bmp
            }
        }
    }

    val bmp = cache[iconName]
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.size(40.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(30.dp),
                )
            } else {
                Icon(
                    Icons.Rounded.Apps,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}
