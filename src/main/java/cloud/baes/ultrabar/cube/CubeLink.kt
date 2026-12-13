package cloud.baes.ultrabar.cube

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/** The bar's reply to an upload. 200 = the cube acknowledged; it does not prove the picture is up. */
data class UploadReply(val state: Int, val msg: String) {
    val ok: Boolean get() = state == 200
    /** {"state":-1} with no msg: LineOS's leaked upload callbacks ran out (needs a launcher restart). */
    val exhausted: Boolean get() = state == -1 && msg.isBlank()
    fun describe(): String = when {
        ok -> "acknowledged by the cube"
        exhausted -> "launcher out of upload slots (state -1)"
        state == 1 -> "cube busy"
        state == 2 || state == 4 -> "cube not on Wi-Fi"
        state == -1 -> "no reply from the cube within 5 s"
        else -> "state $state ${msg.take(60)}"
    }
}

/** What [InfoCube] needs from the bar. The real one is [BarCubeTransport]; tests use a fake. */
interface CubeTransport {
    /** `POST :8080/upload?serialNo=` (the bar tells the cube to fetch it). */
    suspend fun upload(serial: String, pkg: ByteArray): UploadReply
    /** True once paired with the bar's :7431 hub (Bae approved it on the bar). */
    val paired: Boolean
    /** Property 9 = (layer << 16) | widget over :7431: the cube switches cards with no upload. */
    suspend fun showLayer(serial: String, layer: Int, widget: Int): Boolean
    /** Live network requests held by UID 1000 (the leak), or null if we can't read them. */
    suspend fun uid1000Requests(): Int? = null
}

/**
 * The upload leak (B7, vivocube/README.md): on LineOS 1.0.10 every `/upload?serialNo=` leaves a
 * network callback registered in the launcher, which runs as UID 1000 (system_server's UID);
 * Android caps that UID at 100 requests. So the app keeps its own budget per launcher run:
 *
 *  - with `dumpsys connectivity` readable (DUMP granted), stop at [uidCap] UID 1000 requests;
 *  - otherwise count our own uploads since the launcher's pid last changed (or the bar booted)
 *    and stop at [budget], leaving room for system_server's own ~10 and B7's few.
 *
 * Over budget the cube keeps its last card; layer switches still work (they don't upload).
 */
class LeakGuard(private val store: Store = MemoryStore(), val budget: Int = 40, val uidCap: Int = 80) {
    interface Store { var pid: Int; var bootMin: Long; var count: Int }
    class MemoryStore : Store { override var pid = 0; override var bootMin = 0L; override var count = 0 }

    val count: Int get() = store.count

    /** The launcher's pid from its log lines: a new pid = a fresh launcher with no leaked callbacks. */
    fun launcherPid(pid: Int) { if (pid != store.pid) { store.pid = pid; store.count = 0 } }

    /** Boot time in minutes (wall clock - uptime): a reboot also clears the leak. */
    fun boot(bootMin: Long) { if (kotlin.math.abs(bootMin - store.bootMin) > 2) { store.bootMin = bootMin; store.count = 0 } }

    /** Null = go ahead, else why not. */
    fun refuse(uid1000: Int?): String? = when {
        uid1000 != null && uid1000 >= uidCap -> "UID 1000 holds $uid1000 network requests (cap 100), no uploads until the launcher restarts"
        uid1000 == null && store.count >= budget -> "$budget uploads this launcher run, no more until it restarts or the bar reboots"
        else -> null
    }

    fun counted() { store.count = store.count + 1 }
}

/**
 * The bar's :7431 hub protocol (community/UltraWorkspaceMac PROTOCOL.md, LineOS 1.0.9/1.0.10):
 * TLS 1.3, one JSON object per line, `{"id":"<n>","act":<int>,"data":...}`; replies echo id and
 * carry `code` (200 = ok). 101 = pair (Bae taps Approve on the bar, reply data.token), 100 = auth
 * with that token, 30201 = write a module property, 30200 = read one.
 */
object HubProtocol {
    const val PAIR = 101
    const val AUTH = 100
    const val READ = 30200
    const val WRITE = 30201
    /** The VivoCube's main device id; property 9 = (layer << 16) | widget. */
    const val CUBE_MAIN_DEVICE = 256
    const val PROP_LAYER = 9

    private val json = Json { ignoreUnknownKeys = true }

    fun request(id: Int, act: Int, data: JsonElement?): String = buildJsonObject {
        put("id", JsonPrimitive(id.toString()))
        put("act", JsonPrimitive(act))
        if (data != null) put("data", data)
    }.toString()

    fun pair(id: Int, clientId: String, name: String) = request(id, PAIR, buildJsonObject {
        put("id", JsonPrimitive(clientId)); put("name", JsonPrimitive(name))
    })

    fun auth(id: Int, token: String) = request(id, AUTH, JsonPrimitive(token))

    fun write(id: Int, serial: String, device: Int, prop: Int, value: Long) = request(id, WRITE, buildJsonObject {
        put("serialNo", JsonPrimitive(serial)); put("deviceId", JsonPrimitive(device))
        put("propertyId", JsonPrimitive(prop)); put("value", JsonPrimitive(value))
    })

    fun layerValue(layer: Int, widget: Int): Long = (layer.toLong() shl 16) or widget.toLong()

    data class Reply(val id: String?, val act: Int?, val code: Int?, val data: JsonElement?)

    fun parse(line: String): Reply? = runCatching {
        val o = json.parseToJsonElement(line).jsonObject
        Reply((o["id"] as? JsonPrimitive)?.contentOrNull, (o["act"] as? JsonPrimitive)?.intOrNull,
            (o["code"] as? JsonPrimitive)?.intOrNull, o["data"])
    }.getOrNull()

    /** Pair reply: the token if the user approved (data.state truthy and data.token). */
    fun token(r: Reply): String? {
        val d = r.data as? JsonObject ?: return null
        val st = d["state"] as? JsonPrimitive
        val approved = st?.booleanOrNull ?: (st?.longOrNull?.let { it != 0L }) ?: (st?.contentOrNull?.let { it.isNotEmpty() && it != "0" && it != "false" }) ?: false
        return (d["token"] as? JsonPrimitive)?.contentOrNull?.takeIf { approved && it.isNotBlank() }
    }
}

/** Where the hub token and certificate pin live (the app's private prefs; never logged). */
interface HubCreds {
    var token: String?
    var pin: String?
    val clientId: String
}

/**
 * The real transport: uploads to 127.0.0.1:8080, property writes over TLS to 127.0.0.1:7431.
 * The hub's certificate is self-signed with one key shared by every bar, so it proves nothing;
 * we pin it on first pairing (trust on first use) and never send the token to anything else.
 */
class BarCubeTransport(
    private val creds: HubCreds,
    private val host: String = "127.0.0.1",
    private val hubPort: Int = 7431,
    private val uploadPort: Int = 8080,
    private val canDump: () -> Boolean = { false },
) : CubeTransport {
    companion object { private const val TAG = "UltraBarCube" }

    private val http = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS).retryOnConnectionFailure(false).build()

    override val paired: Boolean get() = !creds.token.isNullOrBlank() && !creds.pin.isNullOrBlank()

    override suspend fun upload(serial: String, pkg: ByteArray): UploadReply = withContext(Dispatchers.IO) {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("serialNo", serial)
            .addFormDataPart("file", "config.tgz", pkg.toRequestBody("application/octet-stream".toMediaType()))
            .build()
        val req = Request.Builder().url("http://$host:$uploadPort/upload?serialNo=$serial").post(body).build()
        http.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            val o = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
            UploadReply((o?.get("state") as? JsonPrimitive)?.intOrNull ?: if (r.isSuccessful) -999 else r.code,
                (o?.get("msg") as? JsonPrimitive)?.contentOrNull ?: "")
        }
    }

    private class Conn(val socket: SSLSocket, val reader: BufferedReader) : AutoCloseable {
        var nextId = 1
        fun send(line: String) { socket.outputStream.write((line + "\n").toByteArray(Charsets.UTF_8)); socket.outputStream.flush() }
        /** The reply to [id], skipping pushes and heartbeats; null on timeout or EOF. */
        fun await(id: Int, timeoutMs: Int): HubProtocol.Reply? {
            socket.soTimeout = timeoutMs
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                val line = try { reader.readLine() } catch (e: java.net.SocketTimeoutException) { return null } ?: return null
                val r = HubProtocol.parse(line) ?: continue
                if (r.id == id.toString()) return r
            }
            return null
        }
        override fun close() { runCatching { socket.close() } }
    }

    /** Opens TLS to the hub; checks (or, when [learnPin], records) the certificate pin. */
    private fun open(learnPin: Boolean): Conn {
        var leaf: X509Certificate? = null
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) { leaf = chain?.firstOrNull() }
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val ctx = SSLContext.getInstance("TLS").apply { init(null, arrayOf(tm), null) }
        val raw = java.net.Socket()
        raw.connect(InetSocketAddress(host, hubPort), 5_000)
        // Layered with the host name, so the ClientHello carries SNI ultrabar.local like the vendor client.
        val sock = ctx.socketFactory.createSocket(raw, "ultrabar.local", hubPort, true) as SSLSocket
        runCatching {
            sock.sslParameters = sock.sslParameters.apply { serverNames = listOf(SNIHostName("ultrabar.local")) }
            if ("TLSv1.3" in sock.supportedProtocols) sock.enabledProtocols = arrayOf("TLSv1.3")
        }
        sock.soTimeout = 8_000
        sock.startHandshake()
        val fp = leaf?.encoded?.let { sha256(it) } ?: run { sock.close(); throw java.io.IOException("no certificate") }
        val pin = creds.pin
        if (pin != null && pin != fp) { sock.close(); throw java.io.IOException("hub certificate changed; pair again") }
        if (pin == null && !learnPin) { sock.close(); throw java.io.IOException("not paired") }
        if (pin == null) creds.pin = fp
        return Conn(sock, BufferedReader(InputStreamReader(sock.inputStream, Charsets.UTF_8)))
    }

    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    /** Pairs with the hub: Bae has [waitMs] to tap Approve on the bar. Returns a status line. */
    suspend fun pair(name: String, waitMs: Int = 30_000): String = withContext(Dispatchers.IO) {
        try {
            creds.pin = null
            open(learnPin = true).use { c ->
                val id = c.nextId++
                c.send(HubProtocol.pair(id, creds.clientId, name))
                val r = c.await(id, waitMs) ?: return@withContext "no answer in ${waitMs / 1000} s: approve on the bar, then pair again"
                val tok = HubProtocol.token(r) ?: return@withContext "the bar said no (code ${r.code})"
                creds.token = tok
                Log.i(TAG, "paired with the bar's hub")
                "paired"
            }
        } catch (e: Exception) {
            creds.pin = null
            "pairing failed: ${e.javaClass.simpleName} ${e.message?.take(60) ?: ""}"
        }
    }

    private fun authed(): Conn {
        val c = open(learnPin = false)
        val id = c.nextId++
        c.send(HubProtocol.auth(id, creds.token ?: ""))
        val r = c.await(id, 4_000)
        if (r?.code != 200) { c.close(); throw java.io.IOException("hub auth refused (code ${r?.code})") }
        return c
    }

    override suspend fun showLayer(serial: String, layer: Int, widget: Int): Boolean = withContext(Dispatchers.IO) {
        if (!paired) return@withContext false
        try {
            authed().use { c ->
                val id = c.nextId++
                c.send(HubProtocol.write(id, serial, HubProtocol.CUBE_MAIN_DEVICE, HubProtocol.PROP_LAYER, HubProtocol.layerValue(layer, widget)))
                c.await(id, 4_000)?.code == 200
            }
        } catch (e: Exception) {
            Log.w(TAG, "layer switch: ${e.javaClass.simpleName} ${e.message?.take(80)}")
            false
        }
    }

    /** UID 1000's live network requests from `dumpsys connectivity` (needs DUMP, granted over adb). */
    override suspend fun uid1000Requests(): Int? = withContext(Dispatchers.IO) {
        if (!canDump()) return@withContext null
        runCatching {
            val p = ProcessBuilder("dumpsys", "connectivity").redirectErrorStream(true).start()
            val text = p.inputStream.bufferedReader().use { it.readText() }
            p.waitFor()
            countUid1000(text)
        }.getOrNull()
    }
}

/** UID 1000 entries in the "Network Requests:" section of `dumpsys connectivity` (null if absent). */
fun countUid1000(dump: String): Int? {
    val start = dump.indexOf("Network Requests:")
    if (start < 0) return null
    val rest = dump.substring(start + 17)
    val end = Regex("""\n[A-Za-z]""").find(rest)?.range?.first ?: rest.length
    return Regex("""uid/pid:1000/\d+""").findAll(rest.substring(0, end)).count()
}

/**
 * Every let-in request from the cube, refused or sent, appended to files/cube-audit.log (kept to
 * the last ~200 lines) and to logcat. HA logs the request again in its logbook.
 */
object CubeAudit {
    private const val MAX_LINES = 200

    fun write(context: android.content.Context, line: String) {
        val stamp = java.time.OffsetDateTime.now().withNano(0).toString()
        Log.w("UltraBarCube", "AUDIT $line")
        runCatching {
            val f = java.io.File(context.filesDir, "cube-audit.log")
            val lines = (if (f.exists()) f.readLines() else emptyList()) + "$stamp $line"
            f.writeText(lines.takeLast(MAX_LINES).joinToString("\n", postfix = "\n"))
        }
    }

    fun read(context: android.content.Context, n: Int = 5): List<String> =
        runCatching { java.io.File(context.filesDir, "cube-audit.log").readLines().takeLast(n) }.getOrDefault(emptyList())
}
