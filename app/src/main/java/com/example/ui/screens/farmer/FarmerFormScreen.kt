package com.example.ui.screens.farmer

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.BuildConfig
import com.example.data.local.entities.UserEntity
import com.example.domain.model.AppLanguage
import com.example.domain.model.BankAccountType
import com.example.domain.model.MembershipPaymentMode
import com.example.domain.model.MembershipStatus
import com.example.domain.model.RelativeRelationship
import com.example.ui.components.*
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.*
import java.io.File

private enum class DocTarget { FARMER_PHOTO, ID_PROOF, PASSBOOK }

@Composable
fun FarmerFormScreen(
    viewModel: FarmerViewModel,
    currentUser: UserEntity,
    onBack: () -> Unit,
    onCreateBillForFarmer: (farmerUuid: String) -> Unit,
    onGoHome: () -> Unit
) {
    val state by viewModel.formState.collectAsStateWithLifecycle()
    val blocks by viewModel.allBlocks.collectAsStateWithLifecycle()
    val clusters by viewModel.clustersForSelectedBlock.collectAsStateWithLifecycle()
    val villages by viewModel.villagesForSelectedCluster.collectAsStateWithLifecycle()
    val bankBranches by viewModel.allBankBranches.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    val isHindi = strings.language == AppLanguage.HINDI
    val snackbarHostState = remember { SnackbarHostState() }
    val feeLabel = remember(viewModel.membershipFeeInr) { formatCurrencyWhole(viewModel.membershipFeeInr) }

    var pendingTarget by remember { mutableStateOf<DocTarget?>(null) }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }
    var showAddVillageDialog by remember { mutableStateOf(false) }
    var showAddBankDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.errorMessage) {
        state.errorMessage?.let { snackbarHostState.showSnackbar(it) }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val file = pendingCameraFile
        val target = pendingTarget
        if (success && file != null && file.exists() && target != null) {
            applyDocPath(viewModel, target, file.absolutePath)
        }
    }

    val launchCameraFor: (DocTarget) -> Unit = { target ->
        val docFile = createDocPhotoFile(context, target.name.lowercase())
        pendingTarget = target
        pendingCameraFile = docFile
        val uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.fileprovider", docFile)
        takePictureLauncher.launch(uri)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val target = pendingTarget
        if (granted && target != null) launchCameraFor(target)
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        val target = pendingTarget
        if (uri != null && target != null) {
            copyUriToInternalDocs(context, uri, target.name.lowercase())?.let { copied ->
                applyDocPath(viewModel, target, copied.absolutePath)
            }
        }
    }

    fun requestCameraCapture(target: DocTarget) {
        pendingTarget = target
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (granted) launchCameraFor(target) else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }

    fun launchPhotoPicker(target: DocTarget) {
        pendingTarget = target
        photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    val stepTitle = when (state.step) {
        0 -> if (state.isEditMode) "${strings.updateDetails} — ${strings.basicDetails}" else strings.addFarmer
        1 -> strings.bankDetails
        2 -> strings.uploadDocuments
        else -> strings.farmerSummaryTitle
    }

    BhoomgaadiScaffold(
        title = stepTitle,
        subtitle = if (state.step < 3) {
            if (isHindi) "चरण ${state.step + 1} / 3" else "Step ${state.step + 1} of 3"
        } else {
            if (isHindi) "ऑफ़लाइन मास्टर में सेव हुआ" else "Saved to Offline Master"
        },
        onBack = {
            when {
                state.step == 3 -> {
                    viewModel.clearSavedFarmer()
                    onGoHome()
                }
                state.step > 0 -> viewModel.goToStep(state.step - 1)
                else -> onBack()
            }
        },
        snackbarHostState = snackbarHostState,
        bottomBar = {
            if (state.step < 3) {
                Surface(color = CardWhite, shadowElevation = 6.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .imePadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FieldActionButton(
                            text = if (state.step == 0) strings.cancel else strings.back,
                            color = SlateTileBg,
                            contentColor = TextPrimary,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (state.step == 0) onBack() else viewModel.goToStep(state.step - 1)
                            }
                        )
                        if (state.step < 2) {
                            FieldActionButton(
                                text = strings.next,
                                color = SecondaryBlue,
                                testTag = "farmer_step_next_button",
                                modifier = Modifier.weight(1f),
                                onClick = { viewModel.goToStep(state.step + 1) }
                            )
                        } else {
                            FieldActionButton(
                                text = if (state.isSaving) strings.saving else if (state.isEditMode) strings.updateFarmer else strings.saveFarmer,
                                icon = Icons.Filled.CheckCircle,
                                color = BhoomgaadiGreen,
                                enabled = !state.isSaving,
                                testTag = "farmer_form_save_button",
                                modifier = Modifier.weight(1f),
                                onClick = { viewModel.saveFarmer(currentUser.displayName) }
                            )
                        }
                    }
                }
            }
        }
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
                    .widthIn(max = 560.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (state.errorMessage != null) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = DangerLightRed),
                        border = BorderStroke(1.dp, DangerRed),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = DangerRed)
                            Spacer(Modifier.width(8.dp))
                            Text(state.errorMessage.orEmpty(), color = DangerRed, fontWeight = FontWeight.Medium)
                        }
                    }
                }

                when (state.step) {
                    0 -> {
                        SectionCard(title = strings.basicDetails) {
                            if (state.hasExistingAadhaar) {
                                OutlinedTextField(
                                    value = maskAadhaar(state.aadhaarNumber),
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text("${strings.aadhaar12Digit} *") },
                                    trailingIcon = {
                                        TextButton(onClick = { viewModel.beginReplaceAadhaar() }) {
                                            Text(if (isHindi) "बदलें" else "Change")
                                        }
                                    },
                                    supportingText = {
                                        Text(
                                            if (isHindi) "सहमति दर्ज • गोपनीयता के लिए पहले 8 अंक छिपाए गए हैं। बदलने के लिए 'बदलें' पर टैप करें।"
                                            else "Consent recorded • First 8 digits are masked for privacy. Tap 'Change' to update."
                                        )
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("farmer_aadhaar_masked_display")
                                )
                            } else {
                                // Step 1: Mandatory Aadhaar consent question before entering Aadhaar
                                Surface(
                                    color = when (state.aadhaarConsentGiven) {
                                        true -> BhoomgaadiLightGreen
                                        false -> DangerLightRed
                                        null -> SurfaceSubtle
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        when (state.aadhaarConsentGiven) {
                                            true -> BhoomgaadiGreen.copy(alpha = 0.5f)
                                            false -> DangerRed.copy(alpha = 0.5f)
                                            null -> BorderGray
                                        }
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            text = if (isHindi) "क्या किसान अपना आधार नंबर साझा करने के लिए सहमत है? *"
                                            else "Is the farmer willing to share his Aadhaar number? *",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = TextPrimary
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            FilterChip(
                                                selected = state.aadhaarConsentGiven == true,
                                                onClick = { viewModel.setAadhaarConsent(true) },
                                                label = { Text(if (isHindi) "हाँ (Yes)" else "Yes") },
                                                leadingIcon = if (state.aadhaarConsentGiven == true) {
                                                    { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                                                } else null,
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("aadhaar_consent_yes_chip")
                                            )
                                            FilterChip(
                                                selected = state.aadhaarConsentGiven == false,
                                                onClick = { viewModel.setAadhaarConsent(false) },
                                                label = { Text(if (isHindi) "नहीं (No)" else "No") },
                                                leadingIcon = if (state.aadhaarConsentGiven == false) {
                                                    { Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(18.dp)) }
                                                } else null,
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("aadhaar_consent_no_chip")
                                            )
                                        }
                                        if (state.aadhaarConsentGiven == false) {
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                text = if (isHindi) "किसान पंजीकरण के लिए आधार नंबर और सहमति अनिवार्य है।"
                                                else "Aadhaar number and farmer consent are mandatory to register.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = DangerRed,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                    }
                                }

                                if (state.aadhaarConsentGiven == true) {
                                    Spacer(Modifier.height(10.dp))
                                    val dup = state.duplicateAadhaarFarmer
                                    val aadhaarMismatch = state.confirmAadhaarNumber.isNotEmpty() &&
                                        state.confirmAadhaarNumber != state.aadhaarNumber
                                    OutlinedTextField(
                                        value = state.aadhaarNumber,
                                        onValueChange = { v -> viewModel.onAadhaarChanged(v) },
                                        label = { Text("${strings.aadhaar12Digit} *") },
                                        isError = dup != null || (state.aadhaarNumber.isNotEmpty() && state.aadhaarNumber.length < 12),
                                        supportingText = {
                                            when {
                                                dup != null -> Text(
                                                    if (isHindi) "यह आधार नंबर पहले से मास्टर सूची में दर्ज है!"
                                                    else "This Aadhaar number already exists in Master List!",
                                                    color = DangerRed
                                                )
                                                state.isCheckingAadhaar -> Text(
                                                    if (isHindi) "मास्टर सूची में जाँच जारी है..."
                                                    else "Checking master list..."
                                                )
                                                state.aadhaarNumber.length == 12 -> Text(
                                                    if (isHindi) "12/12 अंक • उपलब्ध है (डुप्लीकेट नहीं मिला)"
                                                    else "12/12 digits • Available (not in master list)",
                                                    color = BhoomgaadiDarkGreen
                                                )
                                                else -> Text(
                                                    if (isHindi) "${state.aadhaarNumber.length}/12 अंक (अनिवार्य)"
                                                    else "${state.aadhaarNumber.length}/12 digits (Mandatory)"
                                                )
                                            }
                                        },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("farmer_aadhaar_input")
                                    )
                                    if (dup != null) {
                                        Spacer(Modifier.height(6.dp))
                                        Card(
                                            colors = CardDefaults.cardColors(containerColor = DangerLightRed),
                                            border = BorderStroke(1.dp, DangerRed),
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("aadhaar_duplicate_warning_card")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(10.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = DangerRed)
                                                Spacer(Modifier.width(8.dp))
                                                Column {
                                                    Text(
                                                        if (isHindi) "किसान पहले से पंजीकृत है"
                                                        else "Farmer already registered",
                                                        fontWeight = FontWeight.Bold,
                                                        color = DangerRed,
                                                        style = MaterialTheme.typography.bodyMedium
                                                    )
                                                    Text(
                                                        "${dup.farmerName} • ${dup.village} • ${maskAadhaar(dup.aadhaarNumber)}",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = TextPrimary
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    OutlinedTextField(
                                        value = state.confirmAadhaarNumber,
                                        onValueChange = { v ->
                                            viewModel.updateForm {
                                                it.copy(confirmAadhaarNumber = v.filter { c -> c.isDigit() }.take(12))
                                            }
                                        },
                                        label = {
                                            Text(
                                                if (isHindi) "आधार नंबर पुनः दर्ज करें *"
                                                else "Confirm Aadhaar Number *"
                                            )
                                        },
                                        isError = aadhaarMismatch,
                                        supportingText = {
                                            when {
                                                aadhaarMismatch -> Text(
                                                    if (isHindi) "दोनों आधार नंबर मेल नहीं खा रहे हैं"
                                                    else "Aadhaar numbers do not match",
                                                    color = DangerRed
                                                )
                                                state.confirmAadhaarNumber.length == 12 &&
                                                    state.confirmAadhaarNumber == state.aadhaarNumber -> Text(
                                                    if (isHindi) "दोनों आधार नंबर मेल खाते हैं ✓"
                                                    else "Aadhaar numbers match ✓",
                                                    color = BhoomgaadiDarkGreen
                                                )
                                                else -> Text(
                                                    if (isHindi) "सत्यापन के लिए 12 अंक दोबारा दर्ज करें"
                                                    else "Re-enter 12 digits to cross-check"
                                                )
                                            }
                                        },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("farmer_aadhaar_confirm_input")
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(
                                value = state.farmerName,
                                onValueChange = { v -> viewModel.updateForm { it.copy(farmerName = v) } },
                                label = { Text("${strings.farmerNameLabel} *") },
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("farmer_name_input")
                            )
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(
                                value = state.fatherOrHusbandName,
                                onValueChange = { v -> viewModel.updateForm { it.copy(fatherOrHusbandName = v) } },
                                label = { Text("${strings.fatherHusbandName} *") },
                                isError = state.errorMessage?.contains("Father", ignoreCase = true) == true && state.fatherOrHusbandName.isBlank(),
                                supportingText = {
                                    if (state.fatherOrHusbandName.isBlank()) {
                                        Text(
                                            if (isHindi) "अनिवार्य — बिल पर मुद्रित होगा" else "Mandatory — printed on bill",
                                            color = if (state.errorMessage?.contains("Father", ignoreCase = true) == true) DangerRed else TextSecondary
                                        )
                                    }
                                },
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("farmer_father_husband_input")
                            )
                            Spacer(Modifier.height(12.dp))

                            // STRICT CASCADING SEQUENCE: 1. Block -> 2. Cluster -> 3. Village
                            Text(
                                text = "${if (isHindi) "स्थान क्रम" else "Location Hierarchy"} (${strings.block} → ${strings.cluster} → ${strings.village})",
                                style = MaterialTheme.typography.labelMedium,
                                color = BhoomgaadiDarkGreen
                            )
                            Spacer(Modifier.height(6.dp))

                            SimpleDropdown(
                                label = "1. ${strings.block} *",
                                selectedText = state.block.ifBlank {
                                    if (blocks.isEmpty()) {
                                        if (isHindi) "पहले सेटिंग्स में ब्लॉक जोड़ें" else "Add Blocks in Settings first"
                                    } else {
                                        if (isHindi) "ब्लॉक चुनें" else "Select Block"
                                    }
                                },
                                items = blocks,
                                itemLabel = { it.blockName },
                                onSelected = viewModel::onSelectBlock,
                                enabled = blocks.isNotEmpty(),
                                testTag = "farmer_block_dropdown"
                            )
                            if (blocks.isEmpty()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = if (isHindi) {
                                        "अभी कोई ब्लॉक/क्लस्टर/गाँव जोड़ा नहीं गया है। सेटिंग्स → मास्टर डेटा में जोड़ें या एक्सेल फ़ाइल इम्पोर्ट करें।"
                                    } else {
                                        "No blocks/clusters/villages added yet. Add them in Settings → Master Data or import your Excel sheet."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ProcurementOrange
                                )
                            }
                            Spacer(Modifier.height(10.dp))

                            SimpleDropdown(
                                label = "2. ${strings.cluster} *",
                                selectedText = state.cluster.ifBlank {
                                    if (state.selectedBlockId.isBlank()) {
                                        if (isHindi) "पहले ब्लॉक चुनें" else "Select Block first"
                                    } else {
                                        if (isHindi) "क्लस्टर चुनें" else "Select Cluster"
                                    }
                                },
                                items = clusters,
                                itemLabel = { it.clusterName },
                                onSelected = viewModel::onSelectCluster,
                                enabled = state.selectedBlockId.isNotBlank() && clusters.isNotEmpty(),
                                testTag = "farmer_cluster_dropdown"
                            )
                            Spacer(Modifier.height(10.dp))

                            SimpleDropdown(
                                label = "3. ${strings.village} *",
                                selectedText = state.village.ifBlank {
                                    if (state.selectedClusterId.isBlank()) {
                                        if (isHindi) "पहले क्लस्टर चुनें" else "Select Cluster first"
                                    } else {
                                        if (isHindi) "गाँव चुनें" else "Select Village"
                                    }
                                },
                                items = villages,
                                itemLabel = { it.villageName },
                                onSelected = viewModel::onSelectVillage,
                                enabled = state.selectedClusterId.isNotBlank() && villages.isNotEmpty(),
                                testTag = "farmer_village_dropdown"
                            )
                            if (state.selectedClusterId.isNotBlank()) {
                                TextButton(
                                    onClick = { showAddVillageDialog = true },
                                    modifier = Modifier.align(Alignment.End)
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("${strings.addCustomVillage} (${state.cluster})")
                                }
                            }

                            Spacer(Modifier.height(6.dp))
                            OutlinedTextField(
                                value = state.shgName,
                                onValueChange = { v -> viewModel.updateForm { it.copy(shgName = v) } },
                                label = { Text(strings.shgNameLabel) },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(10.dp))
                            val mobileTooShort = state.mobileNumber.isNotEmpty() && state.mobileNumber.length < 10
                            OutlinedTextField(
                                value = state.mobileNumber,
                                onValueChange = { v ->
                                    viewModel.updateForm { it.copy(mobileNumber = v.filter { c -> c.isDigit() }.take(10)) }
                                },
                                label = { Text("${strings.mobileNumber} (${strings.optional})") },
                                isError = mobileTooShort,
                                supportingText = {
                                    when {
                                        mobileTooShort -> Text(
                                            if (isHindi) "अधूरा मोबाइल नंबर: ${state.mobileNumber.length}/10 अंक (10 अंक आवश्यक)"
                                            else "Incomplete mobile number: ${state.mobileNumber.length}/10 digits (10 required)",
                                            color = DangerRed,
                                            fontWeight = FontWeight.Medium
                                        )
                                        state.mobileNumber.length == 10 -> Text(
                                            if (isHindi) "10/10 अंक ✓" else "10/10 digits ✓",
                                            color = BhoomgaadiDarkGreen
                                        )
                                    }
                                },
                                trailingIcon = if (mobileTooShort) {
                                    { Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = DangerRed) }
                                } else null,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("farmer_mobile_input")
                            )
                            Spacer(Modifier.height(12.dp))
                            if (state.hasExistingMembership) {
                                Surface(
                                    color = BhoomgaadiLightGreen,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, BhoomgaadiGreen.copy(alpha = 0.5f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Filled.Verified, contentDescription = null, tint = BhoomgaadiDarkGreen)
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            if (isHindi) "यह किसान पहले से भूमगादी का सदस्य है।"
                                            else "This farmer is already a Bhoomgaadi Member.",
                                            fontWeight = FontWeight.SemiBold,
                                            color = BhoomgaadiDarkGreen
                                        )
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = state.bmgdMemberCode,
                                    onValueChange = { v -> viewModel.updateForm { it.copy(bmgdMemberCode = v) } },
                                    label = { Text(strings.memberCodeLabel) },
                                    placeholder = { Text(if (isHindi) "यदि अभी नहीं मिला तो खाली छोड़ें" else "Leave blank if not assigned yet") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                Surface(
                                    color = SurfaceSubtle,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, BorderGray),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            text = if (isHindi) "क्या किसान भूमगादी का सदस्य बनना चाहता है? *"
                                            else "Does the farmer want to become a member of Bhoomgaadi? *",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            FilterChip(
                                                selected = state.wantsMembership == true,
                                                onClick = {
                                                    viewModel.updateForm {
                                                        it.copy(
                                                            wantsMembership = true,
                                                            membershipStatus = if (it.membershipPaymentMode == MembershipPaymentMode.CASH) {
                                                                MembershipStatus.MEMBER
                                                            } else MembershipStatus.NON_MEMBER
                                                        )
                                                    }
                                                },
                                                label = { Text(if (isHindi) "हाँ (Yes)" else "Yes") },
                                                leadingIcon = if (state.wantsMembership == true) {
                                                    { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                                                } else null,
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("membership_yes_chip")
                                            )
                                            FilterChip(
                                                selected = state.wantsMembership == false,
                                                onClick = {
                                                    viewModel.updateForm {
                                                        it.copy(
                                                            wantsMembership = false,
                                                            membershipPaymentMode = null,
                                                            membershipStatus = MembershipStatus.NON_MEMBER
                                                        )
                                                    }
                                                },
                                                label = { Text(if (isHindi) "नहीं (No)" else "No") },
                                                leadingIcon = if (state.wantsMembership == false) {
                                                    { Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(18.dp)) }
                                                } else null,
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("membership_no_chip")
                                            )
                                        }
                                        if (state.wantsMembership == true) {
                                            Spacer(Modifier.height(10.dp))
                                            val sharesNoteEn = if (viewModel.membershipFeeInr == 1100.0) " (110 shares × ₹10/share)" else ""
                                            val sharesNoteHi = if (viewModel.membershipFeeInr == 1100.0) " (110 शेयर × ₹10/शेयर)" else ""
                                            Text(
                                                text = if (isHindi) "किसान सदस्यता शेयर शुल्क $feeLabel$sharesNoteHi कैसे जमा करना चाहता है? *"
                                                else "How does the farmer want to pay the membership fee of $feeLabel$sharesNoteEn? *",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Spacer(Modifier.height(6.dp))
                                            MembershipPaymentMode.entries.forEach { mode ->
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .heightIn(min = 48.dp)
                                                ) {
                                                    RadioButton(
                                                        selected = state.membershipPaymentMode == mode,
                                                        onClick = {
                                                            viewModel.updateForm {
                                                                it.copy(
                                                                    membershipPaymentMode = mode,
                                                                    membershipStatus = if (mode == MembershipPaymentMode.CASH) {
                                                                        MembershipStatus.MEMBER
                                                                    } else MembershipStatus.NON_MEMBER
                                                                )
                                                            }
                                                        },
                                                        modifier = Modifier.testTag("membership_mode_${mode.name.lowercase()}")
                                                    )
                                                    Text(
                                                        text = mode.labelFor(strings.language),
                                                        style = MaterialTheme.typography.bodyMedium
                                                    )
                                                }
                                            }
                                            if (state.membershipPaymentMode == MembershipPaymentMode.DEDUCT_FROM_PRODUCE) {
                                                Text(
                                                    text = if (isHindi) "अगला बिल बनाते समय $feeLabel$sharesNoteHi उपज राशि से अपने-आप घटाया जाएगा (बिल में Member without registration दिखेगा)।"
                                                    else "$feeLabel$sharesNoteEn will be deducted from the farmer's produce amount during billing (bill will show 'Member without registration').",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = BhoomgaadiDarkGreen
                                                )
                                            }
                                            if (state.membershipPaymentMode == MembershipPaymentMode.CASH) {
                                                Spacer(Modifier.height(6.dp))
                                                OutlinedTextField(
                                                    value = state.bmgdMemberCode,
                                                    onValueChange = { v -> viewModel.updateForm { it.copy(bmgdMemberCode = v) } },
                                                    label = { Text(strings.memberCodeLabel) },
                                                    placeholder = { Text(if (isHindi) "यदि अभी नहीं मिला तो खाली छोड़ें" else "Leave blank if not assigned yet") },
                                                    singleLine = true,
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        SectionCard(title = strings.bankDetails) {
                            SimpleDropdown(
                                label = strings.bankAccountTypeLabel,
                                selectedText = state.bankAccountType.labelFor(strings.language),
                                items = BankAccountType.entries,
                                itemLabel = { it.labelFor(strings.language) },
                                onSelected = { type -> viewModel.updateForm { it.copy(bankAccountType = type) } }
                            )
                            if (state.bankAccountType == BankAccountType.RELATIVE) {
                                Spacer(Modifier.height(10.dp))
                                SimpleDropdown(
                                    label = "${strings.relationshipLabel} *",
                                    selectedText = state.relativeRelationship?.labelFor(strings.language)
                                        ?: if (isHindi) "संबंध चुनें" else "Select Relationship",
                                    items = RelativeRelationship.entries,
                                    itemLabel = { it.labelFor(strings.language) },
                                    onSelected = { rel -> viewModel.updateForm { it.copy(relativeRelationship = rel) } }
                                )
                            }
                            if (state.bankAccountType != BankAccountType.NONE) {
                                Spacer(Modifier.height(10.dp))
                                OutlinedTextField(
                                    value = state.accountHolderName,
                                    onValueChange = { v -> viewModel.updateForm { it.copy(accountHolderName = v) } },
                                    label = { Text("${strings.accountHolderName} *") },
                                    placeholder = { Text(if (isHindi) "डिफ़ॉल्ट रूप से किसान का नाम" else "Defaults to Farmer Name") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                val bankNames = remember(bankBranches) {
                                    bankBranches.map { it.bankName }.distinct().sorted()
                                }
                                val filteredBranches = remember(bankBranches, state.bankName) {
                                    if (state.bankName.isBlank()) bankBranches
                                    else bankBranches.filter { it.bankName.equals(state.bankName, ignoreCase = true) }
                                }
                                val ifscOptions = remember(filteredBranches) {
                                    filteredBranches.sortedBy { it.ifscCode }
                                }

                                Spacer(Modifier.height(10.dp))
                                SimpleDropdown(
                                    label = "${strings.bankNameLabel} *",
                                    selectedText = state.bankName.ifBlank {
                                        if (bankNames.isEmpty()) {
                                            if (isHindi) "नीचे '+ बैंक / शाखा / IFSC जोड़ें'" else "Tap '+ Add Bank / Branch / IFSC' below"
                                        } else {
                                            if (isHindi) "बैंक चुनें" else "Select Bank Name"
                                        }
                                    },
                                    items = bankNames,
                                    itemLabel = { it },
                                    onSelected = { selectedBank ->
                                        viewModel.updateForm { current ->
                                            val keepBranch = bankBranches.any {
                                                it.bankName.equals(selectedBank, ignoreCase = true) &&
                                                    it.branchName.equals(current.branch, ignoreCase = true)
                                            }
                                            current.copy(
                                                bankName = selectedBank,
                                                branch = if (keepBranch) current.branch else "",
                                                ifsc = if (keepBranch) current.ifsc else ""
                                            )
                                        }
                                    },
                                    enabled = bankNames.isNotEmpty(),
                                    testTag = "farmer_bank_name_dropdown"
                                )
                                Spacer(Modifier.height(10.dp))
                                SimpleDropdown(
                                    label = "${strings.branchLabel} *",
                                    selectedText = state.branch.ifBlank {
                                        if (filteredBranches.isEmpty()) {
                                            if (isHindi) "पहले बैंक चुनें / जोड़ें" else "Select / add a Bank first"
                                        } else {
                                            if (isHindi) "शाखा चुनें" else "Select Branch Name"
                                        }
                                    },
                                    items = filteredBranches,
                                    itemLabel = { "${it.branchName} (${it.ifscCode})" },
                                    onSelected = { entry ->
                                        viewModel.updateForm {
                                            it.copy(
                                                bankName = entry.bankName,
                                                branch = entry.branchName,
                                                ifsc = entry.ifscCode
                                            )
                                        }
                                    },
                                    enabled = filteredBranches.isNotEmpty(),
                                    testTag = "farmer_branch_dropdown"
                                )
                                Spacer(Modifier.height(10.dp))
                                SimpleDropdown(
                                    label = "${strings.ifscCodeLabel} *",
                                    selectedText = state.ifsc.ifBlank {
                                        if (ifscOptions.isEmpty()) {
                                            if (isHindi) "पहले शाखा चुनें / जोड़ें" else "Select / add a Branch first"
                                        } else {
                                            if (isHindi) "IFSC कोड चुनें" else "Select IFSC Code"
                                        }
                                    },
                                    items = ifscOptions,
                                    itemLabel = { "${it.ifscCode} — ${it.branchName}" },
                                    onSelected = { entry ->
                                        viewModel.updateForm {
                                            it.copy(
                                                bankName = entry.bankName,
                                                branch = entry.branchName,
                                                ifsc = entry.ifscCode
                                            )
                                        }
                                    },
                                    enabled = ifscOptions.isNotEmpty(),
                                    testTag = "farmer_ifsc_dropdown"
                                )
                                TextButton(
                                    onClick = { showAddBankDialog = true },
                                    modifier = Modifier
                                        .align(Alignment.End)
                                        .heightIn(min = 48.dp)
                                        .testTag("farmer_add_bank_branch_button")
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (isHindi) "बैंक / शाखा / IFSC जोड़ें" else "Add Bank / Branch / IFSC")
                                }
                                if (bankBranches.isEmpty()) {
                                    Text(
                                        text = if (isHindi) "ड्रॉपडाउन में बैंक उपलब्ध नहीं हैं। ऊपर बटन दबाकर या सेटिंग्स → मास्टर डेटा में जोड़ें।"
                                        else "No banks in dropdown yet. Tap the button above or add them in Settings → Master Data.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ProcurementOrange
                                    )
                                }
                                Spacer(Modifier.height(10.dp))
                                if (state.hasExistingBankAccount) {
                                    OutlinedTextField(
                                        value = maskBankAccount(state.fullAccountNumber),
                                        onValueChange = {},
                                        readOnly = true,
                                        label = { Text(strings.accountNumberLabel) },
                                        trailingIcon = {
                                            TextButton(onClick = { viewModel.beginReplaceBankAccount() }) {
                                                Text(if (isHindi) "बदलें" else "Change")
                                            }
                                        },
                                        supportingText = {
                                            Text(
                                                if (isHindi) "गोपनीयता के लिए केवल अंतिम 5 अंक दिखाए जा रहे हैं। बदलने के लिए 'बदलें' पर टैप करें।"
                                                else "Only last 5 digits are shown for privacy. Tap 'Change' to enter a new account."
                                            )
                                        },
                                        singleLine = true,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("farmer_bank_ac_masked_display")
                                    )
                                } else {
                                    OutlinedTextField(
                                        value = state.fullAccountNumber,
                                        onValueChange = { v ->
                                            viewModel.updateForm { it.copy(fullAccountNumber = v.filter { c -> c.isDigit() }) }
                                        },
                                        label = { Text("${strings.accountNumberLabel} *") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("farmer_bank_ac_input")
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    val mismatch = state.confirmAccountNumber.isNotEmpty() &&
                                        state.confirmAccountNumber != state.fullAccountNumber
                                    OutlinedTextField(
                                        value = state.confirmAccountNumber,
                                        onValueChange = { v ->
                                            viewModel.updateForm { it.copy(confirmAccountNumber = v.filter { c -> c.isDigit() }) }
                                        },
                                        label = { Text("${strings.confirmAccountNumber} *") },
                                        isError = mismatch,
                                        supportingText = {
                                            if (mismatch) {
                                                Text(
                                                    if (isHindi) "दोनों खाता नंबर मेल नहीं खा रहे हैं" else "Account numbers do not match",
                                                    color = DangerRed
                                                )
                                            }
                                        },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("farmer_bank_confirm_ac_input")
                                    )
                                }
                            }
                        }
                    }

                    2 -> {
                        SectionCard(title = strings.uploadDocuments) {
                            DocumentPhotoRow(
                                label = "${strings.farmerPhoto} (${strings.optional})",
                                photoPath = state.farmerPhotoPath,
                                onCaptureCamera = { requestCameraCapture(DocTarget.FARMER_PHOTO) },
                                onPickGallery = { launchPhotoPicker(DocTarget.FARMER_PHOTO) },
                                onClear = { viewModel.updateForm { it.copy(farmerPhotoPath = "") } }
                            )
                            Spacer(Modifier.height(14.dp))
                            HorizontalDivider(color = BorderGray)
                            Spacer(Modifier.height(14.dp))
                            DocumentPhotoRow(
                                label = strings.idDocumentPhoto,
                                photoPath = state.idDocPhotoPath,
                                onCaptureCamera = { requestCameraCapture(DocTarget.ID_PROOF) },
                                onPickGallery = { launchPhotoPicker(DocTarget.ID_PROOF) },
                                onClear = { viewModel.updateForm { it.copy(idDocPhotoPath = "") } }
                            )
                            Spacer(Modifier.height(14.dp))
                            HorizontalDivider(color = BorderGray)
                            Spacer(Modifier.height(14.dp))
                            DocumentPhotoRow(
                                label = strings.bankPassbookPhoto,
                                photoPath = state.bankPassbookPhotoPath,
                                onCaptureCamera = { requestCameraCapture(DocTarget.PASSBOOK) },
                                onPickGallery = { launchPhotoPicker(DocTarget.PASSBOOK) },
                                onClear = { viewModel.updateForm { it.copy(bankPassbookPhotoPath = "") } }
                            )
                        }
                    }

                    else -> {
                        // Step 3: Confirmation Screen matching Layout 1 Screen 9
                        val saved = state.savedFarmer
                        Surface(
                            color = BhoomgaadiLightGreen,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, BhoomgaadiGreen.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = BhoomgaadiGreen, modifier = Modifier.size(28.dp))
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(
                                        strings.farmerSavedSuccess,
                                        fontWeight = FontWeight.Bold,
                                        color = BhoomgaadiDarkGreen,
                                        fontSize = 16.sp
                                    )
                                    Text(
                                        if (isHindi) "ऑफ़लाइन डेटाबेस में सेव हो गया।" else "Saved offline to SQLite Farmer Master.",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                        }
                        if (saved != null) {
                            if (saved.farmerPhotoPath.isNotBlank() && File(saved.farmerPhotoPath).exists()) {
                                AsyncImage(
                                    model = File(saved.farmerPhotoPath),
                                    contentDescription = strings.farmerPhoto,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(84.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .align(Alignment.CenterHorizontally)
                                )
                            }
                            KeyValueTable(
                                rows = listOf(
                                    strings.aadhaar12Digit to maskAadhaar(
                                        saved.aadhaarNumber,
                                        if (isHindi) "आधार लंबित" else "Aadhaar Pending"
                                    ),
                                    strings.farmerNameLabel to saved.farmerName,
                                    strings.fatherHusbandName to saved.fatherOrHusbandName,
                                    strings.block to saved.block,
                                    strings.cluster to saved.cluster,
                                    strings.village to saved.village,
                                    strings.shgNameLabel to saved.shgName,
                                    strings.membershipStatusLabel to buildString {
                                        append(saved.membershipStatus.labelFor(strings.language))
                                        val mode = MembershipPaymentMode.entries.find { it.name == saved.membershipPaymentMode }
                                        if (mode != null) {
                                            append(" (${mode.labelFor(strings.language)})")
                                        }
                                    },
                                    strings.accountNumberLabel to if (saved.fullAccountNumber.isBlank()) (if (isHindi) "नहीं" else "None")
                                    else "${maskBankAccount(saved.fullAccountNumber)} (${saved.bankName.ifBlank { saved.ifsc }})"
                                )
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                FieldActionButton(
                                    text = strings.createNewBill,
                                    color = BhoomgaadiGreen,
                                    testTag = "farmer_added_create_bill_btn",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        viewModel.clearSavedFarmer()
                                        onCreateBillForFarmer(saved.farmerUuid)
                                    }
                                )
                                FieldActionButton(
                                    text = strings.backToHome,
                                    color = SlateTileBg,
                                    contentColor = TextPrimary,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        viewModel.clearSavedFarmer()
                                        onGoHome()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddVillageDialog) {
        var newVillageText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddVillageDialog = false },
            title = { Text("${strings.addVillageTitle} (${state.cluster})", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newVillageText,
                    onValueChange = { newVillageText = it },
                    label = { Text(strings.village) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    if (newVillageText.isNotBlank()) {
                        viewModel.addCustomVillageForCurrentCluster(newVillageText)
                        showAddVillageDialog = false
                    }
                }) { Text(strings.add) }
            },
            dismissButton = { TextButton(onClick = { showAddVillageDialog = false }) { Text(strings.cancel) } }
        )
    }

    if (showAddBankDialog) {
        var dlgBank by remember { mutableStateOf(state.bankName) }
        var dlgBranch by remember { mutableStateOf("") }
        var dlgIfsc by remember { mutableStateOf("") }
        var dlgError by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showAddBankDialog = false },
            title = {
                Text(
                    if (isHindi) "नया बैंक / शाखा / IFSC जोड़ें" else "Add Bank / Branch / IFSC",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = dlgBank,
                        onValueChange = { dlgBank = it; dlgError = null },
                        label = { Text(if (isHindi) "बैंक का नाम *" else "Bank Name *") },
                        placeholder = { Text("State Bank of India / CRGB") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = dlgBranch,
                        onValueChange = { dlgBranch = it; dlgError = null },
                        label = { Text(if (isHindi) "शाखा का नाम *" else "Branch Name *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = dlgIfsc,
                        onValueChange = { v ->
                            dlgIfsc = v.uppercase().filter { it.isLetterOrDigit() }.take(11)
                            dlgError = null
                        },
                        label = { Text(if (isHindi) "IFSC कोड (11 अक्षर) *" else "IFSC Code (11 chars) *") },
                        isError = dlgIfsc.isNotEmpty() && dlgIfsc.length != 11,
                        supportingText = { Text("${dlgIfsc.length}/11") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (dlgError != null) {
                        Text(dlgError.orEmpty(), color = DangerRed, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = dlgBank.isNotBlank() && dlgBranch.isNotBlank() && dlgIfsc.length == 11,
                    onClick = {
                        viewModel.addBankBranchQuick(dlgBank, dlgBranch, dlgIfsc) { result ->
                            result.fold(
                                onSuccess = { showAddBankDialog = false },
                                onFailure = { ex -> dlgError = ex.message ?: "Unable to add bank branch." }
                            )
                        }
                    }
                ) { Text(strings.add) }
            },
            dismissButton = {
                TextButton(onClick = { showAddBankDialog = false }) { Text(strings.cancel) }
            }
        )
    }
}

@Composable
private fun DocumentPhotoRow(
    label: String,
    photoPath: String,
    onCaptureCamera: () -> Unit,
    onPickGallery: () -> Unit,
    onClear: () -> Unit
) {
    val strings = LocalAppStrings.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(label, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        Spacer(Modifier.height(8.dp))
        if (photoPath.isNotBlank() && File(photoPath).exists()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(SurfaceSubtle)
            ) {
                AsyncImage(
                    model = File(photoPath),
                    contentDescription = label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                FilledIconButton(
                    onClick = onClear,
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = DangerRed),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                ) {
                    Icon(Icons.Filled.Close, contentDescription = strings.delete, tint = Color.White)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = onCaptureCamera,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Filled.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (photoPath.isBlank()) strings.takePhoto else strings.replacePhoto)
            }
            OutlinedButton(
                onClick = onPickGallery,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(strings.chooseFromGallery)
            }
        }
    }
}

private fun applyDocPath(viewModel: FarmerViewModel, target: DocTarget, path: String) {
    viewModel.updateForm {
        when (target) {
            DocTarget.FARMER_PHOTO -> it.copy(farmerPhotoPath = path)
            DocTarget.ID_PROOF -> it.copy(idDocPhotoPath = path)
            DocTarget.PASSBOOK -> it.copy(bankPassbookPhotoPath = path)
        }
    }
}

private fun createDocPhotoFile(context: Context, prefix: String): File {
    val dir = File(context.filesDir, "farmer_docs").apply { mkdirs() }
    return File(dir, "${prefix}_${System.currentTimeMillis()}.jpg")
}

private fun copyUriToInternalDocs(context: Context, uri: Uri, prefix: String): File? = runCatching {
    val outFile = createDocPhotoFile(context, prefix)
    context.contentResolver.openInputStream(uri)?.use { input ->
        outFile.outputStream().use { output -> input.copyTo(output) }
    }
    outFile
}.getOrNull()
