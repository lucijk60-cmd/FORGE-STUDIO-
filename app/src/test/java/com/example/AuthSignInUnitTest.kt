package com.example

import android.content.Context
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialCustomException
import androidx.credentials.exceptions.GetCredentialInterruptedException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.NoCredentialException
import androidx.test.core.app.ApplicationProvider
import com.example.data.auth.AuthErrorCategory
import com.example.data.auth.AuthRepository
import com.example.ui.auth.AuthViewModel
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AuthSignInUnitTest {

    @Test
    fun `validateFirebaseResources rejects placeholders and accepts real config`() {
        assertNull(
            AuthRepository.validateFirebaseResources(
                webClientId = "415075398711-cffd7d260iv1ca8qpfie2bmitqfbs0jv.apps.googleusercontent.com",
                googleAppId = "1:415075398711:android:0d7edb4663fdc5ef19fbb2",
                projectId = "gen-lang-client-0871301207",
                apiKey = "AIzaSyExampleRealKeyValue"
            )
        )

        assertNotNull(
            AuthRepository.validateFirebaseResources(
                webClientId = "000000000000-web-client.apps.googleusercontent.com",
                googleAppId = "1:415075398711:android:0d7edb4663fdc5ef19fbb2",
                projectId = "gen-lang-client-0871301207",
                apiKey = "AIzaSyExampleRealKeyValue"
            )
        )

        assertNotNull(
            AuthRepository.validateFirebaseResources(
                webClientId = "415075398711-abc.apps.googleusercontent.com",
                googleAppId = "1:415075398711:android:0d7edb4663fdc5ef19fbb2",
                projectId = "your-firebase-project-id",
                apiKey = "AIzaSyExampleRealKeyValue"
            )
        )
    }

    @Test
    fun `classifyAuthException maps credential and firebase errors to clear Bengali categories`() {
        val cancelled = AuthRepository.classifyAuthException(GetCredentialCancellationException("User cancelled"))
        assertEquals(AuthErrorCategory.CANCELLED, cancelled.category)
        assertTrue(cancelled.userMessageBn.contains("বাতিল"))

        val noCred = AuthRepository.classifyAuthException(NoCredentialException("No credential available"))
        assertEquals(AuthErrorCategory.NO_CREDENTIAL, noCred.category)

        val providerCfg = AuthRepository.classifyAuthException(GetCredentialProviderConfigurationException("Missing provider"))
        assertEquals(AuthErrorCategory.OAUTH_CONFIG_ERROR, providerCfg.category)
        assertTrue(providerCfg.userMessageBn.contains("OAuth"))

        val interrupted = AuthRepository.classifyAuthException(GetCredentialInterruptedException("Interrupted"))
        assertEquals(AuthErrorCategory.INTERRUPTED, interrupted.category)

        val devError = AuthRepository.classifyAuthException(
            GetCredentialCustomException("androidx.credentials.TYPE_CUSTOM", "10: Developer console is not set up correctly [28444]")
        )
        assertEquals(AuthErrorCategory.OAUTH_CONFIG_ERROR, devError.category)

        val netErr = AuthRepository.classifyAuthException(FirebaseNetworkException("Timeout"))
        assertEquals(AuthErrorCategory.NETWORK_ERROR, netErr.category)
        assertTrue(netErr.userMessageBn.contains("ইন্টারনেট"))

        val badToken = AuthRepository.classifyAuthException(
            FirebaseAuthInvalidCredentialsException("ERROR_INVALID_CREDENTIAL", "Malformed ID token")
        )
        assertEquals(AuthErrorCategory.TOKEN_VERIFICATION_FAILED, badToken.category)
        assertTrue(badToken.userMessageBn.contains("Token verification"))

        val providerDisabled = AuthRepository.classifyAuthException(
            FirebaseAuthException("ERROR_OPERATION_NOT_ALLOWED", "Google auth disabled")
        )
        assertEquals(AuthErrorCategory.PROVIDER_DISABLED, providerDisabled.category)
        assertTrue(providerDisabled.userMessageBn.contains("Google চালু করুন"))
    }

    @Test
    fun `digestColonHex formats uppercase colon delimited sha1 and sha256`() {
        val sample = "forge-studio".toByteArray(Charsets.UTF_8)
        val sha1 = AuthRepository.digestColonHex("SHA-1", sample)
        val sha256 = AuthRepository.digestColonHex("SHA-256", sample)
        assertEquals(59, sha1.length)
        assertEquals(95, sha256.length)
        assertTrue(sha1.matches(Regex("^([0-9A-F]{2}:){19}[0-9A-F]{2}$")))
        assertTrue(sha256.matches(Regex("^([0-9A-F]{2}:){31}[0-9A-F]{2}$")))
    }

    @Test
    fun `google-services generated resources and AuthViewModel diagnostics reflect active config`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val clientId = context.getString(R.string.default_web_client_id)
        assertTrue(clientId.isNotBlank() && clientId.endsWith(".googleusercontent.com"))

        val vm = AuthViewModel()
        vm.initializeDiagnostics(context)
        val state = vm.uiState.value
        assertNotNull(state.diagnostics)
        assertEquals("com.aistudio.forgestudio.mvwxqp", state.diagnostics?.packageName)

        if (clientId.startsWith("000000000000-")) {
            // CI builds without GOOGLE_SERVICES_JSON_BASE64 fall back to google-services.json.example;
            // diagnostics must detect and warn about placeholder config rather than crashing tests.
            assertFalse(state.diagnostics?.isValid == true)
            assertNotNull(state.diagnostics?.warningMessageBn)
        } else {
            assertTrue(state.diagnostics?.isValid == true)
            assertNull(state.diagnostics?.warningMessageBn)
        }
    }
}
