package com.example.ui.screens.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.AppPreferences
import com.example.data.local.entities.UserEntity
import com.example.domain.model.BillStatus
import com.example.domain.model.CancellationReason
import com.example.domain.model.DriveUploadStatus
import com.example.domain.model.UserRole
import com.example.pdf.BillPdfGenerator
import com.example.pdf.PdfPrintShareHelper
import com.example.sync.DriveUploadWorker
import com.example.ui.components.*
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.*
import com.example.domain.model.AppLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val WhatsAppGreen = Color(0xFF1FAF38)

@Composable
fun BillDetailScreen(
    billUuid: String,
    currentUser: UserEntity,
    viewModel: HistoryViewModel,
    onBack: () -> Unit,
    onEditBill: (billUuid: String) -> Unit,
    onOpenReceiptPreview: (billUuid: String) -> Unit
) {
    val bill by viewModel.observeBill(billUuid).collectAsStateWithLifecycle(initialValue = null)
    val auditLogs by viewModel.observeBillAuditLogs(billUuid).collectAsStateWithLifecycle(initialValue = emptyList())
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val strings = LocalAppStrings.current
    val language = strings.language
    val isHindi = language == AppLanguage.HINDI

    var showCancelDialog by remember { mutableStateOf(false) }
    var selectedCancelReason by remember { mutableStateOf(CancellationReason.INCORRECT_WEIGHT) }
    var cancelNotes by remember { mutableStateOf("") }
    var whatsAppChoice by remember {
        mutableStateOf<Pair<com.example.data.local.entities.BillWithItems, String>?>(null)
    }

    fun ensurePdf(action: (File) -> Unit) {
        val current = bill ?: return
        val existing = File(current.header.pdfFilePath)
        if (current.header.pdfFilePath.isNotBlank() && existing.exists()) {
            action(existing)
        } else {
            viewModel.regeneratePdf(current.header.billUuid) { res ->
                res.fold(
                    onSuccess = { path -> action(File(path)) },
                    onFailure = { err ->
                        scope.launch { snackbarHostState.showSnackbar(err.message ?: "PDF error") }
                    }
                )
            }
        }
    }

    fun sendPdfToWhatsApp(
        current: com.example.data.local.entities.BillWithItems,
        rawPhone: String?
    ) {
        val h = current.header
        val caption = "${strings.brandName} • ${strings.billNumber}: ${h.billNumber}\n" +
            "${strings.farmerNameLabel}: ${h.farmerNameSnapshot}\n" +
            "${strings.dateLabel}: ${formatShortDate(h.billDateMillis)}\n" +
            "${strings.totalPayable}: ${formatCurrency(h.totalAmountInr)}"
        ensurePdf { file ->
            val opened = PdfPrintShareHelper.sharePdfToWhatsApp(
                context = context,
                file = file,
                caption = caption,
                fallbackChooserTitle = strings.sharePdf,
                rawPhoneNumber = rawPhone
            )
            if (!opened) {
                scope.launch {
                    snackbarHostState.showSnackbar(strings.whatsAppFallbackNotice)
                }
            }
        }
    }

    BhoomgaadiScaffold(
        title = strings.billDetails,
        subtitle = bill?.header?.billNumber,
        onBack = onBack,
        snackbarHostState = snackbarHostState
    ) { padding ->
        val current = bill
        if (current == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = BhoomgaadiDarkGreen)
            }
            return@BhoomgaadiScaffold
        }

        val h = current.header
        val isCancelled = h.billStatus == BillStatus.CANCELLED
        val canEdit = viewModel.canEditBill(h, currentUser)
        val procAmt = if (h.procurementAmountInr > 0.0) h.procurementAmountInr else (h.totalAmountInr + h.membershipAmountInr)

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
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    color = if (isCancelled) DangerLightRed else BhoomgaadiLightGreen,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (isCancelled) DangerRed.copy(alpha = 0.5f) else BhoomgaadiGreen.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${strings.billNumber}: ${h.billNumber}",
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (isCancelled) DangerRed else BhoomgaadiDarkGreen
                            )
                            Text(
                                text = "${strings.dateLabel}: ${formatDateTime(h.billDateMillis)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                            if (h.revisionNumber > 0) {
                                Text(
                                    text = "${strings.revisionLabel} #${h.revisionNumber} • ${h.lastEditedBy} • ${h.lastEditReason}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SecondaryBlue
                                )
                            }
                        }
                        StatusPill(
                            text = h.billStatus.labelFor(language),
                            bgColor = if (isCancelled) DangerRed else BhoomgaadiDarkGreen,
                            fgColor = Color.White
                        )
                    }
                }

                SectionCard(title = strings.farmerDetails) {
                    KeyValueTable(
                        rows = listOf(
                            strings.farmerNameLabel to h.farmerNameSnapshot,
                            strings.fatherHusbandName to h.farmerFatherOrHusbandSnapshot.ifBlank { "-" },
                            strings.aadhaar12Digit to maskAadhaar(
                                h.farmerAadhaarSnapshot,
                                if (language == com.example.domain.model.AppLanguage.HINDI) "आधार लंबित" else "Aadhaar Pending"
                            ),
                            "${strings.village} / ${strings.block}" to "${h.farmerVillageSnapshot}, ${h.farmerBlockSnapshot}",
                            strings.shgNameLabel to h.farmerShgNameSnapshot.ifBlank { "-" },
                            strings.membershipStatusLabel to if (h.membershipEnrolled) {
                                if (h.membershipPaymentMode.equals("CASH", ignoreCase = true) || h.membershipAmountInr <= 0.0) {
                                    "Member without registration (Paid in Cash)"
                                } else {
                                    "Member without registration (₹${h.membershipAmountInr.toInt()} deducted)"
                                }
                            } else {
                                h.farmerMembershipSnapshot.labelFor(language)
                            },
                            strings.bankDetails to if (h.accountNumberSnapshot.isNotBlank()) {
                                "${h.bankNameSnapshot} • ${maskBankAccount(h.accountNumberSnapshot)}"
                            } else {
                                strings.noBankAdded
                            }
                        )
                    )
                }

                SectionCard(title = strings.billInformation) {
                    KeyValueTable(
                        rows = listOf(
                            strings.locationLabel to h.locationNameSnapshot,
                            strings.godownLabel to h.godownNameSnapshot,
                            strings.qualityManager to h.qualityManagerSnapshot.ifBlank { "-" },
                            strings.authorizedSignatory to h.authorizedSignatory,
                            strings.displayName to h.operatorName
                        )
                    )
                }

                SectionCard(title = "${strings.itemsInCurrentBill} (${current.items.size})") {
                    current.items.sortedBy { it.lineOrder }.forEachIndexed { idx, item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${idx + 1}. ${item.stockItemNameSnapshot}", fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${item.bagCount} ${strings.bagsLabel} • ${formatQty(item.netQuantityKg)} kg @ ₹${formatQty(item.ratePerKg)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            Text(formatCurrency(item.lineAmountInr), fontWeight = FontWeight.Bold, fontFamily = JetBrainsMono)
                        }
                        if (idx < current.items.lastIndex) HorizontalDivider(color = BorderGray.copy(alpha = 0.5f))
                    }

                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(color = BhoomgaadiDarkGreen)
                    Spacer(Modifier.height(6.dp))
                    InfoRow(strings.totalBags, h.totalBags.toString(), boldValue = true)
                    InfoRow(strings.totalWeightKg, formatQty(h.totalQuantityKg), boldValue = true, monoValue = true)
                    InfoRow(strings.procurementAmount, formatCurrency(procAmt), boldValue = true, monoValue = true)
                    if (h.membershipAmountInr > 0.0) {
                        val dedTitle = if (h.membershipAmountInr == 1100.0) {
                            "Less: ${strings.membershipFeeLabel} (110 × ₹10)"
                        } else {
                            "Less: ${strings.membershipFeeLabel}"
                        }
                        InfoRow(dedTitle, "- ${formatCurrency(h.membershipAmountInr)}", boldValue = true, monoValue = true)
                    } else if (h.membershipEnrolled && h.membershipPaymentMode.equals("CASH", ignoreCase = true)) {
                        InfoRow("${strings.membershipFeeLabel} (Cash)", "Paid in Cash", boldValue = true)
                    }

                    Spacer(Modifier.height(8.dp))
                    Surface(
                        color = BhoomgaadiLightGreen,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(strings.totalPayable, fontWeight = FontWeight.Bold, color = BhoomgaadiDarkGreen)
                            Text(
                                formatCurrency(h.totalAmountInr),
                                fontSize = 19.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = JetBrainsMono,
                                color = BhoomgaadiDarkGreen
                            )
                        }
                    }
                }

                SectionCard(title = strings.billSummary) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FieldActionButton(
                            text = strings.shareOnWhatsApp,
                            icon = Icons.Filled.Chat,
                            color = WhatsAppGreen,
                            testTag = "bill_detail_whatsapp_btn",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                scope.launch {
                                    val rawMobile = withContext(Dispatchers.IO) {
                                        viewModel.getFarmerMobile(h.farmerUuid)
                                    }
                                    val normalized = PdfPrintShareHelper.normalizeIndianWhatsAppPhone(rawMobile)
                                    if (normalized != null) {
                                        whatsAppChoice = current to normalized
                                    } else {
                                        snackbarHostState.showSnackbar(
                                            if (isHindi) {
                                                "किसान का मान्य मोबाइल नंबर सेव नहीं है। संपर्क चुनने के लिए WhatsApp खुल रहा है।"
                                            } else {
                                                "No valid farmer mobile number saved. Opening WhatsApp contact picker."
                                            }
                                        )
                                        sendPdfToWhatsApp(current, rawPhone = null)
                                    }
                                }
                            }
                        )
                        FieldActionButton(
                            text = strings.viewReceipt,
                            icon = Icons.Filled.PictureAsPdf,
                            color = SecondaryBlue,
                            testTag = "bill_detail_view_pdf_btn",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { onOpenReceiptPreview(h.billUuid) }
                        )
                        FieldActionButton(
                            text = strings.reprintReceipt,
                            icon = Icons.Filled.Print,
                            color = BhoomgaadiDarkGreen,
                            testTag = "bill_detail_print_btn",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                viewModel.regeneratePdf(h.billUuid) { res ->
                                    res.fold(
                                        onSuccess = { path -> PdfPrintShareHelper.printPdf(context, File(path), h.billNumber) },
                                        onFailure = { ensurePdf { PdfPrintShareHelper.printPdf(context, it, h.billNumber) } }
                                    )
                                }
                            }
                        )
                        FieldActionButton(
                            text = strings.sharePdf,
                            icon = Icons.Filled.Share,
                            color = SecondaryLightBlue,
                            contentColor = SecondaryBlue,
                            testTag = "bill_detail_share_btn",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                viewModel.regeneratePdf(h.billUuid) { res ->
                                    res.fold(
                                        onSuccess = { path ->
                                            PdfPrintShareHelper.shareFile(context, File(path), "application/pdf", "${strings.sharePdf}: ${h.billNumber}.pdf")
                                        },
                                        onFailure = {
                                            ensurePdf {
                                                PdfPrintShareHelper.shareFile(context, it, "application/pdf", "${strings.sharePdf}: ${h.billNumber}.pdf")
                                            }
                                        }
                                    )
                                }
                            }
                        )
                        FieldActionButton(
                            text = strings.saveToDrive,
                            icon = Icons.Filled.CloudUpload,
                            color = SecondaryLightBlue,
                            contentColor = SecondaryBlue,
                            testTag = "bill_detail_drive_btn",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                val prefs = AppPreferences(context)
                                if (!prefs.isDriveConfigured) {
                                    scope.launch {
                                        snackbarHostState.showSnackbar(strings.driveNotConfiguredMsg)
                                    }
                                } else {
                                    ensurePdf {
                                        DriveUploadWorker.enqueue(context)
                                        scope.launch {
                                            snackbarHostState.showSnackbar(strings.syncQueued)
                                        }
                                    }
                                }
                            }
                        )

                        if (!isCancelled) {
                            FieldActionButton(
                                text = strings.editBill,
                                icon = Icons.Filled.Edit,
                                color = ProcurementAmber,
                                enabled = canEdit,
                                testTag = "bill_detail_edit_btn",
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { onEditBill(h.billUuid) }
                            )
                        }
                    }
                }

                SectionCard(title = strings.offlinePdfStorage) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = BhoomgaadiGreen)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(strings.offlinePdfSavedAt, fontWeight = FontWeight.Bold)
                            Text(
                                h.publicPdfDisplayPath.ifBlank { "${BillPdfGenerator.PUBLIC_FOLDER_DISPLAY}/${h.billNumber}.pdf" },
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val uploaded = h.driveUploadStatus == DriveUploadStatus.UPLOADED
                        Icon(
                            imageVector = if (uploaded) Icons.Filled.CloudDone else Icons.Filled.CloudQueue,
                            contentDescription = null,
                            tint = if (uploaded) BhoomgaadiGreen else ProcurementAmber
                        )
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text("Google Drive: ${h.driveUploadStatus.labelFor(language)}", fontWeight = FontWeight.Bold)
                            if (uploaded && h.driveFileId.isNotBlank()) {
                                Text(h.driveFileId, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            }
                        }
                    }
                }

                if (!isCancelled) {
                    FieldActionButton(
                        text = strings.cancelVoidBill,
                        icon = Icons.Filled.Block,
                        color = DangerLightRed,
                        contentColor = DangerRed,
                        testTag = "bill_detail_cancel_btn",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { showCancelDialog = true }
                    )
                } else {
                    SectionCard(title = strings.cancelVoidBill, containerColor = DangerLightRed) {
                        InfoRow(strings.cancellationReason, h.cancellationReason?.labelFor(language) ?: BillStatus.CANCELLED.labelFor(language), boldValue = true)
                        if (h.cancellationNotes.isNotBlank()) {
                            InfoRow(strings.cancellationNotes, h.cancellationNotes)
                        }
                        h.cancelledAtMillis?.let { InfoRow(strings.dateLabel, formatDateTime(it)) }
                    }
                }

                if (auditLogs.isNotEmpty()) {
                    SectionCard(title = "${strings.editHistoryTitle} (${auditLogs.size})") {
                        auditLogs.forEachIndexed { idx, log ->
                            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                                Text(log.actionType.labelFor(language), fontWeight = FontWeight.Bold, fontSize = 13.sp, color = BhoomgaadiDarkGreen)
                                Text(log.summary, style = MaterialTheme.typography.bodySmall)
                                Text(
                                    "${log.performedBy} • ${formatDateTime(log.timestampMillis)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                            if (idx < auditLogs.lastIndex) HorizontalDivider(color = BorderGray.copy(alpha = 0.5f))
                        }
                    }
                }
            }
        }
    }

    if (showCancelDialog) {
        AlertDialog(
            onDismissRequest = { showCancelDialog = false },
            title = { Text(strings.cancelVoidBill, color = DangerRed, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SimpleDropdown(
                        label = strings.cancellationReason,
                        selectedText = selectedCancelReason.labelFor(language),
                        items = CancellationReason.entries,
                        itemLabel = { it.labelFor(language) },
                        onSelected = { selectedCancelReason = it }
                    )
                    OutlinedTextField(
                        value = cancelNotes,
                        onValueChange = { cancelNotes = it },
                        label = { Text("${strings.cancellationNotes} (${strings.optional})") },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.cancelBill(billUuid, selectedCancelReason, cancelNotes, currentUser) { res ->
                            showCancelDialog = false
                            scope.launch {
                                res.fold(
                                    onSuccess = { snackbarHostState.showSnackbar("${BillStatus.CANCELLED.labelFor(language)} ✓") },
                                    onFailure = { snackbarHostState.showSnackbar(it.message ?: "Error") }
                                )
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DangerRed)
                ) {
                    Text(strings.confirm)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCancelDialog = false }) { Text(strings.cancel) }
            }
        )
    }

    whatsAppChoice?.let { (selectedBill, normalizedPhone) ->
        WhatsAppShareChoiceDialog(
            farmerName = selectedBill.header.farmerNameSnapshot,
            normalizedPhone = normalizedPhone,
            isHindi = isHindi,
            onDismiss = { whatsAppChoice = null },
            onSendDirectText = {
                whatsAppChoice = null
                val msg = PdfPrintShareHelper.buildBillWhatsAppMessage(selectedBill, isHindi)
                val result = PdfPrintShareHelper.openWhatsAppDirectText(context, normalizedPhone, msg)
                if (result == null) {
                    scope.launch { snackbarHostState.showSnackbar(strings.whatsAppFallbackNotice) }
                }
            },
            onSendPdf = {
                whatsAppChoice = null
                sendPdfToWhatsApp(selectedBill, rawPhone = normalizedPhone)
            }
        )
    }
}
