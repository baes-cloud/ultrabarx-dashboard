package cloud.baes.ultrabar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cloud.baes.ultrabar.core.Settings
import cloud.baes.ultrabar.core.SettingsEdit
import cloud.baes.ultrabar.core.TvVolumeTarget
import cloud.baes.ultrabar.cube.CubeStatus
import cloud.baes.ultrabar.ha.ConnState

/** Live status for the MQTT and VivoCube sections (B9), the cube's Pair button, and optional starting tab. */
data class SettingsExtras(
    val mqttLines: List<String> = emptyList(),
    val cube: CubeStatus? = null,
    val onPairCube: (() -> Unit)? = null,
    val initialTab: Int = 0,
)

private val SettingsPill = RoundedCornerShape(50)
private val CardBg = Color(0xCC21282C)
private val CardBorder = Color(0x1FFFFFFF)
private val FieldBg = Color(0xB3151B1E)

private data class SettingsTab(val label: String, val weight: Float)

private val SETTINGS_TABS = listOf(
    SettingsTab("Home Assistant", 1.35f),
    SettingsTab("Bar & Display", 1.2f),
    SettingsTab("Voice & TV", 1.0f),
    SettingsTab("Plex", 0.65f),
    SettingsTab("MQTT", 0.72f),
    SettingsTab("VivoCube", 0.92f),
    SettingsTab("Apps", 0.7f),
)

/**
 * B14 horizontal tabbed Settings screen: replaces the narrow 6-column vertical scroll with a
 * full-width pill bar and spacious 2-column canvas per tab so nothing clips or ellipsises on the
 * 1424 x 280 strip. Stored secrets (HA token, MQTT password, Plex token) are never shown back; a
 * blank secret field keeps the saved value unless its host changed (see [SettingsEdit]).
 */
@Composable
fun SettingsScreen(
    s: Settings,
    conn: ConnState,
    statusLines: List<String>,
    onSave: (Settings) -> Unit,
    onClose: () -> Unit,
    extras: SettingsExtras = SettingsExtras(),
) {
    val p = LocalPalette.current
    var tab by remember(extras.initialTab) { mutableIntStateOf(extras.initialTab.coerceIn(0, SETTINGS_TABS.lastIndex)) }

    var url by remember { mutableStateOf(s.haUrl) }
    var token by remember { mutableStateOf("") }
    var demo by remember { mutableStateOf(s.demo) }
    var keyboard by remember { mutableStateOf(s.keyboardModules) }
    var background by remember { mutableStateOf(s.keysInBackground) }
    var boot by remember { mutableStateOf(s.launchOnBoot) }
    var saverSec by remember { mutableIntStateOf(s.screensaverSec) }
    val pkgs = remember { s.apps.map { mutableStateOf(it.pkg) } }
    var ptt by remember { mutableStateOf(s.voicePtt) }
    var wake by remember { mutableStateOf(s.wakeWord) }
    var reply by remember { mutableStateOf(s.voiceReplyOnBar) }
    var pipeline by remember { mutableStateOf(s.assistPipeline) }
    var sounds by remember { mutableStateOf(s.alertSounds) }
    var tvTarget by remember { mutableStateOf(s.tvVolumeTarget) }
    var plexUrl by remember { mutableStateOf(s.plexUrl) }
    var plexToken by remember { mutableStateOf("") }
    var plexAdb by remember { mutableStateOf(s.plexAdbEntity) }
    var plexTv by remember { mutableStateOf(s.plexTvEntity) }
    var plexPlay by remember { mutableStateOf(s.plexPlayEntity) }
    var mqttOn by remember { mutableStateOf(s.mqttEnabled) }
    var mqttHost by remember { mutableStateOf(s.mqttHost) }
    var mqttPort by remember { mutableStateOf(s.mqttPort.toString()) }
    var mqttUser by remember { mutableStateOf(s.mqttUser) }
    var mqttPass by remember { mutableStateOf("") }
    var cubeOn by remember { mutableStateOf(s.cubeEnabled) }
    var cubeLayers by remember { mutableStateOf(s.cubeLayers) }
    var cubeLetIn by remember { mutableStateOf(s.cubeLetIn) }
    var cubeSerial by remember { mutableStateOf(s.cubeSerial) }
    var error by remember { mutableStateOf<String?>(null) }

    fun save() {
        val edited = s.copy(
            haUrl = url.trim(), demo = demo,
            keyboardModules = keyboard, keysInBackground = background, launchOnBoot = boot,
            screensaverSec = saverSec,
            apps = s.apps.mapIndexed { i, t -> t.copy(pkg = pkgs[i].value.trim()) },
            voicePtt = ptt, wakeWord = wake, voiceReplyOnBar = reply, assistPipeline = pipeline.trim().ifEmpty { Settings.DEFAULT_PIPELINE },
            alertSounds = sounds, tvVolumeTarget = tvTarget,
            plexUrl = plexUrl.trim(), plexAdbEntity = plexAdb.trim(), plexTvEntity = plexTv.trim(), plexPlayEntity = plexPlay.trim(),
            mqttEnabled = mqttOn, mqttHost = mqttHost.trim(), mqttPort = mqttPort.trim().toIntOrNull() ?: 1883, mqttUser = mqttUser.trim(),
            cubeEnabled = cubeOn, cubeLayers = cubeLayers, cubeLetIn = cubeLetIn,
            cubeSerial = cubeSerial.trim().uppercase().takeIf { Regex("[0-9A-F]{16}").matches(it) } ?: s.cubeSerial,
        )
        val r = SettingsEdit.apply(s, edited, token, mqttPass, plexToken)
        if (r.settings == null) { error = r.error; return }
        onSave(r.settings)
        onClose()
    }

    Column(Modifier.fillMaxSize().frost(Color(0xEB131B1E)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Top navigation bar: Settings + horizontal tab pill track + Cancel / Save.
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Txt("Settings", T.headline(20.sp), p.ink, Modifier.padding(start = 6.dp))
            Row(
                Modifier.weight(1f).fillMaxHeight().clip(SettingsPill).background(Color(0x14FFFFFF)).border(1.dp, p.edge, SettingsPill).padding(3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SETTINGS_TABS.forEachIndexed { i, t ->
                    val on = i == tab
                    CenterBox(
                        Modifier.weight(t.weight).fillMaxHeight().clip(SettingsPill)
                            .background(if (on) p.accent else Color.Transparent)
                            .tap { tab = i; error = null },
                    ) {
                        Txt(t.label, T.label(15.sp, if (on) FontWeight.ExtraBold else FontWeight.SemiBold), if (on) p.onAccent else p.ink.copy(alpha = 0.84f), minSize = 12.sp)
                    }
                }
            }
            CenterBox(
                Modifier.width(98.dp).fillMaxHeight().clip(Round10).background(CardBg).border(1.dp, CardBorder, Round10).tap { onClose() },
            ) {
                Txt("Cancel", T.label(15.sp, FontWeight.Bold), p.ink)
            }
            CenterBox(
                Modifier.width(98.dp).fillMaxHeight().clip(Round10).background(p.accent).tap { save() },
            ) {
                Txt("Save", T.label(15.sp, FontWeight.ExtraBold), p.onAccent)
            }
        }

        if (error != null) {
            Box(Modifier.fillMaxWidth().clip(Round10).background(Color(0xFF8E1F31)).padding(horizontal = 14.dp, vertical = 6.dp)) {
                Txt(error!!, T.label(14.sp), Color.White)
            }
        }

        // Full-width 2-column body canvas for the active tab.
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            when (tab) {
                0 -> { // Home Assistant
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SettingFieldCard("Home Assistant URL", url, "http://homeassistant.local:8123", Modifier.weight(1f)) { url = it }
                        SettingFieldCard("Long-lived token (ultrabar user)", token, if (s.token.isNotEmpty()) "saved · type to replace" else "paste long-lived token", Modifier.weight(1f), secret = true) { token = it }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SettingToggleRow("Demo house", "Use offline demo entities (nothing real moves)", demo, Modifier.weight(1f)) { demo = it }
                        StatusCard(
                            title = "Connection status",
                            detail = "${connLabel(conn)} · ${if (s.token.isNotEmpty()) "token saved" else "no token"}",
                            sub = if (demo) "Demo mode active: Home Assistant WebSocket paused" else "Plain HTTP allowed on LAN only; HTTPS anywhere",
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                1 -> { // Bar & Display (matches B14 design mockup)
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SettingToggleRow("Knob & keys in background", "Keep module controls active over other apps", background, Modifier.weight(1f)) { background = it }
                        SettingToggleRow("Bring up after boot", "LineOS plugin auto-launches dashboard", boot, Modifier.weight(1f)) { boot = it }
                        SettingToggleRow("Keyboard as knob & keys", "USB keyboard or emulator shortcuts", keyboard, Modifier.weight(1f)) { keyboard = it }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(
                            Modifier.fillMaxWidth().weight(1.18f).clip(Round10).background(CardBg).border(1.dp, CardBorder, Round10)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Txt("Screensaver delay (dims further at night)", T.label(16.sp, FontWeight.Bold), p.ink)
                            Row(Modifier.fillMaxWidth().height(48.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(60 to "1m", 180 to "3m", 300 to "5m", 600 to "10m", 0 to "Off").forEach { (v, l) ->
                                    val on = saverSec == v
                                    CenterBox(
                                        Modifier.weight(1f).fillMaxHeight().clip(Round10)
                                            .background(if (on) p.accent else p.raised)
                                            .tap { saverSec = v },
                                    ) {
                                        Txt(l, T.label(16.sp, FontWeight.ExtraBold), if (on) p.onAccent else p.ink)
                                    }
                                }
                            }
                        }
                        val cubeLine = extras.cube?.let { "Cube: ${if (it.paired) "paired" else it.card}" }
                        val summary = (statusLines.take(4) + listOfNotNull(cubeLine)).joinToString(" · ")
                        StatusCard("Hardware status", summary, null, Modifier.weight(0.82f))
                    }
                }

                2 -> { // Voice & TV
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SettingToggleRow("Push-to-talk", "Hold small top key or mic pill to speak", ptt, Modifier.weight(1f)) { ptt = it }
                        SettingToggleRow("Wake word", "Keep microphone listening continuously", wake, Modifier.weight(1f)) { wake = it }
                        SettingToggleRow("Spoken reply on the bar", "Play Assist voice audio on bar speaker", reply, Modifier.weight(1f)) { reply = it }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SettingToggleRow("Alert sounds on the bar", "Chime or alarm tone when urgent alerts show", sounds, Modifier.weight(1f)) { sounds = it }
                        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SettingFieldCard("Assist pipeline (local only)", pipeline, Settings.DEFAULT_PIPELINE, Modifier.weight(1.1f).fillMaxHeight()) { pipeline = it }
                            Column(
                                Modifier.weight(0.9f).fillMaxHeight().clip(Round10).background(CardBg).border(1.dp, CardBorder, Round10)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Txt("TV page knob turns", T.body(12.sp), p.mute)
                                Row(Modifier.fillMaxWidth().height(36.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    TvVolumeTarget.entries.forEach { t ->
                                        val on = tvTarget == t
                                        CenterBox(Modifier.weight(1f).fillMaxHeight().clip(Round10).background(if (on) p.accent else p.raised).tap { tvTarget = t }) {
                                            Txt(t.label, T.label(13.sp, FontWeight.Bold), if (on) p.onAccent else p.ink, minSize = 11.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                3 -> { // Plex
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SettingFieldCard("Plex server URL", plexUrl, "http://plex.local:32400", Modifier.weight(1f)) { plexUrl = it }
                        SettingFieldCard("Plex token (optional on LAN)", plexToken, if (s.plexToken.isNotEmpty()) "saved · type to replace" else "leave blank on open LAN", Modifier.weight(1f), secret = true) { plexToken = it }
                        SettingFieldCard("TV wake entity (androidtv_remote)", plexTv, "media_player.living_room_tv_remote", Modifier.weight(1f)) { plexTv = it }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SettingFieldCard("Android TV ADB entity", plexAdb, "media_player.living_room_android_tv", Modifier.weight(1f)) { plexAdb = it }
                        SettingFieldCard("Fallback Plex player entity", plexPlay, "media_player.plex_tv", Modifier.weight(1f)) { plexPlay = it }
                        StatusCard(
                            title = "Plex browser on TV tab",
                            detail = when {
                                demo -> "Demo library active (Movies · TV · MTV · On Deck)"
                                plexUrl.isBlank() -> "Enter a LAN or HTTPS Plex server URL to browse"
                                plexAdb.isNotBlank() -> "Cold-TV wake + CEC + Plex deep link ready"
                                else -> "Using HA media_player.play_media fallback"
                            },
                            sub = null,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                4 -> { // MQTT
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SettingToggleRow("Publish ultrabar/ topics", "Status, radar presence, cube presses to HA", mqttOn, Modifier.weight(1f)) { mqttOn = it }
                        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SettingFieldCard("Broker host", mqttHost, "mqtt.local", Modifier.weight(1.4f).fillMaxHeight()) { mqttHost = it }
                            SettingFieldCard("Port", mqttPort, "1883", Modifier.weight(0.6f).fillMaxHeight()) { mqttPort = it.filter(Char::isDigit).take(5) }
                        }
                        SettingFieldCard("Broker user", mqttUser, "broker user", Modifier.weight(1f)) { mqttUser = it }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SettingFieldCard("Broker password", mqttPass, if (s.mqttPassword.isNotEmpty()) "saved · type to replace" else "broker password", Modifier.weight(1f), secret = true) { mqttPass = it }
                        val lines = if (s.demo) listOf("Not published while Demo house is on") else extras.mqttLines.ifEmpty { listOf("Waiting for MQTT broker") }
                        StatusCard("MQTT status", lines.first(), lines.drop(1).joinToString(" · ").ifBlank { null }, Modifier.weight(1.8f))
                    }
                }

                5 -> { // VivoCube
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SettingToggleRow("Info cube", "Show next alarm, calendar and alerts on VivoCube", cubeOn, Modifier.weight(1f)) { cubeOn = it }
                        SettingToggleRow("Hold Door card to let in", "Gated to 60 s after intercom ring", cubeLetIn, Modifier.weight(1f)) { cubeLetIn = it }
                        SettingToggleRow("Zero-upload layer switching", "Use :7431 hub pairing to avoid upload callback leak", cubeLayers, Modifier.weight(1f)) { cubeLayers = it }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SettingFieldCard("Cube serial (16 hex)", cubeSerial, "0000000000000000", Modifier.weight(1.1f).fillMaxHeight()) {
                                cubeSerial = it.filter(Char::isLetterOrDigit).take(16)
                            }
                            val cs = extras.cube
                            Column(
                                Modifier.weight(0.9f).fillMaxHeight().clip(Round10).background(CardBg).border(1.dp, CardBorder, Round10)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Txt("Hub pairing (:7431)", T.body(12.sp), p.mute)
                                CenterBox(
                                    Modifier.fillMaxWidth().height(36.dp).clip(Round10)
                                        .background(if (cs?.paired == true) p.raised else p.accent)
                                        .tap(extras.onPairCube != null) { extras.onPairCube?.invoke() },
                                ) {
                                    Txt(if (cs?.paired == true) "Paired · pair again" else "Pair with the bar", T.label(13.sp, FontWeight.Bold),
                                        if (cs?.paired == true) p.ink else p.onAccent)
                                }
                            }
                        }
                        val cs = extras.cube
                        StatusCard(
                            title = "VivoCube status",
                            detail = cs?.let { "Card: ${it.card} · On cube: ${it.shown} · ${it.uploads} uploads this run" } ?: "Not started",
                            sub = cs?.let { (listOf(it.line) + it.recent.takeLast(1)).filter(String::isNotBlank).joinToString(" · ") },
                            modifier = Modifier.weight(1.1f),
                        )
                    }
                }

                6 -> { // Apps
                    val left = s.apps.indices.filter { it % 2 == 0 }
                    val right = s.apps.indices.filter { it % 2 == 1 }
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        left.forEach { i ->
                            val t = s.apps[i]
                            SettingFieldCard(t.label, pkgs[i].value, if (t.pkg == "home") "home = LineOS home" else "Android package name", Modifier.weight(1f)) { pkgs[i].value = it }
                        }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        right.forEach { i ->
                            val t = s.apps[i]
                            SettingFieldCard(t.label, pkgs[i].value, if (t.pkg == "home") "home = LineOS home" else "Android package name", Modifier.weight(1f)) { pkgs[i].value = it }
                        }
                    }
                }
            }
        }
    }
}

/** Split-row toggle card: title + short subtitle on the left, explicit `✓ ON` / `OFF` pill on the right. */
@Composable
private fun SettingToggleRow(title: String, subtitle: String, on: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    val p = LocalPalette.current
    Row(
        modifier.fillMaxWidth().clip(Round10).background(CardBg).border(1.dp, CardBorder, Round10)
            .tap { onChange(!on) }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Txt(title, T.label(16.sp, FontWeight.Bold), p.ink)
            Txt(subtitle, T.body(13.sp), p.mute)
        }
        Row(
            Modifier.clip(SettingsPill).background(if (on) p.accent else p.raised).padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (on) Icon(Icons.Rounded.Check, null, Modifier.size(16.dp), tint = p.onAccent)
            Txt(if (on) "ON" else "OFF", T.label(14.sp, FontWeight.ExtraBold), if (on) p.onAccent else p.mute)
        }
    }
}

/** Clean full-width input field card with crisp label and recessed input well. */
@Composable
private fun SettingFieldCard(
    label: String,
    value: String,
    hint: String,
    modifier: Modifier = Modifier,
    secret: Boolean = false,
    onChange: (String) -> Unit,
) {
    val p = LocalPalette.current
    Column(
        modifier.fillMaxWidth().clip(Round10).background(CardBg).border(1.dp, CardBorder, Round10)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Txt(label, T.body(12.sp), p.mute)
        Box(
            Modifier.fillMaxWidth().height(34.dp).clip(RoundedCornerShape(8.dp)).background(FieldBg)
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty()) Txt(hint, T.body(14.sp), p.mute.copy(alpha = 0.65f))
            BasicTextField(
                value, onChange, singleLine = true,
                textStyle = T.body(14.sp).copy(color = p.ink),
                cursorBrush = SolidColor(p.accent),
                visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else KeyboardType.Uri, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun StatusCard(title: String, detail: String, sub: String?, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Column(
        modifier.fillMaxWidth().clip(Round10).background(CardBg).border(1.dp, CardBorder, Round10)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Txt(title, T.label(16.sp, FontWeight.Bold), p.ink)
        Spacer(Modifier.height(3.dp))
        Txt(detail, T.body(13.sp), p.accent, maxLines = 2)
        if (!sub.isNullOrBlank()) {
            Spacer(Modifier.height(2.dp))
            Txt(sub, T.body(12.sp), p.mute, maxLines = 2)
        }
    }
}
