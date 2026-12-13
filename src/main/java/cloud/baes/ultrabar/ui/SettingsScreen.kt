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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cloud.baes.ultrabar.core.Settings
import cloud.baes.ultrabar.core.SettingsEdit
import cloud.baes.ultrabar.core.TvVolumeTarget
import cloud.baes.ultrabar.ha.ConnState
import cloud.baes.ultrabar.cube.CubeStatus

/** Live status for the MQTT and VivoCube sections (B9), and the cube's Pair button. */
data class SettingsExtras(
    val mqttLines: List<String> = emptyList(),
    val cube: CubeStatus? = null,
    val onPairCube: (() -> Unit)? = null,
)

/**
 * HA URL + token entered on the device (or pushed once with import.json, see README). The
 * stored token is never shown: the field starts empty and a blank field keeps the old one,
 * unless the HA host changed (then it is cleared, see [SettingsEdit]). Same for the MQTT
 * password. Reached only by holding the wordmark and then the PIN.
 */
@Composable
fun SettingsScreen(s: Settings, conn: ConnState, statusLines: List<String>, onSave: (Settings) -> Unit, onClose: () -> Unit,
                   extras: SettingsExtras = SettingsExtras()) {
    val p = LocalPalette.current
    var url by remember { mutableStateOf(s.haUrl) }
    var token by remember { mutableStateOf("") }
    var demo by remember { mutableStateOf(s.demo) }
    var keyboard by remember { mutableStateOf(s.keyboardModules) }
    var background by remember { mutableStateOf(s.keysInBackground) }
    var boot by remember { mutableStateOf(s.launchOnBoot) }
    var saverSec by remember { mutableStateOf(s.screensaverSec) }
    val pkgs = remember { s.apps.map { mutableStateOf(it.pkg) } }
    var ptt by remember { mutableStateOf(s.voicePtt) }
    var wake by remember { mutableStateOf(s.wakeWord) }
    var reply by remember { mutableStateOf(s.voiceReplyOnBar) }
    var pipeline by remember { mutableStateOf(s.assistPipeline) }
    var sounds by remember { mutableStateOf(s.alertSounds) }
    var tvTarget by remember { mutableStateOf(s.tvVolumeTarget) }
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
            mqttEnabled = mqttOn, mqttHost = mqttHost.trim(), mqttPort = mqttPort.trim().toIntOrNull() ?: 1883, mqttUser = mqttUser.trim(),
            cubeEnabled = cubeOn, cubeLayers = cubeLayers, cubeLetIn = cubeLetIn,
            cubeSerial = cubeSerial.trim().uppercase().takeIf { Regex("[0-9A-F]{16}").matches(it) } ?: s.cubeSerial,
        )
        val r = SettingsEdit.apply(s, edited, token, mqttPass)
        if (r.settings == null) { error = r.error; return }
        onSave(r.settings)
        onClose()
    }

    Column(Modifier.fillMaxSize().frost(Color(0x8C171B1E)).padding(8.dp)) {
        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Txt("Settings", T.headline(18.sp), p.ink, Modifier.padding(start = 6.dp))
            Txt(error ?: "${connLabel(conn)} · ${if (s.token.isNotEmpty()) "token saved" else "no token"}", T.body(13.sp), if (error != null) p.rose else p.mute, Modifier.weight(1f))
            Chip("Cancel", Modifier.width(110.dp).fillMaxHeight(), titleSize = 15) { onClose() }
            Chip("Save", Modifier.width(110.dp).fillMaxHeight(), titleSize = 15, look = ChipLook.SELECTED) { save() }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Section("Home Assistant", Modifier.weight(1.1f)) {
                Field("HA URL", url, "http://homeassistant.local:8123") { url = it }
                Field("Token of the ultrabar user", token, if (s.token.isNotEmpty()) "saved: type to replace" else "long-lived token", secret = true) { token = it }
                Toggle("Demo house (nothing real moves)", demo) { demo = it }
            }
            Section("Bar", Modifier.weight(1f)) {
                Toggle("Keyboard as knob/keys", keyboard) { keyboard = it }
                Toggle("Knob/keys while another app is open", background) { background = it }
                Toggle("Bring up after boot", boot) { boot = it }
                Txt("Screensaver after (dims more at night)", T.body(12.sp), p.mute)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(60 to "1m", 180 to "3m", 300 to "5m", 600 to "10m", 0 to "Off").forEach { (v, l) ->
                        Chip(l, Modifier.weight(1f).height(40.dp), titleSize = 13, look = if (saverSec == v) ChipLook.SELECTED else ChipLook.PLAIN) { saverSec = v }
                    }
                }
                statusLines.forEach { Txt(it, T.body(11.sp), p.mute, maxLines = 2) }
            }
            Section("Voice, alerts, TV knob", Modifier.weight(1.1f)) {
                Toggle("Push-to-talk (hold the small top key)", ptt) { ptt = it }
                Toggle("Wake word (mic always open)", wake) { wake = it }
                Toggle("Spoken reply on the bar", reply) { reply = it }
                Field("Assist pipeline (local only)", pipeline, Settings.DEFAULT_PIPELINE) { pipeline = it }
                Toggle("Alert sounds on the bar", sounds) { sounds = it }
                Txt("TV page knob turns", T.body(12.sp), p.mute)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TvVolumeTarget.entries.forEach { t ->
                        Chip(t.label, Modifier.weight(1f).height(40.dp), titleSize = 13, look = if (tvTarget == t) ChipLook.SELECTED else ChipLook.PLAIN) { tvTarget = t }
                    }
                }
            }
            Section("MQTT status to HA", Modifier.weight(1f)) {
                Toggle("Publish ultrabar/ topics", mqttOn) { mqttOn = it }
                Field("Broker host", mqttHost, "mqtt.local") { mqttHost = it }
                Field("Port", mqttPort, "1883") { mqttPort = it.filter { ch -> ch.isDigit() }.take(5) }
                Field("User", mqttUser, "broker user") { mqttUser = it }
                Field("Password", mqttPass, if (s.mqttPassword.isNotEmpty()) "saved: type to replace" else "broker password", secret = true) { mqttPass = it }
                if (s.demo) Txt("Not published in demo mode", T.body(11.sp), p.mute)
                extras.mqttLines.forEach { Txt(it, T.body(11.sp), p.mute, maxLines = 3) }
            }
            Section("VivoCube info cube", Modifier.weight(1f)) {
                Toggle("Info cube", cubeOn) { cubeOn = it }
                Toggle("Hold Door card to let in", cubeLetIn) { cubeLetIn = it }
                Toggle("Layer switching", cubeLayers) { cubeLayers = it }
                Field("Cube serial", cubeSerial, "16-char hex serial") { cubeSerial = it.filter { ch -> ch.isLetterOrDigit() }.take(16) }
                val cs = extras.cube
                extras.onPairCube?.let { pair ->
                    Chip(if (cs?.paired == true) "Paired · pair again" else "Pair with the bar", Modifier.fillMaxWidth().height(44.dp), titleSize = 14,
                        look = if (cs?.paired == true) ChipLook.PLAIN else ChipLook.SELECTED) { pair() }
                    Txt("Then tap Approve on the bar within 30 s", T.body(11.sp), p.mute)
                }
                if (cs != null) {
                    Txt("Card ${cs.card} · on cube ${cs.shown} · ${cs.uploads} uploads this launcher run", T.body(11.sp), p.mute, maxLines = 2)
                    Txt(cs.line, T.body(11.sp), p.mute, maxLines = 2)
                    cs.recent.takeLast(3).forEach { Txt(it, T.body(11.sp), p.mute, maxLines = 2) }
                }
            }
            Section("Apps page packages", Modifier.weight(0.9f)) {
                s.apps.forEachIndexed { i, t ->
                    Field(t.label, pkgs[i].value, if (t.pkg == "home") "home = LineOS home" else "package name") { pkgs[i].value = it }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, modifier: Modifier, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Column(modifier.fillMaxHeight().clip(Round12).background(p.glass).padding(10.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Txt(title, T.headline(15.sp), p.ink)
        content()
    }
}

@Composable
private fun Field(label: String, value: String, hint: String, secret: Boolean = false, onChange: (String) -> Unit) {
    val p = LocalPalette.current
    Column {
        Txt(label, T.body(12.sp), p.mute)
        Box(Modifier.fillMaxWidth().height(40.dp).clip(Round10).background(p.glass).border(1.dp, p.edge, Round10).padding(horizontal = 10.dp),
            contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Txt(hint, T.body(14.sp), p.mute.copy(alpha = 0.7f))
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
private fun Toggle(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Chip("$label · ${if (on) "on" else "off"}", Modifier.fillMaxWidth().height(44.dp), titleSize = 14,
        look = if (on) ChipLook.SELECTED else ChipLook.PLAIN) { onChange(!on) }
}
