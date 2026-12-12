package com.example.todolist.data

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.example.todolist.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Google Tasks sign-in for the app itself.
 *
 * The OAuth client (type "Desktop app") is built into the APK from local.properties, so every user
 * only has to press one button and pick their own account. The authorization code flow runs against
 * a one-shot loopback server on 127.0.0.1, which Google allows for installed applications, and the
 * refresh token is kept in the app's private preferences.
 *
 * When the build has no built-in client, the user can paste their own client id and secret on the
 * settings screen instead; those values are stored in the same preferences.
 */
class GoogleTasksAuth(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val builtInClientId = BuildConfig.GOOGLE_CLIENT_ID.takeIf { it.isNotEmpty() }
    private val builtInClientSecret = BuildConfig.GOOGLE_CLIENT_SECRET.takeIf { it.isNotEmpty() }

    /** True when the APK already carries an OAuth client, so no key entry is needed. */
    val hasBuiltInClient: Boolean
        get() = builtInClientId != null && builtInClientSecret != null

    var clientId: String?
        get() = prefs.getString(KEY_CLIENT_ID, null)?.takeIf { it.isNotEmpty() } ?: builtInClientId
        set(value) = prefs.edit()
            .putString(KEY_CLIENT_ID, value?.trim()?.takeIf { it.isNotEmpty() })
            .apply()

    var clientSecret: String?
        get() = prefs.getString(KEY_CLIENT_SECRET, null)?.takeIf { it.isNotEmpty() } ?: builtInClientSecret
        set(value) = prefs.edit()
            .putString(KEY_CLIENT_SECRET, value?.trim()?.takeIf { it.isNotEmpty() })
            .apply()

    val isConfigured: Boolean
        get() = !clientId.isNullOrEmpty() && !clientSecret.isNullOrEmpty()

    val isSignedIn: Boolean
        get() = !prefs.getString(KEY_REFRESH_TOKEN, null).isNullOrEmpty()

    fun signOut() {
        prefs.edit()
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_ACCESS_EXPIRES_AT)
            .apply()
    }

    /**
     * Runs the whole sign-in: opens the consent page in the browser and waits for the redirect.
     * Returns null on success or a human readable error.
     */
    suspend fun signIn(openBrowser: (String) -> Unit): String? = withContext(Dispatchers.IO) {
        val id = clientId
        val secret = clientSecret
        if (id.isNullOrEmpty() || secret.isNullOrEmpty()) return@withContext "Не заданы Client ID и Client secret"

        val verifier = randomToken()
        val server = try {
            ServerSocket(0, 1, InetAddress.getByName(LOOPBACK)).apply { soTimeout = TIMEOUT_MS }
        } catch (e: Exception) {
            return@withContext "Не удалось открыть локальный порт: ${e.message}"
        }
        val redirect = "http://$LOOPBACK:${server.localPort}"

        try {
            val url = Uri.parse(AUTH_ENDPOINT).buildUpon()
                .appendQueryParameter("client_id", id)
                .appendQueryParameter("redirect_uri", redirect)
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("scope", SCOPE)
                .appendQueryParameter("code_challenge", codeChallenge(verifier))
                .appendQueryParameter("code_challenge_method", "S256")
                .appendQueryParameter("access_type", "offline")
                .appendQueryParameter("prompt", "consent")
                .build()
                .toString()

            withContext(Dispatchers.Main) { openBrowser(url) }

            val code = try {
                acceptCode(server)
            } catch (e: Exception) {
                null
            }
            if (code.isNullOrEmpty()) return@withContext "Вход в Google не завершён"
            exchangeCode(id, secret, code, redirect, verifier)
        } finally {
            runCatching { server.close() }
        }
    }

    /** A valid access token, refreshed from the stored refresh token when needed. */
    suspend fun accessToken(): String? = withContext(Dispatchers.IO) {
        val cached = prefs.getString(KEY_ACCESS_TOKEN, null)
        val expiresAt = prefs.getLong(KEY_ACCESS_EXPIRES_AT, 0L)
        if (!cached.isNullOrEmpty() && System.currentTimeMillis() < expiresAt - 60_000L) {
            return@withContext cached
        }
        val refresh = prefs.getString(KEY_REFRESH_TOKEN, null)
        val id = clientId
        val secret = clientSecret
        if (refresh.isNullOrEmpty() || id.isNullOrEmpty() || secret.isNullOrEmpty()) {
            return@withContext null
        }
        val response = GoogleHttp.postForm(
            TOKEN_ENDPOINT,
            mapOf(
                "client_id" to id,
                "client_secret" to secret,
                "refresh_token" to refresh,
                "grant_type" to "refresh_token"
            )
        ) ?: return@withContext null
        val token = response.optString("access_token").takeIf { it.isNotEmpty() }
        if (token == null) {
            // The refresh token was revoked or expired: force a new sign-in.
            if (response.optString("error").isNotEmpty()) signOut()
            return@withContext null
        }
        storeToken(response, token)
        token
    }

    private fun acceptCode(server: ServerSocket): String? {
        while (true) {
            val socket = try {
                server.accept()
            } catch (e: Exception) {
                return null
            }
            socket.use { client ->
                val requestLine = BufferedReader(InputStreamReader(client.getInputStream()))
                    .readLine() ?: return@use
                val path = requestLine.split(' ').getOrNull(1) ?: return@use
                val uri = Uri.parse("http://$LOOPBACK$path")
                val code = uri.getQueryParameter("code")
                val error = uri.getQueryParameter("error")
                val body = if (code != null) {
                    SUCCESS_PAGE
                } else {
                    "<html><body style=\"font-family:sans-serif\">Не удалось войти: ${error ?: "нет кода"}</body></html>"
                }
                val bytes = body.toByteArray(Charsets.UTF_8)
                client.getOutputStream().apply {
                    write(
                        ("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
                            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray()
                    )
                    write(bytes)
                    flush()
                }
                if (code != null) return code
            }
        }
    }

    private fun exchangeCode(
        id: String,
        secret: String,
        code: String,
        redirect: String,
        verifier: String
    ): String? {
        val response = GoogleHttp.postForm(
            TOKEN_ENDPOINT,
            mapOf(
                "client_id" to id,
                "client_secret" to secret,
                "code" to code,
                "code_verifier" to verifier,
                "grant_type" to "authorization_code",
                "redirect_uri" to redirect
            )
        ) ?: return "Google не ответил на запрос токена"
        val token = response.optString("access_token").takeIf { it.isNotEmpty() }
        if (token == null) {
            return "Google отклонил вход: ${response.optString("error_description").ifEmpty { response.optString("error") }}"
        }
        val refresh = response.optString("refresh_token").takeIf { it.isNotEmpty() }
        if (refresh == null) {
            return "Google не выдал refresh-токен. Проверьте, что у OAuth-клиента тип «Desktop app»."
        }
        prefs.edit().putString(KEY_REFRESH_TOKEN, refresh).apply()
        storeToken(response, token)
        return null
    }

    private fun storeToken(response: JSONObject, token: String) {
        val expiresIn = response.optLong("expires_in", 3600L)
        prefs.edit()
            .putString(KEY_ACCESS_TOKEN, token)
            .putLong(KEY_ACCESS_EXPIRES_AT, System.currentTimeMillis() + expiresIn * 1000L)
            .apply()
    }

    private fun randomToken(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }

    private fun codeChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }

    companion object {
        const val SCOPE = "https://www.googleapis.com/auth/tasks"
        private const val AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
        private const val TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
        private const val LOOPBACK = "127.0.0.1"
        private const val TIMEOUT_MS = 120_000
        private const val PREFS_NAME = "google_tasks"
        private const val KEY_CLIENT_ID = "client_id"
        private const val KEY_CLIENT_SECRET = "client_secret"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_ACCESS_EXPIRES_AT = "access_expires_at"
        private const val SUCCESS_PAGE =
            "<html><body style=\"font-family:sans-serif;padding:24px\">" +
                "<h2>Готово</h2><p>Можно закрыть эту вкладку и вернуться в приложение.</p>" +
                "</body></html>"
    }
}

/** Minimal HTTP helpers: the app needs only a few JSON calls, so no extra dependency is added. */
object GoogleHttp {

    fun postForm(url: String, form: Map<String, String>): JSONObject? {
        val body = form.entries.joinToString("&") { (key, value) ->
            "${Uri.encode(key)}=${Uri.encode(value)}"
        }
        return request(url, "POST", body)
    }

    fun getJson(url: String, token: String): JSONObject? = request(url, "GET", null, token)

    private fun request(
        url: String,
        method: String,
        body: String?,
        token: String? = null
    ): JSONObject? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 20_000
                readTimeout = 30_000
                if (token != null) setRequestProperty("Authorization", "Bearer $token")
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                }
            }
            if (body != null) {
                OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { it.write(body) }
            }
            val stream = if (connection.responseCode in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (text.isBlank()) null else JSONObject(text)
        } catch (e: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }
}
