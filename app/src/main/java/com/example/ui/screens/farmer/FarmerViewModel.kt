package com.example.ui.screens.farmer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.entities.BankBranchEntity
import com.example.data.local.entities.BlockEntity
import com.example.data.local.entities.ClusterEntity
import com.example.data.local.entities.FarmerEntity
import com.example.data.local.entities.VillageEntity
import com.example.data.repository.ProcurementRepository
import com.example.domain.model.BankAccountType
import com.example.domain.model.MembershipPaymentMode
import com.example.domain.model.MembershipStatus
import com.example.domain.model.RelativeRelationship
import com.example.domain.model.SyncStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.UUID

import com.example.domain.model.AppLanguage
import com.example.ui.components.isFarmerPrivacyQueryAllowed
import com.example.ui.components.isPendingAadhaar

enum class FarmerSearchMode(val label: String, val hindiLabel: String) {
    AADHAAR("Aadhaar No.", "आधार नंबर"),
    FARMER_CODE("Bhoomgaadi Code", "भूमगादी कोड"),
    FARMER_NAME("Farmer Name", "किसान का नाम");

    fun labelFor(language: AppLanguage): String =
        if (language == AppLanguage.HINDI) hindiLabel else label
}

enum class MembershipFilter(val label: String, val hindiLabel: String) {
    ALL("All", "सभी"),
    MEMBER("Member", "सदस्य"),
    NON_MEMBER("Non-Member", "गैर-सदस्य");

    fun labelFor(language: AppLanguage): String =
        if (language == AppLanguage.HINDI) hindiLabel else label
}

sealed interface AadhaarLookupState {
    data object Idle : AadhaarLookupState
    data class Found(val farmer: FarmerEntity) : AadhaarLookupState
    data class NotFound(val query: String, val mode: FarmerSearchMode = FarmerSearchMode.AADHAAR) : AadhaarLookupState
}

data class FarmerFormUiState(
    val farmerUuid: String = UUID.randomUUID().toString(),
    val isEditMode: Boolean = false,
    val step: Int = 0, // 0: Basic (Block->Cluster->Village), 1: Bank Details, 2: Document Photos, 3: Added Summary
    val aadhaarConsentGiven: Boolean? = null,
    val aadhaarNumber: String = "",
    val confirmAadhaarNumber: String = "",
    val hasExistingAadhaar: Boolean = false,
    val duplicateAadhaarFarmer: FarmerEntity? = null,
    val isCheckingAadhaar: Boolean = false,
    val farmerName: String = "",
    val fatherOrHusbandName: String = "",
    val mobileNumber: String = "",
    val selectedBlockId: String = "",
    val block: String = "",
    val selectedClusterId: String = "",
    val cluster: String = "",
    val village: String = "",
    val shgName: String = "",
    val membershipStatus: MembershipStatus = MembershipStatus.NON_MEMBER,
    val hasExistingMembership: Boolean = false,
    val wantsMembership: Boolean? = null,
    val membershipPaymentMode: MembershipPaymentMode? = null,
    val bmgdMemberCode: String = "",
    val bankAccountType: BankAccountType = BankAccountType.OWN,
    val relativeRelationship: RelativeRelationship? = null,
    val accountHolderName: String = "",
    val bankName: String = "",
    val fullAccountNumber: String = "",
    val confirmAccountNumber: String = "",
    val hasExistingBankAccount: Boolean = false,
    val ifsc: String = "",
    val branch: String = "",
    val farmerPhotoPath: String = "",
    val idDocPhotoPath: String = "",
    val bankPassbookPhotoPath: String = "",
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val savedFarmer: FarmerEntity? = null
)

class FarmerViewModel(private val repository: ProcurementRepository) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _aadhaarLookup = MutableStateFlow<AadhaarLookupState>(AadhaarLookupState.Idle)
    val aadhaarLookup: StateFlow<AadhaarLookupState> = _aadhaarLookup.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val farmers: StateFlow<List<FarmerEntity>> = _searchQuery
        .flatMapLatest { query -> repository.searchFarmers(query) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val privacyMatchedFarmers: StateFlow<List<FarmerEntity>> = _searchQuery
        .map { it.trim() }
        .distinctUntilChanged()
        .flatMapLatest { query ->
            if (!isFarmerPrivacyQueryAllowed(query)) {
                flowOf(emptyList())
            } else {
                repository.searchFarmersByAadhaarNameVillage(query)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allFarmers: StateFlow<List<FarmerEntity>> = repository.observeAllFarmers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _blockFilter = MutableStateFlow("")
    val blockFilter: StateFlow<String> = _blockFilter.asStateFlow()

    private val _clusterFilter = MutableStateFlow("")
    val clusterFilter: StateFlow<String> = _clusterFilter.asStateFlow()

    private val _villageFilter = MutableStateFlow("")
    val villageFilter: StateFlow<String> = _villageFilter.asStateFlow()

    private val _membershipFilter = MutableStateFlow(MembershipFilter.ALL)
    val membershipFilter: StateFlow<MembershipFilter> = _membershipFilter.asStateFlow()

    val filteredDirectoryFarmers: StateFlow<List<FarmerEntity>> = combine(
        allFarmers,
        _searchQuery,
        _blockFilter,
        _clusterFilter,
        _villageFilter,
        _membershipFilter
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val list = values[0] as List<FarmerEntity>
        val rawQ = (values[1] as String).trim()
        val blk = (values[2] as String).trim()
        val cls = (values[3] as String).trim()
        val vil = (values[4] as String).trim()
        val mem = values[5] as MembershipFilter

        val qLower = rawQ.lowercase()
        val qDigits = rawQ.replace(" ", "").replace("-", "").takeIf { it.isNotEmpty() && it.all(Char::isDigit) }

        list.filter { f ->
            val matchBlock = blk.isEmpty() || f.block.equals(blk, ignoreCase = true)
            val matchCluster = cls.isEmpty() || f.cluster.equals(cls, ignoreCase = true)
            val matchVillage = vil.isEmpty() || f.village.equals(vil, ignoreCase = true)
            val matchMembership = when (mem) {
                MembershipFilter.ALL -> true
                MembershipFilter.MEMBER -> f.membershipStatus == MembershipStatus.MEMBER
                MembershipFilter.NON_MEMBER -> f.membershipStatus == MembershipStatus.NON_MEMBER
            }
            val matchQuery = if (rawQ.isEmpty()) {
                true
            } else if (qDigits != null) {
                f.aadhaarNumber.filter(Char::isDigit).contains(qDigits) ||
                    f.mobileNumber.filter(Char::isDigit).contains(qDigits)
            } else {
                f.farmerName.lowercase().contains(qLower) ||
                    f.fatherOrHusbandName.lowercase().contains(qLower) ||
                    f.village.lowercase().contains(qLower) ||
                    f.bmgdMemberCode.lowercase().contains(qLower) ||
                    f.shgName.lowercase().contains(qLower)
            }
            matchBlock && matchCluster && matchVillage && matchMembership && matchQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val farmerCount: StateFlow<Int> = repository.observeFarmerCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private val _formState = MutableStateFlow(FarmerFormUiState())
    val formState: StateFlow<FarmerFormUiState> = _formState.asStateFlow()

    // Cascading Block -> Cluster -> Village flows
    val allBlocks: StateFlow<List<BlockEntity>> = repository.observeAllBlocks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val clustersForSelectedBlock: StateFlow<List<ClusterEntity>> = _formState
        .map { it.selectedBlockId }
        .distinctUntilChanged()
        .flatMapLatest { blockId ->
            if (blockId.isBlank()) flowOf(emptyList()) else repository.observeClustersForBlock(blockId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val villagesForSelectedCluster: StateFlow<List<VillageEntity>> = _formState
        .map { it.selectedClusterId }
        .distinctUntilChanged()
        .flatMapLatest { clusterId ->
            if (clusterId.isBlank()) flowOf(emptyList()) else repository.observeVillagesForCluster(clusterId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allBankBranches: StateFlow<List<BankBranchEntity>> = repository.observeAllBankBranches()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val membershipFeeInr: Double get() = repository.prefs.membershipFeeInr

    private var aadhaarCheckJob: Job? = null

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setBlockFilter(blockName: String) {
        _blockFilter.value = blockName
        _clusterFilter.value = ""
        _villageFilter.value = ""
    }

    fun setClusterFilter(clusterName: String) {
        _clusterFilter.value = clusterName
        _villageFilter.value = ""
    }

    fun setVillageFilter(villageName: String) {
        _villageFilter.value = villageName
    }

    fun setMembershipFilter(filter: MembershipFilter) {
        _membershipFilter.value = filter
    }

    fun clearDirectoryFilters() {
        _searchQuery.value = ""
        _blockFilter.value = ""
        _clusterFilter.value = ""
        _villageFilter.value = ""
        _membershipFilter.value = MembershipFilter.ALL
    }

    fun refreshFoundFarmer(farmerUuid: String) {
        if (farmerUuid.isBlank()) return
        viewModelScope.launch {
            repository.getFarmerByUuid(farmerUuid)?.let { fresh ->
                _aadhaarLookup.value = AadhaarLookupState.Found(fresh)
            }
        }
    }

    fun saveVerificationDocuments(
        farmerUuid: String,
        farmerPhotoPath: String,
        idDocPhotoPath: String,
        bankPassbookPhotoPath: String,
        actorName: String,
        onResult: (Result<FarmerEntity>) -> Unit
    ) {
        viewModelScope.launch {
            val res = repository.updateFarmerDocuments(
                farmerUuid = farmerUuid,
                farmerPhotoPath = farmerPhotoPath,
                idDocPhotoPath = idDocPhotoPath,
                bankPassbookPhotoPath = bankPassbookPhotoPath,
                actorName = actorName
            )
            res.onSuccess { updated ->
                _aadhaarLookup.value = AadhaarLookupState.Found(updated)
            }
            onResult(res)
        }
    }

    fun lookupFarmerByAadhaar(rawAadhaar: String) {
        val digits = rawAadhaar.filter { it.isDigit() }
        if (digits.length != 12) return
        viewModelScope.launch {
            val found = repository.getFarmerByAadhaar(digits)
            _aadhaarLookup.value = if (found != null) {
                AadhaarLookupState.Found(found)
            } else {
                AadhaarLookupState.NotFound(digits, FarmerSearchMode.AADHAAR)
            }
        }
    }

    fun lookupFarmerByCode(rawCode: String) {
        val cleanCode = rawCode.trim()
        if (cleanCode.isBlank()) return
        viewModelScope.launch {
            val found = repository.getFarmerByMemberCode(cleanCode)
            _aadhaarLookup.value = if (found != null) {
                AadhaarLookupState.Found(found)
            } else {
                AadhaarLookupState.NotFound(cleanCode, FarmerSearchMode.FARMER_CODE)
            }
        }
    }

    fun selectFoundFarmer(farmer: FarmerEntity) {
        _aadhaarLookup.value = AadhaarLookupState.Found(farmer)
    }

    fun resetAadhaarLookup() {
        _aadhaarLookup.value = AadhaarLookupState.Idle
    }

    fun startNewFarmer(prefillAadhaar: String = "") {
        aadhaarCheckJob?.cancel()
        val cleanPrefill = prefillAadhaar.filter { it.isDigit() }.take(12)
        _formState.value = FarmerFormUiState(
            farmerUuid = UUID.randomUUID().toString(),
            isEditMode = false,
            step = 0,
            aadhaarConsentGiven = null,
            aadhaarNumber = cleanPrefill,
            confirmAadhaarNumber = ""
        )
        if (cleanPrefill.length == 12) {
            checkAadhaarDuplicateAsync(cleanPrefill, _formState.value.farmerUuid)
        }
    }

    fun loadFarmerForEdit(farmerUuid: String) {
        aadhaarCheckJob?.cancel()
        viewModelScope.launch {
            val f = repository.getFarmerByUuid(farmerUuid) ?: return@launch
            val matchingBlock = allBlocks.value.find { it.blockName.equals(f.block, ignoreCase = true) }
            val hasValidAadhaar = !isPendingAadhaar(f.aadhaarNumber)
            val savedPaymentMode = MembershipPaymentMode.entries.find { it.name == f.membershipPaymentMode }
            val alreadyMember = f.membershipStatus == MembershipStatus.MEMBER
            val initialWantsMembership: Boolean? = when {
                alreadyMember -> true
                savedPaymentMode == MembershipPaymentMode.DEDUCT_FROM_PRODUCE -> true
                else -> false
            }
            _formState.value = FarmerFormUiState(
                farmerUuid = f.farmerUuid,
                isEditMode = true,
                step = 0,
                aadhaarConsentGiven = if (hasValidAadhaar) true else if (f.aadhaarConsentGiven) true else null,
                aadhaarNumber = if (hasValidAadhaar) f.aadhaarNumber else "",
                confirmAadhaarNumber = if (hasValidAadhaar) f.aadhaarNumber else "",
                hasExistingAadhaar = hasValidAadhaar,
                duplicateAadhaarFarmer = null,
                isCheckingAadhaar = false,
                farmerName = f.farmerName,
                fatherOrHusbandName = f.fatherOrHusbandName,
                mobileNumber = f.mobileNumber,
                selectedBlockId = matchingBlock?.blockId.orEmpty(),
                block = f.block,
                selectedClusterId = "",
                cluster = f.cluster,
                village = f.village,
                shgName = f.shgName,
                membershipStatus = f.membershipStatus,
                hasExistingMembership = alreadyMember,
                wantsMembership = initialWantsMembership,
                membershipPaymentMode = savedPaymentMode,
                bmgdMemberCode = f.bmgdMemberCode,
                bankAccountType = f.bankAccountType,
                relativeRelationship = f.relativeRelationship,
                accountHolderName = f.accountHolderName,
                bankName = f.bankName,
                fullAccountNumber = f.fullAccountNumber,
                confirmAccountNumber = f.fullAccountNumber,
                hasExistingBankAccount = f.fullAccountNumber.isNotBlank(),
                ifsc = f.ifsc,
                branch = f.branch,
                farmerPhotoPath = f.farmerPhotoPath,
                idDocPhotoPath = f.idDocPhotoPath,
                bankPassbookPhotoPath = f.bankPassbookPhotoPath
            )
            // Resolve matching clusterId once blockId is known
            if (matchingBlock != null && f.cluster.isNotBlank()) {
                val clsList = repository.observeClustersForBlock(matchingBlock.blockId).first()
                val matchingCluster = clsList.find { it.clusterName.equals(f.cluster, ignoreCase = true) }
                if (matchingCluster != null) {
                    _formState.update { it.copy(selectedClusterId = matchingCluster.clusterId) }
                }
            }
        }
    }

    fun onSelectBlock(block: BlockEntity) {
        _formState.update {
            it.copy(
                selectedBlockId = block.blockId,
                block = block.blockName,
                selectedClusterId = "",
                cluster = "",
                village = "",
                errorMessage = null
            )
        }
    }

    fun onSelectCluster(cluster: ClusterEntity) {
        _formState.update {
            it.copy(
                selectedClusterId = cluster.clusterId,
                cluster = cluster.clusterName,
                village = "",
                errorMessage = null
            )
        }
    }

    fun onSelectVillage(village: VillageEntity) {
        _formState.update {
            it.copy(
                village = village.villageName,
                errorMessage = null
            )
        }
    }

    fun addCustomVillageForCurrentCluster(villageName: String) {
        val clusterId = _formState.value.selectedClusterId
        if (clusterId.isBlank() || villageName.isBlank()) return
        viewModelScope.launch {
            val v = repository.addVillage(clusterId, villageName)
            _formState.update { it.copy(village = v.villageName, errorMessage = null) }
        }
    }

    fun updateForm(transform: (FarmerFormUiState) -> FarmerFormUiState) {
        _formState.update { transform(it).copy(errorMessage = null) }
    }

    fun setAadhaarConsent(consent: Boolean) {
        if (!consent) aadhaarCheckJob?.cancel()
        _formState.update {
            it.copy(
                aadhaarConsentGiven = consent,
                duplicateAadhaarFarmer = if (!consent) null else it.duplicateAadhaarFarmer,
                isCheckingAadhaar = if (!consent) false else it.isCheckingAadhaar,
                errorMessage = null
            )
        }
    }

    fun onAadhaarChanged(raw: String) {
        val digits = raw.filter { it.isDigit() }.take(12)
        val selfUuid = _formState.value.farmerUuid
        _formState.update {
            it.copy(
                aadhaarNumber = digits,
                duplicateAadhaarFarmer = null,
                isCheckingAadhaar = digits.length == 12,
                errorMessage = null
            )
        }
        aadhaarCheckJob?.cancel()
        if (digits.length == 12) {
            checkAadhaarDuplicateAsync(digits, selfUuid)
        }
    }

    private fun checkAadhaarDuplicateAsync(digits: String, selfUuid: String) {
        aadhaarCheckJob = viewModelScope.launch {
            val found = repository.getFarmerByAadhaar(digits)
            val duplicate = found?.takeIf { it.farmerUuid != selfUuid }
            _formState.update { current ->
                if (current.aadhaarNumber == digits) {
                    current.copy(duplicateAadhaarFarmer = duplicate, isCheckingAadhaar = false)
                } else {
                    current
                }
            }
        }
    }

    fun addBankBranchQuick(
        bankName: String,
        branchName: String,
        ifscCode: String,
        onResult: (Result<BankBranchEntity>) -> Unit = {}
    ) {
        viewModelScope.launch {
            val result = repository.addBankBranch(bankName, branchName, ifscCode)
            result.onSuccess { saved ->
                _formState.update {
                    it.copy(
                        bankName = saved.bankName,
                        branch = saved.branchName,
                        ifsc = saved.ifscCode,
                        errorMessage = null
                    )
                }
            }
            onResult(result)
        }
    }

    fun beginReplaceAadhaar() {
        aadhaarCheckJob?.cancel()
        _formState.update {
            it.copy(
                aadhaarConsentGiven = null,
                aadhaarNumber = "",
                confirmAadhaarNumber = "",
                hasExistingAadhaar = false,
                duplicateAadhaarFarmer = null,
                isCheckingAadhaar = false,
                errorMessage = null
            )
        }
    }

    fun beginReplaceBankAccount() {
        _formState.update {
            it.copy(
                fullAccountNumber = "",
                confirmAccountNumber = "",
                hasExistingBankAccount = false,
                errorMessage = null
            )
        }
    }

    fun goToStep(nextStep: Int) {
        val s = _formState.value
        if (nextStep > s.step) {
            if (s.step == 0) {
                val err = validateBasicStep(s)
                if (err != null) {
                    _formState.update { it.copy(errorMessage = err) }
                    return
                }
            }
            if (s.step == 1) {
                val err = validateBankStep(s)
                if (err != null) {
                    _formState.update { it.copy(errorMessage = err) }
                    return
                }
            }
        }
        _formState.update { it.copy(step = nextStep.coerceIn(0, 3), errorMessage = null) }
    }

    private fun validateBasicStep(s: FarmerFormUiState): String? {
        val digitsAadhaar = s.aadhaarNumber.filter { it.isDigit() }
        val confirmDigits = s.confirmAadhaarNumber.filter { it.isDigit() }
        val mobileDigits = s.mobileNumber.filter { it.isDigit() }
        return when {
            !s.hasExistingAadhaar && s.aadhaarConsentGiven != true ->
                "Farmer consent to share Aadhaar number is required before entering Aadhaar."
            digitsAadhaar.length != 12 -> "Aadhaar number is mandatory (enter 12 digits)."
            !s.hasExistingAadhaar && confirmDigits != digitsAadhaar ->
                "Aadhaar Number and Confirm Aadhaar Number do not match."
            s.duplicateAadhaarFarmer != null ->
                "This Aadhaar number is already registered in Master List (${s.duplicateAadhaarFarmer.farmerName})."
            s.farmerName.isBlank() -> "Farmer full name is required."
            s.fatherOrHusbandName.trim().isBlank() -> "Father / Husband name is mandatory."
            mobileDigits.isNotEmpty() && mobileDigits.length < 10 ->
                "Mobile number must be 10 digits (currently ${mobileDigits.length} digits)."
            s.block.isBlank() -> "Please select a Block first."
            s.cluster.isBlank() -> "Please select a Cluster for ${s.block}."
            s.village.isBlank() -> "Please select a Village for ${s.cluster}."
            !s.hasExistingMembership && s.wantsMembership == null ->
                "Please answer whether the farmer wants to become a Bhoomgaadi member."
            !s.hasExistingMembership && s.wantsMembership == true && s.membershipPaymentMode == null ->
                "Please select how the farmer wants to pay the membership fee (Cash or Deduct from Produce)."
            else -> null
        }
    }

    private fun validateBankStep(s: FarmerFormUiState): String? {
        if (s.bankAccountType == BankAccountType.NONE) return null
        return when {
            s.bankAccountType == BankAccountType.RELATIVE && s.relativeRelationship == null ->
                "Select relationship for relative's bank account."
            s.bankName.isBlank() -> "Please select Bank Name from dropdown."
            s.branch.isBlank() -> "Please select Branch Name from dropdown."
            s.fullAccountNumber.isBlank() -> "Enter bank account number or select 'No Bank Account'."
            s.fullAccountNumber != s.confirmAccountNumber -> "Account Number and Confirm Account Number do not match."
            s.ifsc.trim().length != 11 -> "Please select a valid 11-character IFSC code."
            else -> null
        }
    }

    fun saveFarmer(actorName: String) {
        val s = _formState.value
        val err = validateBasicStep(s) ?: validateBankStep(s)
        if (err != null) {
            _formState.update { it.copy(errorMessage = err) }
            return
        }

        viewModelScope.launch {
            _formState.update { it.copy(isSaving = true, errorMessage = null) }
            val digitsAadhaar = s.aadhaarNumber.filter { it.isDigit() }
            val duplicate = repository.getFarmerByAadhaar(digitsAadhaar)
            if (duplicate != null && duplicate.farmerUuid != s.farmerUuid) {
                _formState.update {
                    it.copy(
                        isSaving = false,
                        step = 0,
                        duplicateAadhaarFarmer = duplicate,
                        errorMessage = "This Aadhaar number is already registered in Master List (${duplicate.farmerName})."
                    )
                }
                return@launch
            }

            val resolvedMembershipStatus = when {
                s.hasExistingMembership -> MembershipStatus.MEMBER
                s.wantsMembership == true && s.membershipPaymentMode == MembershipPaymentMode.CASH -> MembershipStatus.MEMBER
                else -> MembershipStatus.NON_MEMBER
            }
            val resolvedPaymentMode = when {
                s.hasExistingMembership -> s.membershipPaymentMode?.name.orEmpty()
                s.wantsMembership == true -> s.membershipPaymentMode?.name.orEmpty()
                else -> ""
            }

            val now = System.currentTimeMillis()
            val entity = FarmerEntity(
                farmerUuid = s.farmerUuid,
                aadhaarNumber = digitsAadhaar,
                farmerName = s.farmerName.trim(),
                fatherOrHusbandName = s.fatherOrHusbandName.trim(),
                mobileNumber = s.mobileNumber.filter { it.isDigit() }.take(10),
                village = s.village.trim(),
                block = s.block.trim(),
                cluster = s.cluster.trim(),
                shgName = s.shgName.trim(),
                membershipStatus = resolvedMembershipStatus,
                bmgdMemberCode = if (resolvedMembershipStatus == MembershipStatus.MEMBER) s.bmgdMemberCode.trim() else "",
                bankAccountType = s.bankAccountType,
                relativeRelationship = if (s.bankAccountType == BankAccountType.RELATIVE) s.relativeRelationship else null,
                accountHolderName = if (s.bankAccountType == BankAccountType.OWN && s.accountHolderName.isBlank()) {
                    s.farmerName.trim()
                } else if (s.bankAccountType == BankAccountType.NONE) "" else s.accountHolderName.trim(),
                bankName = if (s.bankAccountType == BankAccountType.NONE) "" else s.bankName.trim(),
                fullAccountNumber = if (s.bankAccountType == BankAccountType.NONE) "" else s.fullAccountNumber.trim(),
                ifsc = if (s.bankAccountType == BankAccountType.NONE) "" else s.ifsc.trim().uppercase(),
                branch = if (s.bankAccountType == BankAccountType.NONE) "" else s.branch.trim(),
                farmerPhotoPath = s.farmerPhotoPath,
                idDocPhotoPath = s.idDocPhotoPath,
                bankPassbookPhotoPath = s.bankPassbookPhotoPath,
                createdAt = now,
                updatedAt = now,
                deviceId = repository.prefs.deviceCode,
                syncStatus = SyncStatus.PENDING,
                membershipPaymentMode = resolvedPaymentMode,
                aadhaarConsentGiven = true
            )
            val result = repository.saveFarmer(entity, isUpdate = s.isEditMode, actorName = actorName)
            result.fold(
                onSuccess = { saved ->
                    _aadhaarLookup.value = AadhaarLookupState.Found(saved)
                    _formState.update { it.copy(isSaving = false, savedFarmer = saved, step = 3) }
                },
                onFailure = { ex ->
                    _formState.update {
                        it.copy(
                            isSaving = false,
                            errorMessage = ex.message ?: "Unable to save farmer record."
                        )
                    }
                }
            )
        }
    }

    fun clearSavedFarmer() {
        _formState.update { it.copy(savedFarmer = null) }
    }

    class Factory(private val repository: ProcurementRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = FarmerViewModel(repository) as T
    }
}
