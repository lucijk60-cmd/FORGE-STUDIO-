package com.example.ui.screens

import android.annotation.SuppressLint
import android.os.Build
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.LaptopMac
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.TabletMac
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.model.StudioProject
import com.example.data.model.WorkspaceFile
import com.example.security.EncryptedKeyVault
import com.example.ui.theme.LocalStudioColors
import com.example.ui.viewmodel.ConsoleEntry
import java.io.ByteArrayInputStream
import java.io.File

enum class PreviewViewport(val label: String) {
    MOBILE("Mobile"),
    TABLET("Tablet"),
    DESKTOP("Full")
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PreviewSandboxTab(
    project: StudioProject?,
    files: List<WorkspaceFile>,
    sandboxDir: File?,
    previewNonce: Int,
    consoleLogs: List<ConsoleEntry>,
    onConsoleLog: (level: String, msg: String) -> Unit,
    onRefresh: () -> Unit,
    onSendErrorsToRepair: () -> Unit
) {
    val studioColors = LocalStudioColors.current
    var viewport by remember { mutableStateOf(PreviewViewport.MOBILE) }
    var loadProgress by remember { mutableIntStateOf(100) }
    var loadErrorMessage by remember(project?.id, previewNonce) { mutableStateOf<String?>(null) }

    val indexHtml = files.firstOrNull { it.path.equals("index.html", ignoreCase = true) }
    val errorCount = consoleLogs.count { it.level == "ERROR" }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = viewport == PreviewViewport.MOBILE,
                    onClick = { viewport = PreviewViewport.MOBILE },
                    label = { Icon(Icons.Rounded.Smartphone, "Mobile viewport", Modifier.size(16.dp)) }
                )
                FilterChip(
                    selected = viewport == PreviewViewport.TABLET,
                    onClick = { viewport = PreviewViewport.TABLET },
                    label = { Icon(Icons.Rounded.TabletMac, "Tablet viewport", Modifier.size(16.dp)) }
                )
                FilterChip(
                    selected = viewport == PreviewViewport.DESKTOP,
                    onClick = { viewport = PreviewViewport.DESKTOP },
                    label = { Icon(Icons.Rounded.LaptopMac, "Full viewport", Modifier.size(16.dp)) }
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (errorCount > 0) {
                    Button(
                        onClick = onSendErrorsToRepair,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = studioColors.danger,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier.testTag("repair_preview_errors_button")
                    ) {
                        Icon(Icons.Rounded.AutoFixHigh, null, Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Fix $errorCount")
                    }
                }
                IconButton(
                    onClick = {
                        loadErrorMessage = null
                        onRefresh()
                    },
                    modifier = Modifier.testTag("refresh_preview_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh Preview",
                        tint = studioColors.accent
                    )
                }
            }
        }

        if (project == null || indexHtml == null || sandboxDir == null) {
            Surface(
                color = studioColors.surface,
                border = BorderStroke(1.dp, studioColors.border),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().weight(1f)
            ) {
                Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VerifiedUser,
                            contentDescription = null,
                            tint = studioColors.accent,
                            modifier = Modifier.size(32.dp)
                        )
                        Text(
                            text = "Isolated Sandbox Preview",
                            style = MaterialTheme.typography.titleMedium,
                            color = studioColors.textPrimary
                        )
                        Text(
                            text = if (project == null) {
                                "Select or generate a project from the Studio tab to launch the live preview."
                            } else {
                                "This ${project.targetType} workspace does not contain an index.html entrypoint yet. Generate a Web workspace or use Build & Export for Android APK targets."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = studioColors.textSecondary
                        )
                    }
                }
            }
            return@Column
        }

        // Sandbox Isolation Status Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(studioColors.success.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.VerifiedUser,
                    contentDescription = "Sandboxed origin",
                    tint = studioColors.success,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "sandbox://${project.id.take(10)}/index.html",
                    style = MaterialTheme.typography.labelSmall,
                    color = studioColors.success
                )
            }
            Text(
                text = "${files.size} isolated assets",
                style = MaterialTheme.typography.labelSmall,
                color = studioColors.textSecondary
            )
        }

        if (loadProgress in 1..99) {
            LinearProgressIndicator(
                progress = { loadProgress / 100f },
                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                color = studioColors.accent,
                trackColor = studioColors.surfaceElevated
            )
        }

        if (loadErrorMessage != null) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                border = BorderStroke(1.dp, studioColors.danger.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = loadErrorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = {
                        loadErrorMessage = null
                        onRefresh()
                    }) {
                        Text("Retry")
                    }
                    OutlinedButton(onClick = onSendErrorsToRepair) {
                        Text("Repair")
                    }
                }
            }
        }

        val maxWidthModifier = when (viewport) {
            PreviewViewport.MOBILE -> Modifier.widthIn(max = 390.dp).fillMaxWidth()
            PreviewViewport.TABLET -> Modifier.widthIn(max = 768.dp).fillMaxWidth()
            PreviewViewport.DESKTOP -> Modifier.fillMaxWidth()
        }

        val sandboxRootCanonical = remember(sandboxDir) {
            val raw = sandboxDir.canonicalPath
            if (raw.endsWith(File.separator)) raw else raw + File.separator
        }

        val latestFiles by rememberUpdatedState(files)
        val latestSandboxDir by rememberUpdatedState(sandboxDir)
        val latestSandboxRootCanonical by rememberUpdatedState(sandboxRootCanonical)

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.TopCenter
        ) {
            Surface(
                modifier = maxWidthModifier.fillMaxSize(),
                border = BorderStroke(1.dp, studioColors.border),
                shape = RoundedCornerShape(14.dp),
                color = studioColors.surface
            ) {
                key(project.id) {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(14.dp))
                            .testTag("sandbox_webview"),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                settings.setSupportMultipleWindows(false)
                                settings.javaScriptCanOpenWindowsAutomatically = false
                                // Strict sandbox isolation: block file:// and content:// access
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                @Suppress("DEPRECATION")
                                settings.allowFileAccessFromFileURLs = false
                                @Suppress("DEPRECATION")
                                settings.allowUniversalAccessFromFileURLs = false
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    settings.safeBrowsingEnabled = true
                                }

                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        loadProgress = newProgress
                                    }

                                    override fun onConsoleMessage(msg: ConsoleMessage): Boolean {
                                        val lvl = when (msg.messageLevel()) {
                                            ConsoleMessage.MessageLevel.ERROR -> "ERROR"
                                            ConsoleMessage.MessageLevel.WARNING -> "WARN"
                                            else -> "INFO"
                                        }
                                        onConsoleLog(lvl, "${msg.message()} (line ${msg.lineNumber()})")
                                        return true
                                    }
                                }

                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        val url = request?.url ?: return true
                                        val scheme = url.scheme?.lowercase().orEmpty()
                                        val host = url.host?.lowercase().orEmpty()
                                        if (scheme != "https") {
                                            onConsoleLog("ERROR", "Blocked non-HTTPS navigation scheme: $scheme")
                                            return true
                                        }
                                        if (host == SANDBOX_HOST) {
                                            return false
                                        }
                                        if (EncryptedKeyVault.isBlockedPrivateHost(host)) {
                                            onConsoleLog("ERROR", "Blocked private network navigation to $host")
                                            return true
                                        }
                                        return false
                                    }

                                    override fun onReceivedError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        error: WebResourceError?
                                    ) {
                                        if (request?.isForMainFrame == true) {
                                            val desc = error?.description?.toString()?.takeIf { it.isNotBlank() }
                                                ?: "Sandbox page load failed"
                                            loadErrorMessage = desc
                                            onConsoleLog("ERROR", desc)
                                        }
                                    }

                                    override fun shouldInterceptRequest(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): WebResourceResponse? {
                                        val url = request?.url ?: return empty403()
                                        val scheme = url.scheme?.lowercase().orEmpty()
                                        val host = url.host?.lowercase().orEmpty()
                                        if (scheme != "https") {
                                            return empty403()
                                        }
                                        if (host == SANDBOX_HOST) {
                                            val rel = url.path.orEmpty().trimStart('/').ifBlank { "index.html" }
                                            if (rel.contains("..")) return empty403()
                                            val target = File(latestSandboxDir.canonicalFile, rel).canonicalFile
                                            if (target.path.startsWith(latestSandboxRootCanonical) && target.isFile) {
                                                return WebResourceResponse(
                                                    mimeFor(rel),
                                                    "UTF-8",
                                                    target.inputStream()
                                                )
                                            }
                                            val wf = latestFiles.firstOrNull { it.path.equals(rel, ignoreCase = true) }
                                            if (wf != null) {
                                                return WebResourceResponse(
                                                    mimeFor(rel),
                                                    "UTF-8",
                                                    ByteArrayInputStream(wf.content.toByteArray(Charsets.UTF_8))
                                                )
                                            }
                                            return empty403()
                                        }
                                        if (EncryptedKeyVault.isBlockedPrivateHost(host)) {
                                            return empty403()
                                        }
                                        return super.shouldInterceptRequest(view, request)
                                    }
                                }
                            }
                        },
                        update = { webView ->
                            val marker = "${project.id}::$previewNonce::${indexHtml.version}::${files.size}"
                            if (webView.tag != marker) {
                                webView.tag = marker
                                loadErrorMessage = null
                                webView.loadUrl("https://$SANDBOX_HOST/index.html")
                            }
                        },
                        onRelease = { webView ->
                            webView.stopLoading()
                            webView.clearHistory()
                            webView.destroy()
                        }
                    )
                }
            }
        }
    }
}

private const val SANDBOX_HOST = "appassets.forgestudio.local"

private fun empty403(): WebResourceResponse =
    WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))

private fun mimeFor(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
    "html", "htm" -> "text/html"
    "css" -> "text/css"
    "js", "mjs" -> "application/javascript"
    "json" -> "application/json"
    "svg" -> "image/svg+xml"
    "png" -> "image/png"
    "jpg", "jpeg" -> "image/jpeg"
    else -> "text/plain"
}
