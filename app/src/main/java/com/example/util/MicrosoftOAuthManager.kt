package com.example.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.core.content.edit
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.TimeUnit

data class OAuthTokens(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMs: Long,
    val idTokenEmail: String? = null,
    val idTokenName: String? = null
) {
    fun isExpiredSoon(skewMs: Long = 60_000L): Boolean =
        accessToken.isBlank() || expiresAtMs <= System.currentTimeMillis() + skewMs
}

private data class PendingOAuthRequest(
    val state: String,
    val codeVerifier: String,
    val targetAccountId: Long?,
    val createdAtMs: Long
)

/**
 * Pure FLOSS Microsoft OAuth 2.0 Authorization Code + PKCE (S256) client.
 * Persists PKCE state across process death in private SharedPreferences.
 */
object MicrosoftOAuthManager {
    const val CLIENT_ID = "e1ad6caf-557e-433e-90fa-6768a63975b3"
    const val REDIRECT_SCHEME = "com.aistudio.openmail.client"
    const val REDIRECT_HOST = "oauth"
    const val REDIRECT_PATH = "/redirect"
    const val REDIRECT_URI = "$REDIRECT_SCHEME://$REDIRECT_HOST$REDIRECT_PATH"

    private const val AUTHORIZE_ENDPOINT = "https://login.microsoftonline.com/common/oauth2/v2.0/authorize"
    private const val TOKEN_ENDPOINT = "https://login.microsoftonline.com/common/oauth2/v2.0/token"
    private const val SCOPE =
        "offline_access openid email profile https://outlook.office.com/IMAP.AccessAsUser.All https://outlook.office.com/SMTP.Send"
    private const val REQUEST_TTL_MS = 10 * 60 * 1000L
    private const val MAX_TOKEN_RESPONSE_BYTES = 64 * 1024
    private const val PREFS_NAME = "mailis_oauth_pending"

    private fun tr(de: String, en: String): String =
        if (Locale.getDefault().language.startsWith("de")) de else en

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val secureRandom = SecureRandom()

    fun isOAuthRedirect(uri: Uri?): Boolean {
        if (uri == null) return false
        return uri.scheme.equals(REDIRECT_SCHEME, ignoreCase = true) &&
            uri.host.equals(REDIRECT_HOST, ignoreCase = true) &&
            uri.path == REDIRECT_PATH
    }

    fun launchSignIn(
        context: Context,
        loginHint: String? = null,
        targetAccountId: Long? = null
    ): Result<Unit> = runCatching {
        val verifierBytes = ByteArray(32).also { secureRandom.nextBytes(it) }
        val codeVerifier = base64Url(verifierBytes)
        val challengeBytes = MessageDigest.getInstance("SHA-256")
            .digest(codeVerifier.toByteArray(Charsets.US_ASCII))
        val codeChallenge = base64Url(challengeBytes)

        val stateBytes = ByteArray(24).also { secureRandom.nextBytes(it) }
        val state = base64Url(stateBytes)

        savePendingRequest(
            context,
            PendingOAuthRequest(
                state = state,
                codeVerifier = codeVerifier,
                targetAccountId = targetAccountId,
                createdAtMs = System.currentTimeMillis()
            )
        )

        val builder = AUTHORIZE_ENDPOINT.toUri().buildUpon()
            .appendQueryParameter("client_id", CLIENT_ID)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("response_mode", "query")
            .appendQueryParameter("scope", SCOPE)
            .appendQueryParameter("state", state)
            .appendQueryParameter("code_challenge", codeChallenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("prompt", "select_account")

        val hint = loginHint?.trim().orEmpty()
        if (hint.isNotEmpty() && hint.contains("@")) {
            builder.appendQueryParameter("login_hint", hint)
        }

        val intent = Intent(Intent.ACTION_VIEW, builder.build()).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    suspend fun handleRedirectUri(context: Context, uri: Uri): Result<Pair<Long?, OAuthTokens>> = withContext(Dispatchers.IO) {
        if (!isOAuthRedirect(uri)) {
            return@withContext Result.failure(
                IllegalArgumentException(tr("Ungültige OAuth-Umleitung.", "Invalid OAuth redirect."))
            )
        }

        val pending = consumePendingRequest(context)
        if (pending == null || System.currentTimeMillis() - pending.createdAtMs > REQUEST_TTL_MS) {
            return@withContext Result.failure(
                IllegalStateException(
                    tr(
                        "Anmeldesitzung abgelaufen. Bitte erneut auf „Mit Microsoft anmelden“ tippen.",
                        "Sign-in session expired. Please tap \"Sign in with Microsoft\" again."
                    )
                )
            )
        }

        val returnedState = uri.getQueryParameter("state").orEmpty()
        val stateMatches = returnedState.isNotEmpty() && MessageDigest.isEqual(
            pending.state.toByteArray(Charsets.UTF_8),
            returnedState.toByteArray(Charsets.UTF_8)
        )
        if (!stateMatches) {
            return@withContext Result.failure(
                SecurityException(
                    tr(
                        "Sicherheitsprüfung (OAuth-State) fehlgeschlagen. Anmeldung abgebrochen.",
                        "Security check (OAuth state) failed. Sign-in cancelled."
                    )
                )
            )
        }

        val oauthError = uri.getQueryParameter("error")
        if (!oauthError.isNullOrBlank()) {
            val desc = uri.getQueryParameter("error_description")?.take(240).orEmpty()
            val readable = when {
                oauthError.equals("access_denied", ignoreCase = true) ->
                    tr("Anmeldung abgebrochen.", "Sign-in cancelled.")
                desc.isNotBlank() ->
                    tr("Microsoft-Fehler: $desc", "Microsoft error: $desc")
                else ->
                    tr("Microsoft-Anmeldung fehlgeschlagen ($oauthError).", "Microsoft sign-in failed ($oauthError).")
            }
            return@withContext Result.failure(IllegalStateException(readable))
        }

        val code = uri.getQueryParameter("code").orEmpty()
        if (code.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException(tr("Kein Autorisierungscode von Microsoft erhalten.", "No authorization code received from Microsoft."))
            )
        }

        val body = FormBody.Builder()
            .add("client_id", CLIENT_ID)
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("redirect_uri", REDIRECT_URI)
            .add("code_verifier", pending.codeVerifier)
            .add("scope", SCOPE)
            .build()

        exchangeToken(body).map { tokens -> pending.targetAccountId to tokens }
    }

    suspend fun refreshAccessToken(refreshToken: String): Result<OAuthTokens> = withContext(Dispatchers.IO) {
        if (refreshToken.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException(tr("Kein Refresh-Token vorhanden. Bitte erneut anmelden.", "No refresh token available. Please sign in again."))
            )
        }
        val body = FormBody.Builder()
            .add("client_id", CLIENT_ID)
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .add("redirect_uri", REDIRECT_URI)
            .add("scope", SCOPE)
            .build()

        exchangeToken(body, fallbackRefreshToken = refreshToken)
    }

    private fun savePendingRequest(context: Context, req: PendingOAuthRequest) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit {
            putString("state", req.state)
            putString("verifier", req.codeVerifier)
            putLong("target_id", req.targetAccountId ?: -1L)
            putLong("created_at", req.createdAtMs)
        }
    }

    private fun consumePendingRequest(context: Context): PendingOAuthRequest? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val state = prefs.getString("state", null)
        val verifier = prefs.getString("verifier", null)
        val targetRaw = prefs.getLong("target_id", -1L)
        val createdAt = prefs.getLong("created_at", 0L)
        prefs.edit {
            remove("state")
            remove("verifier")
            remove("target_id")
            remove("created_at")
        }
        if (state.isNullOrBlank() || verifier.isNullOrBlank()) return null
        return PendingOAuthRequest(
            state = state,
            codeVerifier = verifier,
            targetAccountId = targetRaw.takeIf { it > 0L },
            createdAtMs = createdAt
        )
    }

    private fun exchangeToken(
        formBody: FormBody,
        fallbackRefreshToken: String = ""
    ): Result<OAuthTokens> = runCatching {
        val request = Request.Builder()
            .url(TOKEN_ENDPOINT)
            .post(formBody)
            .header("Accept", "application/json")
            .build()

        httpClient.newCall(request).execute().use { response ->
            val rawBytes = response.body?.byteStream()?.use { stream ->
                val buffer = ByteArray(MAX_TOKEN_RESPONSE_BYTES + 1)
                var total = 0
                while (total < buffer.size) {
                    val read = stream.read(buffer, total, buffer.size - total)
                    if (read <= 0) break
                    total += read
                }
                if (total > MAX_TOKEN_RESPONSE_BYTES) {
                    throw IllegalStateException(
                        tr("Antwort vom Microsoft-Token-Server zu groß.", "Response from Microsoft token server too large.")
                    )
                }
                buffer.copyOf(total)
            } ?: ByteArray(0)

            val rawJson = String(rawBytes, Charsets.UTF_8)
            val json = runCatching { JSONObject(rawJson) }.getOrNull()

            if (!response.isSuccessful || json == null) {
                val errDesc = json?.optString("error_description")?.take(240).orEmpty()
                val errCode = json?.optString("error").orEmpty()
                val detail = when {
                    errDesc.isNotBlank() -> errDesc
                    errCode.isNotBlank() -> errCode
                    else -> "HTTP ${response.code}"
                }
                throw IllegalStateException(
                    tr("Microsoft-Token-Abruf fehlgeschlagen: $detail", "Microsoft token request failed: $detail")
                )
            }

            val accessToken = json.optString("access_token").trim()
            val refreshToken = json.optString("refresh_token").trim().ifEmpty { fallbackRefreshToken }
            val expiresInSec = json.optLong("expires_in", 3600L).coerceAtLeast(60L)
            if (accessToken.isEmpty()) {
                throw IllegalStateException(
                    tr("Kein Access-Token von Microsoft erhalten.", "No access token received from Microsoft.")
                )
            }

            val idClaims = parseJwtPayloadClaims(json.optString("id_token"))
            val emailClaim = idClaims?.optString("email")?.takeIf { it.isNotBlank() }
                ?: idClaims?.optString("preferred_username")?.takeIf { it.isNotBlank() }
            val nameClaim = idClaims?.optString("name")?.takeIf { it.isNotBlank() }

            OAuthTokens(
                accessToken = accessToken,
                refreshToken = refreshToken,
                expiresAtMs = System.currentTimeMillis() + expiresInSec * 1000L,
                idTokenEmail = emailClaim,
                idTokenName = nameClaim
            )
        }
    }

    private fun parseJwtPayloadClaims(idToken: String?): JSONObject? {
        if (idToken.isNullOrBlank()) return null
        val parts = idToken.split('.')
        if (parts.size < 2) return null
        return runCatching {
            val decoded = Base64.decode(parts[1], Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
            JSONObject(String(decoded, Charsets.UTF_8))
        }.getOrNull()
    }

    private fun base64Url(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
}
