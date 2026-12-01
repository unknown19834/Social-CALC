package com.example.myapplication

import android.accounts.AccountManager
import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import androidx.core.content.edit
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import java.security.SecureRandom

enum class GoogleAuthMode {
    /** Full Google Cloud OAuth via Credential Manager (ID token + Google Calendar API). */
    OAUTH,
    /** Real Google account selected via Android's native system Google Account Picker. */
    DEVICE_ACCOUNT,
    /** Offline prototype account (no Google account required on emulator). */
    DEMO,
}

/** Signed-in Google account profile stored for the session. */
data class GoogleUser(
    val email: String,
    val displayName: String,
    val photoUrl: String? = null,
    val authMode: GoogleAuthMode = GoogleAuthMode.OAUTH,
) {
    val isDemo: Boolean get() = authMode == GoogleAuthMode.DEMO

    val initials: String
        get() {
            val source = displayName.ifBlank { email }.trim()
            val parts = source.split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
            return when {
                parts.size >= 2 -> "${parts.first().first()}${parts.last().first()}".uppercase()
                source.isNotEmpty() -> source.take(2).uppercase()
                else -> "G"
            }
        }

    companion object {
        private val WHITESPACE_REGEX = Regex("\\s+")
    }
}

sealed interface GoogleSignInResult {
    data class Success(val user: GoogleUser, val idToken: String?) : GoogleSignInResult
    data object Cancelled : GoogleSignInResult
    data object UseDeviceAccountPicker : GoogleSignInResult
    data class Error(val message: String, val cause: Throwable? = null) : GoogleSignInResult
}

/**
 * Persists the signed-in Google account profile (never raw OAuth tokens) in SharedPreferences
 * so returning users go straight into the scanner.
 */
class GoogleAuthStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadUser(): GoogleUser? {
        val email = prefs.getString(KEY_EMAIL, null) ?: return null
        val name = prefs.getString(KEY_NAME, null).orEmpty()
        val photo = prefs.getString(KEY_PHOTO, null)
        val savedMode = prefs.getString(KEY_AUTH_MODE, null)
            ?.let { runCatching { GoogleAuthMode.valueOf(it) }.getOrNull() }
            ?: if (prefs.getBoolean(KEY_IS_DEMO, false)) GoogleAuthMode.DEMO else GoogleAuthMode.OAUTH
        return GoogleUser(
            email = email,
            displayName = name.ifBlank { GoogleAuthClient.displayNameFromEmail(email) },
            photoUrl = photo,
            authMode = savedMode,
        )
    }

    fun saveUser(user: GoogleUser) {
        prefs.edit {
            putString(KEY_EMAIL, user.email)
            putString(KEY_NAME, user.displayName)
            putString(KEY_PHOTO, user.photoUrl)
            putString(KEY_AUTH_MODE, user.authMode.name)
            putBoolean(KEY_IS_DEMO, user.isDemo)
        }
    }

    fun isCalendarAuthorized(): Boolean = prefs.getBoolean(KEY_CALENDAR_AUTH, false)

    fun saveCalendarAuthorized(authorized: Boolean) {
        prefs.edit { putBoolean(KEY_CALENDAR_AUTH, authorized) }
    }

    fun clear() {
        prefs.edit { clear() }
    }

    companion object {
        private const val PREFS_NAME = "google_auth_session"
        private const val KEY_EMAIL = "email"
        private const val KEY_NAME = "display_name"
        private const val KEY_PHOTO = "photo_url"
        private const val KEY_AUTH_MODE = "auth_mode"
        private const val KEY_IS_DEMO = "is_demo"
        private const val KEY_CALENDAR_AUTH = "calendar_authorized"
    }
}

/**
 * Modern Android Google Authentication + Calendar Authorization helper:
 *  - Primary OAuth: Jetpack Credential Manager (`GetSignInWithGoogleOption`) when `GOOGLE_WEB_CLIENT_ID` is set
 *  - Seamless device sign-in: Android native Google Account Picker (`AccountManager.newChooseAccountIntent`)
 *    when `GOOGLE_WEB_CLIENT_ID` has not been configured yet
 *  - Calendar API scope: Google Identity Services `AuthorizationClient` (`calendar.events`)
 */
object GoogleAuthClient {

    private val SECURE_RANDOM = SecureRandom()

    fun resolveWebClientId(): String =
        AppConfig.GOOGLE_WEB_CLIENT_ID.trim().ifBlank { BuildConfig.GOOGLE_WEB_CLIENT_ID.trim() }

    fun isConfigured(webClientId: String = resolveWebClientId()): Boolean =
        webClientId.isNotBlank() && !webClientId.startsWith("YOUR_")

    /** Builds a friendly display name from an email address (e.g. `ada.lovelace@gmail.com` -> `Ada Lovelace`). */
    fun displayNameFromEmail(email: String): String {
        val local = email.substringBefore("@").trim()
        if (local.isEmpty()) return "Google User"
        val words = local.split('.', '_', '-', '+').filter { it.isNotBlank() }
        if (words.isEmpty()) return local
        return words.joinToString(" ") { word ->
            word.replaceFirstChar { ch -> ch.uppercase() }
        }
    }

    /** Cryptographically random hex nonce for Google ID token replay protection. */
    fun generateSecureNonce(byteLength: Int = 32): String {
        val bytes = ByteArray(byteLength)
        SECURE_RANDOM.nextBytes(bytes)
        return buildString(byteLength * 2) {
            for (b in bytes) {
                val hex = (b.toInt() and 0xFF).toString(16)
                if (hex.length == 1) append('0')
                append(hex)
            }
        }
    }

    /** Native Android Google Account Picker Intent (requires no runtime permissions or client ID). */
    fun buildDeviceGoogleAccountPickerIntent(): Intent =
        AccountManager.newChooseAccountIntent(
            /* selectedAccount = */ null,
            /* allowableAccounts = */ null,
            /* allowableAccountTypes = */ arrayOf("com.google"),
            /* descriptionOverrideText = */ "Choose a Google account for Social-CAL",
            /* addAccountAuthTokenType = */ null,
            /* addAccountRequiredFeatures = */ null,
            /* addAccountOptions = */ null,
        )

    fun parseDeviceAccountPickerResult(data: Intent?): GoogleUser? {
        val email = data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)?.trim()
        if (email.isNullOrEmpty()) return null
        return GoogleUser(
            email = email,
            displayName = displayNameFromEmail(email),
            authMode = GoogleAuthMode.DEVICE_ACCOUNT,
        )
    }

    suspend fun signIn(
        activityContext: Context,
        webClientId: String = resolveWebClientId(),
    ): GoogleSignInResult {
        if (!isConfigured(webClientId)) {
            DebugLog.info("AUTH", "No GOOGLE_WEB_CLIENT_ID set -> launching native Android Google Account Picker")
            return GoogleSignInResult.UseDeviceAccountPicker
        }

        val credentialManager = CredentialManager.create(activityContext)
        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = webClientId)
            .setNonce(generateSecureNonce())
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        // Wrap activity context to avoid memory leaks across configuration changes.
        val mutableContext = MutableContextWrapper(activityContext)
        return try {
            val response = credentialManager.getCredential(
                context = mutableContext,
                request = request,
            )
            val credential = response.credential
            if ((credential is CustomCredential) &&
                (credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL)
            ) {
                val googleCred = GoogleIdTokenCredential.createFrom(credential.data)
                val email = googleCred.id
                val displayName = googleCred.displayName
                    ?.takeIf { it.isNotBlank() }
                    ?: displayNameFromEmail(email)
                val user = GoogleUser(
                    email = email,
                    displayName = displayName,
                    photoUrl = googleCred.profilePictureUri?.toString(),
                    authMode = GoogleAuthMode.OAUTH,
                )
                GoogleSignInResult.Success(user = user, idToken = googleCred.idToken)
            } else {
                GoogleSignInResult.Error("Unexpected credential type: ${credential.type}")
            }
        } catch (_: GetCredentialCancellationException) {
            GoogleSignInResult.Cancelled
        } catch (e: NoCredentialException) {
            GoogleSignInResult.Error(
                "No Google account available on this device. Add one in Android Settings.",
                e,
            )
        } catch (e: GoogleIdTokenParsingException) {
            GoogleSignInResult.Error("Invalid Google ID token received.", e)
        } catch (e: GetCredentialException) {
            GoogleSignInResult.Error(e.errorMessage?.toString() ?: "Google sign-in failed.", e)
        } catch (e: Exception) {
            GoogleSignInResult.Error(e.message ?: "Google sign-in failed.", e)
        }
    }

    suspend fun signOut(context: Context) {
        runCatching {
            CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
        }.onFailure { e ->
            DebugLog.warn("AUTH", "clearCredentialState skipped: ${e.message}")
        }
    }

    /**
     * Requests OAuth consent for Google Calendar events (`calendar.events`) so the app / Gemini
     * can write events directly to the user's Google Calendar.
     */
    fun requestCalendarAuthorization(
        activity: Activity,
        onAuthorized: (accessToken: String?) -> Unit,
        onResolutionRequired: (PendingIntent) -> Unit,
        onError: (String) -> Unit,
    ) {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(AppConfig.GOOGLE_CALENDAR_SCOPE)))
            .build()

        Identity.getAuthorizationClient(activity)
            .authorize(request)
            .addOnSuccessListener { result ->
                if (result.hasResolution()) {
                    val intent = result.pendingIntent
                    if (intent != null) {
                        onResolutionRequired(intent)
                    } else {
                        onError("Calendar consent dialog could not be opened.")
                    }
                } else {
                    onAuthorized(result.accessToken)
                }
            }
            .addOnFailureListener { e ->
                onError(e.message ?: "Could not authorize Google Calendar access.")
            }
    }

    fun parseCalendarAuthorizationIntent(context: Context, data: Intent?): Result<String?> = try {
        val result = Identity.getAuthorizationClient(context)
            .getAuthorizationResultFromIntent(data)
        Result.success(result.accessToken)
    } catch (e: ApiException) {
        Result.failure(e)
    } catch (e: Exception) {
        Result.failure(e)
    }
}
