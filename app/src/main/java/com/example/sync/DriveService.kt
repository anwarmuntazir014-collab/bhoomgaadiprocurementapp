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

data class RemoteMasterItem(
    val name: String,
    val ratePerKg: Double,
    val isActive: Boolean,
    val displayOrder: Int
)

data class RemoteLocationGodown(
    val locationName: String,
    val godownName: String,
    val isActive: Boolean
)

data class RemoteGeoRow(
    val block: String,
    val cluster: String,
    val village: String
)

data class RemoteBankBranch(
    val bankName: String,
    val branchName: String,
    val ifscCode: String
)

data class RemoteMasterData(
    val sheetName: String = "Bhoomgaadi_Master_Data",
    val items: List<RemoteMasterItem> = emptyList(),
    val locationsGodowns: List<RemoteLocationGodown> = emptyList(),
    val geo: List<RemoteGeoRow> = emptyList(),
    val bankBranches: List<RemoteBankBranch> = emptyList(),
    val itemsTabFound: Boolean = true,
    val itemsRawRows: Int = -1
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
        val mastersReady = json.optBoolean("masterSheetReady", false)
        when {
            usersReady && mastersReady -> "Connected to \"$folderName\" (Drive + Users + Master Lists Sheet)!"
            usersReady -> "Connected to \"$folderName\" (Drive + Authorized Users Sheet)!"
            else -> "Connected to \"$folderName\"!"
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

    fun pullMasterData(
        webhookUrl: String,
        secret: String,
        rootFolderId: String
    ): Result<RemoteMasterData> = runCatching {
        val validUrl = validateWebhookUrl(webhookUrl)
        if (secret.isBlank()) {
            throw IllegalStateException("Center Sync Secret Key is not configured.")
        }
        val payload = JSONObject().apply {
            put("action", "masters_pull")
            put("secret", secret.trim())
            put("rootFolderId", rootFolderId.trim())
        }.toString()

        val json = postJson(validUrl, payload)
        if (!json.optBoolean("ok", false)) {
            val err = json.optString("error", "Could not fetch dropdown lists from Google Sheet.")
            if (err.contains("Unknown action", ignoreCase = true)) {
                throw IllegalStateException("Please update your Google Apps Script with the latest code to enable Master Data Sheet sync.")
            }
            throw IllegalStateException(err)
        }

        val items = mutableListOf<RemoteMasterItem>()
        val itemsArr = json.optJSONArray("items")
            ?: json.optJSONArray("products")
            ?: json.optJSONArray("stockItems")
            ?: JSONArray()
        for (i in 0 until itemsArr.length()) {
            val obj = itemsArr.optJSONObject(i) ?: continue
            val name = parseFlexibleString(
                obj,
                listOf("name", "itemName", "stockItemName", "productName", "ItemName", "Item Name")
            )
            if (name.isBlank()) continue
            val rate = parseFlexibleDouble(
                obj,
                listOf("ratePerKg", "rate", "price", "pricePerKg", "rate_per_kg", "RatePerKg")
            ).coerceAtLeast(0.0)
            val isActive = parseFlexibleBoolean(
                obj,
                listOf("active", "isActive", "status", "enabled"),
                default = true
            )
            val displayOrder = parseFlexibleInt(
                obj,
                listOf("displayOrder", "order", "sortOrder", "srNo"),
                default = i + 1
            ).coerceAtLeast(1)
            items.add(
                RemoteMasterItem(
                    name = name,
                    ratePerKg = rate,
                    isActive = isActive,
                    displayOrder = displayOrder
                )
            )
        }
        val itemsMeta = json.optJSONObject("itemsMeta")
        val itemsTabFound = itemsMeta?.optBoolean("tabFound", true) ?: true
        val itemsRawRows = itemsMeta?.optInt("rawRows", -1) ?: -1

        val locGodowns = mutableListOf<RemoteLocationGodown>()
        val locArr = json.optJSONArray("locationsGodowns") ?: JSONArray()
        for (i in 0 until locArr.length()) {
            val obj = locArr.optJSONObject(i) ?: continue
            val loc = obj.optString("locationName", "").trim()
            if (loc.isBlank()) continue
            locGodowns.add(
                RemoteLocationGodown(
                    locationName = loc,
                    godownName = obj.optString("godownName", "").trim(),
                    isActive = obj.optBoolean("active", true)
                )
            )
        }

        val geoRows = mutableListOf<RemoteGeoRow>()
        val geoArr = json.optJSONArray("geo") ?: JSONArray()
        for (i in 0 until geoArr.length()) {
            val obj = geoArr.optJSONObject(i) ?: continue
            val block = obj.optString("block", "").trim()
            if (block.isBlank()) continue
            geoRows.add(
                RemoteGeoRow(
                    block = block,
                    cluster = obj.optString("cluster", "").trim(),
                    village = obj.optString("village", "").trim()
                )
            )
        }

        val banks = mutableListOf<RemoteBankBranch>()
        val bankArr = json.optJSONArray("bankBranches") ?: JSONArray()
        for (i in 0 until bankArr.length()) {
            val obj = bankArr.optJSONObject(i) ?: continue
            val bankName = obj.optString("bankName", "").trim()
            val branchName = obj.optString("branchName", "").trim()
            val ifsc = obj.optString("ifscCode", "").trim().uppercase().filter { it.isLetterOrDigit() }
            if (bankName.isBlank() || branchName.isBlank() || ifsc.length != 11) continue
            banks.add(RemoteBankBranch(bankName, branchName, ifsc))
        }

        RemoteMasterData(
            sheetName = json.optString("sheetName", "Bhoomgaadi_Master_Data"),
            items = items,
            locationsGodowns = locGodowns,
            geo = geoRows,
            bankBranches = banks,
            itemsTabFound = itemsTabFound,
            itemsRawRows = itemsRawRows
        )
    }

    fun pushMasterData(
        webhookUrl: String,
        secret: String,
        rootFolderId: String,
        data: RemoteMasterData
    ): Result<String> = runCatching {
        val validUrl = validateWebhookUrl(webhookUrl)
        if (secret.isBlank()) {
            throw IllegalStateException("Center Sync Secret Key is not configured.")
        }
        val itemsArr = JSONArray().apply {
            data.items.forEach {
                put(
                    JSONObject().apply {
                        put("name", it.name)
                        put("ratePerKg", it.ratePerKg)
                        put("active", it.isActive)
                        put("displayOrder", it.displayOrder)
                    }
                )
            }
        }
        val locArr = JSONArray().apply {
            data.locationsGodowns.forEach {
                put(
                    JSONObject().apply {
                        put("locationName", it.locationName)
                        put("godownName", it.godownName)
                        put("active", it.isActive)
                    }
                )
            }
        }
        val geoArr = JSONArray().apply {
            data.geo.forEach {
                put(
                    JSONObject().apply {
                        put("block", it.block)
                        put("cluster", it.cluster)
                        put("village", it.village)
                    }
                )
            }
        }
        val bankArr = JSONArray().apply {
            data.bankBranches.forEach {
                put(
                    JSONObject().apply {
                        put("bankName", it.bankName)
                        put("branchName", it.branchName)
                        put("ifscCode", it.ifscCode)
                    }
                )
            }
        }

        val payload = JSONObject().apply {
            put("action", "masters_push")
            put("secret", secret.trim())
            put("rootFolderId", rootFolderId.trim())
            put("items", itemsArr)
            put("locationsGodowns", locArr)
            put("geo", geoArr)
            put("bankBranches", bankArr)
        }.toString()

        val json = postJson(validUrl, payload)
        if (!json.optBoolean("ok", false)) {
            val err = json.optString("error", "Could not upload dropdown lists to Google Sheet.")
            if (err.contains("Unknown action", ignoreCase = true)) {
                throw IllegalStateException("Please update your Google Apps Script with the latest code to enable Master Data Sheet sync.")
            }
            throw IllegalStateException(err)
        }
        json.optString("sheetName", "Bhoomgaadi_Master_Data")
    }

    private fun parseRemoteUser(obj: JSONObject): RemoteAuthUser {
        val mobile = obj.optString("mobileNumber", "").filter { it.isDigit() }
        val name = obj.optString("name", "").trim()
        val roleStr = obj.optString("role", "OFFICER").trim().uppercase()
        val role = if (roleStr.contains("ADMIN")) UserRole.ADMIN else UserRole.OFFICER
        val isActive = obj.optBoolean("active", false)
        return RemoteAuthUser(mobileNumber = mobile, name = name, role = role, isActive = isActive)
    }

    private fun parseFlexibleString(obj: JSONObject, keys: List<String>): String {
        for (key in keys) {
            if (obj.has(key) && !obj.isNull(key)) {
                val value = obj.optString(key, "").trim()
                if (value.isNotEmpty()) return value
            }
        }
        return ""
    }

    private fun parseFlexibleDouble(obj: JSONObject, keys: List<String>): Double {
        for (key in keys) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val raw = obj.opt(key)
            when (raw) {
                is Number -> {
                    val d = raw.toDouble()
                    if (!d.isNaN() && !d.isInfinite()) return d
                }
                is String -> {
                    val cleaned = raw
                        .replace(Regex("₹|Rs\\.?|INR|/kg|per\\s*kg|,|\\s+", RegexOption.IGNORE_CASE), "")
                        .trim()
                    val parsed = cleaned.toDoubleOrNull()
                    if (parsed != null && !parsed.isNaN() && !parsed.isInfinite()) return parsed
                }
            }
        }
        return 0.0
    }

    private fun parseFlexibleBoolean(obj: JSONObject, keys: List<String>, default: Boolean): Boolean {
        for (key in keys) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val raw = obj.opt(key)
            when (raw) {
                is Boolean -> return raw
                is Number -> return raw.toInt() != 0
                is String -> {
                    val s = raw.trim().uppercase()
                    if (s.isEmpty()) return default
                    return when (s) {
                        "YES", "Y", "TRUE", "ACTIVE", "ENABLED", "ON", "OK", "1", "हाँ", "हां" -> true
                        "NO", "N", "FALSE", "INACTIVE", "DISABLED", "OFF", "0", "नहीं" -> false
                        else -> default
                    }
                }
            }
        }
        return default
    }

    private fun parseFlexibleInt(obj: JSONObject, keys: List<String>, default: Int): Int {
        for (key in keys) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val raw = obj.opt(key)
            when (raw) {
                is Number -> return raw.toInt()
                is String -> {
                    val digits = raw.filter { it.isDigit() }
                    digits.toIntOrNull()?.let { return it }
                }
            }
        }
        return default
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
