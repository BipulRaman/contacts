package `in`.bipul.contacts.backup

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.ProtocolException
import java.net.URL
import java.net.URLEncoder

/** Drive refused a request: [code] is the HTTP status, [reason] Drive's own (storageQuotaExceeded, insufficientPermissions…). */
class DriveException(val code: Int, val reason: String, message: String) : IOException("Drive $code $reason: $message") {
    /** The user's Drive has no room left. */
    val full: Boolean get() = reason == "storageQuotaExceeded"

    /** The app's access doesn't cover its Drive folder any more: only linking again can fix that. */
    val needsRelink: Boolean get() = code == HttpURLConnection.HTTP_FORBIDDEN && reason in RELINK_REASONS

    private companion object {
        val RELINK_REASONS = setOf("insufficientPermissions", "insufficientScopes", "authError")
    }
}

/** Only the user can give the app back its access to their Drive, by linking their Google account again. */
class RelinkException(cause: Throwable? = null) : Exception("Link the Google account again", cause)

/** Access tokens for the user's Drive. */
interface DriveAuth {
    /**
     * A token to use now, without asking the user.
     * @throws RelinkException if the user must link their account again
     * @throws IOException if Google can't be reached
     */
    suspend fun token(): String

    /** Drive refused [token] (it expired early, say): the next [token] gets a fresh one. */
    suspend fun refused(token: String) {}
}

/**
 * The Google Drive calls backups need, all in the app's own folder of the user's Drive
 * ("appDataFolder"): it's hidden from their files and from every other app, and only this app can
 * open it. Plain HTTPS: Google's authorization library only supplies the access tokens.
 */
class DriveFiles(private val auth: DriveAuth, private val base: String = "https://www.googleapis.com") {

    /** A file in the app's folder, and the MD5 of its contents: unchanged, it needn't be downloaded again. */
    class File(val id: String, val md5: String)

    private class Response(val code: Int, val body: ByteArray, val location: String?)

    /** The linked account's email address. */
    suspend fun email(): String = try {
        json(call("GET", "$base/drive/v3/about?fields=" + encode("user(emailAddress)"))).getJSONObject("user").getString("emailAddress")
    } catch (e: JSONException) {
        throw DriveException(0, "badResponse", e.message.orEmpty())
    }

    /** The app's files called [name], the most recently changed first. */
    suspend fun find(name: String): List<File> {
        val query = encode("name = '$name' and trashed = false")
        val url = "$base/drive/v3/files?spaces=appDataFolder&q=$query&orderBy=" + encode("modifiedTime desc") + "&fields=" + encode("files(id,md5Checksum)") + "&pageSize=100"
        return try {
            val files = json(call("GET", url)).optJSONArray("files") ?: JSONArray()
            (0 until files.length()).map { files.getJSONObject(it).let { f -> File(f.getString("id"), f.optString("md5Checksum")) } }
        } catch (e: JSONException) {
            throw DriveException(0, "badResponse", e.message.orEmpty())
        }
    }

    /** The file's contents; null if it's gone. */
    suspend fun download(id: String): ByteArray? {
        val response = exchange("GET", "$base/drive/v3/files/$id?alt=media")
        if (response.code == HttpURLConnection.HTTP_NOT_FOUND) return null
        return response.ok().body
    }

    /** Saves [bytes] as the file [id], or (null) as a new file called [name] in the app's folder. Resumable, so any size fits. */
    suspend fun upload(id: String?, name: String, bytes: ByteArray) {
        val metadata = if (id == null) JSONObject().put("name", name).put("parents", JSONArray().put(APP_FOLDER)) else JSONObject()
        val headers = mapOf("X-Upload-Content-Type" to MIME_TYPE, "X-Upload-Content-Length" to bytes.size.toString())
        val start = if (id == null) {
            exchange("POST", "$base/upload/drive/v3/files?uploadType=resumable", metadata.toString().toByteArray(), JSON_TYPE, headers)
        } else {
            exchange("PATCH", "$base/upload/drive/v3/files/$id?uploadType=resumable", metadata.toString().toByteArray(), JSON_TYPE, headers)
        }.ok()
        val session = start.location ?: throw DriveException(start.code, "noUploadSession", "No upload session")
        exchange("PUT", session, bytes, MIME_TYPE).ok()
    }

    suspend fun delete(id: String) {
        val response = exchange("DELETE", "$base/drive/v3/files/$id")
        if (response.code != HttpURLConnection.HTTP_NOT_FOUND) response.ok()
    }

    private suspend fun call(method: String, url: String): ByteArray = exchange(method, url).ok().body

    /** One request, sent again with a fresh token if Drive refuses the first. */
    private suspend fun exchange(
        method: String,
        url: String,
        body: ByteArray? = null,
        type: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): Response {
        val token = auth.token()
        val response = withContext(Dispatchers.IO) { send(method, url, token, body, type, headers) }
        if (response.code != HttpURLConnection.HTTP_UNAUTHORIZED) return response
        auth.refused(token)
        val fresh = auth.token()
        return withContext(Dispatchers.IO) { send(method, url, fresh, body, type, headers) }
    }

    private fun send(method: String, url: String, token: String, body: ByteArray?, type: String?, headers: Map<String, String>): Response {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            try {
                connection.requestMethod = method
            } catch (e: ProtocolException) {
                // Java's own HttpURLConnection has no PATCH (Android's has): Google's APIs take this instead.
                connection.requestMethod = "POST"
                connection.setRequestProperty("X-HTTP-Method-Override", method)
            }
            connection.connectTimeout = CONNECT_TIMEOUT
            connection.readTimeout = READ_TIMEOUT
            connection.setRequestProperty("Authorization", "Bearer $token")
            headers.forEach(connection::setRequestProperty)
            if (body != null) {
                connection.doOutput = true
                if (type != null) connection.setRequestProperty("Content-Type", type)
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            val code = connection.responseCode
            val stream = if (code >= 400) connection.errorStream else connection.inputStream
            return Response(code, stream?.use(::readLimited) ?: ByteArray(0), connection.getHeaderField("Location"))
        } finally {
            connection.disconnect()
        }
    }

    private fun Response.ok(): Response {
        if (code in 200..299) return this
        val error = try {
            JSONObject(String(body, Charsets.UTF_8)).optJSONObject("error")
        } catch (e: JSONException) {
            null
        }
        val reason = error?.optJSONArray("errors")?.optJSONObject(0)?.optString("reason").orEmpty()
        throw DriveException(code, reason, error?.optString("message").orEmpty())
    }

    private fun json(bytes: ByteArray) = JSONObject(String(bytes, Charsets.UTF_8))

    private fun encode(text: String): String = URLEncoder.encode(text, "UTF-8")

    private fun readLimited(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > MAX_SIZE) throw IOException("Response too large")
        }
        return out.toByteArray()
    }

    private companion object {
        const val APP_FOLDER = "appDataFolder"
        const val MIME_TYPE = "application/json"
        const val JSON_TYPE = "application/json; charset=UTF-8"
        const val CONNECT_TIMEOUT = 20_000
        const val READ_TIMEOUT = 60_000
        const val MAX_SIZE = 64 * 1024 * 1024
    }
}
