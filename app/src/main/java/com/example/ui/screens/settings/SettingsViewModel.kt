package com.example.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.entities.*
import com.example.data.repository.ProcurementRepository
import com.example.domain.model.RecordStatus
import com.example.sync.MasterSyncSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

class SettingsViewModel(private val repository: ProcurementRepository) : ViewModel() {

    val products: StateFlow<List<ProductEntity>> = repository.observeAllProducts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val locations: StateFlow<List<LocationEntity>> = repository.observeAllLocations()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val godowns: StateFlow<List<GodownEntity>> = repository.observeAllGodowns()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val blocks: StateFlow<List<BlockEntity>> = repository.observeAllBlocks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val clusters: StateFlow<List<ClusterEntity>> = repository.observeAllClusters()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val villages: StateFlow<List<VillageEntity>> = repository.observeAllVillages()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val bankBranches: StateFlow<List<BankBranchEntity>> = repository.observeAllBankBranches()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _isSyncingMasters = MutableStateFlow(false)
    val isSyncingMasters: StateFlow<Boolean> = _isSyncingMasters.asStateFlow()

    private val _lastMasterSyncTs = MutableStateFlow(repository.prefs.lastMasterSyncTimestamp)
    val lastMasterSyncTs: StateFlow<Long> = _lastMasterSyncTs.asStateFlow()

    private val _lastMasterSyncSummary = MutableStateFlow(repository.prefs.lastMasterSyncSummary)
    val lastMasterSyncSummary: StateFlow<String> = _lastMasterSyncSummary.asStateFlow()

    val prefs get() = repository.prefs

    fun refreshMasterSyncMeta() {
        _lastMasterSyncTs.value = prefs.lastMasterSyncTimestamp
        _lastMasterSyncSummary.value = prefs.lastMasterSyncSummary
    }

    fun syncMastersFromSheet(
        actorName: String,
        onResult: (Result<MasterSyncSummary>) -> Unit
    ) {
        if (_isSyncingMasters.value) return
        viewModelScope.launch {
            _isSyncingMasters.value = true
            val res = repository.syncMastersFromSheet(actorName)
            _isSyncingMasters.value = false
            refreshMasterSyncMeta()
            onResult(res)
        }
    }

    fun pushMastersToSheet(
        actor: UserEntity,
        onResult: (Result<MasterSyncSummary>) -> Unit
    ) {
        if (_isSyncingMasters.value) return
        viewModelScope.launch {
            _isSyncingMasters.value = true
            val res = repository.pushMastersToSheet(actor)
            _isSyncingMasters.value = false
            refreshMasterSyncMeta()
            onResult(res)
        }
    }

    fun saveCenterSettings(
        deviceCode: String,
        procurementYear: Int,
        billSeriesStart: Int,
        billSeriesEnd: Int,
        authorizedSignatory: String,
        qualityManager: String,
        membershipFeeInr: Double,
        driveWebhookUrl: String,
        driveSyncSecret: String,
        driveFolderId: String,
        autoQueueDrive: Boolean,
        periodicSyncEnabled: Boolean = prefs.periodicDriveSyncEnabled,
        onSequenceAligned: () -> Unit = {}
    ) {
        val cleanDevice = deviceCode.trim().uppercase().ifBlank { "DNT-KTK" }
        val cleanStart = billSeriesStart.coerceAtLeast(1)
        val cleanEnd = billSeriesEnd.coerceAtLeast(0)
        val numberingChanged = prefs.deviceCode != cleanDevice ||
            prefs.procurementYear != procurementYear ||
            prefs.billSeriesStart != cleanStart ||
            prefs.billSeriesEnd != cleanEnd

        prefs.deviceCode = cleanDevice
        prefs.procurementYear = procurementYear
        prefs.billSeriesStart = cleanStart
        prefs.billSeriesEnd = cleanEnd
        prefs.authorizedSignatory = authorizedSignatory
        prefs.qualityManager = qualityManager
        prefs.membershipFeeInr = membershipFeeInr
        prefs.driveWebhookUrl = driveWebhookUrl
        prefs.driveSyncSecret = driveSyncSecret
        prefs.driveRootFolderId = driveFolderId
        prefs.autoQueueDriveUpload = autoQueueDrive
        prefs.periodicDriveSyncEnabled = periodicSyncEnabled

        if (numberingChanged) {
            viewModelScope.launch {
                repository.syncBillSequenceToRange(procurementYear, cleanDevice, cleanStart, cleanEnd)
                onSequenceAligned()
            }
        } else {
            onSequenceAligned()
        }
    }

    fun addOrUpdateProduct(
        existingId: String? = null,
        name: String,
        ratePerKg: Double,
        status: RecordStatus = RecordStatus.ACTIVE
    ) {
        if (name.isBlank() || ratePerKg <= 0.0) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val nextOrder = (products.value.maxOfOrNull { it.displayOrder } ?: 0) + 1
            repository.upsertProduct(
                ProductEntity(
                    productId = existingId ?: "prod_${UUID.randomUUID().toString().take(8)}",
                    stockItemName = name.trim(),
                    ratePerKg = ratePerKg,
                    procurementYear = prefs.procurementYear,
                    displayOrder = existingId?.let { id ->
                        products.value.find { it.productId == id }?.displayOrder
                    } ?: nextOrder,
                    status = status,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
    }

    fun toggleProductStatus(product: ProductEntity) {
        viewModelScope.launch {
            val next = if (product.status == RecordStatus.ACTIVE) RecordStatus.INACTIVE else RecordStatus.ACTIVE
            repository.upsertProduct(product.copy(status = next, updatedAt = System.currentTimeMillis()))
        }
    }

    fun deleteProduct(productId: String) {
        viewModelScope.launch { repository.deleteProduct(productId) }
    }

    fun addLocation(locationName: String) {
        if (locationName.isBlank()) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            repository.upsertLocation(
                LocationEntity(
                    locationId = "loc_${UUID.randomUUID().toString().take(8)}",
                    locationName = locationName.trim(),
                    status = RecordStatus.ACTIVE,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
    }

    fun addGodown(locationId: String, godownName: String) {
        if (locationId.isBlank() || godownName.isBlank()) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            repository.upsertGodown(
                GodownEntity(
                    godownId = "gdw_${UUID.randomUUID().toString().take(8)}",
                    locationId = locationId,
                    godownName = godownName.trim(),
                    status = RecordStatus.ACTIVE,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
    }

    fun addBlock(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch { repository.addBlock(name) }
    }

    fun addCluster(blockId: String, name: String) {
        if (blockId.isBlank() || name.isBlank()) return
        viewModelScope.launch { repository.addCluster(blockId, name) }
    }

    fun addVillage(clusterId: String, name: String) {
        if (clusterId.isBlank() || name.isBlank()) return
        viewModelScope.launch { repository.addVillage(clusterId, name) }
    }

    fun deleteLocation(locationId: String) {
        viewModelScope.launch { repository.deleteLocation(locationId) }
    }

    fun deleteGodown(godownId: String) {
        viewModelScope.launch { repository.deleteGodown(godownId) }
    }

    fun deleteBlock(blockId: String) {
        viewModelScope.launch { repository.deleteBlock(blockId) }
    }

    fun deleteCluster(clusterId: String) {
        viewModelScope.launch { repository.deleteCluster(clusterId) }
    }

    fun deleteVillage(villageId: String) {
        viewModelScope.launch { repository.deleteVillage(villageId) }
    }

    fun addBankBranch(
        bankName: String,
        branchName: String,
        ifscCode: String,
        onResult: (Result<BankBranchEntity>) -> Unit = {}
    ) {
        viewModelScope.launch {
            onResult(repository.addBankBranch(bankName, branchName, ifscCode))
        }
    }

    fun deleteBankBranch(branchId: String) {
        viewModelScope.launch { repository.deleteBankBranch(branchId) }
    }

    class Factory(private val repository: ProcurementRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(repository) as T
    }
}
