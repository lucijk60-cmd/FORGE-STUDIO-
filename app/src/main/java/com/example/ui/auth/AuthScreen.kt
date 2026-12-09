package com.example.ui.auth

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.data.auth.AuthAttemptResult
import com.example.data.auth.AuthErrorCategory
import com.example.data.auth.AuthRepository
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalStudioColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
) {
    val repo = AuthRepository()
    scope.launch {
        when (repo.attemptSilentSignIn(context, credentialManager)) {
            is AuthAttemptResult.Success -> onAuthSuccess()
            else -> onUnauthenticated()
        }
    }
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {}
) {
    val repo = AuthRepository()
    scope.launch {
        when (val res = repo.signInWithGoogle(context, credentialManager)) {
            is AuthAttemptResult.Success -> onAuthSuccess()
            AuthAttemptResult.SilentUnavailable -> onAuthCancelled()
            is AuthAttemptResult.Failure -> {
                if (res.category == AuthErrorCategory.CANCELLED) {
                    onAuthCancelled()
                }
                onAuthError(res.userMessageBn)
            }
        }
    }
}

fun signOutUser(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {}
) {
    val repo = AuthRepository()
    scope.launch {
        repo.signOut(credentialManager)
        onSignOutComplete()
    }
}

@Composable
fun AuthScreen(
    onAuthSuccess: () -> Unit,
    authViewModel: AuthViewModel = viewModel()
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val studioColors = LocalStudioColors.current
    val uiState by authViewModel.uiState.collectAsStateWithLifecycle()

    var showDiagnostics by remember { mutableStateOf(false) }
    var copiedDigest by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        authViewModel.initializeDiagnostics(context)
        authViewModel.startSilentSignIn(context, credentialManager, onAuthSuccess)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(studioColors.canvas)
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Editorial Brand Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.forge_studio_icon_1796743710743),
                    contentDescription = "Forge Studio icon",
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, studioColors.border, RoundedCornerShape(14.dp)),
                    contentScale = ContentScale.Crop
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineMedium,
                        color = studioColors.textPrimary
                    )
                    Text(
                        text = stringResource(R.string.studio_tagline),
                        style = MaterialTheme.typography.bodyMedium,
                        color = studioColors.accent
                    )
                }
            }

            // Capabilities Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = studioColors.surface,
                border = BorderStroke(1.dp, studioColors.border),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        text = "Workspace Architecture",
                        style = MaterialTheme.typography.labelLarge,
                        color = studioColors.textSecondary
                    )
                    FeatureRow(
                        icon = Icons.Rounded.Hub,
                        iconTint = studioColors.accent,
                        containerColor = studioColors.surfaceElevated,
                        title = "Intelligent Provider Gateway",
                        desc = "Route tasks automatically across Gemini AI Logic, Groq, OpenRouter, NVIDIA NIM, Cloudflare, Cohere, or custom OpenAI-compatible APIs."
                    )
                    HorizontalDivider(color = studioColors.border)
                    FeatureRow(
                        icon = Icons.Rounded.AccountTree,
                        iconTint = studioColors.success,
                        containerColor = studioColors.surfaceElevated,
                        title = "Multi-Agent DAG & Live Sandbox",
                        desc = "Dependency-ordered planning, file locking, isolated WebView execution, line diffs, snapshots, and repair passes."
                    )
                    HorizontalDivider(color = studioColors.border)
                    FeatureRow(
                        icon = Icons.Rounded.VerifiedUser,
                        iconTint = studioColors.warning,
                        containerColor = studioColors.surfaceElevated,
                        title = "Hardware Keystore & Account Isolation",
                        desc = "Projects sync privately to your signed-in account while API keys stay encrypted locally inside Android Keystore."
                    )
                }
            }

            if (uiState.errorMessage != null) {
                Card(
                    modifier = Modifier.fillMaxWidth().testTag("auth_error_card"),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    border = BorderStroke(1.dp, studioColors.danger.copy(alpha = 0.4f))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = "Sign-in error",
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = uiState.errorMessage.orEmpty(),
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                uiState.technicalCode?.let { code ->
                                    Text(
                                        text = "Code: $code",
                                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.78f),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily)
                                    )
                                }
                            }
                        }

                        uiState.diagnostics?.let { diag ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { showDiagnostics = !showDiagnostics }
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "APK Signing ও Firebase ডায়াগনস্টিকস",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Icon(
                                    imageVector = if (showDiagnostics) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = "Toggle diagnostics",
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            AnimatedVisibility(visible = showDiagnostics) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            studioColors.codeBackground.copy(alpha = 0.85f),
                                            RoundedCornerShape(10.dp)
                                        )
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "Package: ${diag.packageName}\nProject ID: ${diag.projectId}\nWeb Client: ${diag.webClientIdMasked}\nAPK SHA-1: ${diag.appSigningSha1.ifBlank { "Unavailable" }}\nAPK SHA-256: ${diag.appSigningSha256.ifBlank { "Unavailable" }}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                        color = studioColors.textPrimary
                                    )
                                    if (diag.appSigningSha1.isNotBlank()) {
                                        OutlinedButton(
                                            onClick = {
                                                val payload = "Package: ${diag.packageName}\nSHA-1: ${diag.appSigningSha1}\nSHA-256: ${diag.appSigningSha256}"
                                                clipboard.setText(AnnotatedString(payload))
                                                copiedDigest = true
                                            }
                                        ) {
                                            Icon(Icons.Rounded.ContentCopy, null, Modifier.size(14.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(if (copiedDigest) "কপি হয়েছে" else "SHA-1 / SHA-256 কপি করুন")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Button(
                onClick = {
                    copiedDigest = false
                    authViewModel.startInteractiveGoogleSignIn(
                        context = context,
                        credentialManager = credentialManager,
                        onAuthSuccess = onAuthSuccess
                    )
                },
                enabled = !uiState.isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("google_sign_in_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                shape = RoundedCornerShape(14.dp)
            ) {
                if (uiState.isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.5.dp
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "সাইন-ইন হচ্ছে...",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Login,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = if (uiState.errorMessage != null) "আবার Google দিয়ে সাইন-ইন করুন" else "Continue with Google",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun FeatureRow(
    icon: ImageVector,
    iconTint: Color,
    containerColor: Color,
    title: String,
    desc: String
) {
    val studioColors = LocalStudioColors.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(containerColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp)
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = studioColors.textPrimary
            )
            Text(
                text = desc,
                style = MaterialTheme.typography.bodySmall,
                color = studioColors.textSecondary
            )
        }
    }
}
