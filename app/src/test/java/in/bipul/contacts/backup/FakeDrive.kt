package `in`.bipul.contacts.backup

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * A pretend Google Drive API on this machine: only the calls backups make, on files kept in memory.
 * It accepts the token "good" only, and can fail the next upload ([failNext]) as Drive would.
 */
class FakeDrive : Closeable {

    class File(val id: String, val name: String, val parent: String, var content: ByteArray, var modified: Long)

    private class Reply(val code: Int, val body: ByteArray = ByteArray(0), val headers: Map<String, String> = emptyMap())

    /** Every file, by id. */
    val files = LinkedHashMap<String, File>()
    var email = "rahul@gmail.com"

    /** The status and Drive reason the next upload fails with. */
    var failNext: Pair<Int, String>? = null

    /** How many times a file was downloaded. */
    var downloads = 0

    private var ids = 0
    private var sessionIds = 0
    private var clock = 0L
    private val sessions = HashMap<String, Pair<String?, String>>()
    private val socket = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    val url = "http://127.0.0.1:${socket.localPort}"

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                try {
                    socket.accept().use(::serve)
                } catch (e: IOException) {
                    // Closed, or a client gone.
                }
            }
        }
    }

    /** Puts a file in the app's folder directly (as another phone would have). */
    @Synchronized
    fun put(name: String, content: String) {
        val id = "file${++ids}"
        files[id] = File(id, name, "appDataFolder", content.toByteArray(), ++clock)
    }

    override fun close() = socket.close()

    private fun serve(client: Socket) {
        val input = client.getInputStream().buffered()
        val (method, target) = line(input).split(" ").let { it[0] to it[1] }
        val headers = HashMap<String, String>()
        while (true) {
            val header = line(input)
            if (header.isEmpty()) break
            val colon = header.indexOf(':')
            headers[header.substring(0, colon).trim().lowercase()] = header.substring(colon + 1).trim()
        }
        val body = ByteArray(headers["content-length"]?.toInt() ?: 0)
        var read = 0
        while (read < body.size) {
            val n = input.read(body, read, body.size - read)
            if (n < 0) break
            read += n
        }
        val reply = synchronized(this) { handle(headers["x-http-method-override"] ?: method, target, headers, body) }
        val head = StringBuilder("HTTP/1.1 ${reply.code} Fake\r\n")
        reply.headers.forEach { (k, v) -> head.append("$k: $v\r\n") }
        head.append("Content-Length: ${reply.body.size}\r\nConnection: close\r\n\r\n")
        client.getOutputStream().apply {
            write(head.toString().toByteArray())
            write(reply.body)
            flush()
        }
    }

    private fun handle(method: String, target: String, headers: Map<String, String>, body: ByteArray): Reply {
        if (headers["authorization"] != "Bearer good") return error(401, "authError")
        val path = target.substringBefore('?')
        val query = target.substringAfter('?', "").split('&').filter { it.isNotEmpty() }.associate {
            URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }
        val files = "/drive/v3/files/"
        val uploads = "/upload/drive/v3/files"
        return when {
            method == "GET" && path == "/drive/v3/about" -> json(JSONObject().put("user", JSONObject().put("emailAddress", email)))
            method == "GET" && path == "/drive/v3/files" -> {
                check(query["spaces"] == "appDataFolder")
                val name = Regex("name = '([^']*)'").find(query.getValue("q"))!!.groupValues[1]
                val found = this.files.values.filter { it.name == name }.sortedByDescending { it.modified }
                json(JSONObject().put("files", JSONArray(found.map { JSONObject().put("id", it.id).put("md5Checksum", md5(it.content)) })))
            }
            method == "GET" && path.startsWith(files) -> this.files[path.removePrefix(files)]?.let {
                downloads++
                Reply(200, it.content)
            } ?: error(404, "notFound")
            method == "DELETE" && path.startsWith(files) -> if (this.files.remove(path.removePrefix(files)) != null) Reply(204) else error(404, "notFound")
            method == "POST" && path == uploads -> {
                val metadata = JSONObject(String(body))
                session(null, metadata.getString("name"), metadata.getJSONArray("parents").getString(0))
            }
            method == "PATCH" && path.startsWith("$uploads/") -> {
                val id = path.removePrefix("$uploads/")
                if (id in this.files) session(id, this.files.getValue(id).name, "") else error(404, "notFound")
            }
            method == "PUT" && path.startsWith("/upload/session/") -> {
                failNext?.let { (code, reason) ->
                    failNext = null
                    return error(code, reason)
                }
                val (id, spec) = sessions.remove(path.removePrefix("/upload/session/")) ?: return error(404, "notFound")
                val (name, parent) = spec.split('|')
                val file = id?.let { this.files[it] } ?: File("file${++ids}", name, parent, ByteArray(0), 0).also { this.files[it.id] = it }
                file.content = body
                file.modified = ++clock
                json(JSONObject().put("id", file.id))
            }
            else -> error(400, "badRequest")
        }
    }

    private fun session(id: String?, name: String, parent: String): Reply {
        val key = "s${++sessionIds}"
        sessions[key] = id to "$name|$parent"
        return Reply(200, headers = mapOf("Location" to "$url/upload/session/$key"))
    }

    private fun json(o: JSONObject) = Reply(200, o.toString().toByteArray(), mapOf("Content-Type" to "application/json"))

    private fun md5(bytes: ByteArray) = MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun error(code: Int, reason: String) = Reply(
        code,
        JSONObject().put("error", JSONObject().put("code", code).put("message", reason).put("errors", JSONArray().put(JSONObject().put("reason", reason))))
            .toString().toByteArray(),
    )

    private fun line(input: InputStream): String {
        val out = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0 || b == '\n'.code) break
            if (b != '\r'.code) out.write(b)
        }
        return out.toString("UTF-8")
    }
}
