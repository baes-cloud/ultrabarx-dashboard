package cloud.baes.ultrabar.ha

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class HaClientTest {
    class FakeWs(private val req: Request) : WebSocket {
        val sent = mutableListOf<String>()
        override fun request() = req
        override fun queueSize() = 0L
        override fun send(text: String): Boolean { sent += text; return true }
        override fun send(bytes: ByteString) = true
        override fun close(code: Int, reason: String?) = true
        override fun cancel() {}
    }

    /** Hands out fake sockets; optionally fails synchronously inside newWebSocket, like OkHttp with no network. */
    class FakeFactory(var failInline: Boolean = false) : WebSocket.Factory {
        val sockets = mutableListOf<FakeWs>()
        val listeners = mutableListOf<WebSocketListener>()
        override fun newWebSocket(request: Request, listener: WebSocketListener): WebSocket {
            val ws = FakeWs(request)
            sockets += ws; listeners += listener
            if (failInline) listener.onFailure(ws, IOException("no route"), null)
            return ws
        }
    }

    private val ids = setOf("light.a", "light.b")

    @Test fun failureBeforeNewWebSocketReturnsIsNotLost() {
        val f = FakeFactory(failInline = true)
        val c = HaClient("http://homeassistant.local:8123", "t", ids, wsFactory = f, scope = TestScope())
        c.connect()
        // The old client stayed CONNECTING forever here.
        assertEquals(ConnState.ERROR, c.connection.value)
    }

    @Test fun staleCallbacksFromAnOlderSocketAreIgnored() {
        val f = FakeFactory()
        val c = HaClient("http://h:8123", "t", ids, wsFactory = f, scope = TestScope())
        c.connect(); c.connect()
        f.listeners[0].onFailure(f.sockets[0], IOException("old"), null)
        assertEquals(ConnState.CONNECTING, c.connection.value)
    }

    private fun seedClient(scope: TestScope, f: FakeFactory = FakeFactory()): Pair<HaClient, FakeWs> {
        val c = HaClient("http://h:8123", "secret", ids, wsFactory = f, scope = scope)
        c.connect()
        val ws = f.sockets.last()
        c.handleMessage(ws, """{"type":"auth_required"}""")
        assertTrue(ws.sent.last().contains("\"access_token\":\"secret\""))
        c.handleMessage(ws, """{"type":"auth_ok"}""")
        assertEquals(ConnState.CONNECTED, c.connection.value)
        return c to ws
    }

    private fun subId(ws: FakeWs): Int = ws.sent.map { Json.parseToJsonElement(it).jsonObject }
        .last { it["type"]?.jsonPrimitive?.content == "subscribe_entities" }["id"]!!.jsonPrimitive.int

    @Test fun seedThenDiffs() {
        val scope = TestScope()
        val (c, ws) = seedClient(scope)
        val sub = Json.parseToJsonElement(ws.sent.last()).jsonObject
        assertEquals("subscribe_entities", sub["type"]!!.jsonPrimitive.content)
        assertTrue(sub.toString().contains("light.a"))
        val id = subId(ws)
        c.handleMessage(ws, """{"id":$id,"type":"event","event":{"a":{"light.a":{"s":"on","a":{"brightness":100},"lc":1.0}}}}""")
        assertEquals("on", c.entities.value["light.a"]!!.state)
        c.handleMessage(ws, """{"id":$id,"type":"event","event":{"c":{"light.a":{"+":{"s":"off","a":{"x":1}},"-":{"a":["brightness"]}}}}}""")
        scope.advanceUntilIdle()
        val a = c.entities.value["light.a"]!!
        assertEquals("off", a.state)
        assertFalse(a.attributes.containsKey("brightness"))
        assertEquals(JsonPrimitive(1), a.attributes["x"])
    }

    @Test fun cacheArrivingAfterTheSeedNeverOverwritesIt() {
        val scope = TestScope()
        val (c, ws) = seedClient(scope)
        val id = subId(ws)
        c.handleMessage(ws, """{"id":$id,"type":"event","event":{"a":{"light.a":{"s":"on","a":{},"lc":1.0}}}}""")
        c.applyCached(mapOf("light.a" to EntityState("light.a", "off"), "light.b" to EntityState("light.b", "off")))
        assertEquals("on", c.entities.value["light.a"]!!.state)
        assertEquals(null, c.entities.value["light.b"]) // ignored entirely once seeded
    }

    @Test fun cacheBeforeTheSeedFillsGapsOnly() {
        val c = HaClient("http://h:8123", "t", ids, wsFactory = FakeFactory(), scope = TestScope())
        c.applyCached(mapOf("light.a" to EntityState("light.a", "off"), "sensor.not_watched" to EntityState("sensor.not_watched", "1")))
        assertEquals("off", c.entities.value["light.a"]!!.state)
        assertEquals(null, c.entities.value["sensor.not_watched"])
    }

    @Test fun callsWhileOfflineAreRefusedNotQueued() = runTest {
        val f = FakeFactory(failInline = true)
        val c = HaClient("http://h:8123", "t", ids, wsFactory = f, scope = backgroundScope)
        val got = mutableListOf<CallOutcome>()
        backgroundScope.launch { c.outcomes.collect { got += it } }
        runCurrent()
        c.connect()
        c.call(ServiceCall("light", "toggle", "light.a"))
        runCurrent()
        assertEquals(1, got.size)
        assertFalse(got[0].ok)
        assertTrue(f.sockets.all { s -> s.sent.none { it.contains("call_service") } })
    }

    @Test fun callServiceShape() {
        val scope = TestScope()
        val (c, ws) = seedClient(scope)
        c.call(ServiceCall("script", "rotary_volume", null, mapOf("entity" to "media_player.club", "level" to 0.34, "delta" to 0.02)))
        val m = Json.parseToJsonElement(ws.sent.last()).jsonObject
        assertEquals("call_service", m["type"]!!.jsonPrimitive.content)
        assertEquals("rotary_volume", m["service"]!!.jsonPrimitive.content)
        assertEquals(0.34, (m["service_data"] as JsonObject)["level"]!!.jsonPrimitive.content.toDouble(), 1e-9)
        assertFalse(m.containsKey("target"))
    }

    @Test fun wsUrl() {
        assertEquals("ws://homeassistant.local:8123/api/websocket", HaClient.toWebSocketUrl("http://homeassistant.local:8123/"))
        assertEquals("wss://ha.example/api/websocket", HaClient.toWebSocketUrl("https://ha.example"))
    }
}
