package cloud.baes.ultrabar.cube

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CubeLinkTest {
    @Test fun propertyNineValue() {
        assertEquals(0x0002_00C9L, HubProtocol.layerValue(2, 201))
        assertEquals((6L shl 16) or 601L, HubProtocol.layerValue(6, 601))
    }

    @Test fun requestShapes() {
        val w = Json.parseToJsonElement(HubProtocol.write(7, "0000000000000001", 256, 9, HubProtocol.layerValue(3, 301))).jsonObject
        assertEquals("7", w["id"]!!.jsonPrimitive.content)
        assertEquals(30201, w["act"]!!.jsonPrimitive.int)
        val d = w["data"]!!.jsonObject
        assertEquals("0000000000000001", d["serialNo"]!!.jsonPrimitive.content)
        assertEquals(256, d["deviceId"]!!.jsonPrimitive.int)
        assertEquals(9, d["propertyId"]!!.jsonPrimitive.int)
        assertEquals((3L shl 16) or 301L, d["value"]!!.jsonPrimitive.long)
        // auth carries the token as a bare string
        val a = Json.parseToJsonElement(HubProtocol.auth(2, "tok")).jsonObject
        assertEquals(100, a["act"]!!.jsonPrimitive.int); assertEquals("tok", a["data"]!!.jsonPrimitive.content)
        val p = Json.parseToJsonElement(HubProtocol.pair(1, "uuid", "BÆO Bar")).jsonObject
        assertEquals(101, p["act"]!!.jsonPrimitive.int); assertEquals("BÆO Bar", p["data"]!!.jsonObject["name"]!!.jsonPrimitive.content)
    }

    @Test fun pairReplyNeedsApproval() {
        val ok = HubProtocol.parse("""{"id":"1","act":101,"code":200,"data":{"state":1,"token":"abc"}}""")!!
        assertEquals("abc", HubProtocol.token(ok))
        assertNull(HubProtocol.token(HubProtocol.parse("""{"id":"1","code":200,"data":{"state":0,"token":"abc"}}""")!!))
        assertNull(HubProtocol.token(HubProtocol.parse("""{"id":"1","code":403,"data":{"state":false}}""")!!))
        assertEquals("t", HubProtocol.token(HubProtocol.parse("""{"id":"1","data":{"state":true,"token":"t"}}""")!!))
        assertNull(HubProtocol.parse("not json"))
    }

    @Test fun uploadReplies() {
        assertTrue(UploadReply(200, "ok").ok)
        assertTrue(UploadReply(-1, "").exhausted)
        assertEquals("cube not on Wi-Fi", UploadReply(4, "").describe())
    }

    @Test fun leakGuardCountsPerLauncherRun() {
        val g = LeakGuard(budget = 3)
        g.launcherPid(4988)
        repeat(3) { assertNull(g.refuse(null)); g.counted() }
        assertNotNull(g.refuse(null))
        g.launcherPid(4988) // same launcher: still spent
        assertNotNull(g.refuse(null))
        g.launcherPid(5120) // launcher restarted: callbacks gone
        assertNull(g.refuse(null))
        repeat(3) { g.counted() }
        g.boot(1_000); assertNull(g.refuse(null)) // a reboot too
        // With dumpsys, the real UID 1000 count decides.
        repeat(5) { g.counted() }
        assertNull(g.refuse(40))
        assertNotNull(g.refuse(80))
    }

    @Test fun countsUid1000RequestsInDumpsys() {
        val dump = """
            Active default network: 100
            Network Requests:
              uid/pid:1000/806 activeRequest: null callbackRequest: 3 asUid: 1000 NetworkRequest [ TRACK_DEFAULT id=3 ]
              uid/pid:1000/4988 activeRequest: null callbackRequest: 90 asUid: 1000 NetworkRequest [ REQUEST id=90 ]
              uid/pid:10077/5100 activeRequest: null callbackRequest: 91 asUid: 10077 NetworkRequest [ TRACK_DEFAULT id=91 ]
              uid/pid:1000/4988 activeRequest: null callbackRequest: 92 asUid: 1000 NetworkRequest [ REQUEST id=92 ]
            Network Offers:
              uid/pid:1000/806 something
        """.trimIndent()
        assertEquals(3, countUid1000(dump))
        assertNull(countUid1000("no such section"))
    }
}
