package com.example.ui.screens.billing

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.domain.model.BillStatus
import com.example.pdf.BhoomgaadiCompanyInfo
import com.example.pdf.PdfPrintShareHelper
import com.example.ui.components.*
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.screens.history.HistoryViewModel
import com.example.ui.theme.*
import kotlinx.coroutines.launch
import java.io.File

private val WhatsAppGreen = Color(0xFF1FAF38)

@Composable
fun ReceiptPreviewScreen(
    billUuid: String,
    historyViewModel: HistoryViewModel,
    onClose: () -> Unit
) {
    val bill by historyViewModel.observeBill(billUuid).collectAsStateWithLifecycle(initialValue = null)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val strings = LocalAppStrings.current

    fun ensurePdf(action: (File) -> Unit) {
        val current = bill ?: return
        val existing = File(current.header.pdfFilePath)
        if (current.header.pdfFilePath.isNotBlank() && existing.exists()) {
            action(existing)
        } else {
            historyViewModel.regeneratePdf(current.header.billUuid) { res ->
                res.fold(
                    onSuccess = { path -> action(File(path)) },
                    onFailure = { err -> scope.launch { snackbarHostState.showSnackbar(err.message ?: "PDF error") } }
                )
            }
        }
    }

    BhoomgaadiScaffold(
        title = strings.receiptPreview,
        subtitle = bill?.header?.billNumber,
        onBack = onClose,
        snackbarHostState = snackbarHostState,
        bottomBar = {
            Surface(color = CardWhite, shadowElevation = 6.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FieldActionButton(
                        text = strings.shareOnWhatsApp,
                        icon = Icons.Filled.Chat,
                        color = WhatsAppGreen,
                        testTag = "receipt_preview_whatsapp_btn",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val current = bill ?: return@FieldActionButton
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
                                    fallbackChooserTitle = strings.sharePdf
                                )
                                if (!opened) {
                                    scope.launch {
                                        snackbarHostState.showSnackbar(strings.whatsAppFallbackNotice)
                                    }
                                }
                            }
                        }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FieldActionButton(
                            text = strings.printReceipt,
                            icon = Icons.Filled.Print,
                            color = SecondaryBlue,
                            testTag = "receipt_preview_print_btn",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val num = bill?.header?.billNumber ?: "Receipt"
                                ensurePdf { PdfPrintShareHelper.printPdf(context, it, num) }
                            }
                        )
                        FieldActionButton(
                            text = strings.sharePdf,
                            icon = Icons.Filled.Share,
                            color = BhoomgaadiGreen,
                            testTag = "receipt_preview_share_btn",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val num = bill?.header?.billNumber ?: "Receipt"
                                ensurePdf { PdfPrintShareHelper.shareFile(context, it, "application/pdf", "${strings.sharePdf}: $num.pdf") }
                            }
                        )
                        FieldActionButton(
                            text = strings.close,
                            color = SlateTileBg,
                            contentColor = TextPrimary,
                            modifier = Modifier.weight(0.75f),
                            onClick = onClose
                        )
                    }
                }
            }
        }
    ) { padding ->
        val current = bill
        if (current == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = BhoomgaadiDarkGreen)
            }
            return@BhoomgaadiScaffold
        }
        val h = current.header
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
                    .widthIn(max = 560.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp)
            ) {
                Card(
                    shape = RoundedCornerShape(6.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.5.dp, TextPrimary),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Text(
                                text = if (h.revisionNumber > 0) "${strings.revisionLabel} ${h.revisionNumber}" else strings.farmerCopy,
                                fontSize = 10.5.sp,
                                color = TextSecondary,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.bhoomgaadi_logo),
                                contentDescription = BhoomgaadiCompanyInfo.FULL_NAME_HI,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.size(64.dp)
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(1.5.dp)
                            ) {
                                Text(
                                    text = BhoomgaadiCompanyInfo.FULL_NAME_HI,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.5.sp,
                                    color = BhoomgaadiDarkGreen,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 17.sp
                                )
                                Text(
                                    text = BhoomgaadiCompanyInfo.CIN_GST_LINE,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 9.5.sp,
                                    color = TextPrimary,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 13.sp
                                )
                                Text(
                                    text = BhoomgaadiCompanyInfo.REGD_OFFICE_HI,
                                    fontSize = 9.sp,
                                    color = TextSecondary,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 12.5.sp
                                )
                                Text(
                                    text = BhoomgaadiCompanyInfo.CURRENT_ADDRESS_HI,
                                    fontSize = 9.sp,
                                    color = TextSecondary,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 12.5.sp
                                )
                                Text(
                                    text = BhoomgaadiCompanyInfo.CONTACT_HI,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 9.5.sp,
                                    color = BhoomgaadiDarkGreen,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "किसान खरीद रसीद  /  FARMER PROCUREMENT RECEIPT",
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.5.sp,
                            color = TextPrimary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (h.billStatus == BillStatus.CANCELLED) {
                            Spacer(Modifier.height(6.dp))
                            Surface(color = DangerLightRed, modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    BillStatus.CANCELLED.labelFor(strings.language).uppercase(),
                                    color = DangerRed,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(4.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        HorizontalDivider(color = TextPrimary)
                        Spacer(Modifier.height(8.dp))

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${strings.billNumber}: ${h.billNumber}", fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            Text("${strings.dateLabel}: ${formatShortDate(h.billDateMillis)}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }

                        Spacer(Modifier.height(8.dp))
                        ReceiptMetaLine(strings.farmerNameLabel, h.farmerNameSnapshot)
                        ReceiptMetaLine(strings.fatherHusbandName, h.farmerFatherOrHusbandSnapshot.ifBlank { "-" })
                        ReceiptMetaLine(strings.aadhaar12Digit, maskAadhaar(h.farmerAadhaarSnapshot))
                        ReceiptMetaLine("${strings.village} / ${strings.block}", "${h.farmerVillageSnapshot}, ${h.farmerBlockSnapshot}")
                        ReceiptMetaLine(strings.shgNameLabel, h.farmerShgNameSnapshot.ifBlank { "-" })
                        ReceiptMetaLine(
                            strings.membershipStatusLabel,
                            when {
                                h.membershipEnrolled && h.membershipPaymentMode.equals("CASH", ignoreCase = true) ->
                                    "Member without registration (Paid in Cash)"
                                h.membershipEnrolled -> "Member without registration"
                                h.farmerMemberCodeSnapshot.isNotBlank() -> "${h.farmerMembershipSnapshot.labelFor(strings.language)} (${h.farmerMemberCodeSnapshot})"
                                else -> h.farmerMembershipSnapshot.labelFor(strings.language)
                            }
                        )
                        ReceiptMetaLine(strings.locationLabel, h.locationNameSnapshot)
                        ReceiptMetaLine(strings.godownLabel, h.godownNameSnapshot)
                        ReceiptMetaLine(strings.permanentGodown, "____________________")

                        Spacer(Modifier.height(10.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(BhoomgaadiDarkGreen)
                                .padding(horizontal = 6.dp, vertical = 6.dp)
                        ) {
                            Text("#", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(0.5f))
                            Text(strings.productLabel, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(2.2f))
                            Text(strings.bagsLabel, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.8f))
                            Text("Wt", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(1.1f))
                            Text("₹/kg", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.9f))
                            Text("₹", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(1.3f))
                        }

                        current.items.sortedBy { it.lineOrder }.forEachIndexed { idx, item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(0.5.dp, BorderGray)
                                    .padding(horizontal = 6.dp, vertical = 6.dp)
                            ) {
                                Text("${idx + 1}", fontSize = 11.sp, modifier = Modifier.weight(0.5f))
                                Text(item.stockItemNameSnapshot, fontSize = 11.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(2.2f))
                                Text("${item.bagCount}", fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.8f))
                                Text(formatQty(item.netQuantityKg), fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.weight(1.1f))
                                Text(formatQty(item.ratePerKg), fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.9f))
                                Text(formatCurrencyWhole(item.lineAmountInr), fontSize = 11.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(1.3f))
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text("${strings.totalBags} : ${h.totalBags}", fontSize = 12.sp)
                            Text("${strings.totalWeightKg} : ${formatQty(h.totalQuantityKg)}", fontSize = 12.sp)
                            Text("${strings.procurementAmount} : ${formatCurrency(procAmt)}", fontSize = 12.sp)
                            if (h.membershipAmountInr > 0.0) {
                                val feeTitle = if (h.membershipAmountInr == 1100.0) {
                                    "Less: ${strings.membershipFeeLabel} (110 × ₹10)"
                                } else {
                                    "Less: ${strings.membershipFeeLabel}"
                                }
                                Text(
                                    "$feeTitle : - ${formatCurrency(h.membershipAmountInr)}",
                                    fontSize = 12.sp,
                                    color = DangerRed,
                                    fontWeight = FontWeight.Medium
                                )
                            } else if (h.membershipEnrolled && h.membershipPaymentMode.equals("CASH", ignoreCase = true)) {
                                Text(
                                    "${strings.membershipFeeLabel} : Paid in Cash",
                                    fontSize = 12.sp,
                                    color = BhoomgaadiDarkGreen,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            Text(
                                "${strings.totalPayable} : ${formatCurrency(h.totalAmountInr)}",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = BhoomgaadiDarkGreen
                            )
                        }

                        Spacer(Modifier.height(24.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            SigBlock(strings.farmerSignature, "")
                            SigBlock("Warehousing Officer", "")
                            SigBlock(strings.qualityManager, h.qualityManagerSnapshot)
                            SigBlock("Center In-Charge", h.authorizedSignatory)
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "This is a Computer Generated Bill",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReceiptMetaLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 1.5.dp)) {
        Text(label, fontSize = 11.5.sp, color = TextSecondary, modifier = Modifier.width(120.dp))
        Text(": $value", fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SigBlock(label: String, name: String = "") {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(min = 66.dp, max = 90.dp)) {
        Box(modifier = Modifier.width(66.dp).height(1.dp).background(TextPrimary))
        Spacer(Modifier.height(3.dp))
        Text(label, fontSize = 8.8.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary, textAlign = TextAlign.Center, lineHeight = 11.sp)
        if (name.isNotBlank()) {
            Text(name, fontSize = 8.sp, color = TextPrimary, textAlign = TextAlign.Center, lineHeight = 10.sp, maxLines = 1)
        }
    }
}
