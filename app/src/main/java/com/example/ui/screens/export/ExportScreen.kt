package com.example.ui.screens.export

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.AppPreferences
import com.example.data.local.entities.UserEntity
import com.example.data.repository.ProcurementRepository
import com.example.domain.model.AppLanguage
import com.example.domain.model.UserRole
import com.example.export.CsvExportManager
import com.example.export.DatabaseBackupManager
import com.example.export.FarmerImportSummary
import com.example.pdf.PdfPrintShareHelper
import com.example.sync.DriveService
import com.example.sync.DriveUploadWorker
import com.example.sync.PeriodicDriveSyncWorker
import com.example.ui.components.*
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.screens.dashboard.DashboardViewModel
import com.example.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ExportScreen(
    currentUser: UserEntity,
    prefs: AppPreferences,
    repository: ProcurementRepository,
    csvExportManager: CsvExportManager,
    backupManager: DatabaseBackupManager,
    dashboardViewModel: DashboardViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val strings = LocalAppStrings.current
    val isHindi = strings.language == AppLanguage.HINDI
    val summary by dashboardViewModel.summary.collectAsStateWithLifecycle()

    var isBusy by remember { mutableStateOf(false) }
    var lastImportSummary by remember { mutableStateOf<FarmerImportSummary?>(null) }
    var showRestoreWarning by remember { mutableStateOf(false) }

    // Direct .xlsx / .csv Farmer Master Data Importer (Admin only)
    val importExcelLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isBusy = true
                val res = repository.importFarmersFromExcel(currentUser, uri)
                isBusy = false
                res.fold(
                    onSuccess = { importRes ->
                        lastImportSummary = importRes
                        snackbarHostState.showSnackbar(
                            if (isHindi) {
                                val pendingNote = if (importRes.pendingAadhaarCount > 0) " (${importRes.pendingAadhaarCount} आधार लंबित)" else ""
                                "इम्पोर्ट पूर्ण: ${importRes.addedCount} नए जोड़े गए, ${importRes.updatedCount} अपडेट हुए$pendingNote।"
                            } else {
                                val pendingNote = if (importRes.pendingAadhaarCount > 0) " (${importRes.pendingAadhaarCount} Aadhaar pending)" else ""
                                "Imported: ${importRes.addedCount} added, ${importRes.updatedCount} updated$pendingNote."
                            }
                        )
                    },
                    onFailure = { err ->
                        snackbarHostState.showSnackbar(
                            err.message ?: if (isHindi) "एक्सेल इम्पोर्ट विफल रहा।" else "Excel import failed."
                        )
                    }
                )
            }
        }
    }

    // Save empty Farmer Master Excel Template (.xlsx) directly to device storage via SAF
    val saveTemplateLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        )
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isBusy = true
                val res = csvExportManager.writeFarmerImportTemplateToUri(uri)
                isBusy = false
                res.fold(
                    onSuccess = {
                        snackbarHostState.showSnackbar(
                            if (isHindi) "खाली एक्सेल टेम्पलेट सेव हो गया! डेटा भरकर यहीं से इम्पोर्ट करें।"
                            else "Empty Excel template saved! Fill rows & import here."
                        )
                    },
                    onFailure = {
                        snackbarHostState.showSnackbar(
                            it.message ?: if (isHindi) "टेम्पलेट सेव नहीं हो सका।" else "Could not save template."
                        )
                    }
                )
            }
        }
    }

    // Export SQLite .db Backup via SAF
    val createBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isBusy = true
                val res = backupManager.exportBackupToUri(uri)
                isBusy = false
                res.fold(
                    onSuccess = {
                        snackbarHostState.showSnackbar(
                            if (isHindi) "SQLite बैकअप सफलतापूर्वक सेव हो गया।"
                            else "SQLite backup saved successfully."
                        )
                    },
                    onFailure = {
                        snackbarHostState.showSnackbar(
                            it.message ?: if (isHindi) "बैकअप विफल रहा।" else "Backup failed."
                        )
                    }
                )
            }
        }
    }

    // Restore SQLite .db Backup via SAF
    val restoreBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isBusy = true
                val res = backupManager.restoreFromUri(uri)
                isBusy = false
                res.fold(
                    onSuccess = {
                        snackbarHostState.showSnackbar(
                            if (isHindi) "डेटाबेस रीस्टोर हो गया! सभी स्क्रीन रिफ्रेश करने के लिए ऐप दोबारा खोलें।"
                            else "Database restored! Restart the app if needed to refresh all screens."
                        )
                    },
                    onFailure = {
                        snackbarHostState.showSnackbar(
                            it.message ?: if (isHindi) "रीस्टोर विफल रहा।" else "Restore failed."
                        )
                    }
                )
            }
        }
    }

    BhoomgaadiScaffold(
        title = strings.exportData,
        subtitle = if (isHindi) "एक्सेल इम्पोर्ट, रिपोर्ट और ऑफ़लाइन बैकअप" else "Excel Import, Reports & Offline Backup",
        onBack = onBack,
        snackbarHostState = snackbarHostState
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isBusy) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = BhoomgaadiDarkGreen
                    )
                }

                // Auto-Sync Status Card (30-min periodic sync: PDFs + Latest & Daily Excel/.db)
                SectionCard(
                    title = strings.autoSync30mTitle,
                    containerColor = if (prefs.isDriveConfigured && prefs.periodicDriveSyncEnabled) BhoomgaadiLightGreen else SlateTileBg
                ) {
                    val lastSyncText = if (prefs.lastAutoSyncTimestamp > 0L) {
                        "${formatDateTime(prefs.lastAutoSyncTimestamp)} • ${prefs.lastAutoSyncSummary}"
                    } else {
                        strings.neverSynced
                    }
                    InfoRow(strings.lastAutoSyncLabel, lastSyncText, boldValue = true)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = strings.autoSync30mSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    FieldActionButton(
                        text = strings.syncNowFull,
                        icon = Icons.Filled.Sync,
                        color = BhoomgaadiDarkGreen,
                        enabled = !isBusy,
                        testTag = "export_sync_now_full_btn",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            if (!prefs.isDriveConfigured) {
                                scope.launch { snackbarHostState.showSnackbar(strings.driveNotConfiguredMsg) }
                            } else {
                                PeriodicDriveSyncWorker.runNow(context, forceBackup = true)
                                scope.launch { snackbarHostState.showSnackbar(strings.syncQueued) }
                            }
                        }
                    )
                }

                // 1. Direct .xlsx / .csv Farmer Master Import (Admin Only)
                if (currentUser.role == UserRole.ADMIN) {
                    SectionCard(
                        title = if (isHindi) "मास्टर डेटा इम्पोर्ट (एडमिन)" else "Master Data Import (Admin)",
                        containerColor = BhoomgaadiLightGreen
                    ) {
                        Text(
                            text = if (isHindi) {
                                "अपनी मौजूदा किसान एक्सेल (.xlsx) या CSV फ़ाइल लोड करें (सदस्य और गैर-सदस्य)। बिना आधार नंबर वाले किसान भी 'आधार लंबित' के रूप में सेव हो जाएंगे और अधिकारी खरीद के समय उन्हें अपडेट कर सकेंगे।"
                            } else {
                                "Load your existing Farmers Excel (.xlsx) or CSV sheet (Member & Non-Member). Farmers without Aadhaar are imported safely as 'Aadhaar Pending' so officers can update them during procurement."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            FieldActionButton(
                                text = strings.saveTemplateXlsx,
                                icon = Icons.Filled.Download,
                                color = SecondaryBlue,
                                enabled = !isBusy,
                                testTag = "export_download_template_btn",
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    saveTemplateLauncher.launch("Bhoomgaadi_Farmer_Master_Template.xlsx")
                                }
                            )
                            FieldActionButton(
                                text = strings.shareTemplateXlsx,
                                icon = Icons.Filled.Share,
                                color = CardWhite,
                                contentColor = BhoomgaadiDarkGreen,
                                enabled = !isBusy,
                                testTag = "export_share_template_btn",
                                modifier = Modifier.weight(0.9f),
                                onClick = {
                                    scope.launch {
                                        isBusy = true
                                        runCatching { csvExportManager.exportFarmerImportTemplateXlsx() }
                                            .onSuccess { file ->
                                                PdfPrintShareHelper.shareFile(
                                                    context,
                                                    file,
                                                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                                    "Share Farmer Master Excel Template"
                                                )
                                            }
                                            .onFailure { snackbarHostState.showSnackbar(it.message ?: "Template error") }
                                        isBusy = false
                                    }
                                }
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        FieldActionButton(
                            text = strings.importExcelMaster,
                            icon = Icons.Filled.FileUpload,
                            color = BhoomgaadiDarkGreen,
                            enabled = !isBusy,
                            testTag = "export_import_excel_btn",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                importExcelLauncher.launch(
                                    arrayOf(
                                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                        "text/csv",
                                        "text/comma-separated-values",
                                        "application/octet-stream",
                                        "*/*"
                                    )
                                )
                            }
                        )

                        lastImportSummary?.let { s ->
                            Spacer(Modifier.height(10.dp))
                            KeyValueTable(
                                rows = listOf(
                                    (if (isHindi) "कुल पंक्तियाँ पढ़ी गईं" else "Total Rows Read") to s.totalRowsRead.toString(),
                                    (if (isHindi) "नए किसान जोड़े गए" else "New Farmers Added") to s.addedCount.toString(),
                                    (if (isHindi) "मौजूदा अपडेट हुए" else "Existing Updated") to s.updatedCount.toString(),
                                    (if (isHindi) "आधार लंबित (इम्पोर्ट हुए)" else "Aadhaar Pending (Imported)") to s.pendingAadhaarCount.toString(),
                                    (if (isHindi) "छोड़े गए (नाम खाली)" else "Skipped (Blank Name)") to s.skippedCount.toString(),
                                    (if (isHindi) "नए ब्लॉक / क्लस्टर / गाँव" else "New Blocks / Clusters / Villages") to "${s.blocksAdded} / ${s.clustersAdded} / ${s.villagesAdded}"
                                )
                            )
                        }
                    }
                } else {
                    Surface(
                        color = SlateTileBg,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Lock, contentDescription = null, tint = TextSecondary)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                strings.adminOnlyExportNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                }

                // 2. Layout 3 Export Cards
                ExportActionTile(
                    icon = Icons.Filled.Receipt,
                    iconBg = SecondaryLightBlue,
                    iconTint = SecondaryBlue,
                    title = strings.exportBillsCsv,
                    subtitle = if (isHindi) "सभी पक्के और रद्द खरीद बिल एक्सपोर्ट करें" else "Export all finalized & cancelled procurement bills",
                    testTag = "export_bills_csv_btn",
                    enabled = !isBusy,
                    onClick = {
                        scope.launch {
                            isBusy = true
                            runCatching { csvExportManager.exportBillsSummaryCsv() }
                                .onSuccess { file ->
                                    PdfPrintShareHelper.shareFile(context, file, "text/csv", strings.exportBillsCsv)
                                }
                                .onFailure {
                                    snackbarHostState.showSnackbar(
                                        it.message ?: if (isHindi) "एक्सपोर्ट विफल रहा" else "Export failed"
                                    )
                                }
                            isBusy = false
                        }
                    }
                )

                ExportActionTile(
                    icon = Icons.Filled.People,
                    iconBg = SecondaryLightBlue,
                    iconTint = SecondaryBlue,
                    title = strings.exportFarmersCsv,
                    subtitle = if (isHindi) "ब्लॉक/क्लस्टर/गाँव और बैंक विवरण सहित पूरी किसान सूची" else "Export full farmer master data with Block/Cluster/Village & Bank details",
                    testTag = "export_farmers_csv_btn",
                    enabled = !isBusy,
                    onClick = {
                        scope.launch {
                            isBusy = true
                            runCatching { csvExportManager.exportFarmersCsv() }
                                .onSuccess { file ->
                                    PdfPrintShareHelper.shareFile(context, file, "text/csv", strings.exportFarmersCsv)
                                }
                                .onFailure {
                                    snackbarHostState.showSnackbar(
                                        it.message ?: if (isHindi) "एक्सपोर्ट विफल रहा" else "Export failed"
                                    )
                                }
                            isBusy = false
                        }
                    }
                )

                ExportActionTile(
                    icon = Icons.Filled.Inventory2,
                    iconBg = SecondaryLightBlue,
                    iconTint = SecondaryBlue,
                    title = strings.exportItemsCsv,
                    subtitle = if (isHindi) "उपज-वार खरीद विवरण (बोरी, वज़न, नमी, दर)" else "Export item-wise procurement ledger (bags, weight, moisture, rates)",
                    testTag = "export_items_csv_btn",
                    enabled = !isBusy,
                    onClick = {
                        scope.launch {
                            isBusy = true
                            runCatching { csvExportManager.exportLineItemsLedgerCsv() }
                                .onSuccess { file ->
                                    PdfPrintShareHelper.shareFile(context, file, "text/csv", strings.exportItemsCsv)
                                }
                                .onFailure {
                                    snackbarHostState.showSnackbar(
                                        it.message ?: if (isHindi) "एक्सपोर्ट विफल रहा" else "Export failed"
                                    )
                                }
                            isBusy = false
                        }
                    }
                )

                ExportActionTile(
                    icon = Icons.Filled.CardMembership,
                    iconBg = DashboardLightPurple,
                    iconTint = DashboardPurple,
                    title = strings.exportMembershipCsv,
                    subtitle = if (isHindi) "सदस्य किसान और नए ₹${prefs.membershipFeeInr.toInt()} नामांकन" else "Export Member farmers & new ₹${prefs.membershipFeeInr.toInt()} enrollments",
                    testTag = "export_membership_csv_btn",
                    enabled = !isBusy,
                    onClick = {
                        scope.launch {
                            isBusy = true
                            runCatching { csvExportManager.exportMembershipCsv() }
                                .onSuccess { file ->
                                    PdfPrintShareHelper.shareFile(context, file, "text/csv", strings.exportMembershipCsv)
                                }
                                .onFailure {
                                    snackbarHostState.showSnackbar(
                                        it.message ?: if (isHindi) "एक्सपोर्ट विफल रहा" else "Export failed"
                                    )
                                }
                            isBusy = false
                        }
                    }
                )

                ExportActionTile(
                    icon = Icons.Filled.TableChart,
                    iconBg = BhoomgaadiLightGreen,
                    iconTint = BhoomgaadiDarkGreen,
                    title = strings.exportCompleteExcel,
                    subtitle = if (isHindi) "सभी 4 टैब (बिल, किसान, आइटम, सदस्यता) एक एक्सेल फ़ाइल में" else "All 4 tabs (Bills, Farmers, Items, Membership) in one Excel workbook",
                    testTag = "export_all_excel_btn",
                    enabled = !isBusy,
                    onClick = {
                        scope.launch {
                            isBusy = true
                            runCatching { csvExportManager.exportAllInOneExcelXlsx() }
                                .onSuccess { file ->
                                    PdfPrintShareHelper.shareFile(
                                        context,
                                        file,
                                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                        strings.exportCompleteExcel
                                    )
                                }
                                .onFailure {
                                    snackbarHostState.showSnackbar(
                                        it.message ?: if (isHindi) "एक्सेल एक्सपोर्ट विफल रहा" else "Excel export failed"
                                    )
                                }
                            isBusy = false
                        }
                    }
                )

                ExportActionTile(
                    icon = Icons.Filled.CloudUpload,
                    iconBg = ProcurementLightOrange,
                    iconTint = ProcurementOrange,
                    title = strings.uploadPendingPdfs,
                    subtitle = if (isHindi) "लंबित PDF: ${summary.pendingUploads}" else "Pending PDFs: ${summary.pendingUploads}",
                    testTag = "export_drive_upload_btn",
                    enabled = !isBusy,
                    onClick = {
                        if (!prefs.isDriveConfigured) {
                            scope.launch {
                                snackbarHostState.showSnackbar(strings.driveNotConfiguredMsg)
                            }
                        } else {
                            DriveUploadWorker.enqueue(context)
                            scope.launch {
                                snackbarHostState.showSnackbar(strings.syncQueued)
                            }
                        }
                    }
                )

                ExportActionTile(
                    icon = Icons.Filled.Backup,
                    iconBg = BhoomgaadiLightGreen,
                    iconTint = BhoomgaadiDarkGreen,
                    title = strings.backupExcelDbToDrive,
                    subtitle = "Backups/${prefs.deviceCode}/Latest & Daily (.xlsx + .db)",
                    testTag = "export_drive_full_backup_btn",
                    enabled = !isBusy,
                    onClick = {
                        if (!prefs.isDriveConfigured) {
                            scope.launch {
                                snackbarHostState.showSnackbar(strings.driveNotConfiguredMsg)
                            }
                        } else {
                            scope.launch {
                                isBusy = true
                                val uploadRes = withContext(Dispatchers.IO) {
                                    runCatching {
                                        val drive = DriveService()
                                        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                                        val latestPath = listOf("Backups", prefs.deviceCode, "Latest")
                                        val dailyPath = listOf("Backups", prefs.deviceCode, "Daily")

                                        val xlsxFile = csvExportManager.exportAllInOneExcelXlsx()
                                        drive.uploadFile(
                                            webhookUrl = prefs.driveWebhookUrl,
                                            secret = prefs.driveSyncSecret,
                                            rootFolderId = prefs.driveRootFolderId,
                                            file = xlsxFile,
                                            mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                            subFolders = latestPath,
                                            remoteFileNameOverride = "Bhoomgaadi_Latest_Report.xlsx"
                                        ).getOrThrow()
                                        drive.uploadFile(
                                            webhookUrl = prefs.driveWebhookUrl,
                                            secret = prefs.driveSyncSecret,
                                            rootFolderId = prefs.driveRootFolderId,
                                            file = xlsxFile,
                                            mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                            subFolders = dailyPath,
                                            remoteFileNameOverride = "Bhoomgaadi_Report_$today.xlsx"
                                        ).getOrThrow()

                                        val dbFile = backupManager.createLocalBackupFile().getOrThrow()
                                        drive.uploadFile(
                                            webhookUrl = prefs.driveWebhookUrl,
                                            secret = prefs.driveSyncSecret,
                                            rootFolderId = prefs.driveRootFolderId,
                                            file = dbFile,
                                            mimeType = "application/octet-stream",
                                            subFolders = latestPath,
                                            remoteFileNameOverride = "Bhoomgaadi_Latest_Backup.db"
                                        ).getOrThrow()
                                        drive.uploadFile(
                                            webhookUrl = prefs.driveWebhookUrl,
                                            secret = prefs.driveSyncSecret,
                                            rootFolderId = prefs.driveRootFolderId,
                                            file = dbFile,
                                            mimeType = "application/octet-stream",
                                            subFolders = dailyPath,
                                            remoteFileNameOverride = "Bhoomgaadi_Backup_$today.db"
                                        ).getOrThrow()
                                    }
                                }
                                isBusy = false
                                uploadRes.fold(
                                    onSuccess = {
                                        snackbarHostState.showSnackbar(
                                            if (isHindi) "एक्सेल और SQLite डेटाबेस गूगल ड्राइव (Latest और Daily) में सेव हो गए!"
                                            else "Excel workbook & SQLite database backed up to Google Drive (Latest & Daily)!"
                                        )
                                    },
                                    onFailure = { err ->
                                        snackbarHostState.showSnackbar(
                                            err.message ?: if (isHindi) "ड्राइव बैकअप विफल रहा।" else "Drive backup failed."
                                        )
                                    }
                                )
                            }
                        }
                    }
                )

                // Offline SQLite Full Database Backup & Restore
                SectionCard(title = strings.dbBackupSection) {
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        FieldActionButton(
                            text = strings.saveDbBackup,
                            icon = Icons.Filled.SaveAlt,
                            color = BhoomgaadiDarkGreen,
                            enabled = !isBusy,
                            testTag = "export_db_backup_btn",
                            modifier = Modifier.weight(1f),
                            onClick = { createBackupLauncher.launch("Bhoomgaadi_Backup.db") }
                        )
                        if (currentUser.role == UserRole.ADMIN) {
                            FieldActionButton(
                                text = strings.restoreDbBackup,
                                icon = Icons.Filled.Restore,
                                color = DangerLightRed,
                                contentColor = DangerRed,
                                enabled = !isBusy,
                                testTag = "export_db_restore_btn",
                                modifier = Modifier.weight(1f),
                                onClick = { showRestoreWarning = true }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showRestoreWarning) {
        AlertDialog(
            onDismissRequest = { showRestoreWarning = false },
            title = {
                Text(
                    if (isHindi) "SQLite बैकअप रीस्टोर करें?" else "Restore SQLite Backup?",
                    color = DangerRed,
                    fontWeight = FontWeight.Bold
                )
            },
            text = { Text(strings.restoreDbWarning) },
            confirmButton = {
                Button(
                    onClick = {
                        showRestoreWarning = false
                        restoreBackupLauncher.launch(arrayOf("*/*"))
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DangerRed)
                ) {
                    Text(
                        if (isHindi) "बैकअप फ़ाइल चुनें" else "Select Backup File",
                        color = Color.White
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showRestoreWarning = false }) { Text(strings.cancel) }
            }
        )
    }
}

@Composable
private fun ExportActionTile(
    icon: ImageVector,
    iconBg: Color,
    iconTint: Color,
    title: String,
    subtitle: String,
    testTag: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = CardWhite),
        border = BorderStroke(1.dp, BorderGray.copy(alpha = 0.8f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(iconBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = TextSecondary)
        }
    }
}
