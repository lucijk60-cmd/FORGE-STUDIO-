package com.example.ui.auth

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.auth.AuthAttemptResult
import com.example.data.auth.AuthErrorCategory
import com.example.data.auth.AuthRepository
import com.example.data.auth.FirebaseAuthConfigDiagnostics
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AuthUiState(
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val errorCategory: AuthErrorCategory? = null,
    val technicalCode: String? = null,
    val diagnostics: FirebaseAuthConfigDiagnostics? = null
)

class AuthViewModel(
    private val repository: AuthRepository = AuthRepository()
) : ViewModel() {

    private val _uiState = MutableStateFlow(AuthUiState())
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    private var activeAuthJob: Job? = null

    fun initializeDiagnostics(context: Context) {
        val diag = repository.inspectConfiguration(context)
        _uiState.update {
            it.copy(
                diagnostics = diag,
                errorMessage = if (!diag.isValid && it.errorMessage == null) diag.warningMessageBn else it.errorMessage,
                errorCategory = if (!diag.isValid && it.errorCategory == null) AuthErrorCategory.FIREBASE_CONFIG_ERROR else it.errorCategory
            )
        }
    }

    fun startSilentSignIn(
        context: Context,
        credentialManager: CredentialManager,
        onAuthSuccess: () -> Unit
    ) {
        if (activeAuthJob?.isActive == true) return
        activeAuthJob = viewModelScope.launch {
            when (repository.attemptSilentSignIn(context, credentialManager)) {
                is AuthAttemptResult.Success -> onAuthSuccess()
                AuthAttemptResult.SilentUnavailable -> Unit
                is AuthAttemptResult.Failure -> Unit
            }
        }
    }

    fun startInteractiveGoogleSignIn(
        context: Context,
        credentialManager: CredentialManager,
        onAuthSuccess: () -> Unit
    ) {
        activeAuthJob?.cancel()
        _uiState.update {
            it.copy(
                isLoading = true,
                errorMessage = null,
                errorCategory = null,
                technicalCode = null
            )
        }

        activeAuthJob = viewModelScope.launch {
            when (val result = repository.signInWithGoogle(context, credentialManager)) {
                is AuthAttemptResult.Success -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = null, technicalCode = null) }
                    onAuthSuccess()
                }
                AuthAttemptResult.SilentUnavailable -> {
                    _uiState.update { it.copy(isLoading = false) }
                }
                is AuthAttemptResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = result.userMessageBn,
                            errorCategory = result.category,
                            technicalCode = result.technicalCode
                        )
                    }
                }
            }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null, errorCategory = null, technicalCode = null) }
    }
}
