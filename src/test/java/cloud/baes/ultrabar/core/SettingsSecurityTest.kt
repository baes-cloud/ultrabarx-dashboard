package cloud.baes.ultrabar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSecurityTest {
    @Test fun plainHttpOnlyOnTheLan() {
        assertNull(UrlPolicy.problem("http://10.1.2.3:8123"))
        assertNull(UrlPolicy.problem("http://192.168.1.5:8123"))
        assertNull(UrlPolicy.problem("http://172.20.0.2:8123"))
        assertNull(UrlPolicy.problem("http://homeassistant.local:8123"))
        assertNull(UrlPolicy.problem("http://homeassistant:8123"))
        assertNull(UrlPolicy.problem("https://glitterhaus.example.org"))
        assertNull(UrlPolicy.problem(""))
        assertNotNull(UrlPolicy.problem("http://glitterhaus.example.org"))
        assertNotNull(UrlPolicy.problem("http://8.8.8.8:8123"))
        assertNotNull(UrlPolicy.problem("http://172.32.0.1:8123"))
        assertNotNull(UrlPolicy.problem("ftp://192.168.1.20"))
        assertNotNull(UrlPolicy.problem("192.168.1.20:8123"))
    }

    private val old = Settings(haUrl = "http://homeassistant.local:8123", token = "SAVED", mqttHost = "mqtt.local", mqttUser = "bar", mqttPassword = "MQ")

    @Test fun blankTokenKeepsTheSavedOneOnlyForTheSameHost() {
        val same = SettingsEdit.apply(old, old.copy(haUrl = "http://homeassistant.local:8123/"), "", "")
        assertEquals("SAVED", same.settings!!.token)
        val moved = SettingsEdit.apply(old, old.copy(haUrl = "http://other-ha.local:8123"), "", "")
        assertEquals("", moved.settings!!.token)
        assertTrue(moved.notes.any { it.contains("token cleared") })
        val retyped = SettingsEdit.apply(old, old.copy(haUrl = "http://other-ha.local:8123"), " NEW ", "")
        assertEquals("NEW", retyped.settings!!.token)
    }

    @Test fun refusesATokenOverPlainHttpToTheInternet() {
        val r = SettingsEdit.apply(old, old.copy(haUrl = "http://evil.example.com"), "", "")
        assertNull(r.settings); assertNotNull(r.error)
    }

    @Test fun brokerChangeDropsTheMqttPassword() {
        assertEquals("MQ", SettingsEdit.apply(old, old, "", "").settings!!.mqttPassword)
        assertEquals("", SettingsEdit.apply(old, old.copy(mqttHost = "other-mqtt.local"), "", "").settings!!.mqttPassword)
        assertEquals("", SettingsEdit.apply(old, old.copy(mqttUser = "other"), "", "").settings!!.mqttPassword)
        assertEquals("NEWPW", SettingsEdit.apply(old, old.copy(mqttHost = "other-mqtt.local"), "", "NEWPW").settings!!.mqttPassword)
    }

    @Test fun plexUrlPolicyAndTokenClearingOnHostChange() {
        val withPlex = old.copy(plexUrl = "http://plex.local:32400", plexToken = "PLEXTOK")
        assertEquals("PLEXTOK", SettingsEdit.apply(withPlex, withPlex, "", "", "").settings!!.plexToken)
        assertEquals("", SettingsEdit.apply(withPlex, withPlex.copy(plexUrl = "http://other-plex.local:32400"), "", "", "").settings!!.plexToken)
        assertEquals("NEWPLEX", SettingsEdit.apply(withPlex, withPlex.copy(plexUrl = "http://other-plex.local:32400"), "", "", "NEWPLEX").settings!!.plexToken)
        val bad = SettingsEdit.apply(withPlex, withPlex.copy(plexUrl = "http://evil.example.com:32400"), "", "", "")
        assertNull(bad.settings); assertNotNull(bad.error)
    }

    private class MapVault : PinVault { override var pinHash: String? = null; override var pinSalt: String? = null }

    @Test fun pinStoresOnlyASaltedHashAndLocksOut() {
        var now = 0L
        val v = MapVault()
        val p = PinLock(v) { now }
        assertFalse(p.hasPin)
        assertFalse(p.set("12")) // too short
        assertFalse(p.set("12ab"))
        assertTrue(p.set("4321"))
        assertTrue(p.hasPin)
        assertFalse(v.pinHash!!.contains("4321"))
        assertTrue(p.check("4321"))
        repeat(PinLock.MAX_TRIES) { assertFalse(p.check("0000")) }
        assertTrue(p.lockedForMs() > 0)
        assertFalse(p.check("4321")) // locked even with the right PIN
        now += PinLock.LOCKOUT_MS
        assertTrue(p.check("4321"))
    }
}
