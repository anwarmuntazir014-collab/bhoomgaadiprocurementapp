package com.example.ui.screens.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.data.local.entities.UserEntity
import com.example.domain.model.AppLanguage
import com.example.domain.model.RecordStatus
import com.example.domain.model.UserRole
import com.example.pdf.BillPdfGenerator
import com.example.sync.DriveService
import com.example.sync.PeriodicDriveSyncWorker
import com.example.ui.components.*
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.screens.auth.AuthViewModel
import com.example.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    currentUser: UserEntity,
    viewModel: SettingsViewModel,
    authViewModel: AuthViewModel,
    onBack: () -> Unit
) {
    val isAdmin = currentUser.role == UserRole.ADMIN
    val language by authViewModel.language.collectAsStateWithLifecycle()
    val allUsers by authViewModel.allUsers.collectAsStateWithLifecycle()
    val products by viewModel.products.collectAsStateWithLifecycle()
    val locations by viewModel.locations.collectAsStateWithLifecycle()
    val godowns by viewModel.godowns.collectAsStateWithLifecycle()
    val blocks by viewModel.blocks.collectAsStateWithLifecycle()
    val clusters by viewModel.clusters.collectAsStateWithLifecycle()
    val villages by viewModel.villages.collectAsStateWithLifecycle()
    val bankBranches by viewModel.bankBranches.collectAsStateWithLifecycle()
    val isSyncingMasters by viewModel.isSyncingMasters.collectAsStateWithLifecycle()
    val lastMasterSyncTs by viewModel.lastMasterSyncTs.collectAsStateWithLifecycle()
    val lastMasterSyncSummary by viewModel.lastMasterSyncSummary.collectAsStateWithLifecycle()

    val strings = LocalAppStrings.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val tabs = if (isAdmin) {
        listOf(strings.tabGeneral, strings.tabUsers, strings.tabProducts)
    } else {
        listOf(strings.tabGeneral)
    }
    var selectedTab by remember { mutableIntStateOf(0) }

    BhoomgaadiScaffold(
        title = strings.settings,
        subtitle = "${currentUser.displayName} (${currentUser.role.labelFor(language)})",
        onBack = onBack,
        snackbarHostState = snackbarHostState
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (tabs.size > 1) {
                PrimaryTabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = CardWhite,
                    contentColor = BhoomgaadiDarkGreen
                ) {
                    tabs.forEachIndexed { idx, title ->
                        Tab(
                            selected = selectedTab == idx,
                            onClick = { selectedTab = idx },
                            text = { Text(title, fontWeight = FontWeight.SemiBold) },
                            modifier = Modifier.testTag("settings_tab_$idx")
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 620.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (selectedTab) {
                    0 -> GeneralSettingsTab(
                        currentUser = currentUser,
                        isAdmin = isAdmin,
                        language = language,
                        isSyncingMasters = isSyncingMasters,
                        lastMasterSyncTs = lastMasterSyncTs,
                        lastMasterSyncSummary = lastMasterSyncSummary,
                        viewModel = viewModel,
                        onSetLanguage = authViewModel::setLanguage,
                        onMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                    )
                    1 -> UsersAndPasswordsTab(
                        currentUser = currentUser,
                        users = allUsers,
                        authViewModel = authViewModel,
                        onMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                    )
                    2 -> MasterDataTab(
                        currentUser = currentUser,
                        products = products,
                        locations = locations,
                        godowns = godowns,
                        blocks = blocks,
                        clusters = clusters,
                        villages = villages,
                        bankBranches = bankBranches,
                        isSyncingMasters = isSyncingMasters,
                        lastMasterSyncTs = lastMasterSyncTs,
                        lastMasterSyncSummary = lastMasterSyncSummary,
                        viewModel = viewModel,
                        onMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                    )
                }
            }
        }
    }
}

@Composable
private fun GeneralSettingsTab(
    currentUser: UserEntity,
    isAdmin: Boolean,
    language: AppLanguage,
    isSyncingMasters: Boolean,
    lastMasterSyncTs: Long,
    lastMasterSyncSummary: String,
    viewModel: SettingsViewModel,
    onSetLanguage: (AppLanguage) -> Unit,
    onMessage: (String) -> Unit
) {
    val prefs = viewModel.prefs
    val strings = LocalAppStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var deviceCode by remember { mutableStateOf(prefs.deviceCode) }
    var seasonYear by remember { mutableStateOf(prefs.procurementYear.toString()) }
    var billSeriesStart by remember { mutableStateOf(prefs.billSeriesStart.toString()) }
    var billSeriesEnd by remember { mutableStateOf(if (prefs.billSeriesEnd > 0) prefs.billSeriesEnd.toString() else "") }
    var previewRefreshTick by remember { mutableIntStateOf(0) }
    var signatory by remember { mutableStateOf(prefs.authorizedSignatory) }
    var qualityManager by remember { mutableStateOf(prefs.qualityManager) }
    var membershipFee by remember { mutableStateOf(prefs.membershipFeeInr.toInt().toString()) }
    var driveWebhookUrl by remember { mutableStateOf(prefs.driveWebhookUrl) }
    var driveSyncSecret by remember { mutableStateOf(prefs.driveSyncSecret) }
    var driveFolderId by remember { mutableStateOf(prefs.driveRootFolderId) }
    var autoDrive by remember { mutableStateOf(prefs.autoQueueDriveUpload) }
    var periodicSync by remember { mutableStateOf(prefs.periodicDriveSyncEnabled) }
    var testingDrive by remember { mutableStateOf(false) }
    var testStatusMessage by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    val isHindi = language == AppLanguage.HINDI

    // Language Selection Card
    SectionCard(title = strings.appLanguageSection) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            FilterChip(
                selected = language == AppLanguage.ENGLISH,
                onClick = { onSetLanguage(AppLanguage.ENGLISH) },
                label = { Text("English (EN)") },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("settings_lang_en")
            )
            FilterChip(
                selected = language == AppLanguage.HINDI,
                onClick = { onSetLanguage(AppLanguage.HINDI) },
                label = { Text("हिन्दी (Hindi)") },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("settings_lang_hi")
            )
        }
    }

    // Offline PDF Storage Card
    SectionCard(title = strings.offlinePdfStorage) {
        val nextPdfPreview = remember(previewRefreshTick) { prefs.nextBillNumberPreview() }
        InfoRow(strings.pdfLocationLabel, BillPdfGenerator.PUBLIC_FOLDER_DISPLAY, boldValue = true)
        InfoRow(strings.pdfFormatLabel, "<BillNo>.pdf ($nextPdfPreview.pdf)", monoValue = true)
    }

    // Google Sheet Dropdown Lists Sync Card (available to both Officers & Admins)
    MasterSheetSyncCard(
        currentUser = currentUser,
        isAdmin = isAdmin,
        isHindi = language == AppLanguage.HINDI,
        isConfigured = prefs.isDriveConfigured,
        isSyncing = isSyncingMasters,
        lastSyncTs = lastMasterSyncTs,
        lastSyncSummary = lastMasterSyncSummary,
        viewModel = viewModel,
        onMessage = onMessage,
        showPushButton = false
    )

    // Center & Billing Settings
    SectionCard(title = strings.centerAndDriveTitle) {
        OutlinedTextField(
            value = deviceCode,
            onValueChange = { if (isAdmin) deviceCode = it.uppercase().take(12) },
            readOnly = !isAdmin,
            label = { Text(strings.deviceCodeLabel) },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_device_code_input")
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = billSeriesStart,
                onValueChange = { if (isAdmin) billSeriesStart = it.filter { c -> c.isDigit() }.take(5) },
                readOnly = !isAdmin,
                label = { Text(if (isHindi) "बिल सीरीज़ शुरू *" else "Bill Series Start *") },
                placeholder = { Text("350") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("settings_bill_series_start_input")
            )
            OutlinedTextField(
                value = billSeriesEnd,
                onValueChange = { if (isAdmin) billSeriesEnd = it.filter { c -> c.isDigit() }.take(5) },
                readOnly = !isAdmin,
                label = { Text(if (isHindi) "अंतिम नंबर (वैकल्पिक)" else "Bill Series End (Opt.)") },
                placeholder = { Text("400") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("settings_bill_series_end_input")
            )
        }
        val previewDevice = deviceCode.trim().uppercase().ifBlank { "DNT-KTK" }
        val previewYear = seasonYear.toIntOrNull() ?: prefs.procurementYear
        val parsedStart = billSeriesStart.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val parsedEnd = billSeriesEnd.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val hasRangeError = billSeriesEnd.isNotBlank() && parsedEnd < parsedStart
        val previewNextSeq = remember(previewRefreshTick, previewDevice, previewYear, parsedStart, parsedEnd) {
            val savedMatches = previewDevice == prefs.deviceCode &&
                previewYear == prefs.procurementYear &&
                parsedStart == prefs.billSeriesStart &&
                parsedEnd == prefs.billSeriesEnd
            if (savedMatches) prefs.nextSequencePreview(previewYear) else parsedStart
        }
        val isSeriesExhausted = parsedEnd > 0 && previewNextSeq > parsedEnd
        val remainingCount = if (parsedEnd > 0) (parsedEnd - previewNextSeq + 1).coerceAtLeast(0) else null
        Spacer(Modifier.height(6.dp))
        Surface(
            color = when {
                hasRangeError || isSeriesExhausted -> DangerLightRed
                remainingCount != null && remainingCount <= 5 -> ProcurementLightOrange
                else -> BhoomgaadiMintTint
            },
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text(
                    text = if (hasRangeError) {
                        if (isHindi) "अंतिम नंबर, शुरुआती नंबर से छोटा नहीं हो सकता।"
                        else "Series End must be greater than or equal to Series Start."
                    } else if (isSeriesExhausted) {
                        if (isHindi) "यह बिल सीरीज़ ($parsedStart–$parsedEnd) समाप्त हो गई है। नई सीरीज़ सेट करें।"
                        else "Assigned series ($parsedStart–$parsedEnd) is exhausted. Set a new Bill Series."
                    } else {
                        val nextFmt = prefs.formatBillNumber(previewDevice, previewYear, previewNextSeq)
                        if (isHindi) "अगला बिल नंबर: $nextFmt" else "Next Bill No.: $nextFmt"
                    },
                    fontFamily = if (hasRangeError || isSeriesExhausted) null else JetBrainsMono,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = when {
                        hasRangeError || isSeriesExhausted -> DangerRed
                        remainingCount != null && remainingCount <= 5 -> ProcurementOrange
                        else -> BhoomgaadiDarkGreen
                    }
                )
                if (!hasRangeError) {
                    val rangeInfo = if (remainingCount != null) {
                        if (isHindi) "अधिकृत सीरीज़: $parsedStart–$parsedEnd • शेष बिल: $remainingCount"
                        else "Assigned Series: $parsedStart–$parsedEnd • Remaining: $remainingCount bills"
                    } else {
                        if (isHindi) "शुरुआती नंबर: $parsedStart • कोई ऊपरी सीमा नहीं (असीमित)"
                        else "Starts from: $parsedStart • No upper limit"
                    }
                    Text(
                        text = rangeInfo,
                        fontSize = 11.sp,
                        color = TextSecondary
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = seasonYear,
                onValueChange = { if (isAdmin) seasonYear = it.filter { c -> c.isDigit() }.take(4) },
                readOnly = !isAdmin,
                label = { Text(strings.procurementYearLabel) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = membershipFee,
                onValueChange = { if (isAdmin) membershipFee = it.filter { c -> c.isDigit() }.take(6) },
                readOnly = !isAdmin,
                label = { Text("${strings.membershipFeeLabel} (₹)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = signatory,
            onValueChange = { if (isAdmin) signatory = it },
            readOnly = !isAdmin,
            label = { Text(strings.authorizedSignatory) },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_authorized_signatory_input")
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = qualityManager,
            onValueChange = { if (isAdmin) qualityManager = it },
            readOnly = !isAdmin,
            label = { Text(strings.qualityManager) },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_quality_manager_input")
        )
        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = BorderGray)
        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(strings.permanentDriveTitle, fontWeight = FontWeight.Bold, color = BhoomgaadiDarkGreen, modifier = Modifier.weight(1f))
            StatusPill(
                text = if (prefs.isDriveConfigured) strings.configuredLabel else strings.notSetLabel,
                bgColor = if (prefs.isDriveConfigured) BhoomgaadiLightGreen else SurfaceSubtle,
                fgColor = if (prefs.isDriveConfigured) BhoomgaadiDarkGreen else TextSecondary
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = strings.permanentDriveSubtitle,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
        Spacer(Modifier.height(8.dp))

        val lastSyncText = if (prefs.lastAutoSyncTimestamp > 0L) {
            "${formatDateTime(prefs.lastAutoSyncTimestamp)} • ${prefs.lastAutoSyncSummary}"
        } else {
            strings.neverSynced
        }
        Surface(color = SurfaceSubtle, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Filled.Sync, contentDescription = null, tint = BhoomgaadiDarkGreen, modifier = Modifier.size(18.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(strings.lastAutoSyncLabel, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    Text(lastSyncText, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        if (isAdmin) {
            OutlinedTextField(
                value = driveWebhookUrl,
                onValueChange = {
                    driveWebhookUrl = it.trim()
                    testStatusMessage = null
                },
                label = { Text(strings.webhookUrlLabel) },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_drive_webhook_url")
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = driveSyncSecret,
                onValueChange = {
                    driveSyncSecret = it.trim()
                    testStatusMessage = null
                },
                label = { Text(strings.syncSecretLabel) },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_drive_secret")
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = driveFolderId,
                onValueChange = { driveFolderId = it.trim() },
                label = { Text(strings.driveFolderIdOptional) },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_drive_folder_id")
            )
            Spacer(Modifier.height(8.dp))

            OutlinedButton(
                onClick = {
                    scope.launch {
                        testingDrive = true
                        testStatusMessage = null
                        val res = withContext(Dispatchers.IO) {
                            DriveService().testConnection(driveWebhookUrl, driveSyncSecret, driveFolderId)
                        }
                        testingDrive = false
                        res.fold(
                            onSuccess = { msg -> testStatusMessage = true to msg },
                            onFailure = { err -> testStatusMessage = false to (err.message ?: "Connection failed.") }
                        )
                    }
                },
                enabled = !testingDrive && driveWebhookUrl.isNotBlank() && driveSyncSecret.isNotBlank(),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("settings_test_drive_btn")
            ) {
                Icon(Icons.Filled.CloudDone, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (testingDrive) strings.testingConnection else strings.testConnection)
            }

            testStatusMessage?.let { (ok, msg) ->
                Spacer(Modifier.height(6.dp))
                Surface(
                    color = if (ok) BhoomgaadiLightGreen else DangerLightRed,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = msg,
                        color = if (ok) BhoomgaadiDarkGreen else DangerRed,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(strings.autoUploadPdfsTitle, fontWeight = FontWeight.SemiBold)
                Text(strings.autoUploadPdfsSubtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
            Switch(
                checked = autoDrive,
                enabled = isAdmin,
                onCheckedChange = { autoDrive = it }
            )
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(strings.autoSync30mTitle, fontWeight = FontWeight.SemiBold)
                Text(strings.autoSync30mSubtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
            Switch(
                checked = periodicSync,
                enabled = isAdmin,
                onCheckedChange = { periodicSync = it }
            )
        }

        if (isAdmin) {
            Spacer(Modifier.height(12.dp))
            FieldActionButton(
                text = strings.saveSettings,
                icon = Icons.Filled.Save,
                color = BhoomgaadiDarkGreen,
                testTag = "settings_save_general_btn",
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (driveWebhookUrl.isNotBlank()) {
                        val validCheck = runCatching { DriveService().validateWebhookUrl(driveWebhookUrl) }
                        if (validCheck.isFailure) {
                            onMessage(validCheck.exceptionOrNull()?.message ?: "Invalid Drive URL.")
                            return@FieldActionButton
                        }
                    }
                    val parsedSeriesStart = billSeriesStart.toIntOrNull() ?: 1
                    if (parsedSeriesStart < 1) {
                        onMessage(
                            if (isHindi) "बिल सीरीज़ शुरुआती नंबर 1 या अधिक होना चाहिए।"
                            else "Bill Series Start must be at least 1."
                        )
                        return@FieldActionButton
                    }
                    val parsedSeriesEnd = if (billSeriesEnd.isBlank()) 0 else (billSeriesEnd.toIntOrNull() ?: -1)
                    if (billSeriesEnd.isNotBlank() && parsedSeriesEnd < parsedSeriesStart) {
                        onMessage(
                            if (isHindi) "बिल सीरीज़ का अंतिम नंबर, शुरुआती नंबर से बड़ा या बराबर होना चाहिए।"
                            else "Bill Series End must be greater than or equal to Bill Series Start."
                        )
                        return@FieldActionButton
                    }
                    viewModel.saveCenterSettings(
                        deviceCode = deviceCode.ifBlank { "DNT-KTK" },
                        procurementYear = seasonYear.toIntOrNull() ?: 2026,
                        billSeriesStart = parsedSeriesStart,
                        billSeriesEnd = parsedSeriesEnd,
                        authorizedSignatory = signatory.ifBlank { strings.authorizedSignatory },
                        qualityManager = qualityManager.ifBlank { strings.qualityManager },
                        membershipFeeInr = membershipFee.toDoubleOrNull() ?: 1100.0,
                        driveWebhookUrl = driveWebhookUrl,
                        driveSyncSecret = driveSyncSecret,
                        driveFolderId = driveFolderId,
                        autoQueueDrive = autoDrive,
                        periodicSyncEnabled = periodicSync,
                        onSequenceAligned = { previewRefreshTick++ }
                    )
                    PeriodicDriveSyncWorker.schedule(context)
                    onMessage(strings.settingsSaved)
                }
            )
        } else {
            Spacer(Modifier.height(8.dp))
            Text(
                strings.adminOnlySettingsNote,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
    }

    // About App Card
    SectionCard(title = strings.aboutAppTitle) {
        InfoRow(strings.brandName, strings.brandSubtitle)
        InfoRow(strings.versionLabel, "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
    }
}

@Composable
private fun UsersAndPasswordsTab(
    currentUser: UserEntity,
    users: List<UserEntity>,
    authViewModel: AuthViewModel,
    onMessage: (String) -> Unit
) {
    val strings = LocalAppStrings.current
    val language = strings.language
    var newMobile by remember { mutableStateOf("") }
    var newDisplayName by remember { mutableStateOf("") }
    var newRole by remember { mutableStateOf(UserRole.OFFICER) }
    var newPassword by remember { mutableStateOf("") }
    var newPassVisible by remember { mutableStateOf(false) }
    var syncNewToSheet by remember { mutableStateOf(authViewModel.prefs.isDriveConfigured) }
    var syncingUsers by remember { mutableStateOf(false) }

    var resetTargetUser by remember { mutableStateOf<UserEntity?>(null) }
    var resetMobileValue by remember { mutableStateOf("") }
    var resetPasswordValue by remember { mutableStateOf("") }
    var resetSyncSheet by remember { mutableStateOf(authViewModel.prefs.isDriveConfigured) }

    SectionCard(title = strings.createNewUserTitle) {
        Text(strings.offlineAndSheetUsersHint, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = newMobile,
            onValueChange = { newMobile = it.filter { c -> c.isDigit() }.take(10) },
            label = { Text(strings.mobileOrUsername) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_new_user_mobile")
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = newDisplayName,
            onValueChange = { newDisplayName = it },
            label = { Text(strings.fullName) },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_new_user_name")
        )
        Spacer(Modifier.height(8.dp))
        SimpleDropdown(
            label = strings.roleLabel,
            selectedText = newRole.labelFor(language),
            items = UserRole.entries,
            itemLabel = { it.labelFor(language) },
            onSelected = { newRole = it }
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = newPassword,
            onValueChange = { newPassword = it.take(64) },
            label = { Text(strings.passwordMin6) },
            trailingIcon = {
                IconButton(onClick = { newPassVisible = !newPassVisible }) {
                    Icon(
                        if (newPassVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = null
                    )
                }
            },
            visualTransformation = if (newPassVisible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_new_user_password")
        )
        if (authViewModel.prefs.isDriveConfigured) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(strings.syncToSheetToggle, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                Switch(checked = syncNewToSheet, onCheckedChange = { syncNewToSheet = it })
            }
        }
        Spacer(Modifier.height(10.dp))
        FieldActionButton(
            text = strings.createUser,
            icon = Icons.Filled.PersonAdd,
            color = BhoomgaadiDarkGreen,
            enabled = newMobile.length == 10 && newDisplayName.trim().length >= 2 && newPassword.length >= 6,
            testTag = "settings_create_user_btn",
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                authViewModel.adminAddUser(newMobile, newDisplayName, newRole, newPassword, syncNewToSheet) { res ->
                    res.fold(
                        onSuccess = { created ->
                            newMobile = ""
                            newDisplayName = ""
                            newPassword = ""
                            onMessage("${created.displayName} (${created.role.labelFor(language)}) ✓")
                        },
                        onFailure = { onMessage(it.message ?: "Could not create user.") }
                    )
                }
            }
        )
    }

    if (authViewModel.prefs.isDriveConfigured) {
        OutlinedButton(
            onClick = {
                syncingUsers = true
                authViewModel.refreshSheetUsers { res ->
                    syncingUsers = false
                    res.fold(
                        onSuccess = { count -> onMessage("Google Sheet users checked ($count updated).") },
                        onFailure = { onMessage(it.message ?: "Sync failed.") }
                    )
                }
            },
            enabled = !syncingUsers,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("settings_refresh_sheet_users_btn")
        ) {
            Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(strings.refreshFromSheet)
        }
    }

    SectionCard(title = "${strings.existingUsers} (${users.size})") {
        users.forEachIndexed { idx, u ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(u.displayName, fontWeight = FontWeight.Bold)
                        StatusPill(
                            text = u.role.labelFor(language),
                            bgColor = if (u.role == UserRole.ADMIN) BhoomgaadiLightGreen else SecondaryLightBlue,
                            fgColor = if (u.role == UserRole.ADMIN) BhoomgaadiDarkGreen else SecondaryBlue
                        )
                    }
                    Text(
                        "${u.mobileNumber.ifBlank { "@${u.username}" }} • ${if (u.isActive) strings.active else strings.disabled} • ${if (u.authSource == "SHEET") "Sheet" else "Local"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (u.isActive) TextSecondary else DangerRed
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        onClick = {
                            resetTargetUser = u
                            resetMobileValue = u.mobileNumber
                            resetPasswordValue = ""
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(strings.resetPassword, fontSize = 11.sp)
                    }
                    if (u.userUuid != currentUser.userUuid) {
                        IconButton(
                            onClick = {
                                authViewModel.adminToggleUser(u.userUuid) { res ->
                                    res.fold(
                                        onSuccess = { onMessage("${u.displayName} ✓") },
                                        onFailure = { onMessage(it.message ?: "Action failed.") }
                                    )
                                }
                            }
                        ) {
                            Icon(
                                imageVector = if (u.isActive) Icons.Filled.PersonOff else Icons.Filled.HowToReg,
                                contentDescription = if (u.isActive) strings.disableUser else strings.enableUser,
                                tint = if (u.isActive) DangerRed else BhoomgaadiGreen
                            )
                        }
                    }
                }
            }
            if (idx < users.lastIndex) HorizontalDivider(color = BorderGray.copy(alpha = 0.5f))
        }
    }

    resetTargetUser?.let { target ->
        AlertDialog(
            onDismissRequest = { resetTargetUser = null },
            title = { Text("${strings.resetPassword}: ${target.displayName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = resetMobileValue,
                        onValueChange = { resetMobileValue = it.filter { c -> c.isDigit() }.take(10) },
                        label = { Text(strings.mobileOrUsername) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = resetPasswordValue,
                        onValueChange = { resetPasswordValue = it.take(64) },
                        label = { Text(strings.newPasswordMin6) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (authViewModel.prefs.isDriveConfigured) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(strings.syncToSheetToggle, style = MaterialTheme.typography.bodySmall)
                            Switch(checked = resetSyncSheet, onCheckedChange = { resetSyncSheet = it })
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = resetPasswordValue.length >= 6,
                    onClick = {
                        authViewModel.adminResetPassword(
                            targetUuid = target.userUuid,
                            newMobileNumber = resetMobileValue.takeIf { it.length == 10 },
                            newPassword = resetPasswordValue,
                            syncToSheet = resetSyncSheet
                        ) { res ->
                            resetTargetUser = null
                            res.fold(
                                onSuccess = { onMessage("${target.displayName} ✓") },
                                onFailure = { onMessage(it.message ?: "Reset failed.") }
                            )
                        }
                    }
                ) { Text(strings.save) }
            },
            dismissButton = {
                TextButton(onClick = { resetTargetUser = null }) { Text(strings.cancel) }
            }
        )
    }
}

@Composable
private fun MasterDataTab(
    currentUser: UserEntity,
    products: List<com.example.data.local.entities.ProductEntity>,
    locations: List<com.example.data.local.entities.LocationEntity>,
    godowns: List<com.example.data.local.entities.GodownEntity>,
    blocks: List<com.example.data.local.entities.BlockEntity>,
    clusters: List<com.example.data.local.entities.ClusterEntity>,
    villages: List<com.example.data.local.entities.VillageEntity>,
    bankBranches: List<com.example.data.local.entities.BankBranchEntity>,
    isSyncingMasters: Boolean,
    lastMasterSyncTs: Long,
    lastMasterSyncSummary: String,
    viewModel: SettingsViewModel,
    onMessage: (String) -> Unit
) {
    val strings = LocalAppStrings.current
    val language = strings.language

    val isHindi = language == AppLanguage.HINDI

    MasterSheetSyncCard(
        currentUser = currentUser,
        isAdmin = currentUser.role == UserRole.ADMIN,
        isHindi = isHindi,
        isConfigured = viewModel.prefs.isDriveConfigured,
        isSyncing = isSyncingMasters,
        lastSyncTs = lastMasterSyncTs,
        lastSyncSummary = lastMasterSyncSummary,
        viewModel = viewModel,
        onMessage = onMessage,
        showPushButton = true
    )

    var prodName by remember { mutableStateOf("") }
    var prodRate by remember { mutableStateOf("") }
    SectionCard(title = "${strings.addProductTitle} (${products.size})") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = prodName,
                onValueChange = { prodName = it },
                label = { Text(strings.productLabel) },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1.4f)
            )
            OutlinedTextField(
                value = prodRate,
                onValueChange = { prodRate = it.filter { c -> c.isDigit() || c == '.' } },
                label = { Text(strings.ratePerKg) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(0.8f)
            )
        }
        Spacer(Modifier.height(8.dp))
        FieldActionButton(
            text = strings.add,
            icon = Icons.Filled.Add,
            color = BhoomgaadiDarkGreen,
            enabled = prodName.isNotBlank() && (prodRate.toDoubleOrNull() ?: 0.0) > 0.0,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                val r = prodRate.toDoubleOrNull() ?: 0.0
                if (prodName.isNotBlank() && r > 0.0) {
                    viewModel.addOrUpdateProduct(name = prodName, ratePerKg = r)
                    prodName = ""
                    prodRate = ""
                    onMessage("${strings.save} ✓")
                }
            }
        )
        Spacer(Modifier.height(8.dp))
        if (products.isEmpty()) {
            Text(
                if (isHindi) "अभी कोई उपज या दर जोड़ी नहीं गई है। ऊपर से अपनी उपज और दर जोड़ें।"
                else "No items or rates added yet. Add your own items and rates above.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        } else {
            products.forEach { p ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(p.stockItemName, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (p.ratePerKg <= 0.0) {
                                if (isHindi) "दर लंबित (₹0/kg) • ${p.status.labelFor(language)}"
                                else "Rate pending (₹0/kg) • ${p.status.labelFor(language)}"
                            } else {
                                "₹${formatQty(p.ratePerKg)}/kg • ${p.status.labelFor(language)}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (p.ratePerKg <= 0.0) ProcurementOrange else TextSecondary
                        )
                    }
                    Switch(
                        checked = p.status == RecordStatus.ACTIVE,
                        onCheckedChange = { viewModel.toggleProductStatus(p) }
                    )
                    IconButton(onClick = {
                        viewModel.deleteProduct(p.productId)
                        onMessage("${strings.delete} ✓")
                    }) {
                        Icon(Icons.Filled.Delete, contentDescription = strings.delete, tint = DangerRed)
                    }
                }
            }
        }
    }

    var locName by remember { mutableStateOf("") }
    var selectedLocId by remember(locations) { mutableStateOf(locations.firstOrNull()?.locationId.orEmpty()) }
    var gdwName by remember { mutableStateOf("") }
    SectionCard(title = "${strings.tabLocations} (${locations.size}) & ${strings.godownLabel} (${godowns.size})") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = locName,
                onValueChange = { locName = it },
                label = { Text(strings.addLocationTitle) },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    if (locName.isNotBlank()) {
                        viewModel.addLocation(locName)
                        locName = ""
                        onMessage("${strings.save} ✓")
                    }
                },
                enabled = locName.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = SecondaryBlue),
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text(strings.add) }
        }
        Spacer(Modifier.height(10.dp))
        SimpleDropdown(
            label = strings.locationLabel,
            selectedText = locations.find { it.locationId == selectedLocId }?.locationName
                ?: if (isHindi) "पहले स्थान जोड़ें" else "Add a Location first",
            items = locations,
            itemLabel = { it.locationName },
            onSelected = { selectedLocId = it.locationId },
            enabled = locations.isNotEmpty()
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = gdwName,
                onValueChange = { gdwName = it },
                label = { Text(strings.addGodownTitle) },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    if (selectedLocId.isNotBlank() && gdwName.isNotBlank()) {
                        viewModel.addGodown(selectedLocId, gdwName)
                        gdwName = ""
                        onMessage("${strings.save} ✓")
                    }
                },
                enabled = selectedLocId.isNotBlank() && gdwName.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = BhoomgaadiDarkGreen),
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text(strings.add) }
        }
        Spacer(Modifier.height(10.dp))
        if (locations.isEmpty()) {
            Text(
                if (isHindi) "अभी कोई खरीद स्थान या अस्थायी गोदाम जोड़ा नहीं गया है।"
                else "No procurement locations or temporary godowns added yet.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        } else {
            locations.forEach { loc ->
                val locGodowns = godowns.filter { it.locationId == loc.locationId }
                HorizontalDivider(color = BorderGray.copy(alpha = 0.5f), modifier = Modifier.padding(vertical = 4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(loc.locationName, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    IconButton(onClick = {
                        viewModel.deleteLocation(loc.locationId)
                        onMessage("${strings.delete} ✓")
                    }) {
                        Icon(Icons.Filled.Delete, contentDescription = strings.delete, tint = DangerRed)
                    }
                }
                locGodowns.forEach { g ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("• ${g.godownName}", style = MaterialTheme.typography.bodySmall, color = TextSecondary, modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            viewModel.deleteGodown(g.godownId)
                            onMessage("${strings.delete} ✓")
                        }) {
                            Icon(Icons.Filled.Delete, contentDescription = strings.delete, tint = DangerRed, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    var newBlockName by remember { mutableStateOf("") }
    var selectedBlockId by remember(blocks) { mutableStateOf(blocks.firstOrNull()?.blockId.orEmpty()) }
    var newClusterName by remember { mutableStateOf("") }
    val blockClusters = remember(clusters, selectedBlockId) { clusters.filter { it.blockId == selectedBlockId } }
    var selectedClusterId by remember(blockClusters) { mutableStateOf(blockClusters.firstOrNull()?.clusterId.orEmpty()) }
    var newVillageName by remember { mutableStateOf("") }

    SectionCard(title = "${strings.block} → ${strings.cluster} → ${strings.village}") {
        Text(
            "${blocks.size} ${strings.block} • ${clusters.size} ${strings.cluster} • ${villages.size} ${strings.village}",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
        Spacer(Modifier.height(10.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = newBlockName,
                onValueChange = { newBlockName = it },
                label = { Text("1. ${strings.addBlockTitle}") },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    if (newBlockName.isNotBlank()) {
                        viewModel.addBlock(newBlockName)
                        newBlockName = ""
                        onMessage("${strings.save} ✓")
                    }
                },
                enabled = newBlockName.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = BhoomgaadiDarkGreen),
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text(strings.add) }
        }

        Spacer(Modifier.height(10.dp))
        SimpleDropdown(
            label = strings.block,
            selectedText = blocks.find { it.blockId == selectedBlockId }?.blockName
                ?: if (isHindi) "पहले ब्लॉक जोड़ें" else "Add a Block first",
            items = blocks,
            itemLabel = { it.blockName },
            onSelected = { selectedBlockId = it.blockId },
            enabled = blocks.isNotEmpty()
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = newClusterName,
                onValueChange = { newClusterName = it },
                label = { Text("2. ${strings.addClusterTitle}") },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    if (selectedBlockId.isNotBlank() && newClusterName.isNotBlank()) {
                        viewModel.addCluster(selectedBlockId, newClusterName)
                        newClusterName = ""
                        onMessage("${strings.save} ✓")
                    }
                },
                enabled = selectedBlockId.isNotBlank() && newClusterName.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = SecondaryBlue),
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text(strings.add) }
        }

        Spacer(Modifier.height(10.dp))
        SimpleDropdown(
            label = strings.cluster,
            selectedText = blockClusters.find { it.clusterId == selectedClusterId }?.clusterName
                ?: if (isHindi) "पहले क्लस्टर जोड़ें" else "Add a Cluster first",
            items = blockClusters,
            itemLabel = { it.clusterName },
            onSelected = { selectedClusterId = it.clusterId },
            enabled = blockClusters.isNotEmpty()
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = newVillageName,
                onValueChange = { newVillageName = it },
                label = { Text("3. ${strings.addVillageTitle}") },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    if (selectedClusterId.isNotBlank() && newVillageName.isNotBlank()) {
                        viewModel.addVillage(selectedClusterId, newVillageName)
                        newVillageName = ""
                        onMessage("${strings.save} ✓")
                    }
                },
                enabled = selectedClusterId.isNotBlank() && newVillageName.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = ProcurementAmber),
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text(strings.add) }
        }

        Spacer(Modifier.height(10.dp))
        if (blocks.isEmpty()) {
            Text(
                if (isHindi) "अभी कोई ब्लॉक, क्लस्टर या गाँव जोड़ा नहीं गया है। ऊपर से जोड़ें या किसान एक्सेल फ़ाइल इम्पोर्ट करें।"
                else "No blocks, clusters, or villages added yet. Add them above or import your Farmer Excel sheet.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        } else {
            blocks.forEach { blk ->
                val bClusters = clusters.filter { it.blockId == blk.blockId }
                HorizontalDivider(color = BorderGray.copy(alpha = 0.5f), modifier = Modifier.padding(vertical = 4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(blk.blockName, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    IconButton(onClick = {
                        viewModel.deleteBlock(blk.blockId)
                        onMessage("${strings.delete} ✓")
                    }) {
                        Icon(Icons.Filled.Delete, contentDescription = strings.delete, tint = DangerRed)
                    }
                }
                bClusters.forEach { cls ->
                    val cVillages = villages.filter { it.clusterId == cls.clusterId }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("↳ ${cls.clusterName} (${cVillages.size})", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            viewModel.deleteCluster(cls.clusterId)
                            onMessage("${strings.delete} ✓")
                        }) {
                            Icon(Icons.Filled.Delete, contentDescription = strings.delete, tint = DangerRed, modifier = Modifier.size(18.dp))
                        }
                    }
                    cVillages.forEach { vil ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 28.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("• ${vil.villageName}", style = MaterialTheme.typography.bodySmall, color = TextSecondary, modifier = Modifier.weight(1f))
                            IconButton(onClick = {
                                viewModel.deleteVillage(vil.villageId)
                                onMessage("${strings.delete} ✓")
                            }) {
                                Icon(Icons.Filled.Delete, contentDescription = strings.delete, tint = DangerRed, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    var newBankName by remember { mutableStateOf("") }
    var newBranchName by remember { mutableStateOf("") }
    var newIfscCode by remember { mutableStateOf("") }

    SectionCard(
        title = if (isHindi) "बैंक / शाखा / IFSC (${bankBranches.size})"
        else "Banks / Branches / IFSC (${bankBranches.size})"
    ) {
        OutlinedTextField(
            value = newBankName,
            onValueChange = { newBankName = it },
            label = { Text(if (isHindi) "बैंक का नाम *" else "Bank Name *") },
            placeholder = { Text("State Bank of India / CRGB") },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_bank_name_input")
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = newBranchName,
                onValueChange = { newBranchName = it },
                label = { Text(if (isHindi) "शाखा का नाम *" else "Branch Name *") },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("settings_branch_name_input")
            )
            OutlinedTextField(
                value = newIfscCode,
                onValueChange = { v -> newIfscCode = v.uppercase().filter { it.isLetterOrDigit() }.take(11) },
                label = { Text(if (isHindi) "IFSC कोड *" else "IFSC Code *") },
                supportingText = {
                    val invalid = newIfscCode.isNotEmpty() && newIfscCode.length != 11
                    Text(
                        text = "${newIfscCode.length}/11",
                        color = if (invalid) DangerRed else TextSecondary
                    )
                },
                isError = newIfscCode.isNotEmpty() && newIfscCode.length != 11,
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("settings_ifsc_input")
            )
        }
        Spacer(Modifier.height(6.dp))
        FieldActionButton(
            text = strings.add,
            icon = Icons.Filled.Add,
            color = BhoomgaadiDarkGreen,
            enabled = newBankName.isNotBlank() && newBranchName.isNotBlank() && newIfscCode.length == 11,
            testTag = "settings_add_bank_branch_button",
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                viewModel.addBankBranch(newBankName, newBranchName, newIfscCode) { result ->
                    result.fold(
                        onSuccess = {
                            newBankName = ""
                            newBranchName = ""
                            newIfscCode = ""
                            onMessage("${strings.save} ✓")
                        },
                        onFailure = { ex ->
                            onMessage(ex.message ?: "Unable to save bank branch.")
                        }
                    )
                }
            }
        )
        Spacer(Modifier.height(10.dp))
        if (bankBranches.isEmpty()) {
            Text(
                if (isHindi) "अभी कोई बैंक / शाखा / IFSC जोड़ा नहीं गया है। किसान जोड़ते समय ड्रॉपडाउन के लिए ऊपर से जोड़ें।"
                else "No banks, branches, or IFSC codes added yet. Add them above to populate the Farmer form dropdowns.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        } else {
            bankBranches.forEach { b ->
                HorizontalDivider(color = BorderGray.copy(alpha = 0.5f), modifier = Modifier.padding(vertical = 3.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(b.bankName, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${b.branchName} • ${b.ifscCode}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    IconButton(onClick = {
                        viewModel.deleteBankBranch(b.branchId)
                        onMessage("${strings.delete} ✓")
                    }) {
                        Icon(Icons.Filled.Delete, contentDescription = strings.delete, tint = DangerRed)
                    }
                }
            }
        }
    }
}

@Composable
private fun MasterSheetSyncCard(
    currentUser: UserEntity,
    isAdmin: Boolean,
    isHindi: Boolean,
    isConfigured: Boolean,
    isSyncing: Boolean,
    lastSyncTs: Long,
    lastSyncSummary: String,
    viewModel: SettingsViewModel,
    onMessage: (String) -> Unit,
    showPushButton: Boolean
) {
    var showPushConfirm by remember { mutableStateOf(false) }

    SectionCard(
        title = if (isHindi) "गूगल शीट ड्रॉपडाउन सिंक"
        else "Google Sheet Dropdown Sync"
    ) {
        Text(
            text = if (isHindi) {
                "उपज, खरीद स्थान, गोदाम, ब्लॉक, क्लस्टर, गाँव और बैंक/शाखा/IFSC को 'Bhoomgaadi_Master_Data' गूगल शीट से एक टैप में सिंक करें। डेटा ऑफ़लाइन काम करने के लिए फ़ोन में सेव रहता है।"
            } else {
                "Sync Items, Locations, Godowns, Blocks, Clusters, Villages, and Bank/Branch/IFSC from your 'Bhoomgaadi_Master_Data' Google Sheet in one tap. Saved locally for full offline use."
            },
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
        Spacer(Modifier.height(8.dp))
        Surface(color = SurfaceSubtle, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    Icons.Filled.Sync,
                    contentDescription = null,
                    tint = if (isConfigured) BhoomgaadiDarkGreen else TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (isHindi) "अंतिम ड्रॉपडाउन सिंक" else "Last Dropdown Sync",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                    Text(
                        text = if (lastSyncTs > 0L) {
                            "${formatDateTime(lastSyncTs)} • $lastSyncSummary"
                        } else if (!isConfigured) {
                            if (isHindi) "पहले नीचे ड्राइव / गूगल शीट लिंक सेट करें" else "Link Drive / Google Sheet URL first"
                        } else {
                            if (isHindi) "अभी तक सिंक नहीं हुआ" else "Not synced yet"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        FieldActionButton(
            text = if (isSyncing) {
                if (isHindi) "सिंक हो रहा है..." else "Syncing..."
            } else {
                if (isHindi) "शीट से ड्रॉपडाउन सिंक करें" else "Sync Dropdowns from Sheet"
            },
            icon = Icons.Filled.CloudDownload,
            color = SecondaryBlue,
            enabled = isConfigured && !isSyncing,
            testTag = if (showPushButton) "masters_pull_sheet_btn_admin" else "masters_pull_sheet_btn_general",
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                viewModel.syncMastersFromSheet(currentUser.displayName) { result ->
                    result.fold(
                        onSuccess = { summary ->
                            val msg = if (isHindi) {
                                "सिंक पूरा: ${summary.toDisplayString(isHindi = true)}"
                            } else {
                                "Synced: ${summary.toDisplayString(isHindi = false)}"
                            }
                            onMessage(msg)
                        },
                        onFailure = { ex ->
                            onMessage(ex.message ?: if (isHindi) "सिंक विफल रहा।" else "Sync failed.")
                        }
                    )
                }
            }
        )
        if (showPushButton && isAdmin) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { showPushConfirm = true },
                enabled = isConfigured && !isSyncing,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("masters_push_sheet_btn")
            ) {
                Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (isHindi) "इस फ़ोन की सूचियाँ शीट पर अपलोड करें"
                    else "Upload Current Lists to Sheet"
                )
            }
        }
    }

    if (showPushConfirm) {
        AlertDialog(
            onDismissRequest = { showPushConfirm = false },
            title = {
                Text(
                    if (isHindi) "शीट पर अपलोड करें?" else "Upload Lists to Google Sheet?",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    if (isHindi) {
                        "यह इस फ़ोन की वर्तमान उपज, स्थान, गोदाम, ब्लॉक/क्लस्टर/गाँव और बैंक/शाखा/IFSC सूचियों को 'Bhoomgaadi_Master_Data' शीट के चारों टैब में अपडेट कर देगा।"
                    } else {
                        "This will replace the 4 tabs in your 'Bhoomgaadi_Master_Data' Google Sheet with the current Items, Locations/Godowns, Geo Hierarchy, and Bank/Branch/IFSC lists from this phone."
                    }
                )
            },
            confirmButton = {
                Button(onClick = {
                    showPushConfirm = false
                    viewModel.pushMastersToSheet(currentUser) { result ->
                        result.fold(
                            onSuccess = { summary ->
                                val msg = if (isHindi) {
                                    "शीट पर अपलोड हुआ: ${summary.toDisplayString(isHindi = true)}"
                                } else {
                                    "Uploaded to Sheet: ${summary.toDisplayString(isHindi = false)}"
                                }
                                onMessage(msg)
                            },
                            onFailure = { ex ->
                                onMessage(ex.message ?: if (isHindi) "अपलोड विफल रहा।" else "Upload failed.")
                            }
                        )
                    }
                }) {
                    Text(if (isHindi) "हाँ, अपलोड करें" else "Upload")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPushConfirm = false }) {
                    Text(if (isHindi) "रद्द करें" else "Cancel")
                }
            }
        )
    }
}
