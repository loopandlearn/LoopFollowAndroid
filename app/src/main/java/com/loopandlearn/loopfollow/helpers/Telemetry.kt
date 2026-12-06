package com.loopandlearn.loopfollow.helpers

import android.os.Build
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.loopandlearn.loopfollow.BuildConfig
import com.loopandlearn.loopfollow.engine.TaskID
import com.loopandlearn.loopfollow.engine.TaskScheduler
import com.loopandlearn.loopfollow.nightscout.NightscoutUtils
import com.loopandlearn.loopfollow.storage.Storage
import com.loopandlearn.loopfollow.storage.storageValue
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.serializer
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Serializes send decisions across the launch, foreground and scheduler
 * triggers. [isSending] stays set while the operation is suspended on network work.
 */
class TelemetrySendGate {
    private val isSending = AtomicBoolean(false)

    suspend fun runIfEligible(
        now: Long,
        lastSentAt: Long?,
        lastAttemptAt: Long?,
        minimumInterval: Long,
        retryInterval: Long,
        force: Boolean = false,
        operation: suspend () -> Boolean,
        onAttempt: () -> Unit = {},
        onSuccess: () -> Unit = {},
    ): Boolean {
        if (!force && !isOverdue(now, lastSentAt, minimumInterval)) return false
        if (!isOverdue(now, lastAttemptAt, retryInterval)) return false
        if (!isSending.compareAndSet(false, true)) return false
        try {
            onAttempt()
            val succeeded = operation()
            if (succeeded) onSuccess()
            return succeeded
        } finally {
            isSending.set(false)
        }
    }

    companion object {
        fun isOverdue(now: Long, lastSentAt: Long?, minimumInterval: Long): Boolean =
            lastSentAt == null || now - lastSentAt >= minimumInterval
    }
}

/** [url] with the trigger reason and the previous attempt's failure category as query parameters. */
fun telemetryRequestURL(url: String, reason: TelemetryClient.SendReason, lastFailureReason: String?): HttpUrl? {
    val builder = url.toHttpUrlOrNull()?.newBuilder() ?: return null
    builder.addQueryParameter("reason", reason.raw)
    if (!lastFailureReason.isNullOrEmpty()) builder.addQueryParameter("lastFailureReason", lastFailureReason)
    return builder.build()
}

/**
 * Opt-out anonymous usage check-in. Sends the payload from [buildPayload] at
 * most once every 24 hours, plus once after a new build is installed. Installs
 * that turned sharing off send nothing.
 */
object TelemetryClient {
    enum class SendReason(val raw: String) {
        BACKGROUND("background"),
        BUILD_CHANGE("build_change"),
        COLD_LAUNCH("cold_launch"),
        FOREGROUND("foreground"),
        OPT_IN("opt_in"),
        TIMER("timer"),
    }

    private const val ENDPOINT = "https://lf.bjorkert.se/api/telemetry/checkin"
    private const val WEEKLY_INTERVAL = 7 * 24 * 60 * 60 * 1000L
    private const val DAILY_INTERVAL = 24 * 60 * 60 * 1000L
    private const val RETRY_INTERVAL = 60 * 60 * 1000L

    // ANDROID-DEVIATION: Debug builds can point check-ins at a local test server; release builds always use lf.bjorkert.se.
    private val debugURL = storageValue("debugTelemetryURL", "")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sendGate = TelemetrySendGate()

    private val client by lazy {
        NightscoutUtils.client.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()
    }

    private val endpoint: String
        get() = if (BuildConfig.DEBUG && debugURL.value.isNotEmpty()) debugURL.value else ENDPOINT

    /**
     * Static write token, committed in source; the same public string the iOS app
     * ships. The backend treats it as a "front door sign", not as a secret:
     * TLS, an NGINX rate limit, strict schema validation and an insert+find-only
     * database role bound any abuse to harmless duplicate-row inserts.
     */
    private const val writeToken = "RsEDJ8RoOs7HHZ_XGOdI1sY3Yuv6iPnRRk7tg-NlCAg"

    /** Version, build date and commit: the fields the server keys a build on. */
    val buildIdentifier: String
        get() = "${BuildConfig.VERSION_NAME}|${BuildConfig.BUILD_DATE}|${BuildConfig.COMMIT_SHA}"

    /**
     * Records a cold launch in a sliding 7-day window of timestamps. Called on
     * every process start (activity, service or alarm). The count in the window
     * is sent as `coldLaunches7d`.
     */
    fun recordColdLaunch(now: Long = System.currentTimeMillis()) {
        val cutoff = now - WEEKLY_INTERVAL
        Storage.telemetryColdLaunchTimes.value = Storage.telemetryColdLaunchTimes.value.filter { it >= cutoff } + now
    }

    /** True until a send succeeds on the running build. */
    fun buildChangedSinceLastSend(): Boolean = Storage.telemetryLastSentBuild.value != buildIdentifier

    /**
     * Called on every process start: records the cold launch, sends at once when
     * the build changed since the last successful send, otherwise runs the daily
     * overdue check, then arms the scheduler. Each return to the foreground
     * repeats the overdue check.
     *
     * ANDROID-DEVIATION: Runs straight from Application.onCreate with no
     * storage-readiness wait; the app is not direct-boot aware, so its process
     * only starts once the device has been unlocked and preferences are readable.
     */
    fun start() {
        recordColdLaunch()
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            private var launched = false

            override fun onStart(owner: LifecycleOwner) {
                // The first start belongs to the cold launch check below.
                if (launched) checkAndReschedule(SendReason.FOREGROUND) else launched = true
            }
        })
        checkAndReschedule(SendReason.COLD_LAUNCH)
    }

    /** Called when the user turns sharing back on, so the first payload arrives at once. */
    fun sharingEnabled() {
        scope.launch {
            sendNow(SendReason.OPT_IN)
            scheduleRecurring()
        }
    }

    /**
     * Arms the scheduler for the next moment a send can be due: at once for an
     * unreported build, otherwise 24 hours after the last successful send, and
     * never sooner than an hour after the last attempt or a minute from now.
     * With sharing off the tick is parked a day out. Each tick runs the overdue
     * check and re-arms.
     */
    fun scheduleRecurring() {
        val now = System.currentTimeMillis()
        var nextRun = when {
            !Storage.telemetryEnabled.value -> now + DAILY_INTERVAL
            buildChangedSinceLastSend() -> now
            else -> Storage.telemetryLastSentAt.value?.let { it + DAILY_INTERVAL } ?: now
        }
        Storage.telemetryLastAttemptAt.value?.let { nextRun = maxOf(nextRun, it + RETRY_INTERVAL) }
        nextRun = maxOf(nextRun, now + 60_000L)

        TaskScheduler.scheduleTask(TaskID.TELEMETRY, nextRun) {
            val inForeground = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            checkAndReschedule(if (inForeground) SendReason.TIMER else SendReason.BACKGROUND)
        }
    }

    private fun checkAndReschedule(reason: SendReason) {
        scope.launch {
            sendIfOverdue(reason)
            scheduleRecurring()
        }
    }

    /**
     * Entry point shared by every trigger. With sharing on, sends at once when
     * the running build has not been reported yet, otherwise once the daily
     * interval has passed.
     */
    suspend fun sendIfOverdue(reason: SendReason, now: Long = System.currentTimeMillis()): Boolean {
        if (!Storage.telemetryEnabled.value) return false
        val buildChanged = buildChangedSinceLastSend()
        val sendReason = if (buildChanged) SendReason.BUILD_CHANGE else reason
        return sendGate.runIfEligible(
            now = now,
            lastSentAt = Storage.telemetryLastSentAt.value,
            lastAttemptAt = Storage.telemetryLastAttemptAt.value,
            minimumInterval = DAILY_INTERVAL,
            retryInterval = RETRY_INTERVAL,
            force = buildChanged,
            operation = { send(sendReason) },
            onAttempt = { Storage.telemetryLastAttemptAt.value = now },
            onSuccess = ::recordSuccessfulSend,
        )
    }

    /** Full send regardless of the daily window, still subject to the one-hour retry delay. */
    suspend fun sendNow(reason: SendReason): Boolean {
        if (!Storage.telemetryEnabled.value) return false
        val now = System.currentTimeMillis()
        return sendGate.runIfEligible(
            now = now,
            lastSentAt = Storage.telemetryLastSentAt.value,
            lastAttemptAt = Storage.telemetryLastAttemptAt.value,
            minimumInterval = DAILY_INTERVAL,
            retryInterval = RETRY_INTERVAL,
            force = true,
            operation = { send(reason) },
            onAttempt = { Storage.telemetryLastAttemptAt.value = now },
            onSuccess = ::recordSuccessfulSend,
        )
    }

    private fun recordSuccessfulSend() {
        Storage.telemetryLastSentAt.value = System.currentTimeMillis()
        Storage.telemetryLastSentBuild.value = buildIdentifier
        Storage.telemetryLastAttemptAt.value = null
    }

    /** Stable random identifier for this install, sent as `idfv`. Created on first use. */
    private fun installId(): String {
        val existing = Storage.telemetryInstallId.value
        if (existing.isNotEmpty()) return existing
        val created = UUID.randomUUID().toString().uppercase()
        Storage.telemetryInstallId.value = created
        return created
    }

    /** The exact payload that would be POSTed right now; also shown in "What's sent". */
    fun buildPayload(): JsonObject = buildJsonObject {
        put("appVersion", BuildConfig.VERSION_NAME)
        if (BuildConfig.COMMIT_SHA.isNotEmpty()) put("commitSha", BuildConfig.COMMIT_SHA)
        put("buildDate", BuildConfig.BUILD_DATE)

        // ANDROID-DEVIATION: No `isTestFlight`, `contactEnabled`, `calendarEnabled` or LF Hub fields; Android has no TestFlight builds, no contact or calendar integration and no hub connection.

        put("instance", if (BuildConfig.APP_SUFFIX.isEmpty()) "LoopFollow" else "LoopFollow_${BuildConfig.APP_SUFFIX}")

        // ANDROID-DEVIATION: `idfv` is a random UUID created by LoopFollow and kept in app storage; Android has no per-vendor identifier.
        put("idfv", installId())

        put("device", hardwareIdentifier())
        put("platform", "Android")
        put("osVersion", Build.VERSION.RELEASE)

        put("usesDexcom", Storage.shareUserName.value.trim().isNotEmpty())
        put("usesNightscout", Storage.url.value.trim().isNotEmpty())

        // Field omitted when the followed app hasn't been detected yet.
        val device = Storage.device.value.trim()
        if (device.isNotEmpty()) put("followingApp", device)

        put("backgroundRefreshMethod", serialName(Storage.backgroundRefreshType.value))

        // Selected user-preference fields; none reveal personal or health information.
        put("units", Storage.units.value)
        put("remoteType", serialName(Storage.remoteType.value))
        put("appearanceMode", serialName(Storage.appearanceMode.value))

        put("coldLaunches7d", Storage.telemetryColdLaunchTimes.value.size)
    }

    /** The payload as indented JSON with sorted keys. */
    fun renderPayload(): String = prettyJson.encodeToString(JsonObject.serializer(), JsonObject(buildPayload().toSortedMap()))

    @OptIn(ExperimentalSerializationApi::class)
    private val prettyJson = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
    }

    /**
     * POSTs the payload and returns success on 2xx. Any failure is stored as a
     * short category that the next request reports.
     */
    private fun send(reason: SendReason): Boolean {
        val label = "checkin"
        val failureReason: String? = try {
            val url = telemetryRequestURL(endpoint, reason, Storage.telemetryLastFailureReason.value)
            if (url == null) {
                "${label}_request_url_failed"
            } else {
                val body = Json.encodeToString(JsonObject.serializer(), buildPayload())
                val request = Request.Builder()
                    .url(url)
                    .post(body.toRequestBody("application/json".toMediaType()))
                    .header("Authorization", "Bearer $writeToken")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        LogManager.log(LogManager.Category.TELEMETRY, "$label ok status=${response.code}", isDebug = true)
                        null
                    } else {
                        LogManager.log(LogManager.Category.TELEMETRY, "$label status=${response.code}", isDebug = true)
                        "${label}_http_${response.code}"
                    }
                }
            }
        } catch (e: Exception) {
            LogManager.log(LogManager.Category.TELEMETRY, "$label error: ${e.message}", isDebug = true)
            "${label}_request_failed"
        }
        Storage.telemetryLastFailureReason.value = failureReason
        return failureReason == null
    }

    // ANDROID-DEVIATION: manufacturer and model, prefixed with "Simulator " on the emulator, which is the prefix the
    // telemetry server excludes from analysis.
    private fun hardwareIdentifier(): String {
        val name = listOf(Build.MANUFACTURER, Build.MODEL).filter { !it.isNullOrBlank() }.joinToString(" ").ifEmpty { "Unknown" }
        return if (isEmulator()) "Simulator $name" else name
    }

    private fun isEmulator(): Boolean =
        Build.FINGERPRINT.startsWith("generic") ||
            Build.FINGERPRINT.contains("emulator") ||
            Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish" ||
            Build.PRODUCT.startsWith("sdk") || Build.PRODUCT.contains("emulator")

    /** The value an enum stores under, which matches the iOS raw value. */
    @OptIn(ExperimentalSerializationApi::class)
    private inline fun <reified T : Enum<T>> serialName(value: T): String {
        val s: KSerializer<T> = serializer()
        return s.descriptor.getElementName(value.ordinal)
    }
}
