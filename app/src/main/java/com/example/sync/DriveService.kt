package com.example.sync

import android.util.Base64
import com.example.domain.model.UserRole
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class RemoteAuthUser(
    val mobileNumber: String,
    val name: String,
    val role: UserRole,
    val isActive: Boolean
)

/**
 * Permanent, zero-expiry Google Drive & Authorized-Users client backed by the user's own
 * Google Apps Script Web App. Enforces HTTPS-only connections to Google Apps Script hosts and
 * authenticates every request with the Admin's configured shared secret key.
 */
class DriveService {
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun validateWebhookUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        val parsed = trimmed.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Enter a valid Google Apps Script Web App URL.")
        if (!parsed.isHttps) {
            throw IllegalArgumentException("Drive Sync URL must use HTTPS.")
        }
        val host = parsed.host.lowercase()
        val allowedHost = host == "script.google.com" || host == "script.googleusercontent.com"
        if (!allowedHost) {
            throw IllegalArgumentException("URL must be a Google Apps Script Web App URL (https://script.google.com/macros/s/.../exec).")
        }
        return trimmed
    }

    fun testConnection(
        webhookUrl: String,
        secret: String,
        rootFolderId: String
    ): Result<String> = runCatching {
        val validUrl = validateWebhookUrl(webhookUrl)
        if (secret.trim().length < 6) {
            throw IllegalArgumentException("Enter your Sync Secret Key (at least 6 characters).")
        }

        val payload = JSONObject().apply {
            put("action", "ping")
            put("secret", secret.trim())
            put("rootFolderId", rootFolderId.trim())
        }.toString()

        val json = postJson(validUrl, payload)
        if (!json.optBoolean("ok", false)) {
            throw IllegalStateException(json.optString("error", "Drive script rejected the request."))
        }
        val folderName = json.optString("folderName", "Google Drive")
        val usersReady = json.optBoolean("authSheetReady", false)
        if (usersReady) {
            "Connected to \"$folderName\" (Drive + Authorized Users Sheet)!"
        } else {
            "Connected to \"$folderName\"!"
        }
    }

    fun authenticateWithSheet(
        webhookUrl: String,
        secret: String,
        mobileNumber: String,
        password: String
    ): Result<RemoteAuthUser> = runCatching {
        val validUrl = validateWebhookUrl(webhookUrl)
        if (secret.isBlank()) {
            throw IllegalStateException("Center Sync Secret Key is not configured.")
        }
        val cleanMobile = mobileNumber.filter { it.isDigit() }
        val payload = JSONObject().apply {
            put("action", "auth_login")
            put("secret", secret.trim())
            put("mobileNumber", cleanMobile)
            put("password", password)
        }.toString()

        val json = postJson(validUrl, payload)
        if (!json.optBoolean("ok", false)) {
            throw IllegalArgumentException(json.optString("error", "Invalid mobile number or password."))
        }
        val userObj = json.optJSONObject("user")
            ?: throw IllegalStateException("Unexpected response from Authorized Users Sheet.")
        parseRemoteUser(userObj)
    }

    fun checkUsersStatus(
        webhookUrl: String,
        secret: String,
        mobileNumbers: List<String>
    ): Result<Map<String, RemoteAuthUser>> = runCatching {
        val validUrl = validateWebhookUrl(webhookUrl)
        if (secret.isBlank()) {
            throw IllegalStateException("Center Sync Secret Key is not configured.")
        }
        val cleanList = mobileNumbers.map { it.filter { c -> c.isDigit() } }.filter { it.length == 10 }.distinct()
        if (cleanList.isEmpty()) return@runCatching emptyMap()

        val arr = JSONArray().apply { cleanList.forEach { put(it) } }
        val payload = JSONObject().apply {
            put("action", "auth_check")
            put("secret", secret.trim())
            put("mobileNumbers", arr)
        }.toString()

        val json = postJson(validUrl, payload)
        if (!json.optBoolean("ok", false)) {
            throw IllegalStateException(json.optString("error", "Could not check user status."))
        }
        val usersArr = json.optJSONArray("users") ?: JSONArray()
        val resultMap = mutableMapOf<String, RemoteAuthUser>()
        for (i in 0 until usersArr.length()) {
            val obj = usersArr.optJSONObject(i) ?: continue
            val parsed = parseRemoteUser(obj)
            resultMap[parsed.mobileNumber] = parsed
        }
        resultMap
    }

    fun upsertUserInSheet(
        webhookUrl: String,
        secret: String,
        mobileNumber: String,
        name: String,
        role: UserRole,
        password: String?,
        isActive: Boolean
    ): Result<Unit> = runCatching {
        val validUrl = validateWebhookUrl(webhookUrl)
        if (secret.isBlank()) {
            throw IllegalStateException("Center Sync Secret Key is not configured.")
        }
        val payload = JSONObject().apply {
            put("action", "auth_upsert")
            put("secret", secret.trim())
            put("mobileNumber", mobileNumber.filter { it.isDigit() })
            put("name", name.trim())
            put("role", role.name)
            put("active", isActive)
            if (!password.isNullOrBlank()) {
                put("password", password)
            }
        }.toString()

        val json = postJson(validUrl, payload)
        if (!json.optBoolean("ok", false)) {
            throw IllegalStateException(json.optString("error", "Could not sync user to Google Sheet."))
        }
    }

    fun uploadFile(
        webhookUrl: String,
        secret: String,
        rootFolderId: String,
        file: File,
        mimeType: String,
        subFolders: List<String> = emptyList(),
        remoteFileNameOverride: String? = null
    ): Result<String> = runCatching {
        val validUrl = validateWebhookUrl(webhookUrl)
        if (secret.isBlank()) {
            throw IllegalStateException("Sync Secret Key is not configured in Settings.")
        }
        if (!file.exists()) {
            throw IllegalStateException("File missing on device: ${file.name}")
        }
        if (file.length() > MAX_UPLOAD_BYTES) {
            throw IllegalStateException("File exceeds 20 MB upload limit: ${file.name}")
        }

        val base64Data = Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
        val folderArray = JSONArray().apply {
            subFolders.map { sanitizeSegment(it) }.filter { it.isNotBlank() }.forEach { put(it) }
        }
        val targetFileName = sanitizeFileName(remoteFileNameOverride?.takeIf { it.isNotBlank() } ?: file.name)

        val payload = JSONObject().apply {
            put("action", "upload")
            put("secret", secret.trim())
            put("rootFolderId", rootFolderId.trim())
            put("fileName", targetFileName)
            put("mimeType", mimeType)
            put("subFolders", folderArray)
            put("base64Data", base64Data)
        }.toString()

        val json = postJson(validUrl, payload)
        if (!json.optBoolean("ok", false)) {
            throw IllegalStateException(json.optString("error", "Drive upload failed."))
        }
        json.optString("fileId", "uploaded")
    }

    private fun parseRemoteUser(obj: JSONObject): RemoteAuthUser {
        val mobile = obj.optString("mobileNumber", "").filter { it.isDigit() }
        val name = obj.optString("name", "").trim()
        val roleStr = obj.optString("role", "OFFICER").trim().uppercase()
        val role = if (roleStr.contains("ADMIN")) UserRole.ADMIN else UserRole.OFFICER
        val isActive = obj.optBoolean("active", false)
        return RemoteAuthUser(mobileNumber = mobile, name = name, role = role, isActive = isActive)
    }

    private fun postJson(url: String, jsonBody: String): JSONObject {
        val request = Request.Builder()
            .url(url)
            .post(jsonBody.toRequestBody("application/json; charset=UTF-8".toMediaType()))
            .build()

        client.newCall(request).execute().use { response ->
            val bodyText = response.body?.string().orEmpty().trim()
            if (!response.isSuccessful) {
                throw IllegalStateException("Drive Sync HTTP ${response.code}. Check your Apps Script deployment access ('Anyone').")
            }
            if (!bodyText.startsWith("{")) {
                throw IllegalStateException("Unexpected response from Apps Script. Make sure Web App access is set to 'Anyone' and URL ends with /exec.")
            }
            return JSONObject(bodyText)
        }
    }

    private fun sanitizeSegment(raw: String): String =
        raw.trim().replace(Regex("[\\\\/:*?\"<>|]+"), "_").take(50)

    private fun sanitizeFileName(raw: String): String =
        raw.trim().replace(Regex("[\\\\/:*?\"<>|]+"), "_").take(120)

    companion object {
        private const val MAX_UPLOAD_BYTES = 20L * 1024L * 1024L
    }
}
