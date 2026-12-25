package com.example.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.local.AppPreferences
import com.example.data.local.BhoomgaadiDatabase
import com.example.domain.model.DriveUploadStatus
import com.example.export.CsvExportManager
import com.example.export.DatabaseBackupManager
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Runs automatically every 30 minutes when online:
 *  1) Refreshes active/blocked status of Google Sheet-authorized users.
 *  2) Uploads any pending or failed bill PDFs to Bills/<Year>/<Location>/<Officer>/<BillNo>.pdf.
 *  3) Computes a lightweight DB state fingerprint; only if data changed, uploads:
 *       - Backups/<DeviceCode>/Latest/Bhoomgaadi_Latest_Report.xlsx & Bhoomgaadi_Latest_Backup.db
 *       - Backups/<DeviceCode>/Daily/Bhoomgaadi_Report_<YYYY-MM-DD>.xlsx & Bhoomgaadi_Backup_<YYYY-MM-DD>.db
 */
class PeriodicDriveSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = AppPreferences(applicationContext)
        val webhookUrl = prefs.driveWebhookUrl
        val secret = prefs.driveSyncSecret
        val rootFolderId = prefs.driveRootFolderId
        if (webhookUrl.isBlank() || secret.isBlank()) {
            return Result.success()
        }

        val dbProvider: () -> BhoomgaadiDatabase = { BhoomgaadiDatabase.getInstance(applicationContext) }
        val db = dbProvider()
        val driveService = DriveService()
        val forceBackup = inputData.getBoolean(KEY_FORCE_BACKUP, false)

        var pdfsUploaded = 0
        var pdfsFailed = 0
        var backupUploaded = false
        var hadError = false
        val summaryParts = mutableListOf<String>()

        // 1) Refresh active status of Sheet-sourced users so remote blocking works promptly
        runCatching {
            val sheetUsers = db.userDao().getSheetUsersOnce()
            if (sheetUsers.isNotEmpty()) {
                val res = driveService.checkUsersStatus(
                    webhookUrl = webhookUrl,
                    secret = secret,
                    mobileNumbers = sheetUsers.map { it.mobileNumber }
                )
                val statusMap = res.getOrNull()
                if (statusMap != null) {
                    val now = System.currentTimeMillis()
                    for (local in sheetUsers) {
                        val remote = statusMap[local.mobileNumber]
                        if (remote != null &&
                            (remote.isActive != local.isActive || remote.role != local.role || remote.name != local.displayName)
                        ) {
                            db.userDao().updateUser(
                                local.copy(
                                    isActive = remote.isActive,
                                    role = remote.role,
                                    displayName = remote.name.ifBlank { local.displayName },
                                    updatedAt = now
                                )
                            )
                        }
                    }
                }
            }
        }

        // 1b) Silently refresh dropdown master lists (Items, Locations, Godowns, Geo, Banks) from Google Sheet
        runCatching {
            val masterRes = MasterDataSync.pullAndApply(db, prefs, driveService)
            if (masterRes.isSuccess) {
                summaryParts.add("Dropdown lists")
            }
        }

        // 2) Upload all pending or failed bill PDFs
        val pendingBills = db.billDao().getPendingUploadBills()
        for (bill in pendingBills) {
            val file = File(bill.pdfFilePath)
            val subFolders = listOf(
                "Bills",
                bill.procurementYear.toString(),
                bill.locationNameSnapshot.ifBlank { "General" },
                bill.operatorName.ifBlank { "FieldOfficer" }
            )
            val uploadResult = driveService.uploadFile(
                webhookUrl = webhookUrl,
                secret = secret,
                rootFolderId = rootFolderId,
                file = file,
                mimeType = "application/pdf",
                subFolders = subFolders
            )
            if (uploadResult.isSuccess) {
                pdfsUploaded++
                db.billDao().updateDriveUploadStatus(
                    billUuid = bill.billUuid,
                    status = DriveUploadStatus.UPLOADED,
                    driveFileId = uploadResult.getOrDefault(""),
                    updatedAt = System.currentTimeMillis()
                )
            } else {
                pdfsFailed++
                hadError = true
                db.billDao().updateDriveUploadStatus(
                    billUuid = bill.billUuid,
                    status = DriveUploadStatus.FAILED,
                    driveFileId = "",
                    updatedAt = System.currentTimeMillis()
                )
            }
        }
        if (pdfsUploaded > 0) summaryParts.add("$pdfsUploaded PDF(s)")
        if (pdfsFailed > 0) summaryParts.add("$pdfsFailed PDF failed")

        // 3) Smart change-only Excel + standard .db backup (Latest overwrite + Daily archive)
        val farmerCount = db.farmerDao().getFarmerCountOnce()
        val maxFarmerTs = db.farmerDao().getMaxFarmerUpdatedAt()
        val billCount = db.billDao().getBillCountOnce()
        val maxBillTs = db.billDao().getMaxBillUpdatedAt()
        val userCount = db.userDao().countAllUsers()
        val fingerprint = "$farmerCount|$maxFarmerTs|$billCount|$maxBillTs|$userCount"

        val shouldUploadBackup = forceBackup ||
            ((farmerCount > 0 || billCount > 0) && fingerprint != prefs.lastBackupDataFingerprint)

        if (shouldUploadBackup) {
            val backupResult = runCatching {
                val csvExport = CsvExportManager(applicationContext, dbProvider)
                val backupMgr = DatabaseBackupManager(applicationContext, dbProvider)
                val dateTag = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                val latestFolder = listOf("Backups", prefs.deviceCode, "Latest")
                val dailyFolder = listOf("Backups", prefs.deviceCode, "Daily")
                val xlsxMime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                val dbMime = "application/octet-stream"

                val xlsxFile = csvExport.exportAllInOneExcelXlsx()
                val dbFile = backupMgr.createLocalBackupFile().getOrThrow()

                driveService.uploadFile(
                    webhookUrl = webhookUrl,
                    secret = secret,
                    rootFolderId = rootFolderId,
                    file = xlsxFile,
                    mimeType = xlsxMime,
                    subFolders = latestFolder,
                    remoteFileNameOverride = "Bhoomgaadi_Latest_Report.xlsx"
                ).getOrThrow()

                driveService.uploadFile(
                    webhookUrl = webhookUrl,
                    secret = secret,
                    rootFolderId = rootFolderId,
                    file = dbFile,
                    mimeType = dbMime,
                    subFolders = latestFolder,
                    remoteFileNameOverride = "Bhoomgaadi_Latest_Backup.db"
                ).getOrThrow()

                driveService.uploadFile(
                    webhookUrl = webhookUrl,
                    secret = secret,
                    rootFolderId = rootFolderId,
                    file = xlsxFile,
                    mimeType = xlsxMime,
                    subFolders = dailyFolder,
                    remoteFileNameOverride = "Bhoomgaadi_Report_$dateTag.xlsx"
                ).getOrThrow()

                driveService.uploadFile(
                    webhookUrl = webhookUrl,
                    secret = secret,
                    rootFolderId = rootFolderId,
                    file = dbFile,
                    mimeType = dbMime,
                    subFolders = dailyFolder,
                    remoteFileNameOverride = "Bhoomgaadi_Backup_$dateTag.db"
                ).getOrThrow()
            }

            if (backupResult.isSuccess) {
                backupUploaded = true
                prefs.lastBackupDataFingerprint = fingerprint
                summaryParts.add("Excel & DB")
            } else {
                hadError = true
                summaryParts.add("Backup failed: ${backupResult.exceptionOrNull()?.message ?: "error"}")
            }
        }

        val nowTs = System.currentTimeMillis()
        prefs.lastAutoSyncTimestamp = nowTs
        prefs.lastAutoSyncSummary = when {
            summaryParts.isNotEmpty() && !hadError -> "Synced: ${summaryParts.joinToString(" + ")}"
            summaryParts.isNotEmpty() -> summaryParts.joinToString(" • ")
            !backupUploaded && pdfsUploaded == 0 -> "Up to date (no new changes)"
            else -> "Sync completed"
        }

        return if (hadError) Result.retry() else Result.success()
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "bhoomgaadi_periodic_drive_sync_30m"
        private const val IMMEDIATE_WORK_NAME = "bhoomgaadi_immediate_drive_sync"
        private const val KEY_FORCE_BACKUP = "force_backup"

        fun schedule(context: Context) {
            val prefs = AppPreferences(context)
            if (!prefs.isDriveConfigured || !prefs.periodicDriveSyncEnabled) {
                cancel(context)
                return
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<PeriodicDriveSyncWorker>(30, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK_NAME)
        }

        fun runNow(context: Context, forceBackup: Boolean = true) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val input = androidx.work.workDataOf(KEY_FORCE_BACKUP to forceBackup)
            val request = OneTimeWorkRequestBuilder<PeriodicDriveSyncWorker>()
                .setConstraints(constraints)
                .setInputData(input)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}
