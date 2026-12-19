package com.example.ui.screens.farmer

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.data.local.entities.FarmerEntity
import com.example.domain.model.MembershipStatus
import com.example.ui.components.*
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.*
import java.io.File

@Composable
fun FarmerDirectoryScreen(
    viewModel: FarmerViewModel,
    onBack: () -> Unit,
    onAddFarmer: () -> Unit,
    onSelectFarmer: (FarmerEntity) -> Unit
) {
    val allFarmers by viewModel.allFarmers.collectAsStateWithLifecycle()
    val strings = LocalAppStrings.current
    val language = strings.language

    var searchText by remember { mutableStateOf("") }
    var selectedBlock by remember { mutableStateOf("") }
    var selectedVillage by remember { mutableStateOf("") }
    var selectedMembership by remember { mutableStateOf<MembershipStatus?>(null) }
    var showBlockMenu by remember { mutableStateOf(false) }
    var showVillageMenu by remember { mutableStateOf(false) }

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

    val filteredFarmers by remember(allFarmers, searchText, selectedBlock, selectedVillage, selectedMembership) {
        derivedStateOf {
            val q = searchText.trim().lowercase()
            allFarmers
                .filter { f ->
                    val matchBlock = selectedBlock.isBlank() || f.block.equals(selectedBlock, ignoreCase = true)
                    val matchVillage = selectedVillage.isBlank() || f.village.equals(selectedVillage, ignoreCase = true)
                    val matchMember = selectedMembership == null || f.membershipStatus == selectedMembership
                    val matchQuery = q.isBlank() ||
                        f.farmerName.lowercase().contains(q) ||
                        f.bmgdMemberCode.lowercase().contains(q) ||
                        f.aadhaarNumber.contains(q) ||
                        f.mobileNumber.contains(q) ||
                        f.village.lowercase().contains(q) ||
                        f.block.lowercase().contains(q)
                    matchBlock && matchVillage && matchMember && matchQuery
                }
                .sortedBy { it.farmerName.lowercase() }
        }
    }

    BhoomgaadiScaffold(
        title = strings.farmerDirectory,
        subtitle = "${filteredFarmers.size} / ${allFarmers.size}",
        onBack = onBack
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
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = searchText,
                    onValueChange = { searchText = it },
                    placeholder = { Text(strings.directorySearchPlaceholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchText.isNotEmpty()) {
                            IconButton(onClick = { searchText = "" }) {
                                Icon(Icons.Filled.Clear, contentDescription = strings.clear)
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("directory_search_input")
                )

                // Horizontal Filter Chips Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Block filter dropdown chip
                    Box {
                        FilterChip(
                            selected = selectedBlock.isNotBlank(),
                            onClick = { showBlockMenu = true },
                            label = { Text(selectedBlock.ifBlank { strings.allBlocks }) },
                            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                        DropdownMenu(expanded = showBlockMenu, onDismissRequest = { showBlockMenu = false }) {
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

                    // Village filter dropdown chip
                    Box {
                        FilterChip(
                            selected = selectedVillage.isNotBlank(),
                            onClick = { showVillageMenu = true },
                            label = { Text(selectedVillage.ifBlank { strings.allVillages }) },
                            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                        DropdownMenu(expanded = showVillageMenu, onDismissRequest = { showVillageMenu = false }) {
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
                        onClick = { selectedMembership = null },
                        label = { Text(strings.allMembers) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                    FilterChip(
                        selected = selectedMembership == MembershipStatus.MEMBER,
                        onClick = {
                            selectedMembership = if (selectedMembership == MembershipStatus.MEMBER) null else MembershipStatus.MEMBER
                        },
                        label = { Text(MembershipStatus.MEMBER.labelFor(language)) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                    FilterChip(
                        selected = selectedMembership == MembershipStatus.NON_MEMBER,
                        onClick = {
                            selectedMembership = if (selectedMembership == MembershipStatus.NON_MEMBER) null else MembershipStatus.NON_MEMBER
                        },
                        label = { Text(MembershipStatus.NON_MEMBER.labelFor(language)) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }

                // Result summary & clear chip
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
                    AnimatedVisibility(visible = selectedBlock.isNotBlank() || selectedVillage.isNotBlank() || selectedMembership != null || searchText.isNotBlank()) {
                        TextButton(
                            onClick = {
                                searchText = ""
                                selectedBlock = ""
                                selectedVillage = ""
                                selectedMembership = null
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
                                color = TextSecondary
                            )
                            Spacer(Modifier.height(6.dp))
                            FieldActionButton(
                                text = strings.addFarmer,
                                icon = Icons.Filled.PersonAdd,
                                color = BhoomgaadiDarkGreen,
                                onClick = onAddFarmer
                            )
                        }
                    }
                } else if (filteredFarmers.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(strings.noMatchingFarmers, color = TextSecondary)
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 16.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(filteredFarmers, key = { it.farmerUuid }) { farmer ->
                            FarmerDirectoryCard(
                                farmer = farmer,
                                onClick = { onSelectFarmer(farmer) }
                            )
                        }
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
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (farmer.bmgdMemberCode.isNotBlank()) {
                        Text(
                            text = farmer.bmgdMemberCode,
                            fontFamily = JetBrainsMono,
                            fontSize = 12.sp,
                            color = SecondaryBlue,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = maskAadhaar(farmer.aadhaarNumber),
                        fontFamily = JetBrainsMono,
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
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
