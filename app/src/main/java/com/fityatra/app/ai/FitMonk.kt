package com.fityatra.app.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/** The FitMonk AI server every FitYatra user talks to. Change the server or model here only. */
object FitMonk {
    const val SERVER = "https://fitmonk.fityatra.net"
    /** OpenAI-compatible chat API root (Open WebUI serves /api/chat/completions and /api/models). */
    const val API_BASE = "$SERVER/api"
    const val MODEL = "fit-monk"
    const val DISPLAY_NAME = "FitMonk"
    internal const val STORE_ID = "fitmonk"
}

/** Sign-up failed because the email already has an account: the app should ask the user to log in. */
class AccountExistsException(message: String) : Exception(message)

/** Signed-in FitMonk user, as stored on this phone. */
data class FitMonkUser(val email: String, val name: String)

/**
 * Creates or signs in the user's FitMonk account and keeps the resulting API token
 * (encrypted, on this phone only) for every later AI request.
 *
 * Sign-up and sign-in each return a session token; the app then uses it once to create
 * an API token (POST /api/v1/auths/api_key). Creating a token replaces the account's previous one.
 */
class FitMonkAccount(private val store: SecretStore, private val server: String = FitMonk.SERVER) {

    val isSignedIn: Boolean get() = store.get(FitMonk.STORE_ID) != null

    fun user(): FitMonkUser? = store.get(FitMonk.STORE_ID)?.let {
        FitMonkUser(store.extra(FitMonk.STORE_ID, "email").orEmpty(), store.extra(FitMonk.STORE_ID, "name").orEmpty())
    }

    /** Where AI requests go and the token they carry. */
    fun connection() = AiConnection(store.get(FitMonk.STORE_ID), FitMonk.API_BASE)

    /** Creates the account. Throws [AccountExistsException] when the email is already registered. */
    suspend fun signUp(name: String, email: String, password: String): FitMonkUser {
        val body = JSONObject().put("name", name.trim()).put("email", email.trim()).put("password", password)
        val (code, text) = post("/api/v1/auths/signup", body.toString(), null)
        if (code !in 200..299) {
            val detail = detailOf(text)
            if (code == 400 && detail.contains("already registered", ignoreCase = true)) {
                throw AccountExistsException("An account with this email already exists. Log in with your password.")
            }
            throw AiException(authError(code, detail, signingUp = true))
        }
        return finish(sessionToken(text), email.trim(), JSONObject(text).optString("name").ifBlank { name.trim() })
    }

    /** Logs in to an existing account and creates a new API token for this phone. */
    suspend fun signIn(email: String, password: String): FitMonkUser {
        val body = JSONObject().put("email", email.trim()).put("password", password)
        val (code, text) = post("/api/v1/auths/signin", body.toString(), null)
        if (code !in 200..299) throw AiException(authError(code, detailOf(text), signingUp = false))
        return finish(sessionToken(text), email.trim(), JSONObject(text).optString("name"))
    }

    fun signOut() {
        store.set(FitMonk.STORE_ID, null)
        store.setExtra(FitMonk.STORE_ID, "email", null)
        store.setExtra(FitMonk.STORE_ID, "name", null)
    }

    private suspend fun finish(sessionToken: String, email: String, name: String): FitMonkUser {
        val (code, text) = post("/api/v1/auths/api_key", null, sessionToken)
        if (code !in 200..299) {
            val detail = detailOf(text)
            throw AiException(
                if (code == 401 || code == 403) "Your account was created or found, but FitMonk did not allow an API token for it. ${detail.take(120)}".trim()
                else "FitMonk could not create an API token ($code). ${detail.take(120)}".trim()
            )
        }
        val apiKey = parseApiKey(text) ?: throw AiException("FitMonk did not send an API token back.")
        store.set(FitMonk.STORE_ID, apiKey)
        store.setExtra(FitMonk.STORE_ID, "email", email)
        store.setExtra(FitMonk.STORE_ID, "name", name)
        return FitMonkUser(email, name)
    }

    private suspend fun post(path: String, body: String?, bearer: String?): Pair<Int, String> = withContext(Dispatchers.IO) {
        val conn = URL(server.trimEnd('/') + path).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("Accept", "application/json")
            if (bearer != null) conn.setRequestProperty("Authorization", "Bearer $bearer")
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.outputStream.use { it.write((body ?: "").toByteArray()) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            code to (stream?.bufferedReader()?.use { it.readText() } ?: "")
        } catch (e: SocketTimeoutException) {
            throw AiException("FitMonk took too long to answer. Try again.", e)
        } catch (e: IOException) {
            throw AiException("Could not reach FitMonk. Check your internet connection. (${e.message})", e)
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        fun sessionToken(json: String): String = try {
            JSONObject(json).optString("token").takeIf { it.isNotBlank() }
        } catch (_: Exception) { null } ?: throw AiException("FitMonk did not send a sign-in token back.")

        fun parseApiKey(json: String): String? = try {
            JSONObject(json).optString("api_key").takeIf { it.isNotBlank() }
        } catch (_: Exception) { null }

        fun detailOf(json: String): String = try {
            val root = JSONObject(json)
            root.optString("detail").ifBlank { root.optJSONObject("error")?.optString("message").orEmpty() }
        } catch (_: Exception) { "" }.ifBlank { json.take(200).trim() }

        fun authError(code: Int, detail: String, signingUp: Boolean): String = when {
            !signingUp && (code == 400 || code == 401) -> "Email or password is incorrect."
            code == 403 -> if (signingUp) "FitMonk is not accepting new sign-ups right now." else "This account is not allowed to sign in."
            code == 400 && detail.isNotBlank() -> detail
            code == 429 -> "Too many attempts. Wait a minute and try again."
            else -> "FitMonk could not ${if (signingUp) "create your account" else "sign you in"} ($code). ${detail.take(120)}".trim()
        }
    }
}
