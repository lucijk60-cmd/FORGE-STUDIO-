package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.firestore.StudioFirestoreRepository
import com.example.security.configureAppCheck
import com.example.ui.auth.AuthScreen
import com.example.ui.screens.StudioShellScreen
import com.example.ui.theme.ForgeStudioTheme
import com.example.ui.theme.StudioThemeMode
import com.example.ui.theme.ThemePreferenceStore
import com.example.ui.viewmodel.StudioViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before any UI or ViewModels
        configureAppCheck(this, intent)

        val themeStore = ThemePreferenceStore(this)
        enableEdgeToEdge()
        setContent {
            val themeMode by themeStore.themeMode.collectAsStateWithLifecycle()
            ForgeStudioTheme(themeMode = themeMode) {
                ForgeStudioApp(
                    themeMode = themeMode,
                    onCycleTheme = { themeStore.cycleThemeMode() }
                )
            }
        }
    }
}

@Composable
fun ForgeStudioApp(
    themeMode: StudioThemeMode,
    onCycleTheme: () -> StudioThemeMode
) {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(
            onAuthSuccess = { currentUser = Firebase.auth.currentUser }
        )
    } else {
        val uid = user.uid
        key(uid) {
            val studioViewModel: StudioViewModel = viewModel(
                key = uid,
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY]) {
                            "APPLICATION_KEY missing from CreationExtras"
                        }
                        val databaseId = app.getString(R.string.firestore_database_id)
                        val db = FirebaseFirestore.getInstance(databaseId)
                        val repo = StudioFirestoreRepository(db)
                        StudioViewModel(app, repo, uid)
                    }
                }
            )
            StudioShellScreen(
                viewModel = studioViewModel,
                userEmail = user.email.orEmpty(),
                themeMode = themeMode,
                onCycleTheme = onCycleTheme
            )
        }
    }
}
