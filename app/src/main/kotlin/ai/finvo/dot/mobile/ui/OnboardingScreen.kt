package ai.finvo.dot.mobile.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import ai.finvo.dot.mobile.core.DotPairingParser
import ai.finvo.dot.mobile.core.DotRouteKind
import ai.finvo.dot.mobile.core.DotStoreViewModel
import ai.finvo.dot.mobile.system.DotDiscoveredComputer
import kotlinx.coroutines.launch

private const val CREATIVE_MODE_INSTALL_PROMPT =
    "请通过插件管理器，从 npm 官方源安装并启用 @oxmumu3/dsh-project-companion@latest。完成后请核对版本和启用状态，再带我打开左侧「DSH Dot」。"
private const val PACKAGE_SPECIFIER = "@oxmumu3/dsh-project-companion@latest"

private enum class StepOneMode {
    NEED_INSTALL,
    READY_TO_PAIR
}

@Composable
fun OnboardingScreen(
    store: DotStoreViewModel,
    palette: DotPalette,
    modifier: Modifier = Modifier
) {
    val uiState by store.uiState.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var showQrScanner by remember { mutableStateOf(false) }
    var stepOneMode by remember {
        mutableStateOf(
            if (uiState.discoveredComputers.isEmpty()) StepOneMode.NEED_INSTALL else StepOneMode.READY_TO_PAIR
        )
    }
    var hasUserChosenMode by remember { mutableStateOf(false) }
    var hasCopiedPrompt by remember { mutableStateOf(false) }
    var showPromptPreview by remember { mutableStateOf(false) }
    var copiedPackage by remember { mutableStateOf(false) }
    var showPinForm by remember { mutableStateOf(true) }
    var showPrepDisclosure by remember { mutableStateOf(false) }
    var showManualUrlField by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var manualUrl by remember { mutableStateOf("") }
    var selectedComputer by remember { mutableStateOf<DotDiscoveredComputer?>(null) }

    LaunchedEffect(uiState.discoveredComputers.isEmpty()) {
        if (!hasUserChosenMode) {
            stepOneMode = if (uiState.discoveredComputers.isEmpty()) {
                StepOneMode.NEED_INSTALL
            } else {
                StepOneMode.READY_TO_PAIR
            }
        }
    }

    var morningTime by remember { mutableStateOf(uiState.snapshot.rhythm.morningTime.ifBlank { "08:30" }) }
    var interruptLevel by remember {
        val raw = uiState.snapshot.rhythm.interruptLevel?.takeIf { it.isNotBlank() } ?: "only_decision"
        mutableStateOf(if (raw == "decision_only") "only_decision" else raw)
    }
    var enableCalendarToggle by remember { mutableStateOf(false) }
    var enableNotifToggle by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var enableLiveGuardToggle by remember { mutableStateOf(false) }

    val calendarPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result[Manifest.permission.READ_CALENDAR] == true
        enableCalendarToggle = granted
        if (granted) {
            scope.launch { store.authorizeAndSyncCalendar() }
        }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        enableNotifToggle = granted
    }

    val activeComputer = selectedComputer ?: uiState.discoveredComputers.firstOrNull()
    val isRemote = uiState.discoveredComputers.isEmpty() && manualUrl.isNotBlank()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            OnboardingStepHeader(
                step = uiState.onboardingStep,
                palette = palette,
                onSelectStep = { target ->
                    if (target < uiState.onboardingStep) {
                        store.setOnboardingStep(target)
                    }
                }
            )

            when (uiState.onboardingStep) {
                1 -> StepOneConnect(
                    palette = palette,
                    mode = stepOneMode,
                    onModeChange = { next ->
                        hasUserChosenMode = true
                        stepOneMode = next
                    },
                    hasCopiedPrompt = hasCopiedPrompt,
                    onCopyPrompt = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("dot-install-prompt", CREATIVE_MODE_INSTALL_PROMPT))
                        hasCopiedPrompt = true
                    },
                    onSharePrompt = {
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, CREATIVE_MODE_INSTALL_PROMPT)
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "转发安装口令到电脑"))
                    },
                    showPromptPreview = showPromptPreview,
                    onTogglePromptPreview = { showPromptPreview = !showPromptPreview },
                    copiedPackage = copiedPackage,
                    onCopyPackage = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("dot-package", PACKAGE_SPECIFIER))
                        copiedPackage = true
                    },
                    discovered = uiState.discoveredComputers,
                    activeComputer = activeComputer,
                    onSelectComputer = { selectedComputer = it },
                    showPinForm = showPinForm,
                    onTogglePinForm = { showPinForm = it },
                    pinInput = pinInput,
                    onPinChange = { raw ->
                        pinInput = raw.filter { it.isDigit() }.take(6)
                    },
                    showManualUrlField = showManualUrlField,
                    onToggleManualUrl = { showManualUrlField = !showManualUrlField },
                    manualUrl = manualUrl,
                    onManualUrlChange = { manualUrl = it },
                    showPrepDisclosure = showPrepDisclosure,
                    onTogglePrep = { showPrepDisclosure = !showPrepDisclosure },
                    statusHint = uiState.statusHint,
                    pinFeedback = uiState.pinPromptFeedback,
                    isBusy = uiState.isBusy,
                    isRemote = isRemote,
                    onOpenQr = { showQrScanner = true },
                    onPair = {
                        scope.launch {
                            val explicit = buildList {
                                val trimmedManual = manualUrl.trim()
                                if (trimmedManual.isNotEmpty()) add(trimmedManual)
                                activeComputer?.baseUrl?.let { add(it) }
                            }
                            val ok = store.pairWithComputer(pin = pinInput, explicitUrls = explicit)
                            if (ok) {
                                store.setOnboardingStep(2)
                            }
                        }
                    },
                    onTriggerMacPin = { url ->
                        scope.launch { store.triggerPinPromptOnMac(url) }
                    },
                    onEnterSolo = { store.enterSoloMode() }
                )

                2 -> StepTwoBoundaries(
                    deviceName = uiState.savedConnection?.deviceName ?: "电脑端",
                    isSolo = uiState.routeKind == DotRouteKind.SOLO,
                    morningTime = morningTime,
                    onMorningTimeChange = { morningTime = it },
                    interruptLevel = interruptLevel,
                    onInterruptLevelChange = { interruptLevel = it },
                    enableCalendar = enableCalendarToggle,
                    onToggleCalendar = { want ->
                        if (want) {
                            val readOk = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
                                PackageManager.PERMISSION_GRANTED
                            val writeOk = ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) ==
                                PackageManager.PERMISSION_GRANTED
                            if (readOk && writeOk) {
                                enableCalendarToggle = true
                            } else {
                                calendarPermissionLauncher.launch(
                                    arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
                                )
                            }
                        } else {
                            enableCalendarToggle = false
                        }
                    },
                    enableNotif = enableNotifToggle,
                    onToggleNotif = { want ->
                        if (want && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                enableNotifToggle = true
                            } else {
                                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        } else {
                            enableNotifToggle = want
                        }
                    },
                    enableLiveGuard = enableLiveGuardToggle,
                    onToggleLiveGuard = { enableLiveGuardToggle = it },
                    palette = palette,
                    onConfirm = {
                        scope.launch {
                            if (enableCalendarToggle) {
                                store.authorizeAndSyncCalendar()
                            }
                            store.setLiveGuardEnabled(enableLiveGuardToggle)
                            store.updateRhythmPatch(
                                mapOf(
                                    "morningTime" to morningTime,
                                    "interruptLevel" to interruptLevel
                                )
                            )
                            store.setOnboardingStep(3)
                        }
                    },
                    onSkipAll = {
                        scope.launch {
                            store.setLiveGuardEnabled(false)
                            store.updateRhythmPatch(
                                mapOf(
                                    "morningTime" to morningTime,
                                    "interruptLevel" to "quiet_all"
                                )
                            )
                            store.setOnboardingStep(3)
                        }
                    }
                )

                else -> StepThreeFirstAha(
                    store = store,
                    palette = palette,
                    grantedCount = listOf(enableCalendarToggle, enableNotifToggle, enableLiveGuardToggle).count { it },
                    onFinish = { store.finishOnboarding() },
                    onFinishWithCommand = { cmd ->
                        store.finishOnboarding()
                        store.submitCommand(rawText = cmd)
                    }
                )
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    if (showQrScanner) {
        QRScannerSheet(
            palette = palette,
            onScanned = { raw ->
                showQrScanner = false
                val payload = DotPairingParser.parse(raw)
                if (payload == null) {
                    store.showStatusHint("二维码不是 DSH Dot 配对码，请改输 6 位数字码")
                    showPinForm = true
                    return@QRScannerSheet
                }
                val parsedPin = payload.pin.orEmpty()
                val urls = listOfNotNull(payload.lanUrl, payload.remoteUrl)
                pinInput = parsedPin
                manualUrl = urls.firstOrNull().orEmpty()
                if (parsedPin.length == 6 && urls.isNotEmpty()) {
                    scope.launch {
                        val ok = store.pairWithComputer(pin = parsedPin, explicitUrls = urls)
                        if (ok) {
                            store.setOnboardingStep(2)
                        }
                    }
                } else {
                    showPinForm = true
                }
            },
            onDismiss = { showQrScanner = false },
            onSwitchToPin = { showPinForm = true }
        )
    }
}

@Composable
private fun OnboardingStepHeader(
    step: Int,
    palette: DotPalette,
    onSelectStep: (Int) -> Unit
) {
    val steps = listOf(1 to "联电脑", 2 to "定分寸", 3 to "初见")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        steps.forEachIndexed { idx, (num, label) ->
            val current = step == num
            val done = step > num
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = done) { onSelectStep(num) }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                if (current) {
                    DotPulseIndicator(state = "ai-inline", size = 5.5.dp, palette = palette)
                } else if (done) {
                    DotPulseIndicator(state = "done", size = 5.5.dp, palette = palette)
                }
                Text(
                    text = "$num $label",
                    style = dotBodyStyle(
                        size = 12.sp,
                        color = when {
                            current -> palette.inkPrimary
                            done -> palette.inkSecondary
                            else -> palette.inkTertiary
                        },
                        weight = if (current) FontWeight.SemiBold else FontWeight.Normal
                    )
                )
            }
            if (idx < steps.lastIndex) {
                Text("·", style = dotBodyStyle(size = 12.sp, color = palette.inkTertiary))
            }
        }
    }
}

@Composable
private fun StepOneConnect(
    palette: DotPalette,
    mode: StepOneMode,
    onModeChange: (StepOneMode) -> Unit,
    hasCopiedPrompt: Boolean,
    onCopyPrompt: () -> Unit,
    onSharePrompt: () -> Unit,
    showPromptPreview: Boolean,
    onTogglePromptPreview: () -> Unit,
    copiedPackage: Boolean,
    onCopyPackage: () -> Unit,
    discovered: List<DotDiscoveredComputer>,
    activeComputer: DotDiscoveredComputer?,
    onSelectComputer: (DotDiscoveredComputer) -> Unit,
    showPinForm: Boolean,
    onTogglePinForm: (Boolean) -> Unit,
    pinInput: String,
    onPinChange: (String) -> Unit,
    showManualUrlField: Boolean,
    onToggleManualUrl: () -> Unit,
    manualUrl: String,
    onManualUrlChange: (String) -> Unit,
    showPrepDisclosure: Boolean,
    onTogglePrep: () -> Unit,
    statusHint: String?,
    pinFeedback: String?,
    isBusy: Boolean,
    isRemote: Boolean,
    onOpenQr: () -> Unit,
    onPair: () -> Unit,
    onTriggerMacPin: (String) -> Unit,
    onEnterSolo: () -> Unit
) {
    if (mode == StepOneMode.NEED_INSTALL) {
        DotEditorialGreeting(
            leadMuted = "初次见面，我是 Dot。",
            mainLine = "先在电脑装插件，再扫一下连上。",
            palette = palette
        )
    } else {
        DotEditorialGreeting(
            leadMuted = "手机上点点就好，",
            mainLine = "先把电脑那头连上。",
            palette = palette
        )
    }

    // Smart branch pills: `电脑还没装` | `已装好 · 去连`
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            onClick = { onModeChange(StepOneMode.NEED_INSTALL) },
            shape = CircleShape,
            color = if (mode == StepOneMode.NEED_INSTALL) palette.capsuleBg else Color.Transparent,
            border = BorderStroke(1.dp, if (mode == StepOneMode.NEED_INSTALL) palette.capsuleBg else palette.borderStrong)
        ) {
            Text(
                text = "电脑还没装",
                style = dotBodyStyle(
                    size = 12.sp,
                    color = if (mode == StepOneMode.NEED_INSTALL) palette.capsuleText else palette.inkSecondary,
                    weight = if (mode == StepOneMode.NEED_INSTALL) FontWeight.Medium else FontWeight.Normal
                ),
                modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.5.dp)
            )
        }

        Surface(
            onClick = { onModeChange(StepOneMode.READY_TO_PAIR) },
            shape = CircleShape,
            color = if (mode == StepOneMode.READY_TO_PAIR) palette.capsuleBg else Color.Transparent,
            border = BorderStroke(1.dp, if (mode == StepOneMode.READY_TO_PAIR) palette.capsuleBg else palette.borderStrong)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (discovered.isNotEmpty()) {
                    DotPulseIndicator(state = "done", size = 5.5.dp, palette = palette)
                }
                Text(
                    text = "已装好 · 去连",
                    style = dotBodyStyle(
                        size = 12.sp,
                        color = if (mode == StepOneMode.READY_TO_PAIR) palette.capsuleText else palette.inkSecondary,
                        weight = if (mode == StepOneMode.READY_TO_PAIR) FontWeight.Medium else FontWeight.Normal
                    )
                )
            }
        }
    }

    if (mode == StepOneMode.NEED_INSTALL) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .dotPrimarySurfaceCard(palette)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Step 1/2: Install via DeepSeek Harness Creative Mode
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier.size(20.dp).background(palette.capsuleBg, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("1", style = dotBodyStyle(size = 11.sp, color = palette.capsuleText, weight = FontWeight.Bold))
                    }
                    Text(
                        text = "在电脑「创造模式」发一句安装口令",
                        style = dotBodyStyle(size = 14.5.sp, color = palette.inkPrimary, weight = FontWeight.SemiBold)
                    )
                }

                Text(
                    text = "在 DeepSeek Harness 新建会话，顶部切到「创造模式」，粘贴发送并点「允许」。",
                    style = dotBodyStyle(size = 13.sp, color = palette.inkSecondary, lineHeight = 19.sp)
                )

                InstallPromptSchematic(palette = palette)

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (hasCopiedPrompt) {
                        Surface(
                            onClick = onCopyPrompt,
                            shape = CircleShape,
                            color = palette.statusDone
                        ) {
                            Text(
                                text = "已复制 · 回电脑粘贴",
                                style = dotBodyStyle(size = 12.5.sp, color = Color.White, weight = FontWeight.Medium),
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    } else {
                        DotPrimaryCapsule(
                            title = "复制安装口令",
                            palette = palette,
                            onClick = onCopyPrompt
                        )
                    }

                    DotSecondaryCapsule(
                        title = "转发给电脑",
                        palette = palette,
                        onClick = onSharePrompt
                    )

                    Spacer(Modifier.weight(1f))

                    DotLinkButton(
                        title = if (showPromptPreview) "收起口令" else "查看口令",
                        palette = palette,
                        color = palette.inkTertiary,
                        onClick = onTogglePromptPreview
                    )
                }

                AnimatedVisibility(visible = showPromptPreview) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.canvas)
                            .border(BorderStroke(1.dp, palette.hairline), RoundedCornerShape(12.dp))
                            .padding(12.dp)
                    ) {
                        Text(
                            text = CREATIVE_MODE_INSTALL_PROMPT,
                            style = dotBodyStyle(size = 12.5.sp, color = palette.inkSecondary, lineHeight = 18.sp)
                        )
                    }
                }
            }

            HorizontalDivider(color = palette.hairline)

            // Step 2/2: Open DSH Dot -> 连手机 -> Scan QR or Enter 6-digit PIN
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .background(if (hasCopiedPrompt) palette.capsuleBg else palette.inkTertiary, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("2", style = dotBodyStyle(size = 11.sp, color = palette.capsuleText, weight = FontWeight.Bold))
                    }
                    Text(
                        text = "装好后，点右上角「连手机」",
                        style = dotBodyStyle(size = 14.5.sp, color = palette.inkPrimary, weight = FontWeight.SemiBold)
                    )
                }

                Text(
                    text = "左侧点进「DSH Dot」，点右上角「连手机」，用手机扫一下即可认主。",
                    style = dotBodyStyle(size = 13.sp, color = palette.inkSecondary, lineHeight = 19.sp)
                )

                PairEntrySchematic(palette = palette)

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (hasCopiedPrompt) {
                        DotPrimaryCapsule(
                            title = "装好了，去扫码",
                            palette = palette,
                            onClick = onOpenQr
                        )
                    } else {
                        DotSecondaryCapsule(
                            title = "装好了，去扫码",
                            palette = palette,
                            onClick = onOpenQr
                        )
                    }

                    DotLinkButton(
                        title = "改输 6 位码",
                        palette = palette,
                        onClick = {
                            onModeChange(StepOneMode.READY_TO_PAIR)
                            onTogglePinForm(true)
                        }
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onTogglePrep)
                    .padding(vertical = 4.dp)
            ) {
                if (showPrepDisclosure) {
                    DotIconChevronDown(tint = palette.inkTertiary, size = 14.dp)
                } else {
                    DotIconChevronRight(tint = palette.inkTertiary, size = 14.dp)
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "想手动填包名，或还没装 DeepSeek Harness？",
                    style = dotBodyStyle(size = 12.sp, color = palette.inkTertiary, weight = FontWeight.SemiBold)
                )
            }
            HorizontalDivider(color = palette.hairline)
            AnimatedVisibility(visible = showPrepDisclosure) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "也可以在桌面端「插件 → 添加插件」直接填入以下包名安装并启用：",
                        style = dotBodyStyle(size = 12.5.sp, color = palette.inkSecondary, lineHeight = 18.sp)
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.card)
                            .border(BorderStroke(1.dp, palette.hairline), RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = PACKAGE_SPECIFIER,
                            style = dotBodyStyle(size = 12.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        DotLinkButton(
                            title = if (copiedPackage) "已复制包名" else "复制包名",
                            palette = palette,
                            onClick = onCopyPackage
                        )
                    }
                    Text(
                        text = "若电脑上尚未安装 DeepSeek Harness，请先在电脑装好桌面端，再执行上述插件安装口令。",
                        style = dotBodyStyle(size = 12.sp, color = palette.inkTertiary, lineHeight = 17.sp)
                    )
                }
            }
        }
    } else {

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .dotPrimarySurfaceCard(palette)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            DotPulseIndicator(
                state = if (discovered.isNotEmpty()) "done" else "wait",
                size = 6.dp,
                palette = palette
            )
            Text(
                text = if (discovered.isNotEmpty()) "已发现同局域网桌面端" else "跨网 / 局域网直连配对",
                style = dotBodyStyle(
                    size = 12.sp,
                    color = if (discovered.isNotEmpty()) palette.statusDone else palette.inkSecondary,
                    weight = FontWeight.SemiBold
                )
            )
            Spacer(Modifier.weight(1f))
            if (activeComputer != null && !activeComputer.fingerprint.isNullOrBlank()) {
                Text(
                    text = formatFingerprint(activeComputer.fingerprint),
                    style = dotBodyStyle(size = 11.sp, color = palette.inkTertiary)
                )
            }
        }

        Text(
            text = when {
                activeComputer != null -> "在同一 Wi-Fi 下发现 ${activeComputer.displayName}。在电脑点右上角「连手机」，扫码或输入 6 位动态配对码，密钥仅存入本机 Keystore。"
                isRemote -> "已填自定义桌面端地址，配合电脑端显示的 6 位配对码完成加密握手。"
                else -> "在同一 Wi-Fi 可自动发现电脑；跨网络或直连电脑时，可点下方填写桌面端地址，或直接扫码秒绑。"
            },
            style = dotBodyStyle(size = 13.sp, color = palette.inkSecondary, lineHeight = 19.sp)
        )

        if (discovered.isNotEmpty()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                discovered.forEach { computer ->
                    val picked = activeComputer?.id == computer.id
                    Surface(
                        onClick = { onSelectComputer(computer) },
                        shape = CircleShape,
                        color = if (picked) palette.capsuleBg else palette.card,
                        border = BorderStroke(1.dp, if (picked) palette.capsuleBg else palette.borderStrong)
                    ) {
                        Text(
                            text = computer.displayName,
                            style = dotBodyStyle(
                                size = 12.sp,
                                color = if (picked) palette.capsuleText else palette.inkPrimary,
                                weight = FontWeight.Medium
                            ),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = palette.hairline)

        if (showPinForm) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "输入电脑端显示的 6 位配对码",
                    style = dotBodyStyle(size = 13.sp, color = palette.inkPrimary, weight = FontWeight.SemiBold)
                )
                Spacer(Modifier.weight(1f))
                val pingTarget = manualUrl.trim().ifEmpty { activeComputer?.baseUrl.orEmpty() }
                if (pingTarget.isNotEmpty()) {
                    DotLinkButton(
                        title = "电脑端弹出配对码",
                        palette = palette,
                        onClick = { onTriggerMacPin(pingTarget) }
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.canvas)
                    .border(BorderStroke(1.dp, palette.borderStrong), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .semantics { contentDescription = "输入 6 位配对码" },
                contentAlignment = Alignment.Center
            ) {
                BasicTextField(
                    value = pinInput,
                    onValueChange = onPinChange,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    cursorBrush = SolidColor(palette.inkPrimary),
                    textStyle = dotBodyStyle(
                        size = 20.sp,
                        color = palette.inkPrimary,
                        weight = FontWeight.Medium
                    ).copy(letterSpacing = 6.sp, textAlign = TextAlign.Center),
                    modifier = Modifier.fillMaxWidth(),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.Center) {
                            if (pinInput.isEmpty()) {
                                Text(
                                    text = "042910",
                                    style = dotBodyStyle(size = 20.sp, color = palette.inkGhost).copy(letterSpacing = 6.sp)
                                )
                            }
                            inner()
                        }
                    }
                )
            }

            DotLinkButton(
                title = if (showManualUrlField || manualUrl.isNotBlank()) "收起桌面端地址" else "+ 指定局域网或远程电脑地址",
                palette = palette,
                color = palette.inkTertiary,
                onClick = onToggleManualUrl
            )

            AnimatedVisibility(visible = showManualUrlField || manualUrl.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.canvas)
                        .border(BorderStroke(1.dp, palette.hairline), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .semantics { contentDescription = "桌面端连接地址" }
                ) {
                    BasicTextField(
                        value = manualUrl,
                        onValueChange = onManualUrlChange,
                        singleLine = true,
                        cursorBrush = SolidColor(palette.inkPrimary),
                        textStyle = dotBodyStyle(size = 13.sp, color = palette.inkPrimary),
                        modifier = Modifier.fillMaxWidth(),
                        decorationBox = { inner ->
                            if (manualUrl.isEmpty()) {
                                Text(
                                    text = "例如 http://192.168.1.8:58471",
                                    style = dotBodyStyle(size = 12.5.sp, color = palette.inkGhost)
                                )
                            }
                            inner()
                        }
                    )
                }
            }

            if (!pinFeedback.isNullOrBlank()) {
                Text(pinFeedback, style = dotBodyStyle(size = 12.sp, color = palette.inkSecondary))
            }
            if (!statusHint.isNullOrBlank()) {
                Text(statusHint, style = dotBodyStyle(size = 12.sp, color = palette.statusWait))
            }

            val canPair = pinInput.length == 6 && !isBusy
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                DotPrimaryCapsule(
                    title = if (isBusy) "正在连上…" else "核对指纹并连上",
                    enabled = canPair,
                    palette = palette,
                    onClick = onPair
                )
                DotLinkButton(
                    title = "改用扫码秒绑",
                    palette = palette,
                    onClick = onOpenQr
                )
            }
        } else {
            if (!statusHint.isNullOrBlank()) {
                Text(statusHint, style = dotBodyStyle(size = 12.sp, color = palette.statusWait))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                DotPrimaryCapsule(
                    title = "扫电脑二维码连上",
                    palette = palette,
                    onClick = onOpenQr
                )
                DotLinkButton(
                    title = "改输 6 位配对码",
                    palette = palette,
                    onClick = { onTogglePinForm(true) }
                )
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onTogglePrep)
                .padding(vertical = 4.dp)
        ) {
            if (showPrepDisclosure) {
                DotIconChevronDown(tint = palette.inkTertiary, size = 14.dp)
            } else {
                DotIconChevronRight(tint = palette.inkTertiary, size = 14.dp)
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = "电脑左侧还没看到「DSH Dot」？",
                style = dotBodyStyle(size = 12.sp, color = palette.inkTertiary, weight = FontWeight.SemiBold)
            )
        }
        HorizontalDivider(color = palette.hairline)
        AnimatedVisibility(visible = showPrepDisclosure) {
            Text(
                text = "在 macOS / Windows / Linux 打开 DSH Dot 工作台，点击右上角「连手机」即可出现二维码和 6 位动态配对码。",
                style = dotBodyStyle(size = 12.5.sp, color = palette.inkSecondary, lineHeight = 19.sp)
            )
        }
    }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("电脑现在不在手边？", style = dotBodyStyle(size = 12.sp, color = palette.inkTertiary))
        Spacer(Modifier.weight(1f))
        DotLinkButton(title = "先不连电脑，用手机单机开始", palette = palette, onClick = onEnterSolo)
    }
}

@Composable
private fun StepTwoBoundaries(
    deviceName: String,
    isSolo: Boolean,
    morningTime: String,
    onMorningTimeChange: (String) -> Unit,
    interruptLevel: String,
    onInterruptLevelChange: (String) -> Unit,
    enableCalendar: Boolean,
    onToggleCalendar: (Boolean) -> Unit,
    enableNotif: Boolean,
    onToggleNotif: (Boolean) -> Unit,
    enableLiveGuard: Boolean,
    onToggleLiveGuard: (Boolean) -> Unit,
    palette: DotPalette,
    onConfirm: () -> Unit,
    onSkipAll: () -> Unit
) {
    DotEditorialGreeting(
        leadMuted = if (isSolo) "先用手机本地记事，" else "已连上 $deviceName，",
        mainLine = "顺手定下打扰你的分寸。",
        palette = palette
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .dotPrimarySurfaceCard(palette)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DotPulseIndicator(state = "done", size = 6.dp, palette = palette)
            Text("端侧守界", style = dotBodyStyle(size = 12.sp, color = palette.statusDone, weight = FontWeight.SemiBold))
            Spacer(Modifier.weight(1f))
            Text("原始数据不离机", style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary))
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("每天", style = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary))
                DotInlineBlankDropdown(
                    value = morningTime,
                    options = listOf("08:00" to "08:00", "08:30" to "08:30", "09:00" to "09:00", "09:30" to "09:30"),
                    palette = palette,
                    onSelect = onMorningTimeChange
                )
                Text("推一次早报；平时", style = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary))
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                DotInlineBlankDropdown(
                    value = interruptLevel,
                    options = listOf(
                        "only_decision" to "仅需拍板时轻敲通知栏",
                        "quiet_all" to "先别敲我，等我主动点开"
                    ),
                    palette = palette,
                    onSelect = onInterruptLevelChange
                )
                Text("。", style = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary))
            }
        }

        HorizontalDivider(color = palette.hairline)

        BoundaryToggleRow(
            title = "系统日历与待办同步",
            subtitle = "读取手机日程，并把新约定写回本地日历",
            checked = enableCalendar,
            onCheckedChange = onToggleCalendar,
            palette = palette
        )
        HorizontalDivider(color = palette.hairline)

        BoundaryToggleRow(
            title = "通知栏轻量提醒",
            subtitle = "仅在需要你拍板或日程到期时安静提示",
            checked = enableNotif,
            onCheckedChange = onToggleNotif,
            palette = palette
        )
        HorizontalDivider(color = palette.hairline)

        BoundaryToggleRow(
            title = "后台轻量守候（可选）",
            subtitle = "零唤醒锁保活；不开启也支持定时拉取与微信兜底",
            checked = enableLiveGuard,
            onCheckedChange = onToggleLiveGuard,
            palette = palette
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(top = 6.dp)
        ) {
            DotPrimaryCapsule(
                title = "按这个分寸继续",
                palette = palette,
                onClick = onConfirm
            )
            Spacer(Modifier.weight(1f))
            DotLinkButton(
                title = "先全关跳过，以后再开",
                palette = palette,
                color = palette.inkTertiary,
                onClick = onSkipAll
            )
        }
    }
}

@Composable
private fun BoundaryToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    palette: DotPalette
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = dotBodyStyle(size = 13.5.sp, color = palette.inkPrimary, weight = FontWeight.Medium))
            Text(subtitle, style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary, lineHeight = 16.sp))
        }
        DotSwitchControl(
            checked = checked,
            onCheckedChange = onCheckedChange,
            palette = palette
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StepThreeFirstAha(
    store: DotStoreViewModel,
    palette: DotPalette,
    grantedCount: Int,
    onFinish: () -> Unit,
    onFinishWithCommand: (String) -> Unit
) {
    val uiState by store.uiState.collectAsState()
    val snap = uiState.snapshot
    val isSolo = uiState.routeKind == DotRouteKind.SOLO
    val aha = snap.firstAha

    if (isSolo) {
        DotEditorialGreeting(
            leadMuted = "手机端已就绪，",
            mainLine = "随时记下一句，回电脑前再扫码合流。",
            palette = palette
        )
    } else {
        DotInlineStatusGreeting(
            leadMuted = "一切就绪，",
            segments = listOf(
                DotInlineDotsSegment("wait", snap.counts.wait.coerceAtLeast(if (snap.counts.wait > 0) 1 else 0), "${snap.counts.wait} 件等你拍板"),
                DotInlineDotsSegment("run", snap.counts.run.coerceAtLeast(if (snap.counts.run > 0) 1 else 0), "${snap.counts.wait + snap.counts.run} 件在办")
            ),
            emptyMainLine = "已与电脑端建立加密连接。",
            palette = palette
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .dotPrimarySurfaceCard(palette)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DotPulseIndicator(state = if (isSolo) "quiet" else "done", size = 6.dp, palette = palette)
            Text(
                text = if (isSolo) "初见简报 · 单机试跑" else "初见简报 · 已认主",
                style = dotBodyStyle(
                    size = 12.sp,
                    color = if (isSolo) palette.inkTertiary else palette.statusDone,
                    weight = FontWeight.SemiBold
                )
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (isSolo) "本机离线队列就绪" else "${uiState.routeKind.label} · 守界 $grantedCount/3",
                style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary)
            )
        }

        Text(
            text = aha.headline.ifBlank { "已与电脑端汇合" },
            style = dotEditorialTextStyle(size = 19.sp, color = palette.inkPrimary, lineHeight = 27.sp)
        )

        if (aha.subheadline.isNotBlank()) {
            Text(
                text = aha.subheadline,
                style = dotBodyStyle(size = 13.sp, color = palette.inkSecondary, lineHeight = 19.sp)
            )
        }

        if (aha.bullets.isNotEmpty()) {
            HorizontalDivider(color = palette.hairline)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                aha.bullets.forEach { hl ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                        Text("·", style = dotBodyStyle(size = 14.sp, color = palette.proactiveInk, weight = FontWeight.Bold))
                        Text(hl, style = dotBodyStyle(size = 12.5.sp, color = palette.inkSecondary), modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        val firstSuggested = snap.suggestedPrompts.firstOrNull()?.takeIf { it.isNotBlank() }
        if (firstSuggested != null) {
            Surface(
                onClick = { onFinishWithCommand(firstSuggested) },
                shape = RoundedCornerShape(12.dp),
                color = palette.subtleFill,
                border = BorderStroke(1.dp, palette.hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DotPulseIndicator(state = "ai-inline", size = 5.5.dp, palette = palette)
                    Text(
                        text = "顺手试试：$firstSuggested",
                        style = dotBodyStyle(size = 12.5.sp, color = palette.inkPrimary),
                        modifier = Modifier.weight(1f)
                    )
                    DotTrailingChevron(palette = palette)
                }
            }
        }

        if (!isSolo && snap.authorizedWorkspaces.isEmpty()) {
            Text(
                text = "电脑端还没勾选工作区；稍后随时回到电脑端「DSH Dot → 今日」勾几个文件夹即可自动读懂项目。",
                style = dotBodyStyle(size = 12.sp, color = palette.statusWait, lineHeight = 17.sp)
            )
        }

        if (!isSolo && aha.proposals.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DotPulseIndicator(state = "ai-inline", size = 6.dp, palette = palette)
                    Text(
                        text = "我现在就能替你接手的事",
                        style = dotBodyStyle(size = 12.5.sp, color = palette.proactiveInk, weight = FontWeight.SemiBold),
                        modifier = Modifier.weight(1f)
                    )
                    Text("点一下直接安排", style = dotBodyStyle(size = 11.sp, color = palette.inkTertiary))
                }

                aha.proposals.take(3).forEach { prop ->
                    val isAccepted = prop.accepted || prop.id in uiState.acceptedProposalIds
                    val isWorking = prop.id in uiState.acceptingProposalIds
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(13.dp))
                            .background(palette.cardFront)
                            .border(BorderStroke(1.dp, palette.proactiveBorder), RoundedCornerShape(13.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = prop.title,
                            style = dotEditorialTextStyle(size = 15.5.sp, color = palette.inkPrimary)
                        )
                        if (prop.observation.isNotBlank()) {
                            Text(
                                text = prop.observation,
                                style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = prop.offer,
                            style = dotBodyStyle(size = 12.5.sp, color = palette.inkSecondary, lineHeight = 18.sp)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = prop.requirementLabel,
                                style = dotBodyStyle(size = 11.sp, color = palette.inkTertiary),
                                modifier = Modifier.weight(1f)
                            )
                            if (isAccepted) {
                                Surface(
                                    shape = CircleShape,
                                    color = palette.card,
                                    border = BorderStroke(1.dp, palette.hairline)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        DotPulseIndicator(state = "done", size = 5.5.dp, palette = palette)
                                        Text("已接手", style = dotBodyStyle(size = 11.5.sp, color = palette.statusDone, weight = FontWeight.Medium))
                                    }
                                }
                            } else {
                                Surface(
                                    onClick = { if (!isWorking) store.acceptOnboardingProposal(prop) },
                                    shape = CircleShape,
                                    color = palette.capsuleBg
                                ) {
                                    Text(
                                        text = if (isWorking) "安排中…" else "交给 Dot",
                                        style = dotBodyStyle(size = 11.5.sp, color = palette.capsuleText, weight = FontWeight.Medium),
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (!isSolo) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(13.dp))
                    .background(palette.canvas)
                    .border(BorderStroke(1.dp, palette.hairline), RoundedCornerShape(13.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Text(
                    text = "想让 Dot 顺手盯着日程、邮件或笔记？",
                    style = dotBodyStyle(size = 12.sp, color = palette.inkPrimary, weight = FontWeight.SemiBold)
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("Google 日历/邮件", "flomo", "滴答清单", "微信").forEach { tag ->
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(palette.card)
                                .border(BorderStroke(0.8.dp, palette.hairline), CircleShape)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(tag, style = dotBodyStyle(size = 11.sp, color = palette.inkSecondary))
                        }
                    }
                }
                Text(
                    text = "不用现在配；以后随时回到电脑端「DSH Dot → 连接」页按需授权。配好后手机会自动同步，也可在手机「连接」页随时开关。",
                    style = dotBodyStyle(size = 11.5.sp, color = palette.inkTertiary, lineHeight = 17.sp)
                )
            }
        }

        Row(modifier = Modifier.padding(top = 4.dp)) {
            DotPrimaryCapsule(
                title = "进入 DSH Dot 今日页",
                palette = palette,
                onClick = onFinish
            )
        }
    }
}

@Composable
private fun InstallPromptSchematic(palette: DotPalette) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.canvas)
            .border(BorderStroke(1.dp, palette.hairline), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.5.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("DeepSeek Harness", style = dotBodyStyle(size = 8.5.sp, color = palette.inkTertiary, weight = FontWeight.SemiBold))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(palette.card)
                    .border(BorderStroke(0.8.dp, palette.borderStrong), CircleShape)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text("创造模式 ▾", style = dotBodyStyle(size = 8.5.sp, color = palette.inkPrimary, weight = FontWeight.SemiBold))
            }
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier.clip(CircleShape).background(palette.statusDone).padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text("允许", style = dotBodyStyle(size = 8.5.sp, color = Color.White, weight = FontWeight.SemiBold))
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(9.dp))
                .background(palette.card)
                .border(BorderStroke(0.85.dp, palette.hairline), RoundedCornerShape(9.dp))
                .padding(horizontal = 9.dp, vertical = 6.5.dp)
        ) {
            Text(
                text = "请通过插件管理器，从 npm 官方源安装并启用 @oxmumu3/dsh-project-companion…",
                style = dotBodyStyle(size = 9.5.sp, color = palette.inkSecondary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(palette.subtleFill)
                    .padding(horizontal = 5.dp, vertical = 1.5.dp)
            ) {
                Text("粘贴", style = dotBodyStyle(size = 8.sp, color = palette.inkTertiary, weight = FontWeight.SemiBold))
            }
        }
    }
}

@Composable
private fun PairEntrySchematic(palette: DotPalette) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.canvas)
            .border(BorderStroke(1.dp, palette.hairline), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.5.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("插件 →", style = dotBodyStyle(size = 8.5.sp, color = palette.inkTertiary))
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(palette.card)
                        .border(BorderStroke(0.8.dp, palette.borderStrong), CircleShape)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text("DSH Dot", style = dotBodyStyle(size = 9.sp, color = palette.inkPrimary, weight = FontWeight.SemiBold))
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("右上角", style = dotBodyStyle(size = 8.5.sp, color = palette.inkTertiary))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(palette.card)
                        .border(BorderStroke(1.dp, palette.proactiveInk.copy(alpha = 0.4f)), CircleShape)
                        .padding(horizontal = 6.5.dp, vertical = 2.5.dp)
                ) {
                    DotPulseIndicator(state = "ai-inline", size = 4.5.dp, palette = palette)
                    Text("连手机", style = dotBodyStyle(size = 8.5.sp, color = palette.inkPrimary, weight = FontWeight.SemiBold))
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(9.dp))
                .background(palette.card)
                .border(BorderStroke(0.85.dp, palette.hairline), RoundedCornerShape(9.dp))
                .padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            DotIconQr(tint = palette.inkPrimary, size = 22.dp)
            Column {
                Text("482 · 916", style = dotBodyStyle(size = 10.sp, color = palette.inkPrimary, weight = FontWeight.Bold))
                Text("扫码或输码", style = dotBodyStyle(size = 8.sp, color = palette.inkTertiary))
            }
        }
    }
}

private fun formatFingerprint(raw: String): String {
    val hex = raw.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }
    return if (hex.length >= 8) "${hex.take(4)} · ${hex.drop(4).take(4)}" else raw.uppercase()
}
