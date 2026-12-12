package com.loopandlearn.loopfollow.wear

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.UUID

class DexcomShareClientTest {
    private class FakeShare(val routes: Map<String, String>) : Interceptor {
        val calls = mutableListOf<String>()
        val bodies = mutableListOf<String>()

        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            calls += request.url.toString()
            bodies += request.body?.let { Buffer().also(it::writeTo).readUtf8() } ?: ""
            val body = routes.entries.firstOrNull { request.url.encodedPath.endsWith(it.key) }?.value ?: "{}"
            return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }
    }

    private fun client(fake: FakeShare) = OkHttpClient.Builder().addInterceptor(fake).build()

    /** A fresh account each time, since rejected logins are remembered per account for the whole process. */
    private fun user() = "user-" + UUID.randomUUID()

    @Test
    fun readsValuesWithStringAndNumericTrends() = runBlocking {
        val fake = FakeShare(
            mapOf(
                "AuthenticatePublisherAccount" to "\"account-1\"",
                "LoginPublisherAccountById" to "\"session-1\"",
                "ReadPublisherLatestGlucoseValues" to """[
                    {"WT":"Date(1795855200000)","Value":123,"Trend":"Flat"},
                    {"WT":"Date(1795854900000)","Value":118,"Trend":3},
                    {"WT":"bad","Value":100,"Trend":4}
                ]""",
            ),
        )
        val values = DexcomShareClient(client(fake), user(), "pw", "US").fetch(288)

        assertEquals(listOf(GlucoseValue(123, 1795855200.0, "Flat"), GlucoseValue(118, 1795854900.0, "FortyFiveUp")), values)
        assertTrue(fake.calls.all { it.startsWith("https://share2.dexcom.com/") })
        val latest = fake.calls.last()
        assertTrue(latest.contains("sessionId=session-1") && latest.contains("maxCount=288") && latest.contains("minutes=1440"))
        assertTrue(fake.bodies[1].contains("\"accountId\":\"account-1\""))
    }

    @Test
    fun usesTheInternationalServerOutsideTheUS() = runBlocking {
        val fake = FakeShare(
            mapOf(
                "AuthenticatePublisherAccount" to "\"account-1\"",
                "LoginPublisherAccountById" to "\"session-1\"",
                "ReadPublisherLatestGlucoseValues" to "[]",
            ),
        )
        DexcomShareClient(client(fake), user(), "pw", "NON-US").fetch(1)
        assertTrue(fake.calls.all { it.startsWith("https://shareous1.dexcom.com/") })
    }

    @Test
    fun rejectedPasswordBlocksFurtherLoginsForTheAccount() = runBlocking {
        val fake = FakeShare(mapOf("AuthenticatePublisherAccount" to """{"Code":"AccountPasswordInvalid","Message":"x"}"""))
        val name = user()
        expectLoginError("AccountPasswordInvalid") { DexcomShareClient(client(fake), name, "pw", "US").fetch(1) }
        expectLoginError("blocked") { DexcomShareClient(client(fake), name, "pw", "US").fetch(1) }
        assertEquals(1, fake.calls.size)
    }

    @Test
    fun emptyAccountIdIsAccountNotFoundAndBlocks() = runBlocking {
        val fake = FakeShare(mapOf("AuthenticatePublisherAccount" to "\"00000000-0000-0000-0000-000000000000\""))
        val name = user()
        expectLoginError("AccountNotFound") { DexcomShareClient(client(fake), name, "pw", "US").fetch(1) }
        expectLoginError("blocked") { DexcomShareClient(client(fake), name, "pw", "US").fetch(1) }
        assertEquals(1, fake.calls.size)
    }

    @Test
    fun otherLoginErrorsAreRetriedNextTime() = runBlocking {
        val fake = FakeShare(mapOf("AuthenticatePublisherAccount" to """{"Code":"SessionNotValid"}"""))
        val name = user()
        expectLoginError("SessionNotValid") { DexcomShareClient(client(fake), name, "pw", "US").fetch(1) }
        expectLoginError("SessionNotValid") { DexcomShareClient(client(fake), name, "pw", "US").fetch(1) }
        assertEquals(2, fake.calls.size)
    }

    private suspend fun expectLoginError(code: String, block: suspend () -> Unit) {
        try {
            block()
            fail("expected LoginError $code")
        } catch (e: DexcomShareClient.LoginError) {
            assertEquals(code, e.code)
        }
    }
}
