package fr.creafriendly.groupcalendar.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.creafriendly.groupcalendar.BuildConfig
import fr.creafriendly.groupcalendar.Reminders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNamingStrategy
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/** The API speaks snake_case JSON. */
@OptIn(ExperimentalSerializationApi::class)
val ApiJson = Json {
    ignoreUnknownKeys = true
    namingStrategy = JsonNamingStrategy.SnakeCase
    encodeDefaults = true
}

/** HTTP error from the server, with the FastAPI "detail" message when there is one, and Retry-After (seconds) on 429. */
class ApiException(val code: Int, message: String?, val retryAfter: Int? = null) : Exception(message)

/** No network and nothing cached for this request. */
class OfflineException : Exception("offline")

/**
 * Talks to the GroupCalendar API. Every successful GET is saved to disk so the app can show it offline;
 * writes are only possible online (the UI hides them while [offline] is true).
 */
class Repository(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = context.getSharedPreferences("session", Context.MODE_PRIVATE)
    private val cacheDir = File(context.filesDir, "offline").apply { mkdirs() }
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    val json = ApiJson

    /** True since the last request that failed to reach the server, false again after one that succeeds. */
    var offline by mutableStateOf(false)
        private set

    val baseUrl: String = BuildConfig.BASE_URL

    // Session

    val token: String? get() = prefs.getString("token", null)

    var language: String
        get() = prefs.getString("language", null) ?: "fr"
        set(value) = prefs.edit().putString("language", value).apply()

    fun savedUser(): User? = if (token == null) null else prefs.getString("user", null)?.let { runCatching { json.decodeFromString<User>(it) }.getOrNull() }

    fun saveUser(user: User) = prefs.edit().putString("user", json.encodeToString(user)).apply()

    fun saveSession(auth: AuthResponse) {
        prefs.edit().putString("token", auth.token).apply()
        saveUser(auth.user)
    }

    fun clearSession() {
        prefs.edit().remove("token").remove("user").apply()
        cacheDir.listFiles()?.forEach { it.delete() }
    }

    // HTTP

    private suspend fun send(method: String, path: String, body: RequestBody? = null): String = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(baseUrl + path)
        token?.let { builder.header("Authorization", "Bearer $it") }
        val payload = body ?: if (method == "POST" || method == "PATCH") ByteArray(0).toRequestBody() else null
        try {
            client.newCall(builder.method(method, payload).build()).execute().use { res ->
                val text = res.body?.string().orEmpty()
                offline = false
                if (!res.isSuccessful) throw ApiException(res.code, detail(text), res.header("Retry-After")?.toIntOrNull())
                text
            }
        } catch (e: IOException) {
            offline = true
            throw e
        }
    }

    private fun detail(text: String): String? = runCatching {
        (json.parseToJsonElement(text).jsonObject["detail"] as? JsonPrimitive)?.takeIf { it.isString }?.content
    }.getOrNull()

    private fun jsonBody(text: String) = text.toRequestBody("application/json".toMediaType())

    private inline fun <reified B> body(value: B) = jsonBody(json.encodeToString(value))

    /** GET that falls back to the last saved copy when the server cannot be reached. */
    private suspend inline fun <reified T> cachedGet(path: String, key: String): T {
        val text = try {
            send("GET", path).also { write(key, it) }
        } catch (e: IOException) {
            read(key) ?: throw OfflineException()
        }
        return json.decodeFromString(text)
    }

    private suspend fun write(key: String, text: String) = withContext(Dispatchers.IO) { File(cacheDir, "$key.json").writeText(text) }

    private suspend fun read(key: String): String? = withContext(Dispatchers.IO) { File(cacheDir, "$key.json").takeIf { it.exists() }?.readText() }

    // Auth and profile

    suspend fun login(email: String, password: String): AuthResponse =
        json.decodeFromString(send("POST", "/api/auth/login", jsonBody(buildJsonObject { put("email", email); put("password", password) }.toString())))

    suspend fun register(email: String, password: String, firstName: String, language: String): AuthResponse {
        val payload = buildJsonObject { put("email", email); put("password", password); put("first_name", firstName); put("language", language) }
        return json.decodeFromString(send("POST", "/api/auth/register", jsonBody(payload.toString())))
    }

    suspend fun deleteAccount() {
        send("DELETE", "/api/me")
    }

    suspend fun me(): User = cachedGet<User>("/api/me", "me").also { saveUser(it) }

    suspend fun updateMe(firstName: String, language: String): User {
        val payload = buildJsonObject { put("first_name", firstName); put("language", language) }
        return json.decodeFromString<User>(send("PATCH", "/api/me", jsonBody(payload.toString()))).also { saveUser(it) }
    }

    suspend fun uploadPhoto(bytes: ByteArray, mime: String): User {
        val ext = mime.substringAfter("/").replace("jpeg", "jpg")
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", "photo.$ext", bytes.toRequestBody(mime.toMediaType()))
            .build()
        return json.decodeFromString<User>(send("POST", "/api/me/photo", form)).also { saveUser(it) }
    }

    // Groups

    suspend fun groups(): List<Group> {
        val groups = cachedGet<List<Group>>("/api/groups", "groups")
        if (!offline) groups.forEach { write("group_${it.id}", json.encodeToString(it)) }
        return groups
    }

    suspend fun group(id: Int): Group = cachedGet("/api/groups/$id", "group_$id")

    suspend fun createGroup(name: String, description: String, editPolicy: String): Group {
        val payload = buildJsonObject { put("name", name); put("description", description); put("edit_policy", editPolicy) }
        return json.decodeFromString(send("POST", "/api/groups", jsonBody(payload.toString())))
    }

    suspend fun updateGroup(id: Int, changes: JsonObject): Group =
        json.decodeFromString(send("PATCH", "/api/groups/$id", jsonBody(changes.toString())))

    suspend fun setNickname(groupId: Int, nickname: String) {
        send("PATCH", "/api/groups/$groupId/me", jsonBody(buildJsonObject { put("nickname", nickname) }.toString()))
    }

    /** Admins only: promote a member or remove the role (the server keeps at least one admin). */
    suspend fun setAdmin(groupId: Int, userId: Int, admin: Boolean) {
        send("PATCH", "/api/groups/$groupId/members/$userId", jsonBody(buildJsonObject { put("is_admin", admin) }.toString()))
    }

    /** Admins only: remove another member from the group. */
    suspend fun removeMember(groupId: Int, userId: Int) {
        send("DELETE", "/api/groups/$groupId/members/$userId")
    }

    suspend fun invitePreview(token: String): InvitePreview = json.decodeFromString(send("GET", "/api/join/$token"))

    suspend fun join(token: String): Group = json.decodeFromString(send("POST", "/api/join/$token"))

    /** A new invite link: the previous one stops working. */
    suspend fun regenerateInvite(groupId: Int): Group = json.decodeFromString(send("POST", "/api/groups/$groupId/invite"))

    suspend fun createCategory(groupId: Int, name: String, color: String) {
        send("POST", "/api/groups/$groupId/categories", jsonBody(buildJsonObject { put("name", name); put("color", color) }.toString()))
    }

    suspend fun updateCategory(id: Int, name: String, color: String) {
        send("PATCH", "/api/categories/$id", jsonBody(buildJsonObject { put("name", name); put("color", color) }.toString()))
    }

    suspend fun deleteCategory(id: Int) {
        send("DELETE", "/api/categories/$id")
    }

    // Items

    /**
     * Occurrences between two days. Offline, they are rebuilt from every range saved for the group:
     * newer files replace what older ones said about the days they cover.
     */
    suspend fun occurrences(groupId: Int, start: LocalDate, end: LocalDate): List<Occurrence> {
        val key = "occ_${groupId}_${start}_$end"
        return try {
            val text = send("GET", "/api/groups/$groupId/occurrences?start=$start&end=$end")
            write(key, text)
            pruneOccurrences(groupId)
            json.decodeFromString(text)
        } catch (e: IOException) {
            offlineOccurrences(groupId, start, end)
        }
    }

    private fun occurrenceFiles(groupId: Int): List<File> =
        cacheDir.listFiles { f -> f.name.startsWith("occ_${groupId}_") }.orEmpty().sortedBy { it.lastModified() }

    private suspend fun pruneOccurrences(groupId: Int) = withContext(Dispatchers.IO) {
        occurrenceFiles(groupId).dropLast(40).forEach { it.delete() }
    }

    private suspend fun offlineOccurrences(groupId: Int, start: LocalDate, end: LocalDate): List<Occurrence> = withContext(Dispatchers.IO) {
        val files = occurrenceFiles(groupId)
        if (files.isEmpty()) throw OfflineException()
        val saved = files.mapNotNull { file ->
            val parts = file.nameWithoutExtension.split("_")
            val items = runCatching { json.decodeFromString<List<Occurrence>>(file.readText()) }.getOrNull() ?: return@mapNotNull null
            SavedRange(LocalDate.parse(parts[2]), LocalDate.parse(parts[3]), items)
        }
        mergeRanges(saved, start, end)
    }

    suspend fun createItem(groupId: Int, item: ItemBody) {
        send("POST", "/api/groups/$groupId/items", body(item))
        Reminders.refresh(appContext)
    }

    suspend fun updateItem(id: Int, item: ItemBody) {
        send("PATCH", "/api/items/$id", body(item))
        Reminders.refresh(appContext)
    }

    suspend fun deleteItem(id: Int) {
        send("DELETE", "/api/items/$id")
        Reminders.refresh(appContext)
    }

    suspend fun setDone(id: Int, day: String, done: Boolean) {
        send("POST", "/api/items/$id/done", jsonBody(buildJsonObject { put("day", day); put("done", done) }.toString()))
        Reminders.refresh(appContext)
    }

    suspend fun check(id: Int, day: String, line: Int, text: String, checked: Boolean): List<Int> {
        val payload = buildJsonObject { put("day", day); put("line", line); put("text", text); put("checked", checked) }
        return json.decodeFromString<CheckedResponse>(send("POST", "/api/items/$id/check", jsonBody(payload.toString()))).checked
    }
}

/** Occurrences saved for one date range. */
class SavedRange(val from: LocalDate, val to: LocalDate, val items: List<Occurrence>)

/** Rebuilds a range from saved ones, oldest first: a newer range replaces what older ones said about its days. */
fun mergeRanges(saved: List<SavedRange>, start: LocalDate, end: LocalDate): List<Occurrence> {
    val merged = LinkedHashMap<Pair<Int, String>, Occurrence>()
    for (range in saved) {
        merged.values.removeAll { it.endDay >= range.from && it.startDay <= range.to }
        range.items.forEach { merged[it.id to it.start] = it }
    }
    return merged.values.filter { it.startDay <= end && it.endDay >= start }.sortedWith(compareBy({ it.start }, { it.title }))
}
