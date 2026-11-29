package com.loopandlearn.loopfollow.wear

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** A BG reading in mg/dL; [date] in Unix epoch seconds. */
data class GlucoseValue(val sgv: Int, val date: Double, val direction: String?)

/**
 * Dexcom Share reads for the watch's own fetching, with the phone's protocol. Share locks an account after repeated
 * bad logins, so a login it rejects for the account or password blocks further logins for 15 minutes.
 */
class DexcomShareClient(private val client: OkHttpClient, private val username: String, private val password: String, server: String) {
    private val baseURL = if (server == "US") "https://share2.dexcom.com" else "https://shareous1.dexcom.com"

    class LoginError(val code: String) : Exception(code)

    suspend fun fetch(count: Int): List<GlucoseValue> {
        blockedUntil[key()]?.let { if (System.currentTimeMillis() < it) throw LoginError("blocked") }
        val token = runCatching { login() }.getOrElse { e ->
            if (e is LoginError && e.code in REJECTS_CREDENTIALS) blockedUntil[key()] = System.currentTimeMillis() + 15 * 60_000
            throw e
        }
        val url = (baseURL + LATEST_PATH).toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("sessionId", token)
            ?.addQueryParameter("minutes", "1440")
            ?.addQueryParameter("maxCount", count.toString())
            ?.build() ?: error("bad url")
        val values = json.parseToJsonElement(post(url.toString(), null)) as? JsonArray ?: error("Unexpected Dexcom response")
        return values.mapNotNull { element ->
            val o = element as? JsonObject ?: return@mapNotNull null
            val glucose = (o["Value"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
            val wt = (o["WT"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            val millis = Regex("\\((.*)\\)").find(wt)?.groupValues?.get(1)?.toDoubleOrNull() ?: return@mapNotNull null
            val trend = o["Trend"] as? JsonPrimitive
            val direction = if (trend?.isString == true) trend.content else TRENDS.getOrNull(trend?.intOrNull ?: 0)
            GlucoseValue(glucose, millis / 1000, direction)
        }
    }

    private fun key() = "$baseURL\n$username\n$password"

    private suspend fun login(): String {
        val accountId = loginCall(AUTH_PATH, buildJsonObject {
            put("accountName", username)
            put("password", password)
            put("applicationId", APPLICATION_ID)
        })
        if (accountId == EMPTY_ID) throw LoginError("AccountNotFound")
        return loginCall(LOGIN_PATH, buildJsonObject {
            put("accountId", accountId)
            put("password", password)
            put("applicationId", APPLICATION_ID)
        })
    }

    /** Success is a JSON-encoded string; failure is an object with the reason in "Code". */
    private suspend fun loginCall(path: String, body: JsonObject): String {
        val decoded = runCatching { json.parseToJsonElement(post(baseURL + path, body.toString())) }.getOrNull() ?: throw LoginError("unknown")
        if (decoded is JsonPrimitive && decoded.isString) return decoded.content
        throw LoginError(((decoded as? JsonObject)?.get("Code") as? JsonPrimitive)?.content ?: "unknown")
    }

    private suspend fun post(url: String, body: String?): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url)
            .post((body ?: "").toRequestBody("application/json".toMediaType()))
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .build()
        client.newCall(request).execute().use { it.body?.string() ?: "" }
    }

    private companion object {
        const val USER_AGENT = "Dexcom Share/3.0.2.11 CFNetwork/711.2.23 Darwin/14.0.0"
        const val APPLICATION_ID = "d89443d2-327c-4a6f-89e5-496bbb0317db"
        const val AUTH_PATH = "/ShareWebServices/Services/General/AuthenticatePublisherAccount"
        const val LOGIN_PATH = "/ShareWebServices/Services/General/LoginPublisherAccountById"
        const val LATEST_PATH = "/ShareWebServices/Services/Publisher/ReadPublisherLatestGlucoseValues"
        const val EMPTY_ID = "00000000-0000-0000-0000-000000000000"
        val REJECTS_CREDENTIALS = setOf("AccountPasswordInvalid", "SSO_AuthenticateAccountNotFound", "SSO_AuthenticatePasswordInvalid", "AccountNotFound", "SSO_AuthenticateMaxAttemptsExceeed", "SSO_AuthenticateMaxAttemptsExceeded")
        val TRENDS = listOf("NONE", "DoubleUp", "SingleUp", "FortyFiveUp", "Flat", "FortyFiveDown", "SingleDown", "DoubleDown", "NOT COMPUTABLE", "RATE OUT OF RANGE")
        val json = Json { ignoreUnknownKeys = true }
        val blockedUntil = HashMap<String, Long>()
    }
}
