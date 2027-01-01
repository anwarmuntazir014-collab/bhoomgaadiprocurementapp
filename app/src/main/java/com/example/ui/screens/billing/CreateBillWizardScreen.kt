package com.example.ui.screens.billing

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.data.local.entities.FarmerEntity
import com.example.data.local.entities.ProductEntity
import com.example.data.local.entities.UserEntity
import com.example.domain.model.AppLanguage
import com.example.domain.model.MembershipPaymentMode
import com.example.domain.model.MembershipStatus
import com.example.pdf.BillPdfGenerator
import com.example.pdf.PdfPrintShareHelper
import com.example.ui.components.*
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateBillWizardScreen(
    viewModel: CreateBillViewModel,
    currentUser: UserEntity,
    onBackToHome: () -> Unit,
    onQuickAddFarmer: (prefillAadhaar: String) -> Unit,
    onEditFarmer: (farmerUuid: String) -> Unit,
    onOpenReceiptPreview: (billUuid: String) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val products by viewModel.activeProducts.collectAsStateWithLifecycle()
    val locations by viewModel.activeLocations.collectAsStateWithLifecycle()
    val godowns by viewModel.godownsForSelectedLocation.collectAsStateWithLifecycle()
    val matchingFarmers by viewModel.matchingFarmers.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val strings = LocalAppStrings.current
    val isHindi = strings.language == AppLanguage.HINDI
    val snackbarHostState = remember { SnackbarHostState() }
    var whatsAppChoice by remember {
        mutableStateOf<Pair<com.example.data.local.entities.BillWithItems, String>?>(null)
    }

    LaunchedEffect(state.errorMessage) {
        state.errorMessage?.let { snackbarHostState.showSnackbar(it) }
    }

    fun printBillDirectly(saved: com.example.data.local.entities.BillWithItems, copies: Int) {
        scope.launch {
            runCatching {
                val targetFile = withContext(Dispatchers.IO) {
                    if (copies > 1) {
                        BillPdfGenerator.generatePrintableMultiCopyPdf(context, saved, copies)
                    } else {
                        val existing = File(saved.header.pdfFilePath)
                        if (saved.header.pdfFilePath.isNotBlank() && existing.exists()) {
                            existing
                        } else {
                            BillPdfGenerator.generateAndSaveBillPdf(context, saved).internalFile
                        }
                    }
                }
                val jobLabel = if (copies > 1) "${saved.header.billNumber} ($copies Copies)" else saved.header.billNumber
                PdfPrintShareHelper.printPdf(context, targetFile, jobLabel)
            }.onFailure { err ->
                snackbarHostState.showSnackbar(err.message ?: "Print failed.")
            }
        }
    }

    fun sendPdfOnWhatsApp(
        saved: com.example.data.local.entities.BillWithItems,
        rawPhone: String?
    ) {
        scope.launch {
            runCatching {
                val h = saved.header
                val targetFile = withContext(Dispatchers.IO) {
                    val existing = File(h.pdfFilePath)
                    if (h.pdfFilePath.isNotBlank() && existing.exists()) {
                        existing
                    } else {
                        BillPdfGenerator.generateAndSaveBillPdf(context, saved).internalFile
                    }
                }
                val caption = "${strings.brandName} • ${strings.billNumber}: ${h.billNumber}\n" +
                    "${strings.farmerNameLabel}: ${h.farmerNameSnapshot}\n" +
                    "${strings.dateLabel}: ${formatShortDate(h.billDateMillis)}\n" +
                    "${strings.totalPayable}: ${formatCurrency(h.totalAmountInr)}"
                val opened = PdfPrintShareHelper.sharePdfToWhatsApp(
                    context = context,
                    file = targetFile,
                    caption = caption,
                    fallbackChooserTitle = strings.sharePdf,
                    rawPhoneNumber = rawPhone
                )
                if (!opened) {
                    snackbarHostState.showSnackbar(strings.whatsAppFallbackNotice)
                }
            }.onFailure { err ->
                snackbarHostState.showSnackbar(err.message ?: "Share failed.")
            }
        }
    }

    fun shareBillToWhatsApp(saved: com.example.data.local.entities.BillWithItems) {
        scope.launch {
            val rawMobile = withContext(Dispatchers.IO) {
                viewModel.getFarmerMobile(saved.header.farmerUuid)
            }
            val normalized = PdfPrintShareHelper.normalizeIndianWhatsAppPhone(rawMobile)
            if (normalized != null) {
                whatsAppChoice = saved to normalized
            } else {
                snackbarHostState.showSnackbar(
                    if (isHindi) {
                        "किसान का मान्य मोबाइल नंबर सेव नहीं है। संपर्क चुनने के लिए WhatsApp खुल रहा है।"
                    } else {
                        "No valid farmer mobile number saved. Opening WhatsApp contact picker."
                    }
                )
                sendPdfOnWhatsApp(saved, rawPhone = null)
            }
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (state.step == BillWizardStep.VERIFY_FARMER) {
            viewModel.refreshSelectedFarmer()
        }
    }

    fun handleBack() {
        when (state.step) {
            BillWizardStep.FIND_FARMER -> onBackToHome()
            BillWizardStep.VERIFY_FARMER -> {
                if (state.draft.isEditMode || state.startedWithPreselectedFarmer) onBackToHome()
                else viewModel.navigateStep(BillWizardStep.FIND_FARMER)
            }
            BillWizardStep.BILL_INFO -> {
                if (state.draft.isEditMode || state.startedWithPreselectedFarmer) onBackToHome()
                else viewModel.navigateStep(BillWizardStep.VERIFY_FARMER)
            }
            BillWizardStep.ADD_ITEM -> {
                if (state.draft.lines.isNotEmpty()) viewModel.navigateStep(BillWizardStep.ITEMS_LIST)
                else viewModel.navigateStep(BillWizardStep.BILL_INFO)
            }
            BillWizardStep.ITEMS_LIST -> viewModel.navigateStep(BillWizardStep.BILL_INFO)
            BillWizardStep.MEMBERSHIP -> viewModel.navigateStep(BillWizardStep.ITEMS_LIST)
            BillWizardStep.SUMMARY -> {
                val farmer = state.draft.selectedFarmer
                if (farmer != null && farmer.membershipStatus == MembershipStatus.NON_MEMBER) {
                    viewModel.navigateStep(BillWizardStep.MEMBERSHIP)
                } else {
                    viewModel.navigateStep(BillWizardStep.ITEMS_LIST)
                }
            }
            BillWizardStep.CREATED_SUCCESS -> onBackToHome()
        }
    }

    BackHandler { handleBack() }

    val (topTitle, topSubtitle) = when (state.step) {
        BillWizardStep.FIND_FARMER ->
            (if (state.draft.isEditMode) strings.editBill else strings.createNewBill) to strings.searchFarmer
        BillWizardStep.VERIFY_FARMER ->
            strings.farmerFound to strings.farmerDetails
        BillWizardStep.BILL_INFO ->
            strings.billInformation to (if (isHindi) "चरण 1: खरीद विवरण" else "Step 1: Procurement Details")
        BillWizardStep.ADD_ITEM ->
            strings.addProcurementItem to (if (isHindi) "चरण 2: उपज विवरण दर्ज करें" else "Step 2: Enter Produce Details")
        BillWizardStep.ITEMS_LIST ->
            strings.itemsInCurrentBill to (if (isHindi) "चरण 2: वर्तमान बिल के आइटम" else "Step 2: Items in Current Bill")
        BillWizardStep.MEMBERSHIP ->
            strings.membershipDetails to (if (isHindi) "चरण 3: सदस्यता" else "Step 3: Membership")
        BillWizardStep.SUMMARY ->
            strings.billSummary to if (state.draft.isEditMode) "${strings.editBill} ${state.draft.editingBillNumber}" else (if (isHindi) "चरण 4: सेव करने से पहले जांचें" else "Step 4: Review Before Final Save")
        BillWizardStep.CREATED_SUCCESS ->
            (if (state.draft.isEditMode) strings.saveRevisedBill else strings.billCreated) to state.createdBill?.header?.billNumber
    }

    BhoomgaadiScaffold(
        title = topTitle,
        subtitle = topSubtitle,
        onBack = { handleBack() },
        snackbarHostState = snackbarHostState,
        bottomBar = {
            val saved = state.createdBill
            if (state.step == BillWizardStep.CREATED_SUCCESS && saved != null) {
                Surface(color = CardWhite, shadowElevation = 8.dp) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FieldActionButton(
                                text = strings.printReceipt,
                                icon = Icons.Filled.Print,
                                color = SecondaryBlue,
                                testTag = "bill_success_print_direct_btn",
                                modifier = Modifier.weight(1f),
                                onClick = { printBillDirectly(saved, copies = 1) }
                            )
                            FieldActionButton(
                                text = strings.shareOnWhatsApp,
                                icon = Icons.Filled.Chat,
                                color = Color(0xFF1FAF38),
                                testTag = "bill_success_whatsapp_btn",
                                modifier = Modifier.weight(1.25f),
                                onClick = { shareBillToWhatsApp(saved) }
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FieldActionButton(
                                text = if (isHindi) "3 कॉपी प्रिंट" else "Print 3 Copies",
                                icon = Icons.Filled.FilterNone,
                                color = BhoomgaadiGreen,
                                testTag = "bill_success_print3_btn",
                                modifier = Modifier.weight(1.1f),
                                onClick = { printBillDirectly(saved, copies = 3) }
                            )
                            FieldActionButton(
                                text = strings.viewReceipt,
                                icon = Icons.Filled.Visibility,
                                color = SlateTileBg,
                                contentColor = TextPrimary,
                                testTag = "bill_success_preview_btn",
                                modifier = Modifier.weight(1f),
                                onClick = { onOpenReceiptPreview(saved.header.billUuid) }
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
                    .widthIn(max = 600.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (state.step) {
                    BillWizardStep.FIND_FARMER -> FindFarmerStep(
                        aadhaarInput = state.aadhaarInput,
                        farmerNotFoundAadhaar = state.farmerNotFoundAadhaar,
                        matchingFarmers = matchingFarmers,
                        onAadhaarChange = viewModel::updateAadhaarInput,
                        onSearch = viewModel::searchFarmerByAadhaar,
                        onSelectFarmer = viewModel::selectFarmerFromList,
                        onAddNewFarmer = onQuickAddFarmer,
                        onBackToHome = onBackToHome
                    )

                    BillWizardStep.VERIFY_FARMER -> {
                        val farmer = state.draft.selectedFarmer
                        if (farmer != null) {
                            FarmerVerificationFlowCard(
                                farmer = farmer,
                                onEditFarmer = { onEditFarmer(farmer.farmerUuid) },
                                onSaveDocuments = { farmerPhoto, idDoc, passbook, onDone ->
                                    viewModel.saveVerificationDocuments(
                                        farmerUuid = farmer.farmerUuid,
                                        farmerPhotoPath = farmerPhoto,
                                        idDocPhotoPath = idDoc,
                                        bankPassbookPhotoPath = passbook,
                                        actorName = currentUser.displayName
                                    ) { res -> onDone(res.isSuccess) }
                                },
                                onVerifiedCreateBill = { viewModel.navigateStep(BillWizardStep.BILL_INFO) },
                                primaryButtonText = strings.continueText
                            )
                            FieldActionButton(
                                text = strings.back,
                                color = SlateTileBg,
                                contentColor = TextPrimary,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { handleBack() }
                            )
                        }
                    }

                    BillWizardStep.BILL_INFO -> BillInfoStep(
                        farmer = state.draft.selectedFarmer,
                        procurementDateMillis = state.draft.procurementDateMillis,
                        locations = locations,
                        selectedLocation = state.draft.selectedLocation,
                        godowns = godowns,
                        selectedGodown = state.draft.selectedGodown,
                        signatory = viewModel.authorizedSignatory,
                        onDateChange = viewModel::updateProcurementDate,
                        onSelectLocation = viewModel::selectLocation,
                        onSelectGodown = viewModel::selectGodown,
                        onBack = { handleBack() },
                        onNext = {
                            if (state.draft.lines.isNotEmpty()) viewModel.navigateStep(BillWizardStep.ITEMS_LIST)
                            else viewModel.navigateStep(BillWizardStep.ADD_ITEM)
                        }
                    )

                    BillWizardStep.ADD_ITEM -> AddItemStep(
                        farmer = state.draft.selectedFarmer,
                        godownName = state.draft.selectedGodown?.godownName.orEmpty(),
                        products = products,
                        editingLine = state.draft.lines.find { it.id == state.editingLineId },
                        onSaveLine = viewModel::saveLineItem,
                        onBackToList = {
                            if (state.draft.lines.isNotEmpty()) viewModel.navigateStep(BillWizardStep.ITEMS_LIST)
                            else viewModel.navigateStep(BillWizardStep.BILL_INFO)
                        }
                    )

                    BillWizardStep.ITEMS_LIST -> ItemsListStep(
                        draft = state.draft,
                        onAddAnother = { viewModel.navigateStep(BillWizardStep.ADD_ITEM) },
                        onEditLine = viewModel::startEditLine,
                        onDeleteLine = viewModel::removeLineItem,
                        onContinue = { viewModel.navigateStep(BillWizardStep.MEMBERSHIP) }
                    )

                    BillWizardStep.MEMBERSHIP -> MembershipStep(
                        draft = state.draft,
                        feeInr = viewModel.membershipFeeInr,
                        onSetSelection = viewModel::setMembershipSelection,
                        onBack = { viewModel.navigateStep(BillWizardStep.ITEMS_LIST) },
                        onContinue = { viewModel.navigateStep(BillWizardStep.SUMMARY) }
                    )

                    BillWizardStep.SUMMARY -> BillSummaryStep(
                        draft = state.draft,
                        qualityManager = viewModel.qualityManager,
                        signatory = viewModel.authorizedSignatory,
                        billNoPreview = viewModel.nextBillNumberPreview(),
                        isSubmitting = state.isSubmitting,
                        onUpdateMeta = viewModel::updateMeta,
                        onEditItems = { viewModel.navigateStep(BillWizardStep.ITEMS_LIST) },
                        onConfirm = { viewModel.confirmAndSaveBill(currentUser) }
                    )

                    BillWizardStep.CREATED_SUCCESS -> {
                        val saved = state.createdBill
                        if (saved != null) {
                            BillCreatedSuccessStep(
                                saved = saved,
                                isRevision = state.draft.isEditMode,
                                onBackToHome = onBackToHome
                            )
                        }
                    }
                }
            }
        }
    }

    whatsAppChoice?.let { (savedBill, normalizedPhone) ->
        WhatsAppShareChoiceDialog(
            farmerName = savedBill.header.farmerNameSnapshot,
            normalizedPhone = normalizedPhone,
            isHindi = isHindi,
            onDismiss = { whatsAppChoice = null },
            onSendDirectText = {
                whatsAppChoice = null
                val msg = PdfPrintShareHelper.buildBillWhatsAppMessage(savedBill, isHindi)
                val result = PdfPrintShareHelper.openWhatsAppDirectText(context, normalizedPhone, msg)
                if (result == null) {
                    scope.launch { snackbarHostState.showSnackbar(strings.whatsAppFallbackNotice) }
                }
            },
            onSendPdf = {
                whatsAppChoice = null
                sendPdfOnWhatsApp(savedBill, rawPhone = normalizedPhone)
            }
        )
    }
}

@Composable
private fun FindFarmerStep(
    aadhaarInput: String,
    farmerNotFoundAadhaar: String?,
    matchingFarmers: List<FarmerEntity>,
    onAadhaarChange: (String) -> Unit,
    onSearch: () -> Unit,
    onSelectFarmer: (FarmerEntity) -> Unit,
    onAddNewFarmer: (String) -> Unit,
    onBackToHome: () -> Unit
) {
    val strings = LocalAppStrings.current
    val isHindi = strings.language == AppLanguage.HINDI
    val hasValidQuery = remember(aadhaarInput) { isFarmerPrivacyQueryAllowed(aadhaarInput) }

    SectionCard {
        Text(strings.searchFarmer, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = aadhaarInput,
            onValueChange = { onAadhaarChange(it.take(50)) },
            placeholder = { Text(strings.directorySearchPlaceholder) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("bill_aadhaar_input")
        )
        Spacer(Modifier.height(12.dp))
        FieldActionButton(
            text = strings.searchFarmer,
            icon = Icons.Filled.Search,
            color = BhoomgaadiDarkGreen,
            testTag = "bill_search_farmer_btn",
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                val digits = aadhaarInput.filter { it.isDigit() }
                if (isNumericSearchQuery(aadhaarInput) && digits.length == 12) {
                    onSearch()
                } else if (matchingFarmers.size == 1) {
                    onSelectFarmer(matchingFarmers.first())
                } else {
                    onSearch()
                }
            }
        )
        Spacer(Modifier.height(12.dp))
        Surface(
            color = BhoomgaadiMintTint,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = if (isHindi) {
                    "गोपनीयता के लिए किसान सूची छिपी है। मिलान किए गए किसान खोजने के लिए आधार नंबर (कम से कम 4 अंक), नाम या गाँव (कम से कम 3 अक्षर) दर्ज करें।"
                } else {
                    "Farmer directory is hidden for privacy. Enter Aadhaar number (at least 4 digits), Name, or Village (at least 3 letters) to show matching records."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                modifier = Modifier.padding(12.dp)
            )
        }
    }

    if (farmerNotFoundAadhaar != null) {
        Card(
            colors = CardDefaults.cardColors(containerColor = DangerLightRed),
            border = BorderStroke(1.dp, DangerRed.copy(alpha = 0.5f)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Filled.PersonOff, contentDescription = null, tint = DangerRed, modifier = Modifier.size(34.dp))
                Text(strings.farmerNotFound, fontWeight = FontWeight.Bold, color = DangerRed)
                Text(
                    if (isHindi) "आधार ${maskAadhaar(farmerNotFoundAadhaar)} से कोई किसान नहीं मिला।"
                    else "No farmer found for Aadhaar ${maskAadhaar(farmerNotFoundAadhaar)}.",
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
                FieldActionButton(
                    text = strings.addFarmer,
                    icon = Icons.Filled.PersonAdd,
                    color = SecondaryBlue,
                    testTag = "bill_not_found_add_farmer_btn",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { onAddNewFarmer(farmerNotFoundAadhaar) }
                )
            }
        }
    }

    if (hasValidQuery) {
        SectionCard(
            title = if (isHindi) "मिलान किए गए किसान (${matchingFarmers.size})" else "Matching Farmers (${matchingFarmers.size})"
        ) {
            if (matchingFarmers.isEmpty()) {
                Text(strings.noMatchingFarmers, color = TextSecondary)
            } else {
                matchingFarmers.take(15).forEach { farmer ->
                    Surface(
                        color = BhoomgaadiMintTint,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clickable { onSelectFarmer(farmer) }
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(farmer.farmerName, fontWeight = FontWeight.Bold)
                                Text(
                                    "${maskAadhaar(farmer.aadhaarNumber, if (isHindi) "आधार लंबित" else "Aadhaar Pending")} • ${farmer.village}, ${farmer.block}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isPendingAadhaar(farmer.aadhaarNumber)) ProcurementOrange else TextSecondary
                                )
                            }
                            StatusPill(
                                text = farmer.membershipStatus.labelFor(strings.language),
                                bgColor = if (farmer.membershipStatus == MembershipStatus.MEMBER) BhoomgaadiLightGreen else ProcurementLightOrange,
                                fgColor = if (farmer.membershipStatus == MembershipStatus.MEMBER) BhoomgaadiDarkGreen else ProcurementOrange
                            )
                        }
                    }
                }
            }
        }
    }

    FieldActionButton(
        text = strings.backToHome,
        icon = Icons.Filled.Home,
        color = SlateTileBg,
        contentColor = TextPrimary,
        modifier = Modifier.fillMaxWidth(),
        onClick = onBackToHome
    )
}

@Composable
private fun VerifyFarmerStep(
    farmer: FarmerEntity,
    onEditFarmer: () -> Unit,
    onContinue: () -> Unit,
    onBack: () -> Unit
) {
    val strings = LocalAppStrings.current
    val isHindi = strings.language == AppLanguage.HINDI
    val pendingAadhaar = isPendingAadhaar(farmer.aadhaarNumber)
    var showDocsDialog by remember { mutableStateOf(false) }

    Surface(
        color = BhoomgaadiLightGreen,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, BhoomgaadiGreen.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = BhoomgaadiGreen)
            Spacer(Modifier.width(8.dp))
            Text(strings.farmerFound, fontWeight = FontWeight.Bold, color = BhoomgaadiDarkGreen)
        }
    }

    if (pendingAadhaar) {
        Surface(
            color = ProcurementLightOrange,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, ProcurementOrange.copy(alpha = 0.5f)),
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
                        "इस किसान का आधार नंबर लंबित है। यदि किसान लाया हो तो नीचे से अभी अपडेट करें, या बिलिंग जारी रखें।"
                    } else {
                        "Aadhaar number is pending for this farmer. Update it now if available, or continue billing."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = ProcurementOrange
                )
            }
        }
    }

    KeyValueTable(
        rows = listOf(
            strings.aadhaar12Digit to maskAadhaar(
                farmer.aadhaarNumber,
                if (isHindi) "आधार लंबित" else "Aadhaar Pending"
            ),
            strings.farmerNameLabel to farmer.farmerName,
            strings.fatherHusbandName to farmer.fatherOrHusbandName,
            strings.block to farmer.block,
            strings.cluster to farmer.cluster,
            strings.village to farmer.village,
            strings.shgNameLabel to farmer.shgName,
            strings.membershipStatusLabel to farmer.membershipStatus.labelFor(strings.language),
            strings.memberCodeLabel to farmer.bmgdMemberCode,
            strings.bankNameLabel to farmer.bankName,
            strings.accountNumberLabel to maskBankAccount(farmer.fullAccountNumber, strings.noBankAdded),
            strings.ifscCodeLabel to farmer.ifsc
        )
    )

    FieldActionButton(
        text = if (pendingAadhaar) {
            if (isHindi) "आधार / विवरण अपडेट करें" else "Update Aadhaar / Details"
        } else strings.updateDetails,
        icon = Icons.Filled.Edit,
        color = if (pendingAadhaar) ProcurementLightOrange else SecondaryLightBlue,
        contentColor = if (pendingAadhaar) ProcurementOrange else SecondaryBlue,
        testTag = "bill_verify_update_farmer_btn",
        modifier = Modifier.fillMaxWidth(),
        onClick = onEditFarmer
    )

    FieldActionButton(
        text = strings.viewDocuments,
        icon = Icons.Filled.Description,
        color = SlateTileBg,
        contentColor = TextPrimary,
        modifier = Modifier.fillMaxWidth(),
        onClick = { showDocsDialog = true }
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        FieldActionButton(
            text = strings.continueText,
            icon = Icons.Filled.ArrowForward,
            color = BhoomgaadiDarkGreen,
            testTag = "bill_verify_continue_btn",
            modifier = Modifier.weight(1.4f),
            onClick = onContinue
        )
        FieldActionButton(
            text = strings.back,
            color = SlateTileBg,
            contentColor = TextPrimary,
            modifier = Modifier.weight(0.9f),
            onClick = onBack
        )
    }

    if (showDocsDialog) {
        AlertDialog(
            onDismissRequest = { showDocsDialog = false },
            title = { Text(strings.viewDocuments, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Farmer's Photo", fontWeight = FontWeight.SemiBold)
                    if (farmer.farmerPhotoPath.isNotBlank() && File(farmer.farmerPhotoPath).exists()) {
                        AsyncImage(
                            model = File(farmer.farmerPhotoPath),
                            contentDescription = "Farmer photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(130.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                    } else {
                        Text("Not uploaded yet", color = TextSecondary)
                    }
                    Text("Aadhaar / ID Proof", fontWeight = FontWeight.SemiBold)
                    if (farmer.idDocPhotoPath.isNotBlank() && File(farmer.idDocPhotoPath).exists()) {
                        AsyncImage(
                            model = File(farmer.idDocPhotoPath),
                            contentDescription = "Aadhaar photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(130.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                    } else {
                        Text("Not uploaded yet", color = TextSecondary)
                    }
                    Text("Bank Passbook", fontWeight = FontWeight.SemiBold)
                    if (farmer.bankPassbookPhotoPath.isNotBlank() && File(farmer.bankPassbookPhotoPath).exists()) {
                        AsyncImage(
                            model = File(farmer.bankPassbookPhotoPath),
                            contentDescription = "Passbook photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(130.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                    } else {
                        Text("Not uploaded yet", color = TextSecondary)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDocsDialog = false }) { Text("Close") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BillInfoStep(
    farmer: FarmerEntity?,
    procurementDateMillis: Long,
    locations: List<com.example.data.local.entities.LocationEntity>,
    selectedLocation: com.example.data.local.entities.LocationEntity?,
    godowns: List<com.example.data.local.entities.GodownEntity>,
    selectedGodown: com.example.data.local.entities.GodownEntity?,
    signatory: String,
    onDateChange: (Long) -> Unit,
    onSelectLocation: (com.example.data.local.entities.LocationEntity) -> Unit,
    onSelectGodown: (com.example.data.local.entities.GodownEntity) -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit
) {
    val strings = LocalAppStrings.current
    val isHindi = strings.language == AppLanguage.HINDI
    var showDatePicker by remember { mutableStateOf(false) }

    if (farmer != null) {
        Surface(
            color = BhoomgaadiLightGreen,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text("${if (isHindi) "किसान" else "Farmer"}: ${farmer.farmerName}", fontWeight = FontWeight.Bold, color = BhoomgaadiDarkGreen)
                Text(
                    "${if (isHindi) "आधार" else "Aadhaar"}: ${maskAadhaar(farmer.aadhaarNumber, if (isHindi) "लंबित" else "Pending")} • ${farmer.village}, ${farmer.block}" +
                        if (farmer.bmgdMemberCode.isNotBlank()) " • ${farmer.bmgdMemberCode}" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }
    }

    SectionCard {
        Text(strings.dateLabel, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = formatShortDate(procurementDateMillis),
            onValueChange = {},
            readOnly = true,
            trailingIcon = {
                IconButton(onClick = { showDatePicker = true }) {
                    Icon(Icons.Filled.CalendarToday, contentDescription = strings.dateLabel)
                }
            },
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showDatePicker = true }
                .testTag("bill_date_field")
        )

        Spacer(Modifier.height(12.dp))
        SimpleDropdown(
            label = "${strings.locationLabel} *",
            selectedText = selectedLocation?.locationName ?: if (locations.isEmpty()) {
                if (isHindi) "पहले सेटिंग्स में स्थान जोड़ें" else "Add Locations in Settings first"
            } else {
                if (isHindi) "स्थान चुनें" else "Select Location"
            },
            items = locations,
            itemLabel = { it.locationName },
            onSelected = onSelectLocation,
            enabled = locations.isNotEmpty(),
            testTag = "bill_location_dropdown"
        )
        if (locations.isEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (isHindi) {
                    "अभी कोई खरीद स्थान जोड़ा नहीं गया है। एडमिन सेटिंग्स में स्थान और अस्थायी गोदाम जोड़ सकते हैं।"
                } else {
                    "No procurement locations added yet. Admin can add Locations & Temporary Godowns in Settings."
                },
                style = MaterialTheme.typography.bodySmall,
                color = ProcurementOrange
            )
        }

        Spacer(Modifier.height(12.dp))
        SimpleDropdown(
            label = "${strings.godownLabel} *",
            selectedText = selectedGodown?.godownName
                ?: if (selectedLocation == null) {
                    if (isHindi) "पहले स्थान चुनें" else "Select Location first"
                } else if (godowns.isEmpty()) {
                    if (isHindi) "इस स्थान के लिए गोदाम जोड़ें" else "Add a Godown in Settings"
                } else {
                    if (isHindi) "अस्थायी गोदाम चुनें" else "Select Temporary Godown"
                },
            items = godowns,
            itemLabel = { it.godownName },
            onSelected = onSelectGodown,
            enabled = selectedLocation != null && godowns.isNotEmpty(),
            testTag = "bill_godown_dropdown"
        )

        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = signatory,
            onValueChange = {},
            readOnly = true,
            label = { Text(strings.authorizedSignatory) },
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(12.dp))
        Surface(
            color = SecondaryLightBlue,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Info, contentDescription = null, tint = SecondaryBlue)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (isHindi) {
                        "स्थायी गोदाम का नाम बाद में लॉजिस्टिक्स टीम द्वारा प्रिंटेड रसीद पर भरा जाएगा।"
                    } else {
                        "Permanent Godown will be filled later by the logistics team on the printed receipt."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryBlue
                )
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        FieldActionButton(
            text = strings.back,
            color = SlateTileBg,
            contentColor = TextPrimary,
            modifier = Modifier.weight(0.8f),
            onClick = onBack
        )
        FieldActionButton(
            text = if (isHindi) "खरीद शुरू करें" else "Start Procurement",
            icon = Icons.Filled.PlayArrow,
            color = BhoomgaadiDarkGreen,
            testTag = "bill_start_procurement_btn",
            modifier = Modifier.weight(1.4f),
            onClick = onNext
        )
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = procurementDateMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    datePickerState.selectedDateMillis?.let(onDateChange)
                    showDatePicker = false
                }) { Text(strings.confirm) }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text(strings.cancel) }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

@Composable
private fun AddItemStep(
    farmer: FarmerEntity?,
    godownName: String,
    products: List<ProductEntity>,
    editingLine: com.example.domain.model.BillDraftLineItem?,
    onSaveLine: (ProductEntity, Int, Double, String, Double?) -> Unit,
    onBackToList: () -> Unit
) {
    val strings = LocalAppStrings.current
    val isHindi = strings.language == AppLanguage.HINDI
    var selectedProduct by remember(editingLine?.id, products) {
        mutableStateOf(editingLine?.product ?: products.firstOrNull())
    }
    var bagsText by remember(editingLine?.id) { mutableStateOf(editingLine?.bagCount?.toString() ?: "") }
    var wtPerBagText by remember(editingLine?.id) {
        mutableStateOf(editingLine?.weightPerBagKg?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() } ?: "")
    }
    var moistureText by remember(editingLine?.id) { mutableStateOf(editingLine?.moisturePercent ?: "") }
    var rateText by remember(editingLine?.id, selectedProduct?.productId) {
        mutableStateOf(
            if (editingLine != null && editingLine.product.productId == selectedProduct?.productId) {
                if (editingLine.ratePerKg > 0.0) String.format(java.util.Locale.US, "%.2f", editingLine.ratePerKg) else ""
            } else {
                selectedProduct?.ratePerKg?.takeIf { it > 0.0 }
                    ?.let { String.format(java.util.Locale.US, "%.2f", it) }.orEmpty()
            }
        )
    }

    val bags = bagsText.toIntOrNull() ?: 0
    val wtPerBag = wtPerBagText.toDoubleOrNull() ?: 0.0
    val rate = rateText.toDoubleOrNull() ?: (selectedProduct?.ratePerKg ?: 0.0)
    val liveTotalWeight = bags * wtPerBag
    val liveAmount = liveTotalWeight * rate

    if (farmer != null) {
        Surface(
            color = BhoomgaadiLightGreen,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text("${if (isHindi) "किसान" else "Farmer"}: ${farmer.farmerName}", fontWeight = FontWeight.Bold, color = BhoomgaadiDarkGreen)
                Text(
                    "${if (isHindi) "आधार" else "Aadhaar"}: ${maskAadhaar(farmer.aadhaarNumber, if (isHindi) "लंबित" else "Pending")}  |  ${strings.village}: ${farmer.village}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Text(
                    "${strings.godownLabel}: $godownName",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }
    }

    SectionCard {
        SimpleDropdown(
            label = "${strings.productLabel} *",
            selectedText = selectedProduct?.stockItemName ?: if (products.isEmpty()) {
                if (isHindi) "पहले सेटिंग्स में उपज जोड़ें" else "Add Items & Rates in Settings first"
            } else {
                if (isHindi) "उपज चुनें" else "Select Product"
            },
            items = products,
            itemLabel = { "${it.stockItemName} (₹${formatQty(it.ratePerKg)}/kg)" },
            onSelected = { prod ->
                selectedProduct = prod
                rateText = if (prod.ratePerKg > 0.0) String.format(java.util.Locale.US, "%.2f", prod.ratePerKg) else ""
            },
            enabled = products.isNotEmpty(),
            testTag = "bill_item_product_dropdown"
        )
        if (products.isEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (isHindi) {
                    "अभी कोई उपज या दर जोड़ी नहीं गई है। एडमिन सेटिंग्स में अपनी उपज और दर जोड़ सकते हैं।"
                } else {
                    "No items or rates added yet. Admin can add your own Items & Rates in Settings."
                },
                style = MaterialTheme.typography.bodySmall,
                color = ProcurementOrange
            )
        }

        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = bagsText,
            onValueChange = { bagsText = it.filter { c -> c.isDigit() }.take(5) },
            label = { Text("${strings.bagsLabel} *") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("bill_item_bags_input")
        )

        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = wtPerBagText,
            onValueChange = { wtPerBagText = it.filter { c -> c.isDigit() || c == '.' }.take(8) },
            label = { Text("${strings.weightPerBagKg} *") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("bill_item_wt_per_bag_input")
        )

        Spacer(Modifier.height(10.dp))
        val cleanMoist = moistureText.replace("%", "").trim()
        val moistVal = cleanMoist.toDoubleOrNull()
        val moistInvalid = cleanMoist.isNotEmpty() && (moistVal == null || moistVal < 0.0 || moistVal > 100.0)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = moistureText,
                onValueChange = { moistureText = it.filter { c -> c.isDigit() || c == '.' || c == '%' }.take(6) },
                label = { Text(if (isHindi) "नमी (%) *" else "Moisture (%) *") },
                isError = moistInvalid,
                supportingText = {
                    if (moistInvalid) {
                        Text(if (isHindi) "0 से 100 के बीच" else "Enter 0–100", color = DangerRed)
                    } else if (cleanMoist.isEmpty()) {
                        Text(if (isHindi) "अनिवार्य" else "Mandatory")
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("bill_item_moisture_input")
            )
            OutlinedTextField(
                value = rateText,
                onValueChange = { rateText = it.filter { c -> c.isDigit() || c == '.' }.take(8) },
                label = { Text(strings.ratePerKg) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("bill_item_rate_input")
            )
        }
        Text(
            text = if (selectedProduct != null && (selectedProduct?.ratePerKg ?: 0.0) <= 0.0) {
                if (isHindi) "मास्टर शीट में इस उपज की दर खाली है — कृपया दर (₹/किग्रा) दर्ज करें"
                else "Rate is not set in Master Sheet — please enter Rate (₹/kg)"
            } else {
                if (isHindi) "दर मास्टर लिस्ट से अपने आप भरी गई है (ज़रूरत हो तो बदलें)"
                else "Rate auto-filled from Rate Master (editable if needed)"
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (selectedProduct != null && (selectedProduct?.ratePerKg ?: 0.0) <= 0.0) ProcurementOrange else TextSecondary,
            modifier = Modifier.padding(top = 4.dp)
        )

        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Surface(
                color = BhoomgaadiLightGreen,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(strings.totalWeightKg, style = MaterialTheme.typography.labelMedium, color = BhoomgaadiDarkGreen)
                    Text(
                        formatQty(liveTotalWeight),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = JetBrainsMono,
                        color = BhoomgaadiDarkGreen
                    )
                }
            }
            Surface(
                color = BhoomgaadiLightGreen,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(strings.amountLabel, style = MaterialTheme.typography.labelMedium, color = BhoomgaadiDarkGreen)
                    Text(
                        formatCurrency(liveAmount),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = JetBrainsMono,
                        color = BhoomgaadiDarkGreen
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        FieldActionButton(
            text = if (editingLine != null) (if (isHindi) "आइटम अपडेट करें" else "Update Item") else strings.addItem,
            icon = Icons.Filled.AddShoppingCart,
            color = BhoomgaadiDarkGreen,
            testTag = "bill_add_item_submit_btn",
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                val prod = selectedProduct ?: return@FieldActionButton
                onSaveLine(prod, bags, wtPerBag, moistureText, rateText.toDoubleOrNull())
            }
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            FieldActionButton(
                text = strings.clear,
                color = SlateTileBg,
                contentColor = TextPrimary,
                modifier = Modifier.weight(1f),
                onClick = {
                    bagsText = ""
                    wtPerBagText = ""
                    moistureText = ""
                }
            )
            FieldActionButton(
                text = strings.back,
                color = SlateTileBg,
                contentColor = TextPrimary,
                modifier = Modifier.weight(1f),
                onClick = onBackToList
            )
        }
    }
}

@Composable
private fun ItemsListStep(
    draft: com.example.domain.model.BillDraft,
    onAddAnother: () -> Unit,
    onEditLine: (String) -> Unit,
    onDeleteLine: (String) -> Unit,
    onContinue: () -> Unit
) {
    val strings = LocalAppStrings.current
    val isHindi = strings.language == AppLanguage.HINDI
    val farmer = draft.selectedFarmer
    if (farmer != null) {
        Surface(
            color = BhoomgaadiLightGreen,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text("${if (isHindi) "किसान" else "Farmer"}: ${farmer.farmerName}", fontWeight = FontWeight.Bold, color = BhoomgaadiDarkGreen)
                Text(
                    "${if (isHindi) "आधार" else "Aadhaar"}: ${maskAadhaar(farmer.aadhaarNumber, if (isHindi) "लंबित" else "Pending")}  |  ${strings.village}: ${farmer.village}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Text(
                    "${strings.godownLabel}: ${draft.selectedGodown?.godownName.orEmpty()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }
    }

    // Compact table matching Layout 2 Screen 6
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .border(1.dp, BorderGray, RoundedCornerShape(10.dp))
            .background(CardWhite)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SlateTileBg)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("#", fontWeight = FontWeight.Bold, fontSize = 11.sp, modifier = Modifier.weight(0.35f))
            Text(if (isHindi) "उपज" else "Product", fontWeight = FontWeight.Bold, fontSize = 11.sp, modifier = Modifier.weight(1.7f))
            Text(strings.bagsLabel, fontWeight = FontWeight.Bold, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.65f))
            Text(if (isHindi) "वज़न" else "Wt", fontWeight = FontWeight.Bold, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.95f))
            Text(if (isHindi) "राशि" else "Amount", fontWeight = FontWeight.Bold, fontSize = 11.sp, textAlign = TextAlign.End, modifier = Modifier.weight(1.1f))
            Text(if (isHindi) "क्रिया" else "Act", fontWeight = FontWeight.Bold, fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.width(96.dp))
        }

        if (draft.lines.isEmpty()) {
            Text(
                strings.noItemsAdded,
                color = TextSecondary,
                modifier = Modifier.padding(16.dp)
            )
        } else {
            draft.lines.forEachIndexed { idx, line ->
                HorizontalDivider(color = BorderGray.copy(alpha = 0.6f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${idx + 1}", fontSize = 12.sp, modifier = Modifier.weight(0.35f))
                    Column(modifier = Modifier.weight(1.7f)) {
                        Text(
                            line.product.stockItemName,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${formatQty(line.weightPerBagKg)}kg/${if (isHindi) "बोरी" else "bag"}" +
                                if (line.moisturePercent.isNotBlank()) " • ${if (isHindi) "नमी" else "M"}:${line.moisturePercent}%" else "",
                            fontSize = 10.sp,
                            color = TextSecondary
                        )
                    }
                    Text("${line.bagCount}", fontSize = 12.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.65f))
                    Text(formatQty(line.netQuantityKg), fontSize = 12.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.95f))
                    Text(
                        formatCurrencyWhole(line.lineAmount),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1.1f)
                    )
                    Row(
                        modifier = Modifier.width(96.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        IconButton(onClick = { onEditLine(line.id) }) {
                            Icon(Icons.Filled.Edit, contentDescription = strings.edit, tint = SecondaryBlue, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { onDeleteLine(line.id) }) {
                            Icon(Icons.Filled.Delete, contentDescription = strings.delete, tint = DangerRed, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    KeyValueTable(
        rows = listOf(
            strings.totalBags to draft.totalBags.toString(),
            strings.totalWeightKg to formatQty(draft.totalQuantityKg),
            strings.procurementAmount to formatCurrency(draft.procurementAmountInr)
        )
    )

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        FieldActionButton(
            text = "+ ${strings.addItem}",
            icon = Icons.Filled.Add,
            color = SecondaryBlue,
            testTag = "bill_add_another_item_btn",
            modifier = Modifier.weight(1f),
            onClick = onAddAnother
        )
        FieldActionButton(
            text = strings.continueText,
            icon = Icons.Filled.ArrowForward,
            color = BhoomgaadiDarkGreen,
            enabled = draft.lines.isNotEmpty(),
            testTag = "bill_items_continue_btn",
            modifier = Modifier.weight(1f),
            onClick = onContinue
        )
    }
}

@Composable
private fun MembershipStep(
    draft: com.example.domain.model.BillDraft,
    feeInr: Double,
    onSetSelection: (Boolean, MembershipPaymentMode) -> Unit,
    onBack: () -> Unit,
    onContinue: () -> Unit
) {
    val strings = LocalAppStrings.current
    val isHindi = strings.language == AppLanguage.HINDI
    val farmer = draft.selectedFarmer
    val canDeduct = draft.procurementAmountInr >= feeInr
    val sharesDescEn = if (feeInr == 1100.0) "110 shares × ₹10/share = ₹1,100" else formatCurrencyWhole(feeInr)
    val sharesDescHi = if (feeInr == 1100.0) "110 शेयर × ₹10/शेयर = ₹1,100" else formatCurrencyWhole(feeInr)

    Surface(
        color = BhoomgaadiLightGreen,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${if (isHindi) "किसान" else "Farmer"}: ${farmer?.farmerName.orEmpty()}", fontWeight = FontWeight.Bold, color = BhoomgaadiDarkGreen)
            Text(
                "${if (isHindi) "आधार" else "Aadhaar"}: ${maskAadhaar(farmer?.aadhaarNumber.orEmpty(), if (isHindi) "लंबित" else "Pending")}",
                style = MaterialTheme.typography.bodySmall
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${strings.membershipStatusLabel}:", style = MaterialTheme.typography.bodySmall)
                StatusPill(
                    text = (farmer?.membershipStatus ?: MembershipStatus.NON_MEMBER).labelFor(strings.language),
                    bgColor = ProcurementLightOrange,
                    fgColor = ProcurementOrange
                )
            }
        }
    }

    SectionCard(title = strings.enrollMembership) {
        if (!canDeduct) {
            Surface(
                color = ProcurementLightOrange,
                border = BorderStroke(1.dp, ProcurementOrange.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.Info, contentDescription = null, tint = ProcurementOrange)
                    Text(
                        text = if (isHindi) {
                            "उपज की राशि ${formatCurrencyWhole(feeInr)} से कम है। किसान को सदस्यता शुल्क नकद (Cash) देना होगा।"
                        } else {
                            "Produce value is less than ${formatCurrencyWhole(feeInr)}. The farmer must pay the membership fee in Cash."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = ProcurementOrange,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        // Option 1: Deduct from Produce (enabled only when produce >= fee)
        val deductSelected = draft.membershipPaymentMode == MembershipPaymentMode.DEDUCT_FROM_PRODUCE && canDeduct
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = canDeduct) { onSetSelection(true, MembershipPaymentMode.DEDUCT_FROM_PRODUCE) }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = deductSelected,
                enabled = canDeduct,
                onClick = { onSetSelection(true, MembershipPaymentMode.DEDUCT_FROM_PRODUCE) },
                modifier = Modifier.testTag("bill_membership_deduct")
            )
            Spacer(Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    if (isHindi) "उपज राशि से काटें ($sharesDescHi)" else "Deduct from Produce ($sharesDescEn)",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (canDeduct) TextPrimary else TextSecondary
                )
                if (!canDeduct) {
                    Text(
                        if (isHindi) "उपलब्ध नहीं — उपज राशि ${formatCurrencyWhole(feeInr)} से कम है"
                        else "Unavailable — produce value is below ${formatCurrencyWhole(feeInr)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = ProcurementOrange
                    )
                }
            }
        }

        // Option 2: Pay in Cash (always available)
        val cashSelected = draft.membershipPaymentMode == MembershipPaymentMode.CASH || !canDeduct
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable { onSetSelection(true, MembershipPaymentMode.CASH) }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = cashSelected,
                onClick = { onSetSelection(true, MembershipPaymentMode.CASH) },
                modifier = Modifier.testTag("bill_membership_cash")
            )
            Spacer(Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    if (isHindi) "नकद भुगतान / Cash ($sharesDescHi)" else "Pay in Cash ($sharesDescEn)",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    if (isHindi) "बिल से कोई कटौती नहीं होगी; अलग से नकद प्राप्त करें"
                    else "No bill deduction; collect ${formatCurrencyWhole(feeInr)} separately in cash",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Surface(
            color = SecondaryLightBlue,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Info, contentDescription = null, tint = SecondaryBlue)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (isHindi) {
                        "नकद या उपज कटौती दोनों स्थितियों में प्रिंटेड बिल में 'Member without registration' दिखेगा।"
                    } else {
                        "In both options (Cash or Deduct from Produce), the printed bill will show 'Member without registration'."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryBlue
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        Surface(
            color = BhoomgaadiLightGreen,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                InfoRow(strings.procurementAmount, formatCurrency(draft.procurementAmountInr), boldValue = true, monoValue = true)
                if (cashSelected) {
                    InfoRow(
                        if (isHindi) "सदस्यता शुल्क (नकद भुगतान)" else "Membership Fee (Paid in Cash)",
                        "${formatCurrencyWhole(feeInr)} (${if (isHindi) "बिल से नहीं कटेगा" else "Cash"})",
                        boldValue = true
                    )
                } else {
                    InfoRow(
                        if (isHindi) "घटाएँ: सदस्यता शेयर शुल्क" else "Less: Membership Share Fee",
                        "- ${formatCurrency(draft.appliedMembershipAmount)}",
                        boldValue = true,
                        monoValue = true
                    )
                }
                HorizontalDivider(color = BorderGray)
                InfoRow(
                    strings.totalPayable,
                    formatCurrency(draft.grandTotalAmount),
                    boldValue = true,
                    monoValue = true
                )
            }
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        FieldActionButton(
            text = strings.back,
            color = SlateTileBg,
            contentColor = TextPrimary,
            modifier = Modifier.weight(0.9f),
            onClick = onBack
        )
        FieldActionButton(
            text = strings.continueText,
            icon = Icons.Filled.ArrowForward,
            color = BhoomgaadiDarkGreen,
            enabled = !draft.hasInsufficientProduceForMembership,
            testTag = "bill_membership_continue_btn",
            modifier = Modifier.weight(1.3f),
            onClick = onContinue
        )
    }
}

@Composable
private fun BillSummaryStep(
    draft: com.example.domain.model.BillDraft,
    qualityManager: String,
    signatory: String,
    billNoPreview: String,
    isSubmitting: Boolean,
    onUpdateMeta: (String, String) -> Unit,
    onEditItems: () -> Unit,
    onConfirm: () -> Unit
) {
    val strings = LocalAppStrings.current
    val isHindi = strings.language == AppLanguage.HINDI
    val farmer = draft.selectedFarmer
    SectionCard(title = strings.farmerDetails) {
        KeyValueTable(
            rows = listOf(
                strings.billNumber to billNoPreview,
                strings.dateLabel to formatShortDate(draft.procurementDateMillis),
                strings.aadhaar12Digit to maskAadhaar(
                    farmer?.aadhaarNumber.orEmpty(),
                    if (isHindi) "आधार लंबित" else "Aadhaar Pending"
                ),
                strings.farmerNameLabel to farmer?.farmerName.orEmpty(),
                strings.fatherHusbandName to farmer?.fatherOrHusbandName.orEmpty(),
                strings.shgNameLabel to farmer?.shgName.orEmpty().ifBlank { "-" },
                "${strings.village} / ${strings.block}" to "${farmer?.village.orEmpty()}, ${farmer?.block.orEmpty()}",
                strings.membershipStatusLabel to if (draft.membershipEnrolled) {
                    if (draft.isMembershipCashMode) {
                        "Member without registration (Cash: ${formatCurrencyWhole(draft.membershipFeeInr)})"
                    } else {
                        "Member without registration (${formatCurrencyWhole(draft.appliedMembershipAmount)} deducted)"
                    }
                } else {
                    farmer?.membershipStatus?.labelFor(strings.language).orEmpty()
                },
                strings.locationLabel to draft.selectedLocation?.locationName.orEmpty(),
                strings.godownLabel to draft.selectedGodown?.godownName.orEmpty(),
                strings.permanentGodown to (if (isHindi) "(लॉजिस्टिक्स द्वारा भरा जाएगा)" else "(Filled by logistics)"),
                strings.qualityManager to qualityManager,
                strings.authorizedSignatory to signatory
            )
        )
    }

    SectionCard(title = "${strings.itemsInCurrentBill} (${draft.lines.size})") {
        draft.lines.forEachIndexed { idx, line ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("${idx + 1}. ${line.product.stockItemName}", fontWeight = FontWeight.SemiBold)
                    Text(
                        "${line.bagCount} ${if (isHindi) "बोरी" else "bags"} × ${formatQty(line.weightPerBagKg)} kg = ${formatQty(line.netQuantityKg)} kg • ${if (isHindi) "नमी" else "M"}:${line.moisturePercent}% @ ₹${formatQty(line.ratePerKg)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                Text(formatCurrency(line.lineAmount), fontWeight = FontWeight.Bold, fontFamily = JetBrainsMono)
            }
            if (idx < draft.lines.lastIndex) HorizontalDivider(color = BorderGray.copy(alpha = 0.5f))
        }

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = BhoomgaadiDarkGreen)
        Spacer(Modifier.height(8.dp))
        InfoRow(strings.totalBags, draft.totalBags.toString(), boldValue = true)
        InfoRow(strings.totalWeightKg, formatQty(draft.totalQuantityKg), boldValue = true, monoValue = true)
        InfoRow(strings.procurementAmount, formatCurrency(draft.procurementAmountInr), boldValue = true, monoValue = true)
        when {
            draft.isMembershipCashMode -> {
                InfoRow(
                    if (isHindi) "सदस्यता शुल्क (नकद भुगतान)" else "Membership Fee (Paid in Cash)",
                    "${formatCurrencyWhole(draft.membershipFeeInr)} (Cash)",
                    boldValue = true
                )
            }
            draft.appliedMembershipAmount > 0.0 -> {
                val dedLabel = if (draft.appliedMembershipAmount == 1100.0) {
                    "Less: ${strings.membershipFeeLabel} (110 × ₹10)"
                } else {
                    "Less: ${strings.membershipFeeLabel}"
                }
                InfoRow(dedLabel, "- ${formatCurrency(draft.appliedMembershipAmount)}", boldValue = true, monoValue = true)
            }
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
                Text(strings.totalPayable.uppercase(), fontWeight = FontWeight.ExtraBold, color = BhoomgaadiDarkGreen)
                Text(
                    formatCurrency(draft.grandTotalAmount),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = JetBrainsMono,
                    color = BhoomgaadiDarkGreen
                )
            }
        }
    }

    SectionCard(title = if (draft.isEditMode) strings.editReasonLabel else "${strings.cancellationNotes} (${strings.optional})") {
        if (draft.isEditMode) {
            OutlinedTextField(
                value = draft.editReason,
                onValueChange = { onUpdateMeta(draft.remarks, it) },
                label = { Text("${strings.editReasonLabel} *") },
                placeholder = { Text(if (isHindi) "जैसे, दोबारा तौल के बाद बोरी संख्या ठीक की गई" else "e.g., Corrected bag count after re-weighment") },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("bill_edit_reason_input")
            )
            Spacer(Modifier.height(10.dp))
        }
        OutlinedTextField(
            value = draft.remarks,
            onValueChange = { onUpdateMeta(it, draft.editReason) },
            label = { Text("${strings.cancellationNotes} (${strings.optional})") },
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        )
    }

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        FieldActionButton(
            text = strings.edit,
            color = SlateTileBg,
            contentColor = TextPrimary,
            modifier = Modifier.weight(0.9f),
            onClick = onEditItems
        )
        FieldActionButton(
            text = when {
                isSubmitting -> strings.saving
                draft.isEditMode -> strings.saveRevisedBill
                else -> strings.confirmBill
            },
            icon = Icons.Filled.CheckCircle,
            color = BhoomgaadiDarkGreen,
            enabled = !isSubmitting,
            testTag = "bill_confirm_generate_btn",
            modifier = Modifier.weight(1.5f),
            onClick = onConfirm
        )
    }
}

@Composable
private fun BillCreatedSuccessStep(
    saved: com.example.data.local.entities.BillWithItems,
    isRevision: Boolean,
    onBackToHome: () -> Unit
) {
    val h = saved.header
    val strings = LocalAppStrings.current

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(BhoomgaadiGreen),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
        }

        Text(
            text = if (isRevision) strings.saveRevisedBill else strings.billCreated,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = BhoomgaadiDarkGreen
        )

        KeyValueTable(
            rows = listOf(
                strings.billNumber to h.billNumber,
                strings.dateLabel to formatShortDate(h.billDateMillis),
                strings.farmerNameLabel to h.farmerNameSnapshot,
                strings.aadhaar12Digit to maskAadhaar(
                    h.farmerAadhaarSnapshot,
                    if (strings.language == AppLanguage.HINDI) "आधार लंबित" else "Aadhaar Pending"
                ),
                strings.totalWeightKg to formatQty(h.totalQuantityKg),
                strings.totalPayable to formatCurrency(h.totalAmountInr)
            )
        )

        Surface(
            color = SecondaryLightBlue,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.PictureAsPdf, contentDescription = null, tint = SecondaryBlue)
                Spacer(Modifier.width(8.dp))
                Text(
                    "${strings.offlinePdfSavedAt}: ${h.publicPdfDisplayPath.ifBlank { "${BillPdfGenerator.PUBLIC_FOLDER_DISPLAY}/${h.billNumber}.pdf" }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryBlue
                )
            }
        }

        FieldActionButton(
            text = strings.backToHome,
            icon = Icons.Filled.Home,
            color = BhoomgaadiDarkGreen,
            testTag = "bill_success_home_btn",
            modifier = Modifier.fillMaxWidth(),
            onClick = onBackToHome
        )
    }
}
