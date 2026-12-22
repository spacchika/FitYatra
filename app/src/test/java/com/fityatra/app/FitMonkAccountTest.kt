package com.fityatra.app

import com.fityatra.app.ai.AccountExistsException
import com.fityatra.app.ai.AiException
import com.fityatra.app.ai.FitMonk
import com.fityatra.app.ai.FitMonkAccount
import com.fityatra.app.ai.SecretStore
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/** Sign-up and log-in against a fake server shaped like Open WebUI's auth API. */
class FitMonkAccountTest {
    private class MemoryStore : SecretStore {
        val map = mutableMapOf<String, String>()
        override fun get(providerId: String) = map["key_$providerId"]
        override fun set(providerId: String, value: String?) { if (value == null) map.remove("key_$providerId") else map["key_$providerId"] = value }
        override fun extra(providerId: String, name: String) = map["${name}_$providerId"]
        override fun setExtra(providerId: String, name: String, value: String?) { if (value == null) map.remove("${name}_$providerId") else map["${name}_$providerId"] = value }
    }

    private val users = mutableMapOf("taken@example.com" to "right-password")
    private var keyCount = 0
    private val server = FakeHttpServer { req ->
        when (req.path) {
            "/api/v1/auths/signup" -> {
                val b = JSONObject(req.body)
                val email = b.getString("email")
                if (email in users) 400 to """{"detail":"Uh-oh! This email is already registered. Sign in with your existing account or choose another email to start anew."}"""
                else { users[email] = b.getString("password"); 200 to """{"token":"eyJsignup","token_type":"Bearer","name":"${b.getString("name")}","email":"$email","role":"user"}""" }
            }
            "/api/v1/auths/signin" -> {
                val b = JSONObject(req.body)
                if (users[b.getString("email")] == b.getString("password")) 200 to """{"token":"eyJsignin","name":"Old User","email":"${b.getString("email")}"}"""
                else 400 to """{"detail":"The email or password provided is incorrect. Please check for typos and try logging in again."}"""
            }
            "/api/v1/auths/api_key" -> {
                if (req.headers["authorization"]?.startsWith("Bearer eyJ") == true) 200 to """{"api_key":"sk-${++keyCount}"}"""
                else 401 to """{"detail":"Not authenticated"}"""
            }
            else -> 404 to "{}"
        }
    }
    private val store = MemoryStore()
    private val account = FitMonkAccount(store, server.url)

    @After fun stop() = server.close()

    @Test fun signUpCreatesAndStoresApiToken() = runBlocking {
        val user = account.signUp("Jane", "jane@example.com", "a-strong-password")
        assertEquals("jane@example.com", user.email)
        assertTrue(account.isSignedIn)
        assertEquals("sk-1", account.connection().apiKey)
        assertEquals(FitMonk.API_BASE, account.connection().baseUrl)
        val keyReq = server.requests.last()
        assertEquals("/api/v1/auths/api_key", keyReq.path)
        assertEquals("POST", keyReq.method)
        assertEquals("Bearer eyJsignup", keyReq.headers["authorization"])
        assertEquals("Jane", JSONObject(server.requests.first().body).getString("name"))
    }

    @Test fun existingEmailAsksToLogIn() = runBlocking {
        try { account.signUp("Someone", "taken@example.com", "whatever-123"); fail() } catch (e: AccountExistsException) { assertTrue(e.message!!.contains("Log in")) }
        assertFalse(account.isSignedIn)
        val user = account.signIn("taken@example.com", "right-password")
        assertEquals("Old User", user.name)
        assertEquals("sk-1", store.get("fitmonk"))
        assertEquals("Bearer eyJsignin", server.requests.last().headers["authorization"])
    }

    @Test fun wrongPasswordIsExplained() = runBlocking {
        try { account.signIn("taken@example.com", "nope"); fail() } catch (e: AiException) { assertEquals("Email or password is incorrect.", e.message) }
        assertFalse(account.isSignedIn)
    }

    @Test fun signOutForgetsToken() = runBlocking {
        account.signUp("Jane", "jane@example.com", "a-strong-password")
        account.signOut()
        assertFalse(account.isSignedIn)
        assertNull(account.user())
    }
}
