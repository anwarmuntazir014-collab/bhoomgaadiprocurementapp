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
                        isAdmin = isAdmin,
                        language = language,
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
                        products = products,
                        locations = locations,
                        godowns = godowns,
                        blocks = blocks,
                        clusters = clusters,
                        villages = villages,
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
    isAdmin: Boolean,
    language: AppLanguage,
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
    var signatory by remember { mutableStateOf(prefs.authorizedSignatory) }
    var membershipFee by remember { mutableStateOf(prefs.membershipFeeInr.toInt().toString()) }
    var driveWebhookUrl by remember { mutableStateOf(prefs.driveWebhookUrl) }
    var driveSyncSecret by remember { mutableStateOf(prefs.driveSyncSecret) }
    var driveFolderId by remember { mutableStateOf(prefs.driveRootFolderId) }
    var autoDrive by remember { mutableStateOf(prefs.autoQueueDriveUpload) }
    var periodicSync by remember { mutableStateOf(prefs.periodicDriveSyncEnabled) }
    var testingDrive by remember { mutableStateOf(false) }
    var testStatusMessage by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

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
        InfoRow(strings.pdfLocationLabel, BillPdfGenerator.PUBLIC_FOLDER_DISPLAY, boldValue = true)
        InfoRow(strings.pdfFormatLabel, "<BillNo>.pdf (${prefs.nextBillNumberPreview()}.pdf)", monoValue = true)
    }

    // Center & Billing Settings
    SectionCard(title = strings.centerAndDriveTitle) {
        OutlinedTextField(
            value = deviceCode,
            onValueChange = { if (isAdmin) deviceCode = it.uppercase().take(12) },
            readOnly = !isAdmin,
            label = { Text(strings.deviceCodeLabel) },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        )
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
            modifier = Modifier.fillMaxWidth()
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
                    viewModel.saveCenterSettings(
                        deviceCode = deviceCode.ifBlank { "DNT-KTK" },
                        procurementYear = seasonYear.toIntOrNull() ?: 2026,
                        authorizedSignatory = signatory.ifBlank { strings.authorizedSignatory },
                        membershipFeeInr = membershipFee.toDoubleOrNull() ?: 1100.0,
                        driveWebhookUrl = driveWebhookUrl,
                        driveSyncSecret = driveSyncSecret,
                        driveFolderId = driveFolderId,
                        autoQueueDrive = autoDrive,
                        periodicSyncEnabled = periodicSync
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
        InfoRow(strings.versionLabel, "3.0.0")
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
    products: List<com.example.data.local.entities.ProductEntity>,
    locations: List<com.example.data.local.entities.LocationEntity>,
    godowns: List<com.example.data.local.entities.GodownEntity>,
    blocks: List<com.example.data.local.entities.BlockEntity>,
    clusters: List<com.example.data.local.entities.ClusterEntity>,
    villages: List<com.example.data.local.entities.VillageEntity>,
    viewModel: SettingsViewModel,
    onMessage: (String) -> Unit
) {
    val strings = LocalAppStrings.current
    val language = strings.language

    val isHindi = language == AppLanguage.HINDI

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
                            "₹${formatQty(p.ratePerKg)}/kg • ${p.status.labelFor(language)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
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
}
