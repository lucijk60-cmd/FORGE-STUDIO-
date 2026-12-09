package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.IntegrationInstructions
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.auth.signOutUser
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalStudioColors
import com.example.ui.theme.StudioThemeMode
import com.example.ui.viewmodel.StudioViewModel

private data class StudioNavTab(val label: String, val icon: ImageVector, val tag: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioShellScreen(
    viewModel: StudioViewModel,
    userEmail: String,
    themeMode: StudioThemeMode,
    onCycleTheme: () -> StudioThemeMode
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val studioColors = LocalStudioColors.current

    val projectsState by viewModel.projectsState.collectAsStateWithLifecycle()
    val activeProject by viewModel.activeProject.collectAsStateWithLifecycle()
    val files by viewModel.projectFiles.collectAsStateWithLifecycle()
    val tasks by viewModel.projectTasks.collectAsStateWithLifecycle()
    val memory by viewModel.projectMemory.collectAsStateWithLifecycle()
    val buildLogs by viewModel.buildLogs.collectAsStateWithLifecycle()
    val auditLogs by viewModel.auditLogs.collectAsStateWithLifecycle()
    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val routingMode by viewModel.selectedRoutingMode.collectAsStateWithLifecycle()
    val selectedProviderId by viewModel.selectedProviderId.collectAsStateWithLifecycle()
    val selectedModel by viewModel.selectedModel.collectAsStateWithLifecycle()
    val chatMessages by viewModel.chatMessages.collectAsStateWithLifecycle()
    val isOrchestrating by viewModel.isOrchestrating.collectAsStateWithLifecycle()
    val previewConsole by viewModel.previewConsole.collectAsStateWithLifecycle()
    val previewNonce by viewModel.previewNonce.collectAsStateWithLifecycle()
    val remoteRunnerUrl by viewModel.remoteRunnerUrl.collectAsStateWithLifecycle()
    val apkStage by viewModel.apkBuildStage.collectAsStateWithLifecycle()
    val apkResult by viewModel.apkBuildResult.collectAsStateWithLifecycle()
    val testResults by viewModel.providerTestResults.collectAsStateWithLifecycle()
    val testingProviderId by viewModel.testingProviderId.collectAsStateWithLifecycle()
    val bannerMessage by viewModel.bannerMessage.collectAsStateWithLifecycle()
    val snapshots by viewModel.snapshots.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(bannerMessage) {
        val msg = bannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    val exportZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                viewModel.exportProjectToOutputStream(out)
            }
        }
    }

    val importZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importZipFromUri(uri)
        }
    }

    val navStudio = stringResource(R.string.nav_studio)
    val navFiles = stringResource(R.string.nav_files)
    val navPreview = stringResource(R.string.nav_preview)
    val navBuild = stringResource(R.string.nav_build)
    val navProviders = stringResource(R.string.nav_providers)

    val tabs = remember(navStudio, navFiles, navPreview, navBuild, navProviders) {
        listOf(
            StudioNavTab(navStudio, Icons.Rounded.AutoAwesome, "tab_studio"),
            StudioNavTab(navFiles, Icons.Rounded.IntegrationInstructions, "tab_files"),
            StudioNavTab(navPreview, Icons.Rounded.PlayCircle, "tab_preview"),
            StudioNavTab(navBuild, Icons.Rounded.RocketLaunch, "tab_build"),
            StudioNavTab(navProviders, Icons.Rounded.Hub, "tab_providers")
        )
    }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showConsoleSheet by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = showConsoleSheet || selectedTab != 0) {
        if (showConsoleSheet) {
            showConsoleSheet = false
        } else if (selectedTab != 0) {
            selectedTab = 0
        }
    }

    val readyProvidersCount = providers.count { it.isReadyToUse() }
    val consoleErrCount = previewConsole.count { it.level == "ERROR" } + buildLogs.count { it.level == "ERROR" }

    val themeIcon = when (themeMode) {
        StudioThemeMode.DARK -> Icons.Rounded.DarkMode
        StudioThemeMode.LIGHT -> Icons.Rounded.LightMode
        StudioThemeMode.SYSTEM -> Icons.Rounded.Contrast
    }
    val themeDescription = when (themeMode) {
        StudioThemeMode.DARK -> "Theme: Dark (tap to switch)"
        StudioThemeMode.LIGHT -> "Theme: Light (tap to switch)"
        StudioThemeMode.SYSTEM -> "Theme: System (tap to switch)"
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(studioColors.canvas)) {
        val useRail = maxWidth >= 600.dp
        val isWideDualPane = maxWidth >= 840.dp

        Scaffold(
            containerColor = studioColors.canvas,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                Surface(
                    color = studioColors.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.statusBars)
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.forge_studio_icon_1796743710743),
                                contentDescription = "Forge Studio",
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                                contentScale = ContentScale.Crop
                            )

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activeProject?.name ?: "Forge Studio",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = studioColors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (readyProvidersCount > 0) studioColors.success
                                                else studioColors.warning
                                            )
                                    )
                                    Text(
                                        text = "$readyProvidersCount ready · ${routingMode.name} · ${userEmail.substringBefore('@')}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = studioColors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Surface(
                                onClick = { showConsoleSheet = true },
                                shape = RoundedCornerShape(10.dp),
                                color = if (consoleErrCount > 0) {
                                    studioColors.danger.copy(alpha = 0.14f)
                                } else {
                                    studioColors.surfaceElevated
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (consoleErrCount > 0) studioColors.danger.copy(alpha = 0.4f) else studioColors.border
                                ),
                                modifier = Modifier.testTag("toggle_terminal_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Terminal,
                                        contentDescription = "Open Console & Logs",
                                        tint = if (consoleErrCount > 0) studioColors.danger else studioColors.accent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = if (consoleErrCount > 0) "$consoleErrCount err" else "${previewConsole.size + buildLogs.size}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (consoleErrCount > 0) studioColors.danger else studioColors.textPrimary
                                    )
                                }
                            }

                            IconButton(
                                onClick = { onCycleTheme() },
                                modifier = Modifier.testTag("theme_toggle_button")
                            ) {
                                Icon(
                                    imageVector = themeIcon,
                                    contentDescription = themeDescription,
                                    tint = studioColors.textSecondary
                                )
                            }

                            val signOutLabel = stringResource(R.string.sign_out)
                            IconButton(
                                onClick = { signOutUser(credentialManager, scope) },
                                modifier = Modifier.testTag("sign_out_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Logout,
                                    contentDescription = signOutLabel,
                                    tint = studioColors.textSecondary
                                )
                            }
                        }
                        HorizontalDivider(color = studioColors.border)
                    }
                }
            },
            bottomBar = {
                if (!useRail) {
                    Surface(
                        color = studioColors.surface,
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        Column {
                            HorizontalDivider(color = studioColors.border)
                            NavigationBar(
                                containerColor = studioColors.surface,
                                tonalElevation = 0.dp
                            ) {
                                tabs.forEachIndexed { idx, tab ->
                                    NavigationBarItem(
                                        selected = selectedTab == idx,
                                        onClick = { selectedTab = idx },
                                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                                        label = { Text(tab.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        modifier = Modifier.testTag(tab.tag)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = studioColors.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        Spacer(Modifier.height(8.dp))
                        tabs.forEachIndexed { idx, tab ->
                            NavigationRailItem(
                                selected = selectedTab == idx,
                                onClick = { selectedTab = idx },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label, maxLines = 1) },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(studioColors.border)
                    )
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    if (isWideDualPane && selectedTab == 0) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            Box(modifier = Modifier.weight(1.1f).fillMaxHeight()) {
                                StudioPromptTab(
                                    projectsState = projectsState,
                                    activeProject = activeProject,
                                    tasks = tasks,
                                    memory = memory,
                                    chatMessages = chatMessages,
                                    providers = providers,
                                    routingMode = routingMode,
                                    selectedProviderId = selectedProviderId,
                                    selectedModel = selectedModel,
                                    isOrchestrating = isOrchestrating,
                                    onSelectProject = viewModel::selectProject,
                                    onCreateProject = viewModel::createProject,
                                    onDeleteProject = viewModel::deleteProject,
                                    onImportZip = { importZipLauncher.launch(arrayOf("application/zip", "application/octet-stream")) },
                                    onRunPrompt = viewModel::runPrompt,
                                    onStopOrchestration = viewModel::stopOrchestration,
                                    onRepairErrors = viewModel::repairPreviewErrors,
                                    onChangeRouting = viewModel::setRoutingPolicy,
                                    onLaunchStarterTemplate = { templateId ->
                                        viewModel.launchStarterTemplate(templateId) {
                                            selectedTab = 2
                                        }
                                    }
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .fillMaxHeight()
                                    .background(studioColors.border)
                            )
                            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                PreviewSandboxTab(
                                    project = activeProject,
                                    files = files,
                                    sandboxDir = viewModel.getProjectSandboxDir(),
                                    previewNonce = previewNonce,
                                    consoleLogs = previewConsole,
                                    onConsoleLog = viewModel::appendPreviewConsole,
                                    onRefresh = viewModel::reloadPreview,
                                    onSendErrorsToRepair = viewModel::repairPreviewErrors
                                )
                            }
                        }
                    } else {
                        when (selectedTab) {
                            0 -> StudioPromptTab(
                                projectsState = projectsState,
                                activeProject = activeProject,
                                tasks = tasks,
                                memory = memory,
                                chatMessages = chatMessages,
                                providers = providers,
                                routingMode = routingMode,
                                selectedProviderId = selectedProviderId,
                                selectedModel = selectedModel,
                                isOrchestrating = isOrchestrating,
                                onSelectProject = viewModel::selectProject,
                                onCreateProject = viewModel::createProject,
                                onDeleteProject = viewModel::deleteProject,
                                onImportZip = { importZipLauncher.launch(arrayOf("application/zip", "application/octet-stream")) },
                                onRunPrompt = viewModel::runPrompt,
                                onStopOrchestration = viewModel::stopOrchestration,
                                onRepairErrors = viewModel::repairPreviewErrors,
                                onChangeRouting = viewModel::setRoutingPolicy,
                                onLaunchStarterTemplate = { templateId ->
                                    viewModel.launchStarterTemplate(templateId) {
                                        selectedTab = 2
                                    }
                                }
                            )
                            1 -> WorkspaceFilesTab(
                                files = files,
                                snapshots = snapshots,
                                onSaveFile = viewModel::saveFileContent,
                                onCreateFile = viewModel::createNewFile,
                                onDeleteFile = viewModel::deleteFile,
                                onRenameFile = viewModel::renameFile,
                                canUndo = viewModel::canUndo,
                                canRedo = viewModel::canRedo,
                                onUndo = viewModel::undoFile,
                                onRedo = viewModel::redoFile,
                                getRevisions = viewModel::getFileRevisions,
                                onCreateSnapshot = viewModel::createSnapshot,
                                onRestoreSnapshot = viewModel::restoreSnapshot
                            )
                            2 -> PreviewSandboxTab(
                                project = activeProject,
                                files = files,
                                sandboxDir = viewModel.getProjectSandboxDir(),
                                previewNonce = previewNonce,
                                consoleLogs = previewConsole,
                                onConsoleLog = viewModel::appendPreviewConsole,
                                onRefresh = viewModel::reloadPreview,
                                onSendErrorsToRepair = viewModel::repairPreviewErrors
                            )
                            3 -> BuildExportTab(
                                project = activeProject,
                                files = files,
                                buildLogs = buildLogs,
                                remoteRunnerUrl = remoteRunnerUrl,
                                hasRunnerToken = viewModel.hasRemoteRunnerToken(),
                                apkStage = apkStage,
                                apkResult = apkResult,
                                onExportZipSaf = {
                                    val slug = (activeProject?.name ?: "forge-project")
                                        .lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
                                    exportZipLauncher.launch("$slug-source.zip")
                                },
                                onShareZip = {
                                    val file = viewModel.exportProjectZipFile()
                                    if (file != null) {
                                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "application/zip"
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(intent, "Share Project ZIP"))
                                    }
                                },
                                onSaveRunner = viewModel::saveRemoteRunner,
                                onBuildApk = viewModel::triggerApkBuild,
                                onRepairBuild = viewModel::repairPreviewErrors,
                                onShareApkFile = { apkFile ->
                                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
                                    val intent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(uri, "application/vnd.android.package-archive")
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "Install / Share APK"))
                                }
                            )
                            4 -> ProviderSettingsTab(
                                providers = providers,
                                testResults = testResults,
                                testingProviderId = testingProviderId,
                                auditLogs = auditLogs,
                                onToggleProvider = viewModel::toggleProvider,
                                onTestProvider = viewModel::testProvider,
                                onSaveProvider = viewModel::saveProviderConfig,
                                onAddCustomProvider = viewModel::addCustomProvider,
                                onDeleteProvider = viewModel::deleteProvider,
                                onClearKey = viewModel::clearProviderKey
                            )
                        }
                    }
                }
            }
        }
    }

    if (showConsoleSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var logFilter by rememberSaveable { mutableStateOf("ALL") }

        ModalBottomSheet(
            onDismissRequest = { showConsoleSheet = false },
            sheetState = sheetState,
            containerColor = studioColors.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Diagnostics Console",
                        style = MaterialTheme.typography.titleMedium,
                        color = studioColors.textPrimary
                    )
                    TextButton(onClick = { viewModel.clearPreviewConsole() }) {
                        Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Clear Preview")
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("ALL" to "All", "PREVIEW" to "Preview", "BUILD" to "Build", "ERRORS" to "Errors").forEach { (key, label) ->
                        FilterChip(
                            selected = logFilter == key,
                            onClick = { logFilter = key },
                            label = { Text(label) }
                        )
                    }
                }

                Surface(
                    color = studioColors.codeBackground,
                    border = BorderStroke(1.dp, studioColors.border),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().weight(1f)
                ) {
                    val filteredPreview = previewConsole.reversed().filter {
                        when (logFilter) {
                            "BUILD" -> false
                            "ERRORS" -> it.level == "ERROR"
                            else -> true
                        }
                    }
                    val filteredBuild = buildLogs.take(40).filter {
                        when (logFilter) {
                            "PREVIEW" -> false
                            "ERRORS" -> it.level == "ERROR"
                            else -> true
                        }
                    }

                    if (filteredPreview.isEmpty() && filteredBuild.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = "No matching diagnostics events recorded.",
                                style = MaterialTheme.typography.bodySmall,
                                color = studioColors.textMuted
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(filteredPreview) { entry ->
                                val col = when (entry.level) {
                                    "ERROR" -> studioColors.danger
                                    "WARN" -> studioColors.warning
                                    else -> studioColors.success
                                }
                                Text(
                                    text = "[PREVIEW ${entry.level}] ${entry.message}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = JetBrainsMonoFamily,
                                        fontWeight = FontWeight.Normal
                                    ),
                                    color = col
                                )
                            }
                            items(filteredBuild, key = { it.id }) { log ->
                                val col = when (log.level) {
                                    "ERROR" -> studioColors.danger
                                    "WARN" -> studioColors.warning
                                    "SUCCESS" -> studioColors.success
                                    else -> studioColors.textSecondary
                                }
                                Text(
                                    text = "[${log.level}] [${log.category}] ${log.message}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = JetBrainsMonoFamily,
                                        fontWeight = FontWeight.Normal
                                    ),
                                    color = col
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}
