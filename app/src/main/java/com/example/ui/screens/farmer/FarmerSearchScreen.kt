package com.example.ui.screens.farmer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.data.local.entities.FarmerEntity
import com.example.domain.model.AppLanguage
import com.example.domain.model.BankAccountType
import com.example.domain.model.MembershipStatus
import com.example.ui.components.*
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.*
import java.io.File

@Composable
fun FarmerSearchScreen(
    viewModel: FarmerViewModel,
    onBack: () -> Unit,
    onAddFarmer: (prefillAadhaar: String) -> Unit,
    onEditFarmer: (farmerUuid: String) -> Unit,
    onCreateBillForFarmer: (farmerUuid: String) -> Unit
) {
    val lookupState by viewModel.aadhaarLookup.collectAsStateWithLifecycle()
    val directoryQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val farmers by viewModel.farmers.collectAsStateWithLifecycle()
    val strings = LocalAppStrings.current
    val isHindi = strings.language == AppLanguage.HINDI

    var searchMode by remember { mutableStateOf(FarmerSearchMode.AADHAAR) }
    var aadhaarInput by remember { mutableStateOf("") }
    var codeInput by remember { mutableStateOf("") }
    var showBankDialog by remember { mutableStateOf(false) }
    var showDocsDialog by remember { mutableStateOf(false) }

    // Keep ViewModel query synced when searching by Name or Code for live matching results
    LaunchedEffect(searchMode, codeInput) {
        if (searchMode == FarmerSearchMode.FARMER_CODE) {
            viewModel.updateSearchQuery(codeInput)
        } else if (searchMode == FarmerSearchMode.AADHAAR) {
            viewModel.updateSearchQuery("")
        }
    }

    val screenTitle = when (lookupState) {
        is AadhaarLookupState.Idle -> strings.searchFarmer
        is AadhaarLookupState.NotFound -> strings.farmerNotFound
        is AadhaarLookupState.Found -> strings.farmerDetails
    }

    fun handleBack() {
        if (lookupState !is AadhaarLookupState.Idle) {
            viewModel.resetAadhaarLookup()
        } else {
            onBack()
        }
    }

    BackHandler { handleBack() }

    BhoomgaadiScaffold(
        title = screenTitle,
        onBack = { handleBack() }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            when (val current = lookupState) {
                is AadhaarLookupState.Idle -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 580.dp)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = strings.searchByLabel,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = BhoomgaadiDarkGreen
                        )

                        // 3 Clean Search Mode Selector Chips: Aadhaar, Bhoomgaadi Code, Farmer Name
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FarmerSearchMode.entries.forEach { mode ->
                                val selected = searchMode == mode
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        searchMode = mode
                                        if (mode == FarmerSearchMode.FARMER_NAME) {
                                            viewModel.updateSearchQuery("")
                                        }
                                    },
                                    label = {
                                        Text(
                                            text = mode.labelFor(strings.language),
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = BhoomgaadiDarkGreen,
                                        selectedLabelColor = Color.White
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("search_mode_${mode.name.lowercase()}")
                                )
                            }
                        }

                        when (searchMode) {
                            FarmerSearchMode.AADHAAR -> {
                                OutlinedTextField(
                                    value = aadhaarInput,
                                    onValueChange = { aadhaarInput = it.filter { c -> c.isDigit() }.take(12) },
                                    placeholder = { Text("1234 5678 9012") },
                                    label = { Text(strings.enterAadhaar) },
                                    leadingIcon = { Icon(Icons.Filled.CreditCard, contentDescription = null) },
                                    trailingIcon = {
                                        if (aadhaarInput.isNotEmpty()) {
                                            IconButton(onClick = { aadhaarInput = "" }) {
                                                Icon(Icons.Filled.Clear, contentDescription = strings.clear)
                                            }
                                        }
                                    },
                                    supportingText = { Text(if (isHindi) "${aadhaarInput.length}/12 अंक" else "${aadhaarInput.length}/12 digits") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = CardWhite,
                                        unfocusedContainerColor = CardWhite
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("search_aadhaar_input")
                                )

                                FieldActionButton(
                                    text = strings.search,
                                    icon = Icons.Filled.Search,
                                    color = BhoomgaadiDarkGreen,
                                    enabled = aadhaarInput.length == 12,
                                    testTag = "search_aadhaar_button",
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = { viewModel.lookupFarmerByAadhaar(aadhaarInput) }
                                )

                                Surface(
                                    color = SecondaryLightBlue.copy(alpha = 0.65f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = if (isHindi) {
                                            "मौजूदा किसान खोजने और सीधे नया बिल बनाने के लिए 12-अंकों का आधार नंबर दर्ज करें।"
                                        } else {
                                            "Enter 12-digit Aadhaar number to find an existing farmer and proceed directly to Create New Bill."
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextPrimary,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                            }

                            FarmerSearchMode.FARMER_CODE -> {
                                OutlinedTextField(
                                    value = codeInput,
                                    onValueChange = { codeInput = it.uppercase().take(24) },
                                    placeholder = { Text(if (isHindi) "जैसे, MGD001 या BMGD-102" else "e.g., MGD001 or BMGD-102") },
                                    label = { Text(strings.memberCodeLabel) },
                                    leadingIcon = { Icon(Icons.Filled.Badge, contentDescription = null) },
                                    trailingIcon = {
                                        if (codeInput.isNotEmpty()) {
                                            IconButton(onClick = { codeInput = "" }) {
                                                Icon(Icons.Filled.Clear, contentDescription = strings.clear)
                                            }
                                        }
                                    },
                                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                                    singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = CardWhite,
                                        unfocusedContainerColor = CardWhite
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("search_code_input")
                                )

                                FieldActionButton(
                                    text = if (isHindi) "कोड से खोजें" else "Search by Code",
                                    icon = Icons.Filled.Search,
                                    color = BhoomgaadiDarkGreen,
                                    enabled = codeInput.trim().isNotEmpty(),
                                    testTag = "search_code_button",
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = { viewModel.lookupFarmerByCode(codeInput) }
                                )

                                val codeMatches = remember(farmers, codeInput) {
                                    val q = codeInput.trim()
                                    if (q.isBlank()) farmers.filter { it.bmgdMemberCode.isNotBlank() }
                                    else farmers.filter { it.bmgdMemberCode.contains(q, ignoreCase = true) }
                                }

                                Text(
                                    text = if (isHindi) "कोड से मेल खाने वाले किसान (${codeMatches.size})" else "Matching Farmers by Code (${codeMatches.size})",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextSecondary
                                )

                                FarmerMatchList(
                                    farmers = codeMatches,
                                    emptyMessage = if (isHindi) "कोड \"$codeInput\" से कोई किसान नहीं मिला।" else "No farmer found matching code \"$codeInput\".",
                                    onSelect = { viewModel.selectFoundFarmer(it) },
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            FarmerSearchMode.FARMER_NAME -> {
                                OutlinedTextField(
                                    value = directoryQuery,
                                    onValueChange = viewModel::updateSearchQuery,
                                    placeholder = { Text(strings.directorySearchPlaceholder) },
                                    label = { Text(if (isHindi) "किसान के नाम से खोजें" else "Search by Farmer Name") },
                                    leadingIcon = { Icon(Icons.Filled.PersonSearch, contentDescription = null) },
                                    trailingIcon = {
                                        if (directoryQuery.isNotEmpty()) {
                                            IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                                                Icon(Icons.Filled.Clear, contentDescription = strings.clear)
                                            }
                                        }
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = CardWhite,
                                        unfocusedContainerColor = CardWhite
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("search_name_input")
                                )

                                Text(
                                    text = if (isHindi) "मिलते-जुलते किसान (${farmers.size}) — विवरण देखने के लिए टैप करें" else "Matching Farmers (${farmers.size}) — tap to view details & create bill",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextSecondary
                                )

                                FarmerMatchList(
                                    farmers = farmers,
                                    emptyMessage = if (directoryQuery.isBlank()) {
                                        strings.noFarmersHint
                                    } else {
                                        if (isHindi) "\"$directoryQuery\" से कोई किसान नहीं मिला।" else "No farmers found matching \"$directoryQuery\"."
                                    },
                                    onSelect = { viewModel.selectFoundFarmer(it) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        FieldActionButton(
                            text = strings.backToHome,
                            icon = Icons.Filled.Home,
                            color = SlateTileBg,
                            contentColor = TextPrimary,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = onBack
                        )
                    }
                }

                is AadhaarLookupState.NotFound -> {
                    val isAadhaar = current.mode == FarmerSearchMode.AADHAAR
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 520.dp)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(76.dp)
                                .clip(CircleShape)
                                .background(DangerRed),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Filled.PersonOff, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = strings.farmerNotFound,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = if (isAadhaar) {
                                if (isHindi) "इस आधार नंबर से कोई किसान नहीं मिला:" else "No farmer record found with Aadhaar number:"
                            } else {
                                if (isHindi) "इस भूमगादी कोड से कोई किसान नहीं मिला:" else "No farmer record found with Bhoomgaadi Code:"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            color = SurfaceSubtle,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, BorderGray)
                        ) {
                            Text(
                                text = if (isAadhaar) formatAadhaarSpaced(current.query) else current.query,
                                fontFamily = JetBrainsMono,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = if (isHindi) "क्या आप इस नए किसान को डेटाबेस में जोड़ना चाहते हैं?" else "Would you like to register this new farmer in the database?",
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(22.dp))
                        FieldActionButton(
                            text = strings.addFarmer,
                            icon = Icons.Filled.PersonAdd,
                            color = SecondaryBlue,
                            testTag = "not_found_add_farmer_button",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                viewModel.resetAadhaarLookup()
                                onAddFarmer(if (isAadhaar) current.query else "")
                            }
                        )
                        Spacer(Modifier.height(10.dp))
                        FieldActionButton(
                            text = if (isHindi) "दोबारा खोजें" else "Search Again",
                            icon = Icons.Filled.Search,
                            color = SlateTileBg,
                            contentColor = TextPrimary,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { viewModel.resetAadhaarLookup() }
                        )
                        Spacer(Modifier.height(10.dp))
                        TextButton(onClick = {
                            viewModel.resetAadhaarLookup()
                            onBack()
                        }) {
                            Text(strings.backToHome)
                        }
                    }
                }

                is AadhaarLookupState.Found -> {
                    val f = current.farmer
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 560.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Verified Banner with Farmer Photo Avatar (if captured)
                        Surface(
                            color = BhoomgaadiLightGreen,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, BhoomgaadiGreen.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (f.farmerPhotoPath.isNotBlank() && File(f.farmerPhotoPath).exists()) {
                                    AsyncImage(
                                        model = File(f.farmerPhotoPath),
                                        contentDescription = "Farmer Photo",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(54.dp)
                                            .clip(CircleShape)
                                    )
                                } else {
                                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = BhoomgaadiGreen, modifier = Modifier.size(32.dp))
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(strings.farmerFound, fontWeight = FontWeight.Bold, color = BhoomgaadiDarkGreen)
                                    Text(
                                        "${if (isHindi) "आधार" else "Aadhaar"}: ${formatAadhaarSpaced(f.aadhaarNumber)}",
                                        fontFamily = JetBrainsMono,
                                        fontSize = 13.sp,
                                        color = TextSecondary
                                    )
                                    if (f.bmgdMemberCode.isNotBlank()) {
                                        Text(
                                            "${if (isHindi) "कोड" else "Code"}: ${f.bmgdMemberCode}",
                                            fontFamily = JetBrainsMono,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = BhoomgaadiDarkGreen
                                        )
                                    }
                                }
                            }
                        }

                        KeyValueTable(
                            rows = listOf(
                                strings.farmerNameLabel to f.farmerName,
                                strings.fatherHusbandName to f.fatherOrHusbandName,
                                strings.mobileNumber to f.mobileNumber,
                                strings.block to f.block,
                                strings.cluster to f.cluster,
                                strings.village to f.village,
                                strings.shgNameLabel to f.shgName,
                                strings.memberCodeLabel to f.bmgdMemberCode,
                                strings.membershipStatusLabel to f.membershipStatus.labelFor(strings.language)
                            )
                        )

                        OutlinedButton(
                            onClick = { showBankDialog = true },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = SecondaryLightBlue.copy(alpha = 0.5f),
                                contentColor = SecondaryBlue
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Filled.AccountBalance, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(strings.viewBankDetails, fontWeight = FontWeight.SemiBold)
                        }

                        OutlinedButton(
                            onClick = { showDocsDialog = true },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = SlateTileBg,
                                contentColor = TextPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Filled.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(strings.viewDocuments, fontWeight = FontWeight.SemiBold)
                        }

                        Spacer(Modifier.height(4.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FieldActionButton(
                                text = strings.createNewBill,
                                icon = Icons.Filled.NoteAdd,
                                color = ProcurementAmber,
                                testTag = "found_create_bill_btn",
                                modifier = Modifier.weight(1.1f),
                                onClick = {
                                    viewModel.resetAadhaarLookup()
                                    onCreateBillForFarmer(f.farmerUuid)
                                }
                            )
                            FieldActionButton(
                                text = strings.updateDetails,
                                icon = Icons.Filled.Edit,
                                color = SecondaryBlue,
                                testTag = "found_update_btn",
                                modifier = Modifier.weight(1f),
                                onClick = { onEditFarmer(f.farmerUuid) }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FieldActionButton(
                                text = if (isHindi) "दूसरा खोजें" else "Search Another",
                                color = BhoomgaadiGreen,
                                modifier = Modifier.weight(1f),
                                onClick = { viewModel.resetAadhaarLookup() }
                            )
                            FieldActionButton(
                                text = strings.backToHome,
                                color = SlateTileBg,
                                contentColor = TextPrimary,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    viewModel.resetAadhaarLookup()
                                    onBack()
                                }
                            )
                        }
                    }

                    if (showBankDialog) {
                        FarmerBankDetailsDialog(farmer = f, onDismiss = { showBankDialog = false })
                    }
                    if (showDocsDialog) {
                        FarmerDocumentsDialog(farmer = f, onDismiss = { showDocsDialog = false })
                    }
                }
            }
        }
    }
}

@Composable
private fun FarmerMatchList(
    farmers: List<FarmerEntity>,
    emptyMessage: String,
    onSelect: (FarmerEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val isHindi = strings.language == AppLanguage.HINDI
    if (farmers.isEmpty()) {
        Box(
            modifier = modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = emptyMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(16.dp)
            )
        }
    } else {
        LazyColumn(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(farmers.take(50), key = { it.farmerUuid }) { f ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelect(f) }
                        .testTag("farmer_search_item_${f.aadhaarNumber}"),
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = CardWhite),
                    border = BorderStroke(1.dp, BorderGray)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (f.farmerPhotoPath.isNotBlank() && File(f.farmerPhotoPath).exists()) {
                            AsyncImage(
                                model = File(f.farmerPhotoPath),
                                contentDescription = f.farmerName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                            )
                            Spacer(Modifier.width(10.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(f.farmerName, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text(
                                text = "${f.village.ifBlank { "-" }}, ${f.block.ifBlank { "-" }}" +
                                    if (f.bmgdMemberCode.isNotBlank()) " • Code: ${f.bmgdMemberCode}" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = BhoomgaadiDarkGreen,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "${if (isHindi) "आधार" else "Aadhaar"}: ${formatAadhaarSpaced(f.aadhaarNumber)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMono,
                                color = TextSecondary
                            )
                        }
                        StatusPill(
                            text = f.membershipStatus.labelFor(strings.language),
                            bgColor = if (f.membershipStatus == MembershipStatus.MEMBER) BhoomgaadiLightGreen else SurfaceSubtle,
                            fgColor = if (f.membershipStatus == MembershipStatus.MEMBER) BhoomgaadiDarkGreen else TextSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun FarmerBankDetailsDialog(farmer: FarmerEntity, onDismiss: () -> Unit) {
    val strings = LocalAppStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.bankDetails, fontWeight = FontWeight.Bold, color = BhoomgaadiDarkGreen) },
        text = {
            if (farmer.bankAccountType == BankAccountType.NONE) {
                Text(strings.noBankAdded)
            } else {
                KeyValueTable(
                    rows = listOf(
                        strings.bankAccountTypeLabel to farmer.bankAccountType.labelFor(strings.language),
                        strings.accountHolderName to farmer.accountHolderName,
                        strings.bankNameLabel to farmer.bankName,
                        strings.accountNumberLabel to farmer.fullAccountNumber,
                        strings.ifscCodeLabel to farmer.ifsc,
                        strings.branchLabel to farmer.branch
                    )
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(strings.close) } }
    )
}

@Composable
fun FarmerDocumentsDialog(farmer: FarmerEntity, onDismiss: () -> Unit) {
    val strings = LocalAppStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.uploadDocuments, fontWeight = FontWeight.Bold, color = BhoomgaadiDarkGreen) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                DocPreviewBlock(strings.farmerPhoto, farmer.farmerPhotoPath)
                DocPreviewBlock(strings.idDocumentPhoto, farmer.idDocPhotoPath)
                DocPreviewBlock(strings.bankPassbookPhoto, farmer.bankPassbookPhotoPath)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(strings.close) } }
    )
}

@Composable
private fun DocPreviewBlock(title: String, path: String) {
    val strings = LocalAppStrings.current
    Column {
        Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(4.dp))
        if (path.isNotBlank() && File(path).exists()) {
            AsyncImage(
                model = File(path),
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(130.dp)
                    .clip(RoundedCornerShape(10.dp))
            )
        } else {
            Surface(
                color = SurfaceSubtle,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    strings.noDocsUploaded,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
    }
}
