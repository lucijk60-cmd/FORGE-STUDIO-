package com.example.data.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialInterruptedException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.security.MessageDigest

enum class AuthErrorCategory {
    CANCELLED,
    NETWORK_ERROR,
    FIREBASE_CONFIG_ERROR,
    OAUTH_CONFIG_ERROR,
    TOKEN_VERIFICATION_FAILED,
    PROVIDER_DISABLED,
    NO_CREDENTIAL,
    INTERRUPTED,
    USER_DISABLED,
    OTHER
}

sealed interface AuthAttemptResult {
    data class Success(val uid: String) : AuthAttemptResult
    data object SilentUnavailable : AuthAttemptResult
    data class Failure(
        val category: AuthErrorCategory,
        val userMessageBn: String,
        val technicalCode: String
    ) : AuthAttemptResult
}

data class FirebaseAuthConfigDiagnostics(
    val isValid: Boolean,
    val packageName: String,
    val projectId: String,
    val webClientIdMasked: String,
    val appSigningSha1: String,
    val appSigningSha256: String,
    val warningMessageBn: String? = null
)

class AuthRepository(
    private val authProvider: () -> FirebaseAuth = { Firebase.auth }
) {
    fun currentUid(): String? = runCatching { authProvider().currentUser?.uid }.getOrNull()

    fun ensureFirebaseInitialized(context: Context): Boolean {
        return try {
            val appCtx = context.applicationContext
            if (FirebaseApp.getApps(appCtx).isEmpty()) {
                FirebaseApp.initializeApp(appCtx) != null
            } else {
                true
            }
        } catch (e: Exception) {
            Log.e(TAG, "FirebaseApp initialization check failed: ${e.javaClass.simpleName}", e)
            false
        }
    }

    fun inspectConfiguration(context: Context): FirebaseAuthConfigDiagnostics {
        val appCtx = context.applicationContext
        val webClientId = readStringResourceOrNull(appCtx, "default_web_client_id").orEmpty()
        val googleAppId = readStringResourceOrNull(appCtx, "google_app_id").orEmpty()
        val projectId = readStringResourceOrNull(appCtx, "project_id").orEmpty()
        val apiKey = readStringResourceOrNull(appCtx, "google_api_key").orEmpty()

        val (sha1, sha256) = readAppSigningFingerprints(appCtx)

        val validationError = validateFirebaseResources(
            webClientId = webClientId,
            googleAppId = googleAppId,
            projectId = projectId,
            apiKey = apiKey
        )

        val maskedClient = if (webClientId.length > 16) {
            "${webClientId.take(8)}…${webClientId.takeLast(12)}"
        } else {
            webClientId.ifBlank { "missing" }
        }

        if (validationError != null) {
            Log.e(TAG, "Firebase configuration diagnostic issue for project='$projectId', pkg='${appCtx.packageName}'")
        } else {
            Log.d(TAG, "Firebase config verified for pkg='${appCtx.packageName}', project='$projectId', sha1='$sha1'")
        }

        return FirebaseAuthConfigDiagnostics(
            isValid = validationError == null,
            packageName = appCtx.packageName,
            projectId = projectId.ifBlank { "missing" },
            webClientIdMasked = maskedClient,
            appSigningSha1 = sha1,
            appSigningSha256 = sha256,
            warningMessageBn = validationError
        )
    }

    suspend fun attemptSilentSignIn(
        context: Context,
        credentialManager: CredentialManager
    ): AuthAttemptResult {
        if (!ensureFirebaseInitialized(context)) {
            return AuthAttemptResult.SilentUnavailable
        }
        val existingUser = runCatching { authProvider().currentUser }.getOrNull()
        if (existingUser != null) {
            Log.d(TAG, "Existing FirebaseAuth session found.")
            return AuthAttemptResult.Success(existingUser.uid)
        }

        val webClientId = readStringResourceOrNull(context, "default_web_client_id")
        val diagnostics = inspectConfiguration(context)
        if (webClientId.isNullOrBlank() || !diagnostics.isValid) {
            return AuthAttemptResult.SilentUnavailable
        }

        return try {
            val googleIdOption = GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(true)
                .setServerClientId(webClientId)
                .setAutoSelectEnabled(true)
                .build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleIdOption)
                .build()
            val response = credentialManager.getCredential(context, request)
            exchangeCredentialWithFirebase(response.credential)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Silent sign-in skipped: ${e.javaClass.simpleName}")
            AuthAttemptResult.SilentUnavailable
        }
    }

    suspend fun signInWithGoogle(
        context: Context,
        credentialManager: CredentialManager
    ): AuthAttemptResult {
        if (!ensureFirebaseInitialized(context)) {
            return AuthAttemptResult.Failure(
                category = AuthErrorCategory.FIREBASE_CONFIG_ERROR,
                userMessageBn = "Firebase configuration ভুল: FirebaseApp চালু করা যায়নি। সঠিক app/google-services.json যুক্ত আছে কি না যাচাই করুন।",
                technicalCode = "FIREBASE_INIT_FAILED"
            )
        }

        val diagnostics = inspectConfiguration(context)
        if (!diagnostics.isValid) {
            return AuthAttemptResult.Failure(
                category = AuthErrorCategory.FIREBASE_CONFIG_ERROR,
                userMessageBn = diagnostics.warningMessageBn
                    ?: "Firebase configuration ভুল: google-services.json অসম্পূর্ণ।",
                technicalCode = "INVALID_GOOGLE_SERVICES_CONFIG"
            )
        }

        val webClientId = readStringResourceOrNull(context, "default_web_client_id").orEmpty()
        val activity = context.findActivity()
            ?: return AuthAttemptResult.Failure(
                category = AuthErrorCategory.OTHER,
                userMessageBn = "অভ্যন্তরীণ UI ত্রুটি: Activity context পাওয়া যায়নি। অ্যাপটি পুনরায় চালু করুন।",
                technicalCode = "NO_ACTIVITY_CONTEXT"
            )

        return try {
            Log.d(TAG, "Starting interactive Google Sign-In flow (Credential Manager).")
            val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = webClientId).build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(signInOption)
                .build()

            val credential = credentialManager.getCredential(activity, request).credential
            exchangeCredentialWithFirebase(credential)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val mapped = classifyAuthException(e)
            Log.e(
                TAG,
                "Google Sign-In failed: category=${mapped.category}, code=${mapped.technicalCode}, type=${e.javaClass.simpleName}"
            )
            mapped
        }
    }

    private suspend fun exchangeCredentialWithFirebase(credential: androidx.credentials.Credential): AuthAttemptResult {
        if (credential !is CustomCredential || credential.type != TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            Log.e(TAG, "Unexpected credential class returned: ${credential.javaClass.simpleName}")
            return AuthAttemptResult.Failure(
                category = AuthErrorCategory.TOKEN_VERIFICATION_FAILED,
                userMessageBn = "Token verification ব্যর্থ হয়েছে: অপ্রত্যাশিত credential টাইপ পাওয়া গেছে।",
                technicalCode = "UNEXPECTED_CREDENTIAL_TYPE"
            )
        }

        val idToken = try {
            GoogleIdTokenCredential.createFrom(credential.data).idToken
        } catch (e: Exception) {
            Log.e(TAG, "Failed parsing GoogleIdTokenCredential bundle: ${e.javaClass.simpleName}")
            return AuthAttemptResult.Failure(
                category = AuthErrorCategory.TOKEN_VERIFICATION_FAILED,
                userMessageBn = "Token verification ব্যর্থ হয়েছে: Google ID token পার্স করা যায়নি।",
                technicalCode = "INVALID_ID_TOKEN_BUNDLE"
            )
        }

        if (idToken.isBlank()) {
            Log.e(TAG, "Google ID token was blank.")
            return AuthAttemptResult.Failure(
                category = AuthErrorCategory.TOKEN_VERIFICATION_FAILED,
                userMessageBn = "Token verification ব্যর্থ হয়েছে: Google থেকে খালি ID token পাওয়া গেছে।",
                technicalCode = "EMPTY_ID_TOKEN"
            )
        }

        Log.d(TAG, "Google ID token acquired; exchanging credential with FirebaseAuth.")
        return try {
            val firebaseCred = GoogleAuthProvider.getCredential(idToken, null)
            val result = authProvider().signInWithCredential(firebaseCred).await()
            val uid = result.user?.uid
            if (uid.isNullOrBlank()) {
                Log.e(TAG, "FirebaseAuth returned null user after credential sign-in.")
                AuthAttemptResult.Failure(
                    category = AuthErrorCategory.TOKEN_VERIFICATION_FAILED,
                    userMessageBn = "Token verification ব্যর্থ হয়েছে: Firebase ব্যবহারকারীর সেশন তৈরি হয়নি।",
                    technicalCode = "NULL_FIREBASE_USER"
                )
            } else {
                Log.i(TAG, "Firebase Google Sign-In succeeded.")
                AuthAttemptResult.Success(uid)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val mapped = classifyAuthException(e)
            Log.e(
                TAG,
                "Firebase token exchange failed: category=${mapped.category}, code=${mapped.technicalCode}, type=${e.javaClass.simpleName}"
            )
            mapped
        }
    }

    suspend fun signOut(credentialManager: CredentialManager) {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w(TAG, "Failed to clear credential state: ${e.javaClass.simpleName}")
            } finally {
                runCatching { authProvider().signOut() }
            }
        }
    }

    companion object {
        private const val TAG = "AuthRepository"

        internal fun validateFirebaseResources(
            webClientId: String,
            googleAppId: String,
            projectId: String,
            apiKey: String
        ): String? {
            if (projectId.isBlank() || projectId == "your-firebase-project-id" || projectId == "remixed-project-id") {
                return "Firebase configuration ভুল: প্রকল্পে আসল google-services.json নেই (placeholder project_id পাওয়া গেছে)।"
            }
            if (webClientId.isBlank() ||
                webClientId.startsWith("000000000000-") ||
                !webClientId.contains("-") ||
                !webClientId.endsWith(".googleusercontent.com")
            ) {
                return "OAuth client configuration সমস্যা: সঠিক default_web_client_id পাওয়া যায়নি। Firebase-এ SHA-1/SHA-256 যোগ করে নতুন google-services.json ডাউনলোড করুন।"
            }
            if (googleAppId.isBlank() || googleAppId.startsWith("1:000000000000:")) {
                return "Firebase configuration ভুল: google_app_id সঠিক নয়।"
            }
            if (apiKey.isBlank() || apiKey.startsWith("REPLACE_WITH_")) {
                return "Firebase configuration ভুল: Firebase API key placeholder অবস্থায় আছে।"
            }
            return null
        }

        internal fun classifyAuthException(throwable: Throwable): AuthAttemptResult.Failure {
            val rawMessage = throwable.message.orEmpty()
            val lower = rawMessage.lowercase()

            return when (throwable) {
                is GetCredentialCancellationException -> {
                    val isConfigSuspect = lower.contains("developer") || lower.contains("10:") || lower.contains("28444")
                    AuthAttemptResult.Failure(
                        category = if (isConfigSuspect) AuthErrorCategory.OAUTH_CONFIG_ERROR else AuthErrorCategory.CANCELLED,
                        userMessageBn = if (isConfigSuspect) {
                            "OAuth client configuration সমস্যা: Google অ্যাকাউন্ট নির্বাচন বাতিল হয়েছে কারণ Firebase-এ এই APK-র SHA-1/SHA-256 fingerprint বা Web Client ID মেলেনি।"
                        } else {
                            "Google অ্যাকাউন্ট নির্বাচন বাতিল হয়েছে। যদি অ্যাকাউন্ট বাছাই করার সাথে সাথেই এটি আসে, তবে Firebase Console-এ এই APK-র SHA-1 ও SHA-256 fingerprint যোগ করা আছে কি না পরীক্ষা করুন।"
                        },
                        technicalCode = "CREDENTIAL_CANCELLED"
                    )
                }

                is NoCredentialException -> AuthAttemptResult.Failure(
                    category = AuthErrorCategory.NO_CREDENTIAL,
                    userMessageBn = "OAuth বা Google অ্যাকাউন্ট পাওয়া যায়নি: ডিভাইসে একটি সক্রিয় Google অ্যাকাউন্ট যুক্ত আছে কি না এবং Firebase-এ SHA-1/SHA-256 রেজিস্টার করা আছে কি না দেখুন।",
                    technicalCode = "NO_CREDENTIAL"
                )

                is GetCredentialProviderConfigurationException -> AuthAttemptResult.Failure(
                    category = AuthErrorCategory.OAUTH_CONFIG_ERROR,
                    userMessageBn = "OAuth client configuration সমস্যা: Google Play Services বা Credential Manager provider সঠিকভাবে কনফিগার করা নেই।",
                    technicalCode = "PROVIDER_CONFIGURATION_ERROR"
                )

                is GetCredentialInterruptedException -> AuthAttemptResult.Failure(
                    category = AuthErrorCategory.INTERRUPTED,
                    userMessageBn = "সাইন-ইন প্রক্রিয়া মাঝপথে বিঘ্নিত হয়েছে। অনুগ্রহ করে আবার চেষ্টা করুন।",
                    technicalCode = "CREDENTIAL_INTERRUPTED"
                )

                is GetCredentialException -> {
                    when {
                        lower.contains("12501") -> AuthAttemptResult.Failure(
                            category = AuthErrorCategory.CANCELLED,
                            userMessageBn = "Google অ্যাকাউন্ট নির্বাচন বাতিল হয়েছে।",
                            technicalCode = "GMS_12501_CANCELLED"
                        )
                        lower.contains("28444") || lower.contains("developer console") || lower.contains("developer_error") || Regex("""\b10\b""").containsMatchIn(lower) -> {
                            AuthAttemptResult.Failure(
                                category = AuthErrorCategory.OAUTH_CONFIG_ERROR,
                                userMessageBn = "OAuth client configuration সমস্যা: এই APK-র signing certificate (SHA-1/SHA-256) বা Web Client ID Firebase Console-এর সাথে মিলছে না।",
                                technicalCode = "GMS_DEVELOPER_ERROR"
                            )
                        }
                        lower.contains("network") || lower.contains("timeout") || lower.contains("unable to resolve host") -> {
                            AuthAttemptResult.Failure(
                                category = AuthErrorCategory.NETWORK_ERROR,
                                userMessageBn = "ইন্টারনেট সংযোগ সমস্যা। নেটওয়ার্ক চালু আছে কি না দেখে আবার চেষ্টা করুন।",
                                technicalCode = "GMS_NETWORK_ERROR"
                            )
                        }
                        lower.contains("12500") || lower.contains("16:") || lower.contains("caller has been disabled") -> {
                            AuthAttemptResult.Failure(
                                category = AuthErrorCategory.FIREBASE_CONFIG_ERROR,
                                userMessageBn = "Firebase configuration ভুল: OAuth consent screen বা Google Sign-In client সঠিকভাবে কনফিগার করা নেই (Code 16/12500)।",
                                technicalCode = "GMS_SIGN_IN_FAILED"
                            )
                        }
                        else -> AuthAttemptResult.Failure(
                            category = AuthErrorCategory.OTHER,
                            userMessageBn = "Google Sign-In ব্যর্থ হয়েছে (${throwable.type}): ${rawMessage.ifBlank { "অজানা ত্রুটি" }}",
                            technicalCode = throwable.type
                        )
                    }
                }

                is FirebaseNetworkException -> AuthAttemptResult.Failure(
                    category = AuthErrorCategory.NETWORK_ERROR,
                    userMessageBn = "ইন্টারনেট সংযোগ সমস্যা। সার্ভারের সাথে সংযোগ স্থাপন করা যায়নি।",
                    technicalCode = "FIREBASE_NETWORK_ERROR"
                )

                is FirebaseAuthInvalidCredentialsException -> AuthAttemptResult.Failure(
                    category = AuthErrorCategory.TOKEN_VERIFICATION_FAILED,
                    userMessageBn = "Token verification ব্যর্থ হয়েছে: Firebase Google ID token যাচাই করতে পারেনি (${throwable.errorCode})।",
                    technicalCode = throwable.errorCode
                )

                is FirebaseAuthException -> {
                    when (throwable.errorCode) {
                        "ERROR_OPERATION_NOT_ALLOWED" -> AuthAttemptResult.Failure(
                            category = AuthErrorCategory.PROVIDER_DISABLED,
                            userMessageBn = "Firebase Authentication provider বন্ধ আছে: Firebase Console → Authentication → Sign-in method থেকে Google চালু করুন।",
                            technicalCode = throwable.errorCode
                        )
                        "ERROR_INVALID_API_KEY", "ERROR_APP_NOT_AUTHORIZED", "ERROR_API_NOT_AVAILABLE" -> AuthAttemptResult.Failure(
                            category = AuthErrorCategory.FIREBASE_CONFIG_ERROR,
                            userMessageBn = "Firebase configuration ভুল (${throwable.errorCode}): API key বা package name অনুমোদিত নয়।",
                            technicalCode = throwable.errorCode
                        )
                        "ERROR_USER_DISABLED" -> AuthAttemptResult.Failure(
                            category = AuthErrorCategory.USER_DISABLED,
                            userMessageBn = "এই Google অ্যাকাউন্টটি Firebase-এ নিষ্ক্রিয় (disabled) রয়েছে।",
                            technicalCode = throwable.errorCode
                        )
                        "ERROR_NETWORK_REQUEST_FAILED" -> AuthAttemptResult.Failure(
                            category = AuthErrorCategory.NETWORK_ERROR,
                            userMessageBn = "ইন্টারনেট সংযোগ সমস্যা। অনুগ্রহ করে আবার চেষ্টা করুন।",
                            technicalCode = throwable.errorCode
                        )
                        else -> AuthAttemptResult.Failure(
                            category = AuthErrorCategory.OTHER,
                            userMessageBn = "Firebase Authentication ত্রুটি (${throwable.errorCode}): ${rawMessage.ifBlank { "সাইন-ইন সম্পন্ন করা যায়নি।" }}",
                            technicalCode = throwable.errorCode
                        )
                    }
                }

                is FirebaseException -> {
                    if (lower.contains("network") || lower.contains("timeout")) {
                        AuthAttemptResult.Failure(
                            category = AuthErrorCategory.NETWORK_ERROR,
                            userMessageBn = "ইন্টারনেট সংযোগ সমস্যা। আবার চেষ্টা করুন।",
                            technicalCode = "FIREBASE_NETWORK"
                        )
                    } else {
                        AuthAttemptResult.Failure(
                            category = AuthErrorCategory.FIREBASE_CONFIG_ERROR,
                            userMessageBn = "Firebase configuration বা সেশন ত্রুটি: ${rawMessage.ifBlank { throwable.javaClass.simpleName }}",
                            technicalCode = throwable.javaClass.simpleName
                        )
                    }
                }

                else -> AuthAttemptResult.Failure(
                    category = AuthErrorCategory.OTHER,
                    userMessageBn = "সাইন-ইন ব্যর্থ হয়েছে: ${rawMessage.ifBlank { throwable.javaClass.simpleName }}",
                    technicalCode = throwable.javaClass.simpleName
                )
            }
        }

        internal fun readAppSigningFingerprints(context: Context): Pair<String, String> {
            return try {
                val pm = context.packageManager
                val pkg = context.packageName
                val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
                    val signingInfo = info.signingInfo
                    if (signingInfo == null) emptyArray()
                    else if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners
                    else signingInfo.signingCertificateHistory
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES).signatures ?: emptyArray()
                }
                val certBytes = signatures.firstOrNull()?.toByteArray() ?: return "" to ""
                val sha1 = digestColonHex("SHA-1", certBytes)
                val sha256 = digestColonHex("SHA-256", certBytes)
                sha1 to sha256
            } catch (_: Exception) {
                "" to ""
            }
        }

        internal fun digestColonHex(algorithm: String, bytes: ByteArray): String {
            val digest = MessageDigest.getInstance(algorithm).digest(bytes)
            return digest.joinToString(":") { "%02X".format(it) }
        }

        private fun readStringResourceOrNull(context: Context, name: String): String? {
            return try {
                val id = context.resources.getIdentifier(name, "string", context.packageName)
                if (id == 0) null else context.getString(id)
            } catch (_: Exception) {
                null
            }
        }

        private tailrec fun Context.findActivity(): Activity? = when (this) {
            is Activity -> this
            is ContextWrapper -> baseContext.findActivity()
            else -> null
        }
    }
}
