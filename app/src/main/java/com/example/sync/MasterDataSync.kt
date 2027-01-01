package com.example.sync

import com.example.data.local.AppPreferences
import com.example.data.local.BhoomgaadiDatabase
import com.example.data.local.entities.BankBranchEntity
import com.example.data.local.entities.BlockEntity
import com.example.data.local.entities.ClusterEntity
import com.example.data.local.entities.GodownEntity
import com.example.data.local.entities.LocationEntity
import com.example.data.local.entities.ProductEntity
import com.example.data.local.entities.VillageEntity
import com.example.domain.model.RecordStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

data class MasterSyncSummary(
    val itemsSynced: Int,
    val locationsSynced: Int,
    val godownsSynced: Int,
    val blocksSynced: Int,
    val clustersSynced: Int,
    val villagesSynced: Int,
    val bankBranchesSynced: Int,
    val itemsWarning: String = ""
) {
    val totalRecords: Int
        get() = itemsSynced + locationsSynced + godownsSynced + blocksSynced + clustersSynced + villagesSynced + bankBranchesSynced

    fun toDisplayString(isHindi: Boolean = false): String {
        val base = if (isHindi) {
            "$itemsSynced उपज • $locationsSynced स्थान • $godownsSynced गोदाम • $blocksSynced ब्लॉक • $clustersSynced क्लस्टर • $villagesSynced गाँव • $bankBranchesSynced बैंक"
        } else {
            "$itemsSynced items • $locationsSynced locations • $godownsSynced godowns • $blocksSynced blocks • $clustersSynced clusters • $villagesSynced villages • $bankBranchesSynced banks"
        }
        return if (itemsWarning.isNotBlank()) "$base ($itemsWarning)" else base
    }
}

/**
 * Syncs all app dropdown masters between the "Bhoomgaadi_Master_Data" Google Sheet and
 * local SQLite/Room tables using safe upserts so existing bill/farmer references are never broken.
 */
object MasterDataSync {

    suspend fun pullAndApply(
        db: BhoomgaadiDatabase,
        prefs: AppPreferences,
        driveService: DriveService = DriveService()
    ): Result<MasterSyncSummary> = withContext(Dispatchers.IO) {
        runCatching {
            if (!prefs.isDriveConfigured) {
                throw IllegalStateException("Google Sheet / Drive connection is not configured yet.")
            }
            val remote = driveService.pullMasterData(
                webhookUrl = prefs.driveWebhookUrl,
                secret = prefs.driveSyncSecret,
                rootFolderId = prefs.driveRootFolderId
            ).getOrThrow()

            val now = System.currentTimeMillis()
            val masterDao = db.masterDao()
            val geoDao = db.geoDao()

            // 1. Items & Rates
            val existingProducts = masterDao.getAllProductsOnce()
                .associateBy { it.stockItemName.trim().lowercase() }
                .toMutableMap()
            var itemsSynced = 0
            for (item in remote.items) {
                val key = item.name.trim().lowercase()
                if (key.isEmpty()) continue
                val cleanRate = item.ratePerKg.coerceAtLeast(0.0)
                val existing = existingProducts[key]
                val status = if (item.isActive) RecordStatus.ACTIVE else RecordStatus.INACTIVE
                val entity = if (existing != null) {
                    existing.copy(
                        stockItemName = item.name.trim(),
                        ratePerKg = cleanRate,
                        displayOrder = item.displayOrder,
                        status = status,
                        updatedAt = now
                    ).also { masterDao.updateProduct(it) }
                } else {
                    ProductEntity(
                        productId = "prod_${UUID.randomUUID().toString().take(8)}",
                        stockItemName = item.name.trim(),
                        ratePerKg = cleanRate,
                        procurementYear = prefs.procurementYear,
                        displayOrder = item.displayOrder,
                        status = status,
                        createdAt = now,
                        updatedAt = now
                    ).also { masterDao.upsertProduct(it) }
                }
                existingProducts[key] = entity
                itemsSynced++
            }

            // 2. Locations & Temporary Godowns
            val existingLocations = masterDao.getAllLocationsOnce()
                .associateBy { it.locationName.trim().lowercase() }
                .toMutableMap()
            val existingGodowns = masterDao.getAllGodownsOnce()
                .associateBy { "${it.locationId}|${it.godownName.trim().lowercase()}" }
                .toMutableMap()
            val seenLocations = mutableSetOf<String>()
            val seenGodowns = mutableSetOf<String>()

            for (row in remote.locationsGodowns) {
                val locName = row.locationName.trim()
                if (locName.isEmpty()) continue
                val locKey = locName.lowercase()
                val status = if (row.isActive) RecordStatus.ACTIVE else RecordStatus.INACTIVE
                val prevLoc = existingLocations[locKey]
                val locEntity = if (prevLoc != null) {
                    prevLoc.copy(
                        locationName = locName,
                        status = if (row.godownName.isBlank()) status else prevLoc.status,
                        updatedAt = now
                    ).also { masterDao.updateLocation(it) }
                } else {
                    LocationEntity(
                        locationId = "loc_${UUID.randomUUID().toString().take(8)}",
                        locationName = locName,
                        status = if (row.godownName.isBlank()) status else RecordStatus.ACTIVE,
                        createdAt = now,
                        updatedAt = now
                    ).also { masterDao.upsertLocation(it) }
                }
                existingLocations[locKey] = locEntity
                seenLocations.add(locKey)

                val godownName = row.godownName.trim()
                if (godownName.isNotEmpty()) {
                    val gdwKey = "${locEntity.locationId}|${godownName.lowercase()}"
                    val prevGdw = existingGodowns[gdwKey]
                    val gdwEntity = if (prevGdw != null) {
                        prevGdw.copy(
                            godownName = godownName,
                            status = status,
                            updatedAt = now
                        ).also { masterDao.updateGodown(it) }
                    } else {
                        GodownEntity(
                            godownId = "gdw_${UUID.randomUUID().toString().take(8)}",
                            locationId = locEntity.locationId,
                            godownName = godownName,
                            status = status,
                            createdAt = now,
                            updatedAt = now
                        ).also { masterDao.upsertGodown(it) }
                    }
                    existingGodowns[gdwKey] = gdwEntity
                    seenGodowns.add(gdwKey)
                }
            }

            // 3. Geography Hierarchy (Block -> Cluster -> Village)
            val blockCache = geoDao.getAllBlocksOnce()
                .associateBy { it.blockName.trim().lowercase() }
                .toMutableMap()
            val clusterCache = geoDao.getAllClustersOnce()
                .associateBy { "${it.blockId}|${it.clusterName.trim().lowercase()}" }
                .toMutableMap()
            val villageCache = geoDao.getAllVillagesOnce()
                .associateBy { "${it.clusterId}|${it.villageName.trim().lowercase()}" }
                .toMutableMap()
            val seenBlocks = mutableSetOf<String>()
            val seenClusters = mutableSetOf<String>()
            val seenVillages = mutableSetOf<String>()

            for (row in remote.geo) {
                val blockName = row.block.trim()
                if (blockName.isEmpty()) continue
                val blockKey = blockName.lowercase()
                val blockEntity = blockCache[blockKey] ?: BlockEntity(
                    blockId = "blk_${UUID.randomUUID().toString().take(8)}",
                    blockName = blockName,
                    createdAt = now
                ).also {
                    geoDao.insertBlock(it)
                    blockCache[blockKey] = geoDao.findBlockByName(blockName) ?: it
                }
                val resolvedBlock = blockCache[blockKey] ?: blockEntity
                seenBlocks.add(blockKey)

                val clusterName = row.cluster.trim().ifBlank { if (row.village.isNotBlank()) "-" else "" }
                if (clusterName.isNotEmpty()) {
                    val clsKey = "${resolvedBlock.blockId}|${clusterName.lowercase()}"
                    val clusterEntity = clusterCache[clsKey] ?: ClusterEntity(
                        clusterId = "cls_${UUID.randomUUID().toString().take(8)}",
                        blockId = resolvedBlock.blockId,
                        clusterName = clusterName,
                        createdAt = now
                    ).also {
                        geoDao.insertCluster(it)
                        clusterCache[clsKey] = geoDao.findClusterByName(resolvedBlock.blockId, clusterName) ?: it
                    }
                    val resolvedCluster = clusterCache[clsKey] ?: clusterEntity
                    seenClusters.add(clsKey)

                    val villageName = row.village.trim()
                    if (villageName.isNotEmpty()) {
                        val vilKey = "${resolvedCluster.clusterId}|${villageName.lowercase()}"
                        if (!villageCache.containsKey(vilKey)) {
                            val villageEntity = VillageEntity(
                                villageId = "vil_${UUID.randomUUID().toString().take(8)}",
                                clusterId = resolvedCluster.clusterId,
                                villageName = villageName,
                                createdAt = now
                            )
                            geoDao.insertVillage(villageEntity)
                            villageCache[vilKey] = geoDao.findVillageByName(resolvedCluster.clusterId, villageName) ?: villageEntity
                        }
                        seenVillages.add(vilKey)
                    }
                }
            }

            // 4. Bank / Branch / IFSC
            var banksSynced = 0
            for (bank in remote.bankBranches) {
                val cleanBank = bank.bankName.trim()
                val cleanBranch = bank.branchName.trim()
                val cleanIfsc = bank.ifscCode.trim().uppercase()
                if (cleanBank.isEmpty() || cleanBranch.isEmpty() || cleanIfsc.length != 11) continue
                val existing = masterDao.findBankBranchByIfsc(cleanIfsc)
                masterDao.upsertBankBranch(
                    BankBranchEntity(
                        branchId = existing?.branchId ?: "bnk_${UUID.randomUUID().toString().take(8)}",
                        bankName = cleanBank,
                        branchName = cleanBranch,
                        ifscCode = cleanIfsc,
                        createdAt = existing?.createdAt ?: now
                    )
                )
                banksSynced++
            }

            val itemsWarning = when {
                itemsSynced > 0 -> ""
                !remote.itemsTabFound -> "Items tab not found in Sheet"
                remote.itemsRawRows > 0 -> "Check Items tab headers/rates & update Apps Script"
                seenLocations.isNotEmpty() || seenBlocks.isNotEmpty() || banksSynced > 0 ->
                    "No items found in Items tab (check numeric RatePerKg & Apps Script version)"
                else -> ""
            }

            val summary = MasterSyncSummary(
                itemsSynced = itemsSynced,
                locationsSynced = seenLocations.size,
                godownsSynced = seenGodowns.size,
                blocksSynced = seenBlocks.size,
                clustersSynced = seenClusters.size,
                villagesSynced = seenVillages.size,
                bankBranchesSynced = banksSynced,
                itemsWarning = itemsWarning
            )
            prefs.lastMasterSyncTimestamp = now
            prefs.lastMasterSyncSummary = summary.toDisplayString(isHindi = false)
            summary
        }
    }

    suspend fun collectAndPush(
        db: BhoomgaadiDatabase,
        prefs: AppPreferences,
        driveService: DriveService = DriveService()
    ): Result<MasterSyncSummary> = withContext(Dispatchers.IO) {
        runCatching {
            if (!prefs.isDriveConfigured) {
                throw IllegalStateException("Google Sheet / Drive connection is not configured yet.")
            }
            val masterDao = db.masterDao()
            val geoDao = db.geoDao()

            val products = masterDao.getAllProductsOnce()
            val locations = masterDao.getAllLocationsOnce()
            val godowns = masterDao.getAllGodownsOnce()
            val blocks = geoDao.getAllBlocksOnce()
            val clusters = geoDao.getAllClustersOnce()
            val villages = geoDao.getAllVillagesOnce()
            val banks = masterDao.getAllBankBranchesOnce()

            val remoteItems = products.mapIndexed { idx, p ->
                RemoteMasterItem(
                    name = p.stockItemName,
                    ratePerKg = p.ratePerKg,
                    isActive = p.status == RecordStatus.ACTIVE,
                    displayOrder = if (p.displayOrder > 0) p.displayOrder else idx + 1
                )
            }

            val remoteLocGodowns = mutableListOf<RemoteLocationGodown>()
            for (loc in locations) {
                val locGdws = godowns.filter { it.locationId == loc.locationId }
                if (locGdws.isEmpty()) {
                    remoteLocGodowns.add(
                        RemoteLocationGodown(
                            locationName = loc.locationName,
                            godownName = "",
                            isActive = loc.status == RecordStatus.ACTIVE
                        )
                    )
                } else {
                    for (gdw in locGdws) {
                        remoteLocGodowns.add(
                            RemoteLocationGodown(
                                locationName = loc.locationName,
                                godownName = gdw.godownName,
                                isActive = gdw.status == RecordStatus.ACTIVE && loc.status == RecordStatus.ACTIVE
                            )
                        )
                    }
                }
            }

            val remoteGeo = mutableListOf<RemoteGeoRow>()
            for (blk in blocks) {
                val blkClusters = clusters.filter { it.blockId == blk.blockId }
                if (blkClusters.isEmpty()) {
                    remoteGeo.add(RemoteGeoRow(blk.blockName, "", ""))
                } else {
                    for (cls in blkClusters) {
                        val clsVillages = villages.filter { it.clusterId == cls.clusterId }
                        if (clsVillages.isEmpty()) {
                            remoteGeo.add(RemoteGeoRow(blk.blockName, cls.clusterName, ""))
                        } else {
                            for (vil in clsVillages) {
                                remoteGeo.add(RemoteGeoRow(blk.blockName, cls.clusterName, vil.villageName))
                            }
                        }
                    }
                }
            }

            val remoteBanks = banks.map {
                RemoteBankBranch(it.bankName, it.branchName, it.ifscCode.uppercase())
            }

            driveService.pushMasterData(
                webhookUrl = prefs.driveWebhookUrl,
                secret = prefs.driveSyncSecret,
                rootFolderId = prefs.driveRootFolderId,
                data = RemoteMasterData(
                    items = remoteItems,
                    locationsGodowns = remoteLocGodowns,
                    geo = remoteGeo,
                    bankBranches = remoteBanks
                )
            ).getOrThrow()

            val summary = MasterSyncSummary(
                itemsSynced = products.size,
                locationsSynced = locations.size,
                godownsSynced = godowns.size,
                blocksSynced = blocks.size,
                clustersSynced = clusters.size,
                villagesSynced = villages.size,
                bankBranchesSynced = banks.size
            )
            prefs.lastMasterSyncTimestamp = System.currentTimeMillis()
            prefs.lastMasterSyncSummary = "Uploaded: ${summary.toDisplayString(isHindi = false)}"
            summary
        }
    }
}
