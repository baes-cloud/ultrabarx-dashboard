package cloud.baes.ultrabar.core

import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Where the HA token may be sent. Plain http (ws://) only to a LAN host, so the token never
 * crosses the internet in the clear; https (wss://) anywhere.
 */
object UrlPolicy {
    fun host(url: String): String? = runCatching { URI(url.trim()).host?.lowercase()?.trimEnd('.') }.getOrNull()

    fun isLanHost(h: String): Boolean {
        val parts = h.split('.')
        if (parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }) {
            val (a, b) = parts[0].toInt() to parts[1].toInt()
            return a == 10 || a == 127 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 169 && b == 254)
        }
        if (h == "localhost" || !h.contains('.')) return true // single-label LAN names
        return h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".home.arpa") || h.endsWith(".internal")
    }

    /** Null if [url] is fine for the token, else why not. Blank is fine (not configured). */
    fun problem(url: String): String? {
        val u = url.trim()
        if (u.isEmpty()) return null
        val scheme = runCatching { URI(u).scheme?.lowercase() }.getOrNull()
        val h = host(u) ?: return "HA URL needs to look like http://homeassistant.local:8123"
        return when (scheme) {
            "https" -> null
            "http" -> if (isLanHost(h)) null else "Plain http only to a LAN address; use https for $h"
            else -> "HA URL must start with http:// or https://"
        }
    }
}

/**
 * Applies what was typed in Settings. Secrets are never shown back, so a blank secret field
 * keeps the stored one, but only while it still goes to the same server: change the HA host
 * and the old token is dropped (it must be typed again), change the broker and its password is.
 * That stops anyone at the coffee table from re-pointing a saved token at their own laptop.
 */
object SettingsEdit {
    data class Result(val settings: Settings?, val error: String?, val notes: List<String> = emptyList())

    fun apply(old: Settings, edited: Settings, typedToken: String, typedMqttPassword: String, typedPlexToken: String = ""): Result {
        UrlPolicy.problem(edited.haUrl)?.let { return Result(null, it) }
        UrlPolicy.problem(edited.plexUrl)?.let { return Result(null, it.replace("HA URL", "Plex URL")) }
        val notes = mutableListOf<String>()
        val sameHa = UrlPolicy.host(old.haUrl) == UrlPolicy.host(edited.haUrl)
        val token = when {
            typedToken.isNotBlank() -> typedToken.trim()
            sameHa -> old.token
            else -> "".also { if (old.token.isNotEmpty()) notes += "HA server changed: token cleared, enter the new one" }
        }
        val sameBroker = old.mqttHost.trim().equals(edited.mqttHost.trim(), ignoreCase = true) && old.mqttUser.trim() == edited.mqttUser.trim()
        val mqttPass = when {
            typedMqttPassword.isNotEmpty() -> typedMqttPassword
            sameBroker -> old.mqttPassword
            else -> "".also { if (old.mqttPassword.isNotEmpty()) notes += "Broker changed: MQTT password cleared" }
        }
        val samePlex = UrlPolicy.host(old.plexUrl) == UrlPolicy.host(edited.plexUrl)
        val plexTok = when {
            typedPlexToken.isNotBlank() -> typedPlexToken.trim()
            samePlex -> old.plexToken
            else -> "".also { if (old.plexToken.isNotEmpty()) notes += "Plex server changed: Plex token cleared" }
        }
        return Result(edited.copy(haUrl = edited.haUrl.trim(), token = token, mqttPassword = mqttPass, plexUrl = edited.plexUrl.trim(), plexToken = plexTok), null, notes)
    }
}

/** Where the PIN's salted hash is kept (SharedPreferences on the bar, a map in tests). */
interface PinVault {
    var pinHash: String?
    var pinSalt: String?
}

/**
 * Settings PIN, set on first open. Only a salted SHA-256 is stored. Five wrong tries lock it
 * for a minute. Forgotten: `adb shell pm clear cloud.baes.ultrabar` (wipes the token too), or
 * push import.json with "reset_pin": true.
 */
class PinLock(private val vault: PinVault, private val clock: () -> Long = { System.currentTimeMillis() }) {
    companion object {
        const val MIN_LEN = 4
        const val MAX_LEN = 8
        const val MAX_TRIES = 5
        const val LOCKOUT_MS = 60_000L
    }

    private var wrong = 0
    private var lockedUntil = 0L

    val hasPin: Boolean get() = !vault.pinHash.isNullOrEmpty()
    fun lockedForMs(): Long = (lockedUntil - clock()).coerceAtLeast(0)

    fun set(pin: String): Boolean {
        if (pin.length !in MIN_LEN..MAX_LEN || !pin.all { it.isDigit() }) return false
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        vault.pinSalt = salt
        vault.pinHash = hash(salt, pin)
        wrong = 0
        return true
    }

    fun check(pin: String): Boolean {
        if (!hasPin) return false
        if (lockedForMs() > 0) return false
        val ok = MessageDigest.isEqual(hash(vault.pinSalt ?: "", pin).toByteArray(), (vault.pinHash ?: "").toByteArray())
        if (ok) { wrong = 0; return true }
        if (++wrong >= MAX_TRIES) { wrong = 0; lockedUntil = clock() + LOCKOUT_MS }
        return false
    }

    fun clear() { vault.pinHash = null; vault.pinSalt = null }

    private fun hash(salt: String, pin: String): String =
        MessageDigest.getInstance("SHA-256").digest((salt + ":" + pin).toByteArray()).joinToString("") { "%02x".format(it) }
}
