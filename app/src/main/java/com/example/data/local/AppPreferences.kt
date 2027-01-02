package com.example.data.local

import android.content.Context
import android.content.SharedPreferences
import com.example.domain.model.AppLanguage
import java.util.Calendar

class AppPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("bhoomgaadi_config", Context.MODE_PRIVATE)

    var deviceCode: String
        get() = prefs.getString("device_code", "DNT-KTK") ?: "DNT-KTK"
        set(value) = prefs.edit().putString("device_code", value.trim().uppercase().ifBlank { "DNT-KTK" }).apply()

    var procurementYear: Int
        get() = prefs.getInt("procurement_year", Calendar.getInstance().get(Calendar.YEAR))
        set(value) = prefs.edit().putInt("procurement_year", value).apply()

    var authorizedSignatory: String
        get() = prefs.getString("authorized_signatory", "Center In-Charge") ?: "Center In-Charge"
        set(value) = prefs.edit().putString("authorized_signatory", value.trim()).apply()

    var qualityManager: String
        get() = prefs.getString("quality_manager", "Quality Manager") ?: "Quality Manager"
        set(value) = prefs.edit().putString("quality_manager", value.trim()).apply()

    var operatorName: String
        get() = prefs.getString("operator_name", "Field Officer") ?: "Field Officer"
        set(value) = prefs.edit().putString("operator_name", value.trim()).apply()

    var membershipFeeInr: Double
        get() = prefs.getFloat("membership_fee_inr", 1100f).toDouble()
        set(value) = prefs.edit().putFloat("membership_fee_inr", value.coerceAtLeast(0.0).toFloat()).apply()

    var appLanguage: AppLanguage
        get() {
            val code = prefs.getString("app_language", AppLanguage.ENGLISH.code)
            return AppLanguage.entries.find { it.code == code } ?: AppLanguage.ENGLISH
        }
        set(value) = prefs.edit().putString("app_language", value.code).apply()

    var driveRootFolderId: String
        get() = prefs.getString("drive_root_folder_id", "") ?: ""
        set(value) = prefs.edit().putString("drive_root_folder_id", value.trim()).apply()

    var driveWebhookUrl: String
        get() = prefs.getString("drive_webhook_url", "") ?: ""
        set(value) = prefs.edit().putString("drive_webhook_url", value.trim()).apply()

    var driveSyncSecret: String
        get() = prefs.getString("drive_sync_secret", "") ?: ""
        set(value) = prefs.edit().putString("drive_sync_secret", value.trim()).apply()

    val isDriveConfigured: Boolean
        get() = driveWebhookUrl.isNotBlank() && driveSyncSecret.isNotBlank()

    var autoQueueDriveUpload: Boolean
        get() = prefs.getBoolean("auto_queue_drive", false)
        set(value) = prefs.edit().putBoolean("auto_queue_drive", value).apply()

    var periodicDriveSyncEnabled: Boolean
        get() = prefs.getBoolean("periodic_drive_sync_enabled", true)
        set(value) = prefs.edit().putBoolean("periodic_drive_sync_enabled", value).apply()

    var lastAutoSyncTimestamp: Long
        get() = prefs.getLong("last_auto_sync_ts", 0L)
        set(value) = prefs.edit().putLong("last_auto_sync_ts", value).apply()

    var lastAutoSyncSummary: String
        get() = prefs.getString("last_auto_sync_summary", "") ?: ""
        set(value) = prefs.edit().putString("last_auto_sync_summary", value).apply()

    var lastBackupDataFingerprint: String
        get() = prefs.getString("last_backup_fingerprint", "") ?: ""
        set(value) = prefs.edit().putString("last_backup_fingerprint", value).apply()

    var failedLoginAttempts: Int
        get() = prefs.getInt("failed_login_attempts", 0)
        set(value) = prefs.edit().putInt("failed_login_attempts", value.coerceAtLeast(0)).apply()

    var loginLockoutUntilMillis: Long
        get() = prefs.getLong("login_lockout_until", 0L)
        set(value) = prefs.edit().putLong("login_lockout_until", value).apply()

    var defaultMastersCleared: Boolean
        get() = prefs.getBoolean("default_masters_cleared_v1", false)
        set(value) = prefs.edit().putBoolean("default_masters_cleared_v1", value).apply()

    var defaultMastersClearedV2: Boolean
        get() = prefs.getBoolean("default_masters_cleared_v2", false)
        set(value) = prefs.edit().putBoolean("default_masters_cleared_v2", value).apply()

    var lastMasterSyncTimestamp: Long
        get() = prefs.getLong("last_master_sync_ts", 0L)
        set(value) = prefs.edit().putLong("last_master_sync_ts", value).apply()

    var lastMasterSyncSummary: String
        get() = prefs.getString("last_master_sync_summary", "") ?: ""
        set(value) = prefs.edit().putString("last_master_sync_summary", value).apply()

    var billSeriesStart: Int
        get() = prefs.getInt("bill_series_start", 1).coerceAtLeast(1)
        set(value) = prefs.edit().putInt("bill_series_start", value.coerceAtLeast(1)).apply()

    /**
     * Optional inclusive upper limit for the assigned bill series (0 = unlimited).
     */
    var billSeriesEnd: Int
        get() = prefs.getInt("bill_series_end", 0).coerceAtLeast(0)
        set(value) = prefs.edit().putInt("bill_series_end", value.coerceAtLeast(0)).apply()

    fun getLastBillSequence(year: Int = procurementYear): Int =
        prefs.getInt("last_seq_$year", 0)

    fun setLastBillSequence(year: Int, sequence: Int) {
        prefs.edit().putInt("last_seq_$year", sequence.coerceAtLeast(0)).apply()
    }

    fun nextSequencePreview(year: Int = procurementYear): Int {
        val start = billSeriesStart
        val end = billSeriesEnd
        val storedLast = getLastBillSequence(year)
        val effectiveLast = if (storedLast < start - 1 || (end > 0 && storedLast > end)) {
            start - 1
        } else {
            storedLast
        }
        return effectiveLast + 1
    }

    fun isBillSeriesExhausted(year: Int = procurementYear): Boolean {
        val end = billSeriesEnd
        return end > 0 && nextSequencePreview(year) > end
    }

    fun remainingBillsInSeries(year: Int = procurementYear): Int? {
        val end = billSeriesEnd
        if (end <= 0) return null
        return (end - nextSequencePreview(year) + 1).coerceAtLeast(0)
    }

    fun formatBillNumber(device: String, year: Int, seq: Int): String =
        "${device.uppercase()}-$year-${seq.toString().padStart(5, '0')}"

    fun nextBillNumberPreview(): String =
        formatBillNumber(deviceCode, procurementYear, nextSequencePreview(procurementYear))
}
