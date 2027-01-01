package com.example.ui.screens.billing

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
        subtitle = bill?.header?.let { "${it.billNumber} • 72mm Thermal" },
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
                                // Always regenerate to ensure old A4 PDFs become 72mm thermal PDFs before printing
                                historyViewModel.regeneratePdf(billUuid) { res ->
                                    res.fold(
                                        onSuccess = { path -> PdfPrintShareHelper.printPdf(context, File(path), num) },
                                        onFailure = { ensurePdf { PdfPrintShareHelper.printPdf(context, it, num) } }
                                    )
                                }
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
                                historyViewModel.regeneratePdf(billUuid) { res ->
                                    res.fold(
                                        onSuccess = { path ->
                                            PdfPrintShareHelper.shareFile(
                                                context,
                                                File(path),
                                                "application/pdf",
                                                "${strings.sharePdf}: $num.pdf"
                                            )
                                        },
                                        onFailure = {
                                            ensurePdf {
                                                PdfPrintShareHelper.shareFile(
                                                    context,
                                                    it,
                                                    "application/pdf",
                                                    "${strings.sharePdf}: $num.pdf"
                                                )
                                            }
                                        }
                                    )
                                }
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
        val dateStr = remember(h.billDateMillis) {
            SimpleDateFormat("dd-MM-yyyy hh:mm a", Locale.US).format(Date(h.billDateMillis))
        }
        val grayscaleFilter = remember {
            ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(SlateTileBg)
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Narrow 72mm thermal receipt preview card
                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, Color.Black),
                    elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 310.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (h.revisionNumber > 0) "${strings.revisionLabel} ${h.revisionNumber}" else strings.farmerCopy,
                            fontSize = 9.5.sp,
                            color = Color.Black,
                            textAlign = TextAlign.End,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(4.dp))
                        Image(
                            painter = painterResource(id = R.drawable.bhoomgaadi_logo),
                            contentDescription = BhoomgaadiCompanyInfo.FULL_NAME_HI,
                            contentScale = ContentScale.Fit,
                            colorFilter = grayscaleFilter,
                            modifier = Modifier.size(62.dp)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = BhoomgaadiCompanyInfo.FULL_NAME_HI,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp,
                            color = Color.Black,
                            textAlign = TextAlign.Center,
                            lineHeight = 16.sp
                        )
                        Text(
                            text = "CIN: ${BhoomgaadiCompanyInfo.CIN}",
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.5.sp,
                            color = Color.Black,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "GST: ${BhoomgaadiCompanyInfo.GST}",
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.5.sp,
                            color = Color.Black,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = BhoomgaadiCompanyInfo.REGD_OFFICE_HI,
                            fontSize = 8.8.sp,
                            color = Color.Black,
                            textAlign = TextAlign.Center,
                            lineHeight = 11.5.sp
                        )
                        Text(
                            text = BhoomgaadiCompanyInfo.CURRENT_ADDRESS_HI,
                            fontSize = 8.8.sp,
                            color = Color.Black,
                            textAlign = TextAlign.Center,
                            lineHeight = 11.5.sp
                        )
                        Text(
                            text = BhoomgaadiCompanyInfo.CONTACT_HI,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.5.sp,
                            color = Color.Black,
                            textAlign = TextAlign.Center
                        )

                        Spacer(Modifier.height(5.dp))
                        HorizontalDivider(thickness = 1.5.dp, color = Color.Black)
                        Text(
                            text = "किसान खरीद रसीद\nFARMER PROCUREMENT RECEIPT",
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.5.sp,
                            color = Color.Black,
                            textAlign = TextAlign.Center,
                            lineHeight = 13.5.sp,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                        HorizontalDivider(thickness = 1.5.dp, color = Color.Black)

                        if (h.billStatus == BillStatus.CANCELLED) {
                            Spacer(Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.2.dp, Color.Black)
                                    .padding(6.dp)
                            ) {
                                Text(
                                    text = "*** CANCELLED / VOID ***",
                                    color = Color.Black,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 11.sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        Spacer(Modifier.height(6.dp))
                        ThermalMetaLine("Bill No.", h.billNumber, boldValue = true)
                        ThermalMetaLine("Date", dateStr)

                        ThermalDashedDivider()
                        ThermalMetaLine("Farmer", h.farmerNameSnapshot, boldValue = true)
                        ThermalMetaLine("F/H Name", h.farmerFatherOrHusbandSnapshot.ifBlank { "-" })
                        ThermalMetaLine("Aadhaar", maskAadhaar(h.farmerAadhaarSnapshot))
                        ThermalMetaLine("Vill/Block", "${h.farmerVillageSnapshot}, ${h.farmerBlockSnapshot}")
                        ThermalMetaLine("SHG Name", h.farmerShgNameSnapshot.ifBlank { "-" })
                        ThermalMetaLine(
                            "Membership",
                            when {
                                h.membershipEnrolled && h.membershipPaymentMode.equals("CASH", ignoreCase = true) ->
                                    "Member without registration (Paid in Cash)"
                                h.membershipEnrolled -> "Member without registration"
                                h.farmerMemberCodeSnapshot.isNotBlank() ->
                                    "${h.farmerMembershipSnapshot.labelFor(strings.language)} (${h.farmerMemberCodeSnapshot})"
                                else -> h.farmerMembershipSnapshot.labelFor(strings.language)
                            },
                            boldValue = h.membershipEnrolled
                        )
                        if (h.accountNumberSnapshot.isNotBlank()) {
                            ThermalMetaLine(
                                "Bank/A/C",
                                "${h.bankNameSnapshot} | A/C: ${maskBankAccount(h.accountNumberSnapshot)} | IFSC: ${h.ifscSnapshot}"
                            )
                        }

                        ThermalDashedDivider()
                        ThermalMetaLine("Location", h.locationNameSnapshot)
                        ThermalMetaLine("Temp Godown", h.godownNameSnapshot)
                        ThermalMetaLine("Perm Godown", "_________________")

                        Spacer(Modifier.height(4.dp))
                        HorizontalDivider(thickness = 1.dp, color = Color.Black)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("ITEM (Bags × Wt | M%)", color = Color.Black, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            Text("AMOUNT (₹)", color = Color.Black, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        }
                        HorizontalDivider(thickness = 1.dp, color = Color.Black)

                        val sortedItems = current.items.sortedBy { it.lineOrder }
                        sortedItems.forEachIndexed { idx, item ->
                            val wtBag = if (item.weightPerBagKg > 0.0) item.weightPerBagKg
                            else if (item.bagCount > 0) item.netQuantityKg / item.bagCount else 0.0
                            val moist = item.moisturePercent.ifBlank { "-" }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        "${idx + 1}. ${item.stockItemNameSnapshot}",
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.Black,
                                        modifier = Modifier.weight(1f).padding(end = 6.dp)
                                    )
                                    Text(
                                        String.format(Locale.US, "%.2f", item.lineAmountInr),
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = JetBrainsMono,
                                        color = Color.Black
                                    )
                                }
                                Text(
                                    "   ${item.bagCount} bags × ${formatQty(wtBag)}kg = ${formatQty(item.netQuantityKg)}kg | M:$moist% @ ₹${formatQty(item.ratePerKg)}",
                                    fontSize = 8.8.sp,
                                    color = Color.Black,
                                    lineHeight = 11.5.sp
                                )
                            }
                            if (idx < sortedItems.lastIndex) {
                                ThermalDashedDivider(verticalPadding = 1.dp)
                            }
                        }

                        HorizontalDivider(thickness = 1.dp, color = Color.Black)
                        Spacer(Modifier.height(4.dp))
                        ThermalTotalRow("Total Bags", "${h.totalBags}")
                        ThermalTotalRow("Total Weight", "${formatQty(h.totalQuantityKg)} kg")
                        ThermalTotalRow("Procurement Amount", "Rs. ${String.format(Locale.US, "%.2f", procAmt)}")
                        if (h.membershipAmountInr > 0.0) {
                            val label = if (h.membershipAmountInr == 1100.0) {
                                "Less: Membership (110×10)"
                            } else {
                                "Less: Membership Fee"
                            }
                            ThermalTotalRow(label, "- Rs. ${String.format(Locale.US, "%.2f", h.membershipAmountInr)}", bold = true)
                        } else if (h.membershipEnrolled && h.membershipPaymentMode.equals("CASH", ignoreCase = true)) {
                            ThermalTotalRow("Membership Fee", "Paid in Cash")
                        }

                        Spacer(Modifier.height(3.dp))
                        HorizontalDivider(thickness = 1.5.dp, color = Color.Black)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("TOTAL PAYABLE", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = Color.Black)
                            Text(
                                "Rs. ${String.format(Locale.US, "%.2f", h.totalAmountInr)}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = JetBrainsMono,
                                color = Color.Black
                            )
                        }
                        HorizontalDivider(thickness = 1.5.dp, color = Color.Black)

                        ThermalDashedDivider(verticalPadding = 6.dp)
                        // 2x2 Signatures matching 72mm thermal PDF layout
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ThermalSigBlock("Farmer Signature", "", modifier = Modifier.weight(1f))
                            ThermalSigBlock("Warehousing Officer", "", modifier = Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ThermalSigBlock("Quality Manager", h.qualityManagerSnapshot, modifier = Modifier.weight(1f))
                            ThermalSigBlock("Center In-Charge", h.authorizedSignatory, modifier = Modifier.weight(1f))
                        }

                        ThermalDashedDivider(verticalPadding = 6.dp)
                        Text(
                            text = "This is a Computer Generated Bill",
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontStyle = FontStyle.Italic,
                            color = Color.Black,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Officer: ${h.operatorName.ifBlank { "-" }}",
                            fontSize = 8.8.sp,
                            color = Color.Black,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "धन्यवाद / Thank You",
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.Black,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ThermalMetaLine(label: String, value: String, boldValue: Boolean = false) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
        Text(label, fontSize = 9.5.sp, color = Color.Black, modifier = Modifier.width(78.dp))
        Text(
            ": $value",
            fontSize = 9.5.sp,
            color = Color.Black,
            fontWeight = if (boldValue) FontWeight.Bold else FontWeight.Normal,
            lineHeight = 12.sp,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ThermalTotalRow(label: String, value: String, bold: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontSize = 9.8.sp, color = Color.Black, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
        Text(value, fontSize = 9.8.sp, color = Color.Black, fontWeight = FontWeight.Bold, fontFamily = JetBrainsMono)
    }
}

@Composable
private fun ThermalSigBlock(label: String, name: String, modifier: Modifier = Modifier) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        Spacer(Modifier.height(22.dp))
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color.Black))
        Spacer(Modifier.height(2.dp))
        Text(label, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, color = Color.Black, textAlign = TextAlign.Center)
        if (name.isNotBlank()) {
            Text("(${name.take(18)})", fontSize = 7.8.sp, color = Color.Black, textAlign = TextAlign.Center, maxLines = 1)
        }
    }
}

@Composable
private fun ThermalDashedDivider(verticalPadding: androidx.compose.ui.unit.Dp = 4.dp) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = verticalPadding)
            .height(1.dp)
    ) {
        drawLine(
            color = Color.Black,
            start = Offset(0f, 0f),
            end = Offset(size.width, 0f),
            strokeWidth = 1.5f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
        )
    }
}
