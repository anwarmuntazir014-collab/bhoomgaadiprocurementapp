package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.pdf.PdfPrintShareHelper
import com.example.ui.theme.*

private val WhatsAppBrandGreen = Color(0xFF1FAF38)
private val WhatsAppSoftBg = Color(0xFFEAF8EC)

/**
 * Gives procurement officers a fast, contact-free choice when sharing a bill to a farmer's
 * saved mobile number via WhatsApp:
 * 1) Guaranteed direct chat to the unsaved number with full itemized text receipt.
 * 2) 72mm PDF receipt attachment with WhatsApp direct-chat hint (may open picker on some versions).
 */
@Composable
fun WhatsAppShareChoiceDialog(
    farmerName: String,
    normalizedPhone: String,
    isHindi: Boolean,
    onDismiss: () -> Unit,
    onSendDirectText: () -> Unit,
    onSendPdf: () -> Unit
) {
    val displayPhone = PdfPrintShareHelper.formatDisplayPhone(normalizedPhone)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardWhite,
        shape = RoundedCornerShape(16.dp),
        icon = {
            Icon(
                imageVector = Icons.Filled.Chat,
                contentDescription = null,
                tint = WhatsAppBrandGreen,
                modifier = Modifier.size(30.dp)
            )
        },
        title = {
            Text(
                text = if (isHindi) "WhatsApp पर रसीद भेजें" else "Send Receipt on WhatsApp",
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    color = SlateTileBg,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = farmerName,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = if (isHindi) {
                                "$displayPhone • नंबर सेव करने की आवश्यकता नहीं"
                            } else {
                                "$displayPhone • No need to save contact"
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = BhoomgaadiDarkGreen
                        )
                    }
                }

                // Option 1: Direct text summary (recommended - guaranteed unsaved chat)
                Surface(
                    color = WhatsAppSoftBg,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.2.dp, WhatsAppBrandGreen.copy(alpha = 0.65f)),
                    onClick = onSendDirectText,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("wa_dialog_direct_text_btn")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Chat,
                            contentDescription = null,
                            tint = WhatsAppBrandGreen,
                            modifier = Modifier.size(24.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = if (isHindi) {
                                        "सीधे बिल सारांश भेजें"
                                    } else {
                                        "Send Summary Directly"
                                    },
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary,
                                    fontSize = 14.sp
                                )
                                Surface(
                                    color = WhatsAppBrandGreen,
                                    shape = RoundedCornerShape(4.dp)
                                ) {
                                    Text(
                                        text = if (isHindi) "सबसे तेज़" else "DIRECT",
                                        color = Color.White,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = if (isHindi) {
                                    "सीधे किसान की चैट खुलेगी। पूरा बिल तैयार मिलेगा, बस Send दबाएँ।"
                                } else {
                                    "Opens farmer's chat directly with full itemized bill ready — just tap Send."
                                },
                                fontSize = 11.5.sp,
                                color = TextSecondary,
                                lineHeight = 15.sp
                            )
                        }
                    }
                }

                // Option 2: Attach 72mm PDF
                Surface(
                    color = SecondaryLightBlue,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SecondaryBlue.copy(alpha = 0.45f)),
                    onClick = onSendPdf,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("wa_dialog_send_pdf_btn")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PictureAsPdf,
                            contentDescription = null,
                            tint = SecondaryBlue,
                            modifier = Modifier.size(24.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isHindi) {
                                    "72mm PDF रसीद भेजें"
                                } else {
                                    "Send PDF Receipt"
                                },
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                fontSize = 14.sp
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = if (isHindi) {
                                    "PDF अटैच करके भेजता है। कुछ फ़ोन में WhatsApp संपर्क चुनने को कह सकता है।"
                                } else {
                                    "Attaches the 72mm PDF with direct chat hint. Some WhatsApp versions may show contact picker."
                                },
                                fontSize = 11.5.sp,
                                color = TextSecondary,
                                lineHeight = 15.sp
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("wa_dialog_cancel_btn")
            ) {
                Text(if (isHindi) "रद्द करें" else "Cancel")
            }
        }
    )
}
