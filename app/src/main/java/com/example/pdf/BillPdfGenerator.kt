package com.example.pdf

import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.example.R
import com.example.data.local.entities.BillWithItems
import com.example.domain.model.BillStatus
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor

object BhoomgaadiCompanyInfo {
    const val FULL_NAME_HI = "भूम्गादी जैविक कृषक उत्पादक कंपनी मर्यादित"
    const val CIN = "U01100CT2016PTC007498"
    const val GST = "22AAGCB9334B1Z4"
    const val CIN_GST_LINE = "CIN: $CIN  |  GST: $GST"
    const val REGD_OFFICE_HI = "Regd.Off – पुराना जनपद भवन, पेट्रोल पम्प के बाजु में, बचेली रोड दंतेवाड़ा (छ.ग)"
    const val CURRENT_ADDRESS_HI = "वर्तमान पता – रिपा जोडियाबाड़म, केंद्रीय विद्यालय के पास, बिंजाम रोड दंतेवाड़ा (छ.ग)"
    const val CONTACT_HI = "संपर्क हेतु :- मो- 9406489449"
}

data class GeneratedPdfResult(
    val internalFile: File,
    val publicDisplayPath: String
)

object BillPdfGenerator {
    // 3-inch (80mm roll / 72mm printable width) at 72 dpi: 72mm * 72 / 25.4 ≈ 204pt
    const val THERMAL_WIDTH_MM = 72
    const val THERMAL_PAGE_WIDTH_PT = 204
    private const val MARGIN_H = 8f
    private const val CONTENT_WIDTH = THERMAL_PAGE_WIDTH_PT - (MARGIN_H * 2f) // 188pt
    private const val TOP_PADDING = 10f
    private const val BOTTOM_FEED_PADDING = 22f // Extra feed room for thermal tear bar / cutter
    const val PUBLIC_FOLDER_DISPLAY = "Documents/Bhoomgaadi/Bills"

    fun generateAndSaveBillPdf(context: Context, bill: BillWithItems): GeneratedPdfResult {
        val safeBillNo = bill.header.billNumber.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val fileName = "$safeBillNo.pdf"

        // 1. Always write internal mirror named <BillNo>.pdf for PrintManager, FileProvider share, and Drive sync
        val internalDir = File(context.filesDir, "bills_pdf").apply { mkdirs() }
        val internalFile = File(internalDir, fileName)

        // Two-pass layout: measure exact receipt height first so 72mm thermal roll has zero wasted paper or clipping
        val measuredHeight = drawThermalReceipt(context = context, canvas = null, bill = bill)
        val pageHeight = ceil(measuredHeight).toInt().coerceAtLeast(240)

        val document = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(THERMAL_PAGE_WIDTH_PT, pageHeight, 1).create()
        val page = document.startPage(pageInfo)
        page.canvas.drawColor(Color.WHITE)
        drawThermalReceipt(context = context, canvas = page.canvas, bill = bill)
        document.finishPage(page)

        FileOutputStream(internalFile).use { fos ->
            document.writeTo(fos)
        }
        document.close()

        // 2. Save exact <BillNo>.pdf into visible offline folder Documents/Bhoomgaadi/Bills/
        val publicPath = saveToPublicOfflineFolder(context, internalFile, fileName)
        return GeneratedPdfResult(internalFile = internalFile, publicDisplayPath = publicPath)
    }

    private fun saveToPublicOfflineFolder(context: Context, sourceFile: File, fileName: String): String {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val relativePath = "${Environment.DIRECTORY_DOCUMENTS}/Bhoomgaadi/Bills"
                val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

                // Delete any prior version of <BillNo>.pdf (e.g. after bill edit or void) to keep filename clean
                resolver.delete(
                    collection,
                    "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                    arrayOf(fileName, "$relativePath%")
                )

                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }

                val uri = resolver.insert(collection, values)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { out ->
                        sourceFile.inputStream().use { input -> input.copyTo(out) }
                    }
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    "$PUBLIC_FOLDER_DISPLAY/$fileName"
                } else {
                    sourceFile.absolutePath
                }
            } else {
                val extDocs = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
                val targetDir = File(extDocs, "Bhoomgaadi/Bills").apply { mkdirs() }
                val outFile = File(targetDir, fileName)
                sourceFile.copyTo(outFile, overwrite = true)
                outFile.absolutePath
            }
        } catch (_: Exception) {
            // Fallback cleanly to internal path if storage is unavailable
            sourceFile.absolutePath
        }
    }

    /**
     * Draws (or measures when [canvas] is null) a crisp pure black-on-white 72mm thermal receipt.
     * Returns the total required receipt height in points.
     */
    private fun drawThermalReceipt(
        context: Context,
        canvas: Canvas?,
        bill: BillWithItems
    ): Float {
        val h = bill.header
        val leftX = MARGIN_H
        val rightX = THERMAL_PAGE_WIDTH_PT - MARGIN_H
        val centerX = THERMAL_PAGE_WIDTH_PT / 2f
        val contentWInt = CONTENT_WIDTH.toInt()
        var y = TOP_PADDING

        // Monochrome thermal-optimized paints (pure black only — no light grays that fade on thermal heads)
        val solidLine = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 0.9f
        }
        val thickLine = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 1.4f
        }
        val dashedLine = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 0.6f
            pathEffect = DashPathEffect(floatArrayOf(3f, 2f), 0f)
        }
        val boxStroke = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 1.1f
        }

        fun makeTextPaint(
            size: Float,
            bold: Boolean = false,
            italic: Boolean = false,
            align: Paint.Align = Paint.Align.LEFT
        ): TextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = size
            val style = when {
                bold && italic -> Typeface.BOLD_ITALIC
                bold -> Typeface.BOLD
                italic -> Typeface.ITALIC
                else -> Typeface.NORMAL
            }
            typeface = Typeface.create(Typeface.DEFAULT, style)
            textAlign = align
        }

        fun drawWrapped(
            text: String,
            size: Float,
            bold: Boolean = false,
            italic: Boolean = false,
            align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL,
            x: Float = leftX,
            width: Int = contentWInt,
            gapAfter: Float = 1.5f
        ) {
            val tp = makeTextPaint(size = size, bold = bold, italic = italic, align = Paint.Align.LEFT)
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, tp, width.coerceAtLeast(24))
                .setAlignment(align)
                .setLineSpacing(0f, 1.08f)
                .setIncludePad(false)
                .build()
            if (canvas != null) {
                canvas.save()
                canvas.translate(x, y)
                layout.draw(canvas)
                canvas.restore()
            }
            y += layout.height + gapAfter
        }

        fun drawLeftRight(
            leftText: String,
            rightText: String,
            size: Float,
            leftBold: Boolean = false,
            rightBold: Boolean = true,
            gapAfter: Float = 2f
        ) {
            val rightPaint = makeTextPaint(size = size, bold = rightBold, align = Paint.Align.RIGHT)
            val rightWidth = rightPaint.measureText(rightText)
            val leftWidth = (CONTENT_WIDTH - rightWidth - 6f).toInt().coerceAtLeast(48)
            val leftTp = makeTextPaint(size = size, bold = leftBold, align = Paint.Align.LEFT)
            val leftLayout = StaticLayout.Builder.obtain(leftText, 0, leftText.length, leftTp, leftWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.06f)
                .setIncludePad(false)
                .build()
            if (canvas != null) {
                val baseline = y - leftTp.fontMetrics.ascent
                canvas.drawText(rightText, rightX, baseline, rightPaint)
                canvas.save()
                canvas.translate(leftX, y)
                leftLayout.draw(canvas)
                canvas.restore()
            }
            val rightLineH = (-rightPaint.fontMetrics.ascent + rightPaint.fontMetrics.descent)
            y += maxOf(leftLayout.height.toFloat(), rightLineH) + gapAfter
        }

        fun drawMeta(label: String, value: String, valueBold: Boolean = false) {
            val labelW = 60f
            val valX = leftX + labelW
            val valW = (CONTENT_WIDTH - labelW).toInt().coerceAtLeast(40)
            val labelTp = makeTextPaint(size = 6.7f, bold = false)
            val valTp = makeTextPaint(size = 6.9f, bold = valueBold)
            val valText = ": $value"
            val layout = StaticLayout.Builder.obtain(valText, 0, valText.length, valTp, valW)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.05f)
                .setIncludePad(false)
                .build()
            if (canvas != null) {
                canvas.drawText(label, leftX, y - valTp.fontMetrics.ascent, labelTp)
                canvas.save()
                canvas.translate(valX, y)
                layout.draw(canvas)
                canvas.restore()
            }
            y += layout.height + 1.8f
        }

        fun drawRule(paint: Paint, gapBefore: Float = 3f, gapAfter: Float = 3.5f) {
            y += gapBefore
            canvas?.drawLine(leftX, y, rightX, y, paint)
            y += gapAfter
        }

        // ---- Copy label ----
        val copyLabel = if (h.revisionNumber > 0) "Farmer Copy (Rev ${h.revisionNumber})" else "Farmer Copy"
        drawWrapped(
            text = copyLabel,
            size = 6.3f,
            align = Layout.Alignment.ALIGN_OPPOSITE,
            gapAfter = 2f
        )

        // ---- Centered monochrome-optimized Logo ----
        val logoSize = 46f
        val logoLeft = centerX - (logoSize / 2f)
        if (canvas != null) {
            runCatching {
                BitmapFactory.decodeResource(context.resources, R.drawable.bhoomgaadi_logo)
            }.getOrNull()?.let { bmp ->
                val dest = RectF(logoLeft, y, logoLeft + logoSize, y + logoSize)
                // Desaturate and slightly boost contrast for crisp B&W thermal printing
                val cm = ColorMatrix().apply {
                    setSaturation(0f)
                    val contrast = 1.25f
                    val translate = (-0.5f * contrast + 0.5f) * 255f
                    postConcat(
                        ColorMatrix(
                            floatArrayOf(
                                contrast, 0f, 0f, 0f, translate,
                                0f, contrast, 0f, 0f, translate,
                                0f, 0f, contrast, 0f, translate,
                                0f, 0f, 0f, 1f, 0f
                            )
                        )
                    )
                }
                val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    colorFilter = ColorMatrixColorFilter(cm)
                }
                canvas.drawBitmap(bmp, null, dest, bmpPaint)
                bmp.recycle()
            }
        }
        y += logoSize + 4f

        // ---- Official Bhoomgaadi Hindi Company Header ----
        drawWrapped(
            text = BhoomgaadiCompanyInfo.FULL_NAME_HI,
            size = 9.2f,
            bold = true,
            align = Layout.Alignment.ALIGN_CENTER,
            gapAfter = 2f
        )
        drawWrapped(
            text = "CIN: ${BhoomgaadiCompanyInfo.CIN}",
            size = 6.4f,
            bold = true,
            align = Layout.Alignment.ALIGN_CENTER,
            gapAfter = 1f
        )
        drawWrapped(
            text = "GST: ${BhoomgaadiCompanyInfo.GST}",
            size = 6.4f,
            bold = true,
            align = Layout.Alignment.ALIGN_CENTER,
            gapAfter = 1.5f
        )
        drawWrapped(
            text = BhoomgaadiCompanyInfo.REGD_OFFICE_HI,
            size = 6.0f,
            align = Layout.Alignment.ALIGN_CENTER,
            gapAfter = 1.2f
        )
        drawWrapped(
            text = BhoomgaadiCompanyInfo.CURRENT_ADDRESS_HI,
            size = 6.0f,
            align = Layout.Alignment.ALIGN_CENTER,
            gapAfter = 1.2f
        )
        drawWrapped(
            text = BhoomgaadiCompanyInfo.CONTACT_HI,
            size = 6.6f,
            bold = true,
            align = Layout.Alignment.ALIGN_CENTER,
            gapAfter = 2.5f
        )

        drawRule(thickLine, gapBefore = 1.5f, gapAfter = 3f)
        drawWrapped(
            text = "किसान खरीद रसीद\nFARMER PROCUREMENT RECEIPT",
            size = 7.4f,
            bold = true,
            align = Layout.Alignment.ALIGN_CENTER,
            gapAfter = 1.5f
        )
        drawRule(thickLine, gapBefore = 1.5f, gapAfter = 4f)

        // ---- Cancelled Banner (high-contrast for thermal) ----
        if (h.billStatus == BillStatus.CANCELLED) {
            val boxTop = y
            y += 4f
            drawWrapped(
                text = "*** CANCELLED / VOID ***\nReason: ${h.cancellationReason?.label ?: "Unspecified"}" +
                    if (h.cancellationNotes.isNotBlank()) "\n${h.cancellationNotes}" else "",
                size = 7.0f,
                bold = true,
                align = Layout.Alignment.ALIGN_CENTER,
                x = leftX + 4f,
                width = contentWInt - 8,
                gapAfter = 3f
            )
            canvas?.drawRect(leftX, boxTop, rightX, y + 1f, boxStroke)
            y += 5f
        }

        // ---- Bill No & Date ----
        val dateStr = SimpleDateFormat("dd-MM-yyyy hh:mm a", Locale.US).format(Date(h.billDateMillis))
        drawMeta("Bill No.", h.billNumber, valueBold = true)
        drawMeta("Date", dateStr, valueBold = false)

        drawRule(dashedLine, gapBefore = 2.5f, gapAfter = 3.5f)

        // ---- Farmer & Procurement Details (Aadhaar & Bank masked) ----
        drawMeta("Farmer", h.farmerNameSnapshot, valueBold = true)
        drawMeta("F/H Name", h.farmerFatherOrHusbandSnapshot.ifBlank { "-" }, valueBold = false)

        val aadhaarDigits = h.farmerAadhaarSnapshot.filter { it.isDigit() }
        val formattedAadhaar = if (h.farmerAadhaarSnapshot.isBlank() ||
            h.farmerAadhaarSnapshot.startsWith("PENDING-", ignoreCase = true) ||
            aadhaarDigits.length != 12
        ) {
            "Pending"
        } else {
            "XXXX XXXX ${aadhaarDigits.takeLast(4)}"
        }
        drawMeta("Aadhaar", formattedAadhaar, valueBold = false)

        val vilBlock = listOfNotNull(
            h.farmerVillageSnapshot.takeIf { it.isNotBlank() },
            h.farmerBlockSnapshot.takeIf { it.isNotBlank() }
        ).joinToString(", ").ifBlank { "-" }
        drawMeta("Vill/Block", vilBlock)
        drawMeta("SHG Name", h.farmerShgNameSnapshot.ifBlank { "-" })

        val memText = when {
            h.membershipEnrolled -> "Member without registration"
            h.farmerMemberCodeSnapshot.isNotBlank() -> "${h.farmerMembershipSnapshot.label} (${h.farmerMemberCodeSnapshot})"
            else -> h.farmerMembershipSnapshot.label
        }
        drawMeta("Membership", memText, valueBold = h.membershipEnrolled)

        if (h.membershipEnrolled) {
            val isCashMode = h.membershipPaymentMode.equals("CASH", ignoreCase = true) || h.membershipAmountInr <= 0.0
            val shareInfo = when {
                isCashMode -> "Paid in Cash (not deducted)"
                h.membershipAmountInr == 1100.0 -> "Rs.1100 (110 shares x Rs.10)"
                else -> "Rs.${String.format(Locale.US, "%.0f", h.membershipAmountInr)} (Deducted)"
            }
            drawMeta("Share Fee", shareInfo)
        }

        if (h.accountNumberSnapshot.isNotBlank()) {
            val trimmedAcc = h.accountNumberSnapshot.trim()
            val visibleAcc = trimmedAcc.takeLast(5)
            val maskedAcc = if (trimmedAcc.length <= 5) visibleAcc else "${"X".repeat(trimmedAcc.length - 5)}$visibleAcc"
            val bankLine = listOfNotNull(
                h.bankNameSnapshot.takeIf { it.isNotBlank() },
                "A/C: $maskedAcc",
                h.ifscSnapshot.takeIf { it.isNotBlank() }?.let { "IFSC: $it" }
            ).joinToString(" | ")
            drawMeta("Bank/A/C", bankLine)
        }

        drawRule(dashedLine, gapBefore = 2.5f, gapAfter = 3.5f)
        drawMeta("Location", h.locationNameSnapshot.ifBlank { "-" })
        drawMeta("Temp Godown", h.godownNameSnapshot.ifBlank { "-" })
        drawMeta("Perm Godown", "____________________")

        // ---- Items Section (2-line thermal format — readable on 72mm!) ----
        drawRule(solidLine, gapBefore = 3f, gapAfter = 2.5f)
        drawLeftRight("ITEM  (Bags x Wt | Moist | Rate)", "AMOUNT (Rs.)", size = 6.3f, leftBold = true, rightBold = true, gapAfter = 2f)
        drawRule(solidLine, gapBefore = 0.5f, gapAfter = 3f)

        val sortedItems = bill.items.sortedBy { it.lineOrder }
        sortedItems.forEachIndexed { idx, item ->
            val wtBagDisplay = if (item.weightPerBagKg > 0.0) {
                formatCompactQty(item.weightPerBagKg)
            } else if (item.bagCount > 0) {
                formatCompactQty(item.netQuantityKg / item.bagCount)
            } else "-"
            val moist = if (item.moisturePercent.isNotBlank()) "${item.moisturePercent}%" else "-"

            drawLeftRight(
                leftText = "${idx + 1}. ${item.stockItemNameSnapshot}",
                rightText = String.format(Locale.US, "%.2f", item.lineAmountInr),
                size = 7.3f,
                leftBold = true,
                rightBold = true,
                gapAfter = 0.8f
            )
            drawWrapped(
                text = "   ${item.bagCount} bags x ${wtBagDisplay}kg = ${String.format(Locale.US, "%.2f", item.netQuantityKg)}kg | M:$moist @ Rs.${formatCompactQty(item.ratePerKg)}",
                size = 6.2f,
                gapAfter = 2.2f
            )
            if (idx < sortedItems.lastIndex) {
                drawRule(dashedLine, gapBefore = 0.5f, gapAfter = 2.2f)
            }
        }

        // ---- Totals Block ----
        drawRule(solidLine, gapBefore = 2.5f, gapAfter = 3.5f)
        val procAmt = if (h.procurementAmountInr > 0.0) h.procurementAmountInr else (h.totalAmountInr + h.membershipAmountInr)

        drawLeftRight("Total Bags", "${h.totalBags}", size = 7.0f, leftBold = false, rightBold = true)
        drawLeftRight("Total Weight", "${String.format(Locale.US, "%.2f", h.totalQuantityKg)} kg", size = 7.0f, leftBold = false, rightBold = true)
        drawLeftRight("Procurement Amount", "Rs. ${String.format(Locale.US, "%.2f", procAmt)}", size = 7.2f, leftBold = false, rightBold = true)

        if (h.membershipAmountInr > 0.0) {
            val dedLabel = if (h.membershipAmountInr == 1100.0) {
                "Less: Membership (110x10)"
            } else {
                "Less: Membership Fee"
            }
            drawLeftRight(dedLabel, "- Rs. ${String.format(Locale.US, "%.2f", h.membershipAmountInr)}", size = 7.0f, leftBold = true, rightBold = true)
        } else if (h.membershipEnrolled && h.membershipPaymentMode.equals("CASH", ignoreCase = true)) {
            drawLeftRight("Membership Fee", "Paid in Cash", size = 7.0f, leftBold = false, rightBold = true)
        }

        drawRule(thickLine, gapBefore = 2f, gapAfter = 3.5f)
        drawLeftRight(
            "TOTAL PAYABLE",
            "Rs. ${String.format(Locale.US, "%.2f", h.totalAmountInr)}",
            size = 9.0f,
            leftBold = true,
            rightBold = true,
            gapAfter = 2f
        )
        drawRule(thickLine, gapBefore = 1.5f, gapAfter = 3.5f)

        drawWrapped(
            text = "In Words: ${amountInWords(h.totalAmountInr)}",
            size = 6.5f,
            bold = true,
            gapAfter = 2.5f
        )

        if (h.revisionNumber > 0) {
            drawWrapped(
                text = "Revised (Rev ${h.revisionNumber}) by ${h.lastEditedBy} - ${h.lastEditReason}",
                size = 6.1f,
                gapAfter = 2f
            )
        }
        if (h.remarks.isNotBlank()) {
            drawWrapped(
                text = "Remarks: ${h.remarks}",
                size = 6.2f,
                gapAfter = 2f
            )
        }

        // ---- 2x2 Signature Block (plenty of room for pen signatures on 72mm roll) ----
        drawRule(dashedLine, gapBefore = 4f, gapAfter = 2f)

        fun drawSignatureRow(
            leftTitle: String,
            leftName: String,
            rightTitle: String,
            rightName: String
        ) {
            val colGap = 10f
            val colW = (CONTENT_WIDTH - colGap) / 2f
            val lStart = leftX
            val lEnd = lStart + colW
            val rStart = lEnd + colGap
            val rEnd = rStart + colW
            val lineY = y + 22f // Writing space for actual signature

            val labelP = makeTextPaint(size = 6.3f, bold = true, align = Paint.Align.CENTER)
            val nameP = makeTextPaint(size = 5.9f, bold = false, align = Paint.Align.CENTER)

            if (canvas != null) {
                canvas.drawLine(lStart, lineY, lEnd, lineY, solidLine)
                canvas.drawText(leftTitle, (lStart + lEnd) / 2f, lineY + 8f, labelP)
                if (leftName.isNotBlank()) {
                    canvas.drawText("(${leftName.take(18)})", (lStart + lEnd) / 2f, lineY + 15.5f, nameP)
                }

                canvas.drawLine(rStart, lineY, rEnd, lineY, solidLine)
                canvas.drawText(rightTitle, (rStart + rEnd) / 2f, lineY + 8f, labelP)
                if (rightName.isNotBlank()) {
                    canvas.drawText("(${rightName.take(18)})", (rStart + rEnd) / 2f, lineY + 15.5f, nameP)
                }
            }
            val hasNames = leftName.isNotBlank() || rightName.isNotBlank()
            y = lineY + if (hasNames) 20f else 13f
        }

        drawSignatureRow(
            leftTitle = "Farmer Signature",
            leftName = "",
            rightTitle = "Warehousing Officer",
            rightName = ""
        )
        drawSignatureRow(
            leftTitle = "Quality Manager",
            leftName = h.qualityManagerSnapshot.trim(),
            rightTitle = "Center In-Charge",
            rightName = h.authorizedSignatory.trim()
        )

        drawRule(dashedLine, gapBefore = 3f, gapAfter = 4f)
        drawWrapped(
            text = "This is a Computer Generated Bill",
            size = 6.6f,
            bold = true,
            italic = true,
            align = Layout.Alignment.ALIGN_CENTER,
            gapAfter = 2f
        )
        drawWrapped(
            text = "Officer: ${h.operatorName.ifBlank { "-" }}",
            size = 6.0f,
            align = Layout.Alignment.ALIGN_CENTER,
            gapAfter = 2f
        )
        drawWrapped(
            text = "धन्यवाद / Thank You",
            size = 6.4f,
            bold = true,
            align = Layout.Alignment.ALIGN_CENTER,
            gapAfter = 0f
        )

        return y + BOTTOM_FEED_PADDING
    }

    private fun formatCompactQty(value: Double): String =
        if (value % 1.0 == 0.0) value.toLong().toString()
        else String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')

    private fun amountInWords(amount: Double): String {
        val rupees = floor(amount).toLong()
        val paise = ((amount - rupees) * 100).toInt()
        val words = numberToIndianWords(rupees)
        return if (paise > 0) "Rupees $words and $paise Paise Only" else "Rupees $words Only"
    }

    private fun numberToIndianWords(n: Long): String {
        if (n == 0L) return "Zero"
        val ones = arrayOf(
            "", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine",
            "Ten", "Eleven", "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen",
            "Seventeen", "Eighteen", "Nineteen"
        )
        val tens = arrayOf("", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety")

        fun twoDigit(num: Int): String = when {
            num < 20 -> ones[num]
            else -> "${tens[num / 10]}${if (num % 10 != 0) " ${ones[num % 10]}" else ""}"
        }

        val parts = mutableListOf<String>()
        var rem = n
        val crores = (rem / 10_000_000L).toInt(); rem %= 10_000_000L
        val lakhs = (rem / 100_000L).toInt(); rem %= 100_000L
        val thousands = (rem / 1_000L).toInt(); rem %= 1_000L
        val hundreds = (rem / 100L).toInt(); rem %= 100L

        if (crores > 0) parts.add("${twoDigit(crores)} Crore")
        if (lakhs > 0) parts.add("${twoDigit(lakhs)} Lakh")
        if (thousands > 0) parts.add("${twoDigit(thousands)} Thousand")
        if (hundreds > 0) parts.add("${ones[hundreds]} Hundred")
        if (rem > 0) parts.add(twoDigit(rem.toInt()))
        return parts.joinToString(" ")
    }
}
