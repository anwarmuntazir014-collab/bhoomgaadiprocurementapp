package com.example.ui.components

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.BuildConfig
import com.example.data.local.entities.FarmerEntity
import com.example.domain.model.AppLanguage
import com.example.domain.model.BankAccountType
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.*
import java.io.File

private enum class VerificationDocTarget {
    FARMER_PHOTO,
    AADHAAR_ID,
    BANK_PASSBOOK
}

private fun createVerifyDocFile(context: Context, prefix: String): File {
    val dir = File(context.filesDir, "farmer_docs").apply { mkdirs() }
    return File(dir, "verify_${prefix}_${System.currentTimeMillis()}.jpg")
}

private fun copyVerifyUriToDocs(context: Context, uri: Uri, prefix: String): File? = runCatching {
    val outFile = createVerifyDocFile(context, prefix)
    context.contentResolver.openInputStream(uri)?.use { input ->
        outFile.outputStream().use { output -> input.copyTo(output) }
    }
    outFile
}.getOrNull()

/**
 * Shared 3-step mandatory verification flow required before creating a procurement bill:
 * 1. Check masked Aadhaar (last 4 digits) against physical Aadhaar card; allow update if mismatch.
 * 2. Check masked Bank Account (last 4 digits) & bank details; allow update if mismatch.
 * 3. Upload Farmer Photo (optional), Aadhaar ID Photo (mandatory), Bank Passbook Photo (mandatory unless no bank).
 */
@Composable
fun FarmerVerificationFlowCard(
    farmer: FarmerEntity,
    onEditFarmer: () -> Unit,
    onSaveDocuments: (
        farmerPhotoPath: String,
        idDocPhotoPath: String,
        bankPassbookPhotoPath: String,
        onDone: (Boolean) -> Unit
    ) -> Unit,
    onVerifiedCreateBill: () -> Unit,
    primaryButtonText: String? = null,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val isHindi = strings.language == AppLanguage.HINDI
    val context = LocalContext.current

    val pendingAadhaar = isPendingAadhaar(farmer.aadhaarNumber)
    val hasBankAccount = farmer.bankAccountType != BankAccountType.NONE && farmer.fullAccountNumber.isNotBlank()

    // Reset verification step/ticks when switching farmers or when Aadhaar/Bank changes
    var verifyStep by rememberSaveable(farmer.farmerUuid) { mutableIntStateOf(0) } // 0: Aadhaar, 1: Bank, 2: Docs
    var aadhaarMatched by rememberSaveable(farmer.farmerUuid, farmer.aadhaarNumber) { mutableStateOf(false) }
    var bankMatched by rememberSaveable(farmer.farmerUuid, farmer.fullAccountNumber, farmer.ifsc) { mutableStateOf(false) }

    var farmerPhotoPath by rememberSaveable(farmer.farmerUuid, farmer.farmerPhotoPath) { mutableStateOf(farmer.farmerPhotoPath) }
    var idDocPhotoPath by rememberSaveable(farmer.farmerUuid, farmer.idDocPhotoPath) { mutableStateOf(farmer.idDocPhotoPath) }
    var passbookPhotoPath by rememberSaveable(farmer.farmerUuid, farmer.bankPassbookPhotoPath) { mutableStateOf(farmer.bankPassbookPhotoPath) }
    var isSavingDocs by remember { mutableStateOf(false) }

    val idDocValid = idDocPhotoPath.isNotBlank() && File(idDocPhotoPath).exists()
    val passbookValid = !hasBankAccount || (passbookPhotoPath.isNotBlank() && File(passbookPhotoPath).exists())
    val docsReady = idDocValid && passbookValid
    val allVerified = !pendingAadhaar && aadhaarMatched && bankMatched && docsReady

    // Camera & Gallery launchers
    var pendingTarget by remember { mutableStateOf<VerificationDocTarget?>(null) }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }

    fun applyCapturedPath(target: VerificationDocTarget, path: String) {
        when (target) {
            VerificationDocTarget.FARMER_PHOTO -> farmerPhotoPath = path
            VerificationDocTarget.AADHAAR_ID -> idDocPhotoPath = path
            VerificationDocTarget.BANK_PASSBOOK -> passbookPhotoPath = path
        }
        val nextFarmer = if (target == VerificationDocTarget.FARMER_PHOTO) path else farmerPhotoPath
        val nextId = if (target == VerificationDocTarget.AADHAAR_ID) path else idDocPhotoPath
        val nextPass = if (target == VerificationDocTarget.BANK_PASSBOOK) path else passbookPhotoPath
        isSavingDocs = true
        onSaveDocuments(nextFarmer, nextId, nextPass) { _ -> isSavingDocs = false }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pendingCameraFile
        val t = pendingTarget
        if (ok && f != null && f.exists() && t != null) {
            applyCapturedPath(t, f.absolutePath)
        }
    }

    val launchCamera: (VerificationDocTarget) -> Unit = { target ->
        val docFile = createVerifyDocFile(context, target.name.lowercase())
        pendingTarget = target
        pendingCameraFile = docFile
        val uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.fileprovider", docFile)
        takePictureLauncher.launch(uri)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val t = pendingTarget
        if (granted && t != null) launchCamera(t)
    }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val t = pendingTarget
        if (uri != null && t != null) {
            copyVerifyUriToDocs(context, uri, t.name.lowercase())?.let { copied ->
                applyCapturedPath(t, copied.absolutePath)
            }
        }
    }

    fun requestCamera(target: VerificationDocTarget) {
        pendingTarget = target
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (granted) launchCamera(target) else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }

    fun requestGallery(target: VerificationDocTarget) {
        pendingTarget = target
        galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 3-step visual progress header
        Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = BhoomgaadiMintTint),
            border = BorderStroke(1.dp, BhoomgaadiGreen.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.VerifiedUser, contentDescription = null, tint = BhoomgaadiDarkGreen)
                    Text(
                        text = if (isHindi) "बिल बनाने से पहले किसान सत्यापन अनिवार्य" else "Mandatory Farmer Verification Before Bill",
                        fontWeight = FontWeight.Bold,
                        color = BhoomgaadiDarkGreen,
                        style = MaterialTheme.typography.titleSmall
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VerifyStepPill(
                        label = if (isHindi) "1. आधार" else "1. Aadhaar",
                        isActive = verifyStep == 0,
                        isDone = !pendingAadhaar && aadhaarMatched,
                        onClick = { verifyStep = 0 },
                        modifier = Modifier.weight(1f)
                    )
                    VerifyStepPill(
                        label = if (isHindi) "2. बैंक" else "2. Bank",
                        isActive = verifyStep == 1,
                        isDone = bankMatched,
                        enabled = !pendingAadhaar && aadhaarMatched,
                        onClick = { if (!pendingAadhaar && aadhaarMatched) verifyStep = 1 },
                        modifier = Modifier.weight(1f)
                    )
                    VerifyStepPill(
                        label = if (isHindi) "3. दस्तावेज़" else "3. Docs",
                        isActive = verifyStep == 2,
                        isDone = docsReady,
                        enabled = !pendingAadhaar && aadhaarMatched && bankMatched,
                        onClick = { if (!pendingAadhaar && aadhaarMatched && bankMatched) verifyStep = 2 },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Step content
        when (verifyStep) {
            0 -> {
                SectionCard(
                    title = if (isHindi) "चरण 1: भौतिक आधार कार्ड सत्यापित करें" else "Step 1: Verify Physical Aadhaar Card"
                ) {
                    if (pendingAadhaar) {
                        Surface(
                            color = ProcurementLightOrange,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, ProcurementOrange),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = ProcurementOrange)
                                Text(
                                    text = if (isHindi) {
                                        "इस किसान का आधार नंबर लंबित है। आगे बढ़ने के लिए पहले आधार अपडेट करें।"
                                    } else {
                                        "Aadhaar number is pending for this farmer. Please update Aadhaar before proceeding."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ProcurementOrange,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    } else {
                        Surface(
                            color = SurfaceSubtle,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, BorderGray),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = if (isHindi) "रिकॉर्ड में आधार (अंतिम 4 अंक मिलान करें)" else "Aadhaar on Record (Match Last 4 Digits)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextSecondary
                                )
                                Text(
                                    text = maskAadhaar(farmer.aadhaarNumber),
                                    fontFamily = JetBrainsMono,
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = BhoomgaadiDarkGreen,
                                    modifier = Modifier.testTag("verify_aadhaar_masked_text")
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        KeyValueTable(
                            rows = listOf(
                                strings.farmerNameLabel to farmer.farmerName,
                                strings.fatherHusbandName to farmer.fatherOrHusbandName.ifBlank { "-" },
                                strings.village to "${farmer.village}, ${farmer.block}"
                            )
                        )

                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (aadhaarMatched) BhoomgaadiLightGreen else SurfaceSubtle)
                                .clickable { aadhaarMatched = !aadhaarMatched }
                                .padding(horizontal = 8.dp, vertical = 10.dp)
                                .testTag("verify_aadhaar_checkbox_row"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = aadhaarMatched,
                                onCheckedChange = { aadhaarMatched = it },
                                modifier = Modifier.testTag("verify_aadhaar_checkbox")
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (isHindi) {
                                    "मैंने भौतिक आधार कार्ड से अंतिम 4 अंक मिला लिए हैं और वे सही हैं।"
                                } else {
                                    "I have matched the last 4 digits with the physical Aadhaar card and confirm it is correct."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (aadhaarMatched) BhoomgaadiDarkGreen else TextPrimary
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = onEditFarmer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("verify_update_aadhaar_btn")
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (isHindi) "आधार अपडेट करें" else "Update Aadhaar",
                                maxLines = 1,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        FieldActionButton(
                            text = strings.next,
                            icon = Icons.Filled.ArrowForward,
                            color = BhoomgaadiDarkGreen,
                            enabled = !pendingAadhaar && aadhaarMatched,
                            testTag = "verify_step1_next_btn",
                            modifier = Modifier.weight(1f),
                            onClick = { verifyStep = 1 }
                        )
                    }
                }
            }

            1 -> {
                SectionCard(
                    title = if (isHindi) "चरण 2: बैंक खाता विवरण सत्यापित करें" else "Step 2: Verify Bank Account Details"
                ) {
                    if (!hasBankAccount) {
                        Surface(
                            color = ProcurementLightOrange,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, ProcurementOrange.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (isHindi) {
                                    "इस किसान का कोई बैंक खाता दर्ज नहीं है। बैंक जोड़ने के लिए 'बैंक अपडेट करें' चुनें या जारी रखने की पुष्टि करें।"
                                } else {
                                    "No bank account recorded for this farmer. Tap 'Update Bank' to add one, or confirm to continue."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = ProcurementOrange,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    } else {
                        Surface(
                            color = SurfaceSubtle,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, BorderGray),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = if (isHindi) "खाता संख्या (अंतिम 4 अंक मिलान करें)" else "Account Number (Verify Last 4 Digits)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextSecondary
                                )
                                Text(
                                    text = maskBankAccountLast4(farmer.fullAccountNumber),
                                    fontFamily = JetBrainsMono,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = SecondaryBlue,
                                    modifier = Modifier.testTag("verify_bank_masked_text")
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        KeyValueTable(
                            rows = listOf(
                                strings.bankAccountTypeLabel to farmer.bankAccountType.labelFor(strings.language),
                                strings.accountHolderName to farmer.accountHolderName,
                                strings.bankNameLabel to farmer.bankName,
                                strings.branchLabel to farmer.branch.ifBlank { "-" },
                                strings.ifscCodeLabel to farmer.ifsc
                            )
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (bankMatched) BhoomgaadiLightGreen else SurfaceSubtle)
                            .clickable { bankMatched = !bankMatched }
                            .padding(horizontal = 8.dp, vertical = 10.dp)
                            .testTag("verify_bank_checkbox_row"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = bankMatched,
                            onCheckedChange = { bankMatched = it },
                            modifier = Modifier.testTag("verify_bank_checkbox")
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (hasBankAccount) {
                                if (isHindi) "मैंने बैंक पासबुक से खाता संख्या के अंतिम 4 अंक व IFSC सत्यापित कर लिए हैं।"
                                else "I have verified the last 4 digits of the account number and IFSC with the bank passbook."
                            } else {
                                if (isHindi) "मैंने पुष्टि की है कि किसान का कोई बैंक खाता उपलब्ध नहीं है।"
                                else "I confirm no bank account is available for this farmer."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (bankMatched) BhoomgaadiDarkGreen else TextPrimary
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { verifyStep = 0 },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(strings.back)
                        }
                        OutlinedButton(
                            onClick = onEditFarmer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("verify_update_bank_btn")
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (isHindi) "बैंक अपडेट" else "Update Bank", maxLines = 1)
                        }
                        FieldActionButton(
                            text = strings.next,
                            icon = Icons.Filled.ArrowForward,
                            color = BhoomgaadiDarkGreen,
                            enabled = bankMatched,
                            testTag = "verify_step2_next_btn",
                            modifier = Modifier.weight(1f),
                            onClick = { verifyStep = 2 }
                        )
                    }
                }
            }

            else -> {
                SectionCard(
                    title = if (isHindi) "चरण 3: आवश्यक दस्तावेज़ अपलोड करें" else "Step 3: Upload Verification Documents"
                ) {
                    if (isSavingDocs) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = BhoomgaadiGreen)
                        Spacer(Modifier.height(6.dp))
                    }

                    Text(
                        text = if (isHindi) {
                            "आधार कार्ड और बैंक पासबुक की फोटो अनिवार्य है। किसान की फोटो वैकल्पिक है।"
                        } else {
                            "Aadhaar ID and Bank Passbook photos are mandatory. Farmer Photo is optional."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )

                    Spacer(Modifier.height(10.dp))
                    VerifyDocUploadItem(
                        title = "${strings.farmerPhoto} (${strings.optional})",
                        photoPath = farmerPhotoPath,
                        isMandatory = false,
                        testTagPrefix = "verify_doc_farmer",
                        onCaptureCamera = { requestCamera(VerificationDocTarget.FARMER_PHOTO) },
                        onPickGallery = { requestGallery(VerificationDocTarget.FARMER_PHOTO) }
                    )

                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(color = BorderGray)
                    Spacer(Modifier.height(10.dp))

                    VerifyDocUploadItem(
                        title = "${strings.idDocumentPhoto} *",
                        photoPath = idDocPhotoPath,
                        isMandatory = true,
                        testTagPrefix = "verify_doc_aadhaar",
                        onCaptureCamera = { requestCamera(VerificationDocTarget.AADHAAR_ID) },
                        onPickGallery = { requestGallery(VerificationDocTarget.AADHAAR_ID) }
                    )

                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(color = BorderGray)
                    Spacer(Modifier.height(10.dp))

                    VerifyDocUploadItem(
                        title = if (hasBankAccount) "${strings.bankPassbookPhoto} *" else "${strings.bankPassbookPhoto} (${strings.optional})",
                        photoPath = passbookPhotoPath,
                        isMandatory = hasBankAccount,
                        testTagPrefix = "verify_doc_passbook",
                        onCaptureCamera = { requestCamera(VerificationDocTarget.BANK_PASSBOOK) },
                        onPickGallery = { requestGallery(VerificationDocTarget.BANK_PASSBOOK) }
                    )

                    if (!docsReady) {
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            color = DangerLightRed,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = buildString {
                                    if (!idDocValid) {
                                        append(if (isHindi) "• आधार आईडी फोटो अपलोड करें\n" else "• Upload Aadhaar ID photo\n")
                                    }
                                    if (!passbookValid) {
                                        append(if (isHindi) "• बैंक पासबुक फोटो अपलोड करें" else "• Upload Bank Passbook photo")
                                    }
                                }.trim(),
                                color = DangerRed,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { verifyStep = 1 },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(0.8f)
                                .heightIn(min = 48.dp)
                        ) {
                            Text(strings.back)
                        }
                        FieldActionButton(
                            text = primaryButtonText ?: strings.createNewBill,
                            icon = Icons.Filled.NoteAdd,
                            color = if (allVerified) BhoomgaadiDarkGreen else TextSecondary,
                            enabled = allVerified && !isSavingDocs,
                            testTag = "verify_create_bill_btn",
                            modifier = Modifier.weight(1.5f),
                            onClick = onVerifiedCreateBill
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VerifyStepPill(
    label: String,
    isActive: Boolean,
    isDone: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = when {
        isActive -> BhoomgaadiDarkGreen
        isDone -> BhoomgaadiLightGreen
        else -> CardWhite
    }
    val fg = when {
        isActive -> Color.White
        isDone -> BhoomgaadiDarkGreen
        enabled -> TextSecondary
        else -> TextSecondary.copy(alpha = 0.5f)
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, if (isActive || isDone) BhoomgaadiDarkGreen else BorderGray),
        modifier = modifier
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isDone && !isActive) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(3.dp))
            }
            Text(
                text = label,
                fontSize = 11.5.sp,
                fontWeight = if (isActive || isDone) FontWeight.Bold else FontWeight.Medium,
                color = fg,
                maxLines = 1,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun VerifyDocUploadItem(
    title: String,
    photoPath: String,
    isMandatory: Boolean,
    testTagPrefix: String,
    onCaptureCamera: () -> Unit,
    onPickGallery: () -> Unit
) {
    val strings = LocalAppStrings.current
    val isHindi = strings.language == AppLanguage.HINDI
    val fileExists = photoPath.isNotBlank() && File(photoPath).exists()

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            StatusPill(
                text = when {
                    fileExists -> if (isHindi) "अपलोड है ✓" else "Uploaded ✓"
                    isMandatory -> if (isHindi) "आवश्यक" else "Required"
                    else -> strings.optional
                },
                bgColor = when {
                    fileExists -> BhoomgaadiLightGreen
                    isMandatory -> DangerLightRed
                    else -> SurfaceSubtle
                },
                fgColor = when {
                    fileExists -> BhoomgaadiDarkGreen
                    isMandatory -> DangerRed
                    else -> TextSecondary
                }
            )
        }

        if (fileExists) {
            AsyncImage(
                model = File(photoPath),
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp)
                    .clip(RoundedCornerShape(8.dp))
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = onCaptureCamera,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("${testTagPrefix}_camera_btn")
            ) {
                Icon(Icons.Filled.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (fileExists) strings.replacePhoto else strings.takePhoto, maxLines = 1, fontSize = 12.sp)
            }
            OutlinedButton(
                onClick = onPickGallery,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("${testTagPrefix}_gallery_btn")
            ) {
                Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(strings.chooseFromGallery, maxLines = 1, fontSize = 12.sp)
            }
        }
    }
}
