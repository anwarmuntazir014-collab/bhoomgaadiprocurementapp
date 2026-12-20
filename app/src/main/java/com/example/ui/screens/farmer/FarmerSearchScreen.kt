package com.example.ui.screens.farmer

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
    val allFarmers by viewModel.allFarmers.collectAsStateWithLifecycle()
    val strings = LocalAppStrings.current
    val language = strings.language
    val isHindi = language == AppLanguage.HINDI

    var searchText by rememberSaveable { mutableStateOf("") }
    var selectedBlock by rememberSaveable { mutableStateOf("") }
    var selectedVillage by rememberSaveable { mutableStateOf("") }
    var selectedMembershipName by rememberSaveable { mutableStateOf<String?>(null) }
    var showPendingAadhaarOnly by rememberSaveable { mutableStateOf(false) }

    var showBlockMenu by remember { mutableStateOf(false) }
    var showVillageMenu by remember { mutableStateOf(false) }
    var showBankDialog by remember { mutableStateOf(false) }
    var showDocsDialog by remember { mutableStateOf(false) }

    val selectedMembership = selectedMembershipName?.let { name ->
        MembershipStatus.entries.find { it.name == name }
    }

    val availableBlocks by remember(allFarmers) {
        derivedStateOf {
            allFarmers.map { it.block.trim() }.filter { it.isNotBlank() }.distinct().sorted()
        }
    }

    val availableVillages by remember(allFarmers, selectedBlock) {
        derivedStateOf {
            allFarmers
                .filter { selectedBlock.isBlank() || it.block.equals(selectedBlock, ignoreCase = true) }
                .map { it.village.trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .sorted()
        }
    }

    val pendingAadhaarCount by remember(allFarmers) {
        derivedStateOf { allFarmers.count { isPendingAadhaar(it.aadhaarNumber) } }
    }

    val queryDigits = remember(searchText) {
        val compact = searchText.replace(" ", "").replace("-", "")
        if (compact.isNotEmpty() && compact.all { it.isDigit() }) compact else ""
    }

    val filteredFarmers by remember(
        allFarmers,
        searchText,
        queryDigits,
        selectedBlock,
        selectedVillage,
        selectedMembership,
        showPendingAadhaarOnly
    ) {
        derivedStateOf {
            val q = searchText.trim().lowercase()
            allFarmers
                .filter { f ->
                    val matchBlock = selectedBlock.isBlank() || f.block.equals(selectedBlock, ignoreCase = true)
                    val matchVillage = selectedVillage.isBlank() || f.village.equals(selectedVillage, ignoreCase = true)
                    val matchMember = selectedMembership == null || f.membershipStatus == selectedMembership
                    val matchPending = !showPendingAadhaarOnly || isPendingAadhaar(f.aadhaarNumber)
                    val matchQuery = q.isBlank() ||
                        f.farmerName.lowercase().contains(q) ||
                        f.bmgdMemberCode.lowercase().contains(q) ||
                        f.fatherOrHusbandName.lowercase().contains(q) ||
                        (!isPendingAadhaar(f.aadhaarNumber) && (f.aadhaarNumber.contains(q) || (queryDigits.isNotEmpty() && f.aadhaarNumber.contains(queryDigits)))) ||
                        f.mobileNumber.contains(q) ||
                        (queryDigits.isNotEmpty() && f.mobileNumber.contains(queryDigits)) ||
                        f.village.lowercase().contains(q) ||
                        f.block.lowercase().contains(q)
                    matchBlock && matchVillage && matchMember && matchPending && matchQuery
                }
                .sortedBy { it.farmerName.lowercase() }
        }
    }

    val prefillAadhaarCandidate = if (queryDigits.length == 12) queryDigits else ""

    fun handleSearchAction() {
        when {
            queryDigits.length == 12 -> viewModel.lookupFarmerByAadhaar(queryDigits)
            filteredFarmers.size == 1 -> viewModel.selectFoundFarmer(filteredFarmers.first())
        }
    }

    val screenTitle = when (lookupState) {
        is AadhaarLookupState.Idle -> strings.farmerDirectory
        is AadhaarLookupState.NotFound -> strings.farmerNotFound
        is AadhaarLookupState.Found -> strings.farmerDetails
    }

    val screenSubtitle = when (lookupState) {
        is AadhaarLookupState.Idle -> "${filteredFarmers.size} / ${allFarmers.size}"
        else -> null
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
        subtitle = screenSubtitle,
        onBack = { handleBack() },
        floatingActionButton = {
            if (lookupState is AadhaarLookupState.Idle) {
                ExtendedFloatingActionButton(
                    onClick = { onAddFarmer(prefillAadhaarCandidate) },
                    icon = { Icon(Icons.Filled.PersonAdd, contentDescription = null) },
                    text = { Text(strings.addFarmer, fontWeight = FontWeight.SemiBold) },
                    containerColor = SecondaryBlue,
                    contentColor = Color.White,
                    modifier = Modifier.testTag("directory_fab_add_farmer")
                )
            }
        }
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
                            .widthIn(max = 620.dp)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = searchText,
                            onValueChange = { searchText = it },
                            placeholder = {
                                Text(
                                    strings.directorySearchPlaceholder,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                            trailingIcon = {
                                if (searchText.isNotEmpty()) {
                                    IconButton(onClick = { searchText = "" }) {
                                        Icon(Icons.Filled.Clear, contentDescription = strings.clear)
                                    }
                                }
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { handleSearchAction() }),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = CardWhite,
                                unfocusedContainerColor = CardWhite
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("directory_search_input")
                        )

                        // Filter Chips Row: Block, Village, Membership, Aadhaar Pending
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box {
                                FilterChip(
                                    selected = selectedBlock.isNotBlank(),
                                    onClick = { showBlockMenu = true },
                                    label = { Text(selectedBlock.ifBlank { strings.allBlocks }) },
                                    trailingIcon = {
                                        Icon(
                                            Icons.Filled.ArrowDropDown,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                                DropdownMenu(
                                    expanded = showBlockMenu,
                                    onDismissRequest = { showBlockMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(strings.allBlocks) },
                                        onClick = {
                                            selectedBlock = ""
                                            selectedVillage = ""
                                            showBlockMenu = false
                                        }
                                    )
                                    availableBlocks.forEach { blk ->
                                        DropdownMenuItem(
                                            text = { Text(blk) },
                                            onClick = {
                                                selectedBlock = blk
                                                selectedVillage = ""
                                                showBlockMenu = false
                                            }
                                        )
                                    }
                                }
                            }

                            Box {
                                FilterChip(
                                    selected = selectedVillage.isNotBlank(),
                                    onClick = { showVillageMenu = true },
                                    label = { Text(selectedVillage.ifBlank { strings.allVillages }) },
                                    trailingIcon = {
                                        Icon(
                                            Icons.Filled.ArrowDropDown,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                                DropdownMenu(
                                    expanded = showVillageMenu,
                                    onDismissRequest = { showVillageMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(strings.allVillages) },
                                        onClick = {
                                            selectedVillage = ""
                                            showVillageMenu = false
                                        }
                                    )
                                    availableVillages.forEach { vil ->
                                        DropdownMenuItem(
                                            text = { Text(vil) },
                                            onClick = {
                                                selectedVillage = vil
                                                showVillageMenu = false
                                            }
                                        )
                                    }
                                }
                            }

                            FilterChip(
                                selected = selectedMembership == null,
                                onClick = { selectedMembershipName = null },
                                label = { Text(strings.allMembers) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                            FilterChip(
                                selected = selectedMembership == MembershipStatus.MEMBER,
                                onClick = {
                                    selectedMembershipName =
                                        if (selectedMembership == MembershipStatus.MEMBER) null else MembershipStatus.MEMBER.name
                                },
                                label = { Text(MembershipStatus.MEMBER.labelFor(language)) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                            FilterChip(
                                selected = selectedMembership == MembershipStatus.NON_MEMBER,
                                onClick = {
                                    selectedMembershipName =
                                        if (selectedMembership == MembershipStatus.NON_MEMBER) null else MembershipStatus.NON_MEMBER.name
                                },
                                label = { Text(MembershipStatus.NON_MEMBER.labelFor(language)) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                            FilterChip(
                                selected = showPendingAadhaarOnly,
                                onClick = { showPendingAadhaarOnly = !showPendingAadhaarOnly },
                                label = {
                                    Text(
                                        if (isHindi) "आधार लंबित ($pendingAadhaarCount)"
                                        else "Aadhaar Pending ($pendingAadhaarCount)"
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ProcurementLightOrange,
                                    selectedLabelColor = ProcurementOrange
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("directory_pending_aadhaar_chip")
                            )
                        }

                        // Result summary & clear chip
                        val hasFilters = selectedBlock.isNotBlank() ||
                            selectedVillage.isNotBlank() ||
                            selectedMembership != null ||
                            showPendingAadhaarOnly ||
                            searchText.isNotBlank()

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${strings.showingCount} ${filteredFarmers.size} / ${allFarmers.size}",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary
                            )
                            AnimatedVisibility(visible = hasFilters) {
                                TextButton(
                                    onClick = {
                                        searchText = ""
                                        selectedBlock = ""
                                        selectedVillage = ""
                                        selectedMembershipName = null
                                        showPendingAadhaarOnly = false
                                    }
                                ) {
                                    Text(strings.clear, fontSize = 12.sp)
                                }
                            }
                        }

                        if (allFarmers.isEmpty()) {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = CardWhite),
                                border = BorderStroke(1.dp, BorderGray),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(28.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.Groups,
                                        contentDescription = null,
                                        tint = BhoomgaadiGreen,
                                        modifier = Modifier.size(48.dp)
                                    )
                                    Text(strings.noFarmersYet, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                    Text(
                                        strings.noFarmersHint,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    FieldActionButton(
                                        text = strings.addFarmer,
                                        icon = Icons.Filled.PersonAdd,
                                        color = BhoomgaadiDarkGreen,
                                        onClick = { onAddFarmer("") }
                                    )
                                }
                            }
                        } else if (filteredFarmers.isEmpty()) {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = CardWhite),
                                border = BorderStroke(1.dp, BorderGray),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.PersonOff,
                                        contentDescription = null,
                                        tint = if (prefillAadhaarCandidate.isNotEmpty()) DangerRed else TextSecondary,
                                        modifier = Modifier.size(40.dp)
                                    )
                                    Text(
                                        text = if (prefillAadhaarCandidate.isNotEmpty()) strings.farmerNotFound else strings.noMatchingFarmers,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 16.sp,
                                        textAlign = TextAlign.Center
                                    )
                                    if (prefillAadhaarCandidate.isNotEmpty()) {
                                        Surface(
                                            color = SurfaceSubtle,
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, BorderGray)
                                        ) {
                                            Text(
                                                text = formatAadhaarSpaced(prefillAadhaarCandidate),
                                                fontFamily = JetBrainsMono,
                                                fontSize = 17.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                            )
                                        }
                                    }
                                    FieldActionButton(
                                        text = strings.addFarmer,
                                        icon = Icons.Filled.PersonAdd,
                                        color = SecondaryBlue,
                                        testTag = "not_found_add_farmer_button",
                                        onClick = { onAddFarmer(prefillAadhaarCandidate) }
                                    )
                                }
                            }
                        } else {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(bottom = 88.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(filteredFarmers, key = { it.farmerUuid }) { farmer ->
                                    FarmerDirectoryCard(
                                        farmer = farmer,
                                        onClick = { viewModel.selectFoundFarmer(farmer) }
                                    )
                                }
                            }
                        }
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
                            Icon(
                                Icons.Filled.PersonOff,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(40.dp)
                            )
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
                            text = if (isHindi) "सूची पर वापस जाएं" else "Back to List",
                            icon = Icons.Filled.Search,
                            color = SlateTileBg,
                            contentColor = TextPrimary,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { viewModel.resetAadhaarLookup() }
                        )
                    }
                }

                is AadhaarLookupState.Found -> {
                    val f = current.farmer
                    val pendingAadhaar = isPendingAadhaar(f.aadhaarNumber)
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 560.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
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
                                        contentDescription = f.farmerName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(54.dp)
                                            .clip(CircleShape)
                                    )
                                } else {
                                    Icon(
                                        Icons.Filled.CheckCircle,
                                        contentDescription = null,
                                        tint = BhoomgaadiGreen,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(strings.farmerFound, fontWeight = FontWeight.Bold, color = BhoomgaadiDarkGreen)
                                    Text(
                                        "${if (isHindi) "आधार" else "Aadhaar"}: ${formatAadhaarSpaced(f.aadhaarNumber, if (isHindi) "लंबित" else "Pending")}",
                                        fontFamily = if (pendingAadhaar) MaterialTheme.typography.bodyMedium.fontFamily else JetBrainsMono,
                                        fontSize = 13.sp,
                                        fontWeight = if (pendingAadhaar) FontWeight.Bold else FontWeight.Normal,
                                        color = if (pendingAadhaar) ProcurementOrange else TextSecondary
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
                                            "इस किसान का आधार नंबर लंबित है। 12-अंकों का आधार जोड़ने के लिए नीचे 'आधार अपडेट करें' पर टैप करें।"
                                        } else {
                                            "Aadhaar number is pending for this farmer. Tap 'Update Aadhaar' below to add the 12-digit Aadhaar."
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
                                strings.farmerNameLabel to f.farmerName,
                                strings.fatherHusbandName to f.fatherOrHusbandName,
                                strings.mobileNumber to f.mobileNumber,
                                strings.block to f.block,
                                strings.cluster to f.cluster,
                                strings.village to f.village,
                                strings.shgNameLabel to f.shgName,
                                strings.memberCodeLabel to f.bmgdMemberCode,
                                strings.membershipStatusLabel to f.membershipStatus.labelFor(language)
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
                                text = if (pendingAadhaar) {
                                    if (isHindi) "आधार अपडेट करें" else "Update Aadhaar"
                                } else strings.updateDetails,
                                icon = Icons.Filled.Edit,
                                color = if (pendingAadhaar) ProcurementOrange else SecondaryBlue,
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
                                text = if (isHindi) "सूची पर जाएं" else "Back to List",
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
private fun FarmerDirectoryCard(
    farmer: FarmerEntity,
    onClick: () -> Unit
) {
    val strings = LocalAppStrings.current
    val language = strings.language
    val photoFile = remember(farmer.farmerPhotoPath) {
        if (farmer.farmerPhotoPath.isNotBlank()) File(farmer.farmerPhotoPath).takeIf { it.exists() } else null
    }
    val initials = remember(farmer.farmerName) {
        farmer.farmerName.trim().split(" ").filter { it.isNotBlank() }.take(2)
            .joinToString("") { it.first().uppercase() }.ifBlank { "F" }
    }

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = CardWhite),
        border = BorderStroke(1.dp, BorderGray),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("directory_farmer_card_${farmer.farmerUuid}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (photoFile != null) {
                AsyncImage(
                    model = photoFile,
                    contentDescription = farmer.farmerName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(BhoomgaadiLightGreen)
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(BhoomgaadiLightGreen),
                    contentAlignment = Alignment.Center
                ) {
                    Text(initials, fontWeight = FontWeight.Bold, color = BhoomgaadiDarkGreen, fontSize = 18.sp)
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = farmer.farmerName,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(6.dp))
                    StatusPill(
                        text = farmer.membershipStatus.labelFor(language),
                        bgColor = if (farmer.membershipStatus == MembershipStatus.MEMBER) BhoomgaadiLightGreen else SurfaceSubtle,
                        fgColor = if (farmer.membershipStatus == MembershipStatus.MEMBER) BhoomgaadiDarkGreen else TextSecondary
                    )
                }
                Text(
                    text = listOfNotNull(
                        farmer.village.takeIf { it.isNotBlank() },
                        farmer.block.takeIf { it.isNotBlank() }
                    ).joinToString(", "),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (farmer.bmgdMemberCode.isNotBlank()) {
                        Text(
                            text = farmer.bmgdMemberCode,
                            fontFamily = JetBrainsMono,
                            fontSize = 12.sp,
                            color = SecondaryBlue,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (isPendingAadhaar(farmer.aadhaarNumber)) {
                        StatusPill(
                            text = if (language == AppLanguage.HINDI) "आधार लंबित" else "Aadhaar Pending",
                            bgColor = ProcurementLightOrange,
                            fgColor = ProcurementOrange
                        )
                    } else {
                        Text(
                            text = maskAadhaar(farmer.aadhaarNumber),
                            fontFamily = JetBrainsMono,
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }
                }
                if (farmer.mobileNumber.isNotBlank()) {
                    Text(
                        text = "${strings.mobileNumber}: ${farmer.mobileNumber}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }
            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = TextSecondary)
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
