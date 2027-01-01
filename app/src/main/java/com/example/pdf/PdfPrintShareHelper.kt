package com.example.pdf

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.data.local.entities.BillWithItems
import com.example.domain.model.BillStatus
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

enum class WhatsAppLaunchResult {
    OPENED_WHATSAPP,
    OPENED_WHATSAPP_BUSINESS,
    OPENED_FALLBACK
}

object PdfPrintShareHelper {
    fun getFileUri(context: Context, file: File) =
        FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.fileprovider", file)

    fun shareFile(context: Context, file: File, mimeType: String, chooserTitle: String) {
        val uri = getFileUri(context, file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    /**
     * Normalizes an Indian mobile number to 12-digit E.164 digits-only format ("919876543210").
     * Returns null when the input is blank or not a valid 10-digit Indian mobile number.
     */
    fun normalizeIndianWhatsAppPhone(raw: String): String? {
        val digits = raw.filter { it.isDigit() }
        return when {
            digits.length == 10 && digits.first() in '6'..'9' -> "91$digits"
            digits.length == 11 && digits.startsWith("0") && digits[1] in '6'..'9' -> "91${digits.drop(1)}"
            digits.length == 12 && digits.startsWith("91") && digits[2] in '6'..'9' -> digits
            else -> null
        }
    }

    /**
     * Formats a 12-digit normalized phone ("919876543210") as "+91 98765 43210" for display.
     */
    fun formatDisplayPhone(normalized: String): String =
        if (normalized.length == 12 && normalized.startsWith("91")) {
            "+91 ${normalized.substring(2, 7)} ${normalized.substring(7)}"
        } else {
            "+$normalized"
        }

    /**
     * Builds a complete, privacy-safe digital procurement receipt text (Aadhaar & Bank masked)
     * ready to send directly to an unsaved farmer number via WhatsApp.
     */
    fun buildBillWhatsAppMessage(bill: BillWithItems, isHindi: Boolean): String {
        val h = bill.header
        val dateStr = SimpleDateFormat("dd-MM-yyyy hh:mm a", Locale.US).format(Date(h.billDateMillis))
        val procAmt = if (h.procurementAmountInr > 0.0) h.procurementAmountInr else (h.totalAmountInr + h.membershipAmountInr)

        val aadhaarDigits = h.farmerAadhaarSnapshot.filter { it.isDigit() }
        val maskedAadhaar = if (h.farmerAadhaarSnapshot.isBlank() ||
            h.farmerAadhaarSnapshot.startsWith("PENDING-", ignoreCase = true) ||
            aadhaarDigits.length != 12
        ) {
            if (isHindi) "लंबित" else "Pending"
        } else {
            "XXXX XXXX ${aadhaarDigits.takeLast(4)}"
        }

        val sb = StringBuilder()
        sb.append("*").append(BhoomgaadiCompanyInfo.FULL_NAME_HI).append("*\n")
        sb.append(if (isHindi) "किसान खरीद रसीद\n" else "Farmer Procurement Receipt\n")
        if (h.billStatus == BillStatus.CANCELLED) {
            sb.append(if (isHindi) "*⚠️ रद्द / VOID बिल*\n" else "*⚠️ CANCELLED / VOID BILL*\n")
        }
        sb.append("------------------------\n")
        sb.append(if (isHindi) "*बिल नं.:* " else "*Bill No.:* ").append(h.billNumber).append("\n")
        sb.append(if (isHindi) "*दिनांक:* " else "*Date:* ").append(dateStr).append("\n")
        sb.append(if (isHindi) "*किसान:* " else "*Farmer:* ").append(h.farmerNameSnapshot).append("\n")
        val locLine = listOfNotNull(
            h.farmerVillageSnapshot.takeIf { it.isNotBlank() },
            h.farmerBlockSnapshot.takeIf { it.isNotBlank() }
        ).joinToString(", ")
        if (locLine.isNotBlank()) {
            sb.append(if (isHindi) "*गाँव/ब्लॉक:* " else "*Village/Block:* ").append(locLine).append("\n")
        }
        sb.append(if (isHindi) "*आधार:* " else "*Aadhaar:* ").append(maskedAadhaar).append("\n")
        if (h.accountNumberSnapshot.isNotBlank()) {
            val acc = h.accountNumberSnapshot.trim()
            val maskedAcc = if (acc.length <= 5) acc else "${"X".repeat(acc.length - 5)}${acc.takeLast(5)}"
            val bankPart = listOfNotNull(h.bankNameSnapshot.takeIf { it.isNotBlank() }, "A/C: $maskedAcc").joinToString(" | ")
            sb.append(if (isHindi) "*बैंक:* " else "*Bank:* ").append(bankPart).append("\n")
        }
        if (h.locationNameSnapshot.isNotBlank() || h.godownNameSnapshot.isNotBlank()) {
            sb.append(if (isHindi) "*केंद्र/गोदाम:* " else "*Center/Godown:* ")
                .append(listOf(h.locationNameSnapshot, h.godownNameSnapshot).filter { it.isNotBlank() }.joinToString(" / "))
                .append("\n")
        }

        sb.append("------------------------\n")
        sb.append(if (isHindi) "*उपज विवरण:*\n" else "*Items:*\n")
        bill.items.sortedBy { it.lineOrder }.forEachIndexed { idx, item ->
            val wtBag = if (item.weightPerBagKg > 0.0) item.weightPerBagKg
            else if (item.bagCount > 0) item.netQuantityKg / item.bagCount else 0.0
            val qtyStr = String.format(Locale.US, "%.2f", item.netQuantityKg)
            val rateStr = String.format(Locale.US, "%.2f", item.ratePerKg).trimEnd('0').trimEnd('.')
            val amtStr = String.format(Locale.US, "%.2f", item.lineAmountInr)
            val wtBagStr = String.format(Locale.US, "%.2f", wtBag).trimEnd('0').trimEnd('.')
            val moistPart = if (item.moisturePercent.isNotBlank()) " | M:${item.moisturePercent}%" else ""
            sb.append("${idx + 1}. *${item.stockItemNameSnapshot}* — Rs. $amtStr\n")
            sb.append("   ${item.bagCount} bags × ${wtBagStr}kg = ${qtyStr}kg$moistPart @ Rs.$rateStr\n")
        }

        sb.append("------------------------\n")
        sb.append(if (isHindi) "कुल बोरी: " else "Total Bags: ").append(h.totalBags).append("\n")
        sb.append(if (isHindi) "कुल वज़न: " else "Total Weight: ")
            .append(String.format(Locale.US, "%.2f", h.totalQuantityKg)).append(" kg\n")
        sb.append(if (isHindi) "खरीद राशि: Rs. " else "Procurement Amount: Rs. ")
            .append(String.format(Locale.US, "%.2f", procAmt)).append("\n")
        if (h.membershipAmountInr > 0.0) {
            sb.append(if (isHindi) "घटाया सदस्यता शुल्क: - Rs. " else "Less Membership Fee: - Rs. ")
                .append(String.format(Locale.US, "%.2f", h.membershipAmountInr)).append("\n")
        } else if (h.membershipEnrolled && h.membershipPaymentMode.equals("CASH", ignoreCase = true)) {
            sb.append(if (isHindi) "सदस्यता शुल्क: नकद भुगतान\n" else "Membership Fee: Paid in Cash\n")
        }
        sb.append(if (isHindi) "*कुल देय राशि: Rs. " else "*TOTAL PAYABLE: Rs. ")
            .append(String.format(Locale.US, "%.2f", h.totalAmountInr)).append("*\n")
        sb.append("------------------------\n")
        sb.append(if (isHindi) "अधिकारी: " else "Officer: ").append(h.operatorName.ifBlank { "-" }).append("\n")
        sb.append("This is a Computer Generated Receipt\n")
        sb.append("धन्यवाद / Thank You")
        return sb.toString()
    }

    /**
     * Officially opens a WhatsApp chat with an UNSAVED phone number using api.whatsapp.com
     * with the receipt summary pre-filled. Works reliably across all Android/WhatsApp versions.
     */
    fun openWhatsAppDirectText(
        context: Context,
        rawPhoneNumber: String,
        message: String
    ): WhatsAppLaunchResult? {
        val normalized = normalizeIndianWhatsAppPhone(rawPhoneNumber) ?: return null
        val encoded = URLEncoder.encode(message, "UTF-8").replace("+", "%20")
        val uri = Uri.parse("https://api.whatsapp.com/send?phone=$normalized&text=$encoded")
        val pm = context.packageManager

        val targets = listOf(
            "com.whatsapp" to WhatsAppLaunchResult.OPENED_WHATSAPP,
            "com.whatsapp.w4b" to WhatsAppLaunchResult.OPENED_WHATSAPP_BUSINESS
        )
        for ((pkg, result) in targets) {
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent.resolveActivity(pm) != null) {
                if (runCatching { context.startActivity(intent) }.isSuccess) {
                    return result
                }
            }
        }
        // Fallback: open via browser / system handler (which still routes to WhatsApp Web/App)
        val fallback = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (runCatching { context.startActivity(fallback) }.isSuccess) {
            WhatsAppLaunchResult.OPENED_FALLBACK
        } else {
            null
        }
    }

    /**
     * Opens WhatsApp (or WhatsApp Business if standard WhatsApp is missing) with the bill PDF
     * attached and an optional summary caption. When [rawPhoneNumber] is a valid Indian mobile
     * number, attaches WhatsApp's direct chat `jid` hint so supported WhatsApp versions jump
     * straight into the unsaved farmer's chat without saving their contact.
     * Returns true if WhatsApp was opened, false if it fell back to the standard Android share sheet.
     */
    fun sharePdfToWhatsApp(
        context: Context,
        file: File,
        caption: String,
        fallbackChooserTitle: String = "Share Bill PDF",
        rawPhoneNumber: String? = null
    ): Boolean {
        val uri = getFileUri(context, file)
        val pm = context.packageManager
        val normalizedPhone = rawPhoneNumber?.let { normalizeIndianWhatsAppPhone(it) }
        val candidates = listOf("com.whatsapp", "com.whatsapp.w4b")
        for (pkg in candidates) {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                setPackage(pkg)
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, file.name)
                if (caption.isNotBlank()) {
                    putExtra(Intent.EXTRA_TEXT, caption)
                }
                if (normalizedPhone != null) {
                    putExtra("jid", "$normalizedPhone@s.whatsapp.net")
                }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent.resolveActivity(pm) != null) {
                val started = runCatching { context.startActivity(intent) }.isSuccess
                if (started) return true
            }
        }
        // Fallback to standard share sheet when neither WhatsApp app is installed
        val fallback = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            if (caption.isNotBlank()) {
                putExtra(Intent.EXTRA_TEXT, caption)
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(fallback, fallbackChooserTitle).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
        return false
    }

    fun openPdfExternally(context: Context, file: File) {
        val uri = getFileUri(context, file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
            .onFailure { shareFile(context, file, "application/pdf", "Open or Share Receipt PDF") }
    }

    private fun findActivity(context: Context): Activity? {
        var ctx: Context? = context
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext
        }
        return null
    }

    private data class PdfMetrics(val pageCount: Int, val widthMils: Int, val heightMils: Int)

    private fun inspectPdf(file: File): PdfMetrics {
        return runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val count = renderer.pageCount.coerceAtLeast(1)
                    renderer.openPage(0).use { page ->
                        // Android PdfRenderer page width/height are in PostScript points (1/72 inch)
                        val wMils = ((page.width / 72f) * 1000f).roundToInt().coerceAtLeast(1000)
                        val hMils = ((page.height / 72f) * 1000f).roundToInt().coerceAtLeast(1000)
                        PdfMetrics(pageCount = count, widthMils = wMils, heightMils = hMils)
                    }
                }
            }
        }.getOrDefault(
            PdfMetrics(
                pageCount = 1,
                widthMils = 2835, // 72mm
                heightMils = 6500
            )
        )
    }

    fun printPdf(context: Context, file: File, jobName: String) {
        val hostContext = findActivity(context) ?: context
        val printManager = hostContext.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        val metrics = inspectPdf(file)

        val adapter = object : PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes,
                cancellationSignal: CancellationSignal?,
                callback: LayoutResultCallback,
                extras: Bundle?
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback.onLayoutCancelled()
                    return
                }
                val info = PrintDocumentInfo.Builder(file.name)
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(metrics.pageCount)
                    .build()
                callback.onLayoutFinished(info, oldAttributes != newAttributes)
            }

            override fun onWrite(
                pages: Array<out PageRange>,
                destination: ParcelFileDescriptor,
                cancellationSignal: CancellationSignal?,
                callback: WriteResultCallback
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback.onWriteCancelled()
                    return
                }
                try {
                    FileInputStream(file).use { input ->
                        FileOutputStream(destination.fileDescriptor).use { output ->
                            input.copyTo(output)
                        }
                    }
                    callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) {
                    callback.onWriteFailed(e.message)
                }
            }
        }

        // Match exact generated PDF dimensions so thermal print plugins never scale or shift the receipt.
        val thermalMedia = PrintAttributes.MediaSize(
            "THERMAL_72MM_${metrics.heightMils}",
            "3-inch Thermal (72mm)",
            metrics.widthMils,
            metrics.heightMils
        )
        val printAttrs = PrintAttributes.Builder()
            .setMediaSize(thermalMedia)
            .setResolution(PrintAttributes.Resolution("thermal_203", "Thermal 203 dpi", 203, 203))
            .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
            .setColorMode(PrintAttributes.COLOR_MODE_MONOCHROME)
            .build()
        printManager.print(jobName, adapter, printAttrs)
    }
}
