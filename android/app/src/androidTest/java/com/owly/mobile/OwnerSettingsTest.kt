package com.owly.mobile

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class OwnerSettingsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun loadsAndSelectsModelsAfterOAuthSucceeds() {
        val authorized = AtomicBoolean()
        val selected = AtomicBoolean()
        val owner = "/api/auth/owner"
        val codex = "/api/providers/openai-codex"
        val oauth = "$codex/oauth"
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val path = request.url.encodedPath
            val body = when (request.method to path) {
                "POST" to "$owner/exchange" -> """{"access_token":"fixture-owner","expires_at":"2099-01-01T00:00:00Z"}"""
                "GET" to "$owner/session", "POST" to "$owner/logout" -> "{}"
                "GET" to credentialPath ->
                    """{"configured":false,"source":"none","selected":false,"stored":false}"""
                "POST" to oauth -> """{"id":"fixture","status":"pending","expires_at":"2099-01-01T00:00:00Z"}"""
                "GET" to "$oauth/fixture" -> {
                    authorized.set(true)
                    """{"id":"fixture","status":"success"}"""
                }
                "GET" to "$codex/models" -> if (authorized.get()) {
                    // Let Compose recompose while the follow-up network request is in flight.
                    Thread.sleep(750)
                    val model = if (selected.get()) "alternate" else "default"
                    """{"connected":true,"selected_model":"$model","models":[{"id":"alternate","label":"Alternate model"}]}"""
                } else """{"connected":false,"models":[]}"""
                "POST" to "$codex/model" -> {
                    selected.set(true)
                    "{}"
                }
                else -> error("Unexpected fixture request: ${request.method} $path")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(body.toResponseBody()).build()
        }.build()
        val profile = GatewayProfile(false, setOf(
            "post" to oauth, "get" to "$codex/models", "post" to "$codex/model",
        ))
        val gateway = Gateway("https://gateway.example/".toHttpUrl(), client)
        compose.setContent { OwnerScreen(GatewayAccess(gateway, "fixture-device", profile) {}) }
        compose.onNodeWithText("Host-owner code").performTextInput("fixture-code")
        compose.onNodeWithText("Unlock settings").performClick()
        waitFor("Start ChatGPT sign-in")
        compose.onNodeWithText("Start ChatGPT sign-in").performScrollTo().performClick()
        waitFor("ChatGPT is connected.")
        waitFor("Alternate model")
        compose.onNodeWithText("Alternate model").performScrollTo().performClick()
        waitFor("Alternate model · Selected")
        compose.onNodeWithText("Lock owner settings").performScrollTo().performClick()
        waitFor("Host-owner code")
        compose.waitForIdle()
    }

    private fun waitFor(label: String) {
        compose.waitUntil(12_000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
    }
}
