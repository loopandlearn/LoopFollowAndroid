package com.loopandlearn.loopfollow.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.loopandlearn.loopfollow.helpers.TelemetryClient
import com.loopandlearn.loopfollow.storage.Storage
import com.loopandlearn.loopfollow.ui.components.NavScreen
import com.loopandlearn.loopfollow.ui.theme.LocalAppColors

/** The exact payload that would be sent right now, with a copy button. */
@Composable
fun TelemetryPreviewScreen(onBack: () -> Unit) {
    NavScreen("What's sent", onBack = onBack) { TelemetryPreviewContent() }
}

/** The payload preview without a navigation bar. */
@Composable
fun TelemetryPreviewContent() {
    val colors = LocalAppColors.current
    val clipboard = LocalClipboardManager.current
    val jsonText = remember { TelemetryClient.renderPayload() }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            if (Storage.telemetryEnabled.value) {
                "Below is the exact JSON object that LoopFollow would send to lf.bjorkert.se right now."
            } else {
                "Usage stats are off, so nothing is sent. Below is the JSON object LoopFollow would send if they were on."
            },
            fontSize = 15.sp,
            color = colors.secondaryText,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        SelectionContainer {
            Text(
                jsonText,
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace,
                color = colors.primaryText,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(colors.cell).padding(8.dp),
            )
        }
        OutlinedButton(onClick = { clipboard.setText(AnnotatedString(jsonText)) }, shape = RoundedCornerShape(8.dp)) {
            Icon(Icons.Outlined.ContentCopy, null, tint = colors.blue, modifier = Modifier.size(18.dp))
            Text("Copy JSON", color = colors.blue, modifier = Modifier.padding(start = 6.dp))
        }
    }
}

/** In-app summary of what is collected. */
@Composable
fun TelemetryPrivacyScreen(onBack: () -> Unit) {
    val colors = LocalAppColors.current
    val sections = listOf(
        "Endpoint" to "Usage stats are on by default. Once a day, and after installing a new build, the app sends a small JSON object to https://lf.bjorkert.se. The endpoint is self-hosted by the maintainer; no third-party analytics service is involved.",
        // ANDROID-DEVIATION: Lists the Android payload: a random install identifier, manufacturer and model, and Android version; no TestFlight flag, calendar/contact integration flags or LF Hub fields.
        "What is sent" to "App version, build commit and build date, the install instance number, a random install identifier created by LoopFollow that resets when the app is uninstalled or its data is cleared, the device manufacturer and model (e.g. Google Pixel 8), the platform (Android), the Android version, and how many times the app was started from scratch in the last 7 days. Whether Nightscout and Dexcom are configured (yes/no — no URLs or usernames). Which app you're following (Loop, Trio, etc), if known. A small set of preference flags (units, appearance mode, remote-command type, background refresh method). The full JSON is visible under Diagnostics → What's sent.",
        "What stays on your device" to "All glucose, insulin, and carb data. Your Nightscout URL and API token. Your Dexcom credentials. Remote-command secrets and APNS keys. Time zone. Location data. Logs — these are never sent automatically; the Settings → Logs sharing flow is unchanged and only triggered by you.",
        "Frequency" to "Once every 24 hours, plus once after installing a new build. Each request also says what triggered it (for example app launch or new build) and, if the previous attempt failed, a short error category. The check runs when the app starts, when it comes to the foreground, and while it is refreshing in the background.",
        "Opt out" to "Use the Send anonymous usage stats toggle above. Turning it off is immediate and persistent, and nothing is sent after that.",
        // ANDROID-DEVIATION: Names the Android source file.
        "Source" to "helpers/Telemetry.kt in the LoopFollow Android source.",
    )
    NavScreen("Privacy", onBack = onBack) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            sections.forEach { (title, body) ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = colors.primaryText)
                    Text(body, fontSize = 17.sp, color = colors.primaryText)
                }
            }
        }
    }
}
