package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.data.local.AppPreferences
import com.example.data.local.BhoomgaadiDatabase
import com.example.data.local.PinSecurity
import com.example.data.local.entities.*
import com.example.domain.model.*
import com.example.export.ExcelFarmerImporter
import com.example.export.FarmerImportSummary
import com.example.pdf.BillPdfGenerator
import com.example.sync.DriveService
import com.example.sync.DriveUploadWorker
import com.example.sync.MasterDataSync
import com.example.sync.MasterSyncSummary
import com.example.sync.PeriodicDriveSyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class ProcurementRepository(
    private val context: Context,
    private val dbProvider: () -> BhoomgaadiDatabase,
    val prefs: AppPreferences
) {
    private val db: BhoomgaadiDatabase get() = dbProvider()
    private val excelImporter = ExcelFarmerImporter(context, dbProvider)

    // ==================== AUTH & USERS (Mobile + Password | Google Sheet + Offline Panel) ====================
    fun observeAllUsers(): Flow<List<UserEntity>> = db.userDao().observeAllUsers()
    fun observeActiveUsers(): Flow<List<UserEntity>> = db.userDao().observeActiveUsers()

    suspend fun hasAnyUsers(): Boolean = withContext(Dispatchers.IO) {
        db.userDao().countAllUsers() > 0
    }

    suspend fun hasAnyAdmin(): Boolean = withContext(Dispatchers.IO) {
        db.userDao().countActiveByRole(UserRole.ADMIN) > 0
    }

    fun getLoginLockoutRemainingSeconds(): Int {
        val remainMs = prefs.loginLockoutUntilMillis - System.currentTimeMillis()
        return if (remainMs > 0L) ((remainMs + 999L) / 1000L).toInt() else 0
    }

    fun saveCenterConnection(webhookUrl: String, secret: String, rootFolderId: String): Result<Unit> = runCatching {
        if (webhookUrl.isNotBlank()) {
            DriveService().validateWebhookUrl(webhookUrl)
        }
        prefs.driveWebhookUrl = webhookUrl.trim()
        prefs.driveSyncSecret = secret.trim()
        prefs.driveRootFolderId = rootFolderId.trim()
        if (prefs.isDriveConfigured && prefs.periodicDriveSyncEnabled) {
            PeriodicDriveSyncWorker.schedule(context)
        }
    }

    suspend fun testCenterConnection(webhookUrl: String, secret: String, rootFolderId: String): Result<String> =
        withContext(Dispatchers.IO) {
            DriveService().testConnection(webhookUrl, secret, rootFolderId)
        }

    /**
     * Authenticates an authorized officer or Admin using 10-digit Mobile Number + Password (min 6 chars).
     * Strategy:
     * 1) Respects 5-attempt cooldown timer (30s) to deter casual guessing.
     * 2) When Google Sheet Web App is configured, verifies against the Sheet first so newly added
     *    officers work on any phone and remotely blocked officers (Active = NO) are denied immediately.
     * 3) Falls back cleanly to the local salted PBKDF2 hash cache when offline.
     * 4) For existing v2 devices upgrading cleanly, also supports matching a legacy username with PIN/password.
     */
    suspend fun authenticateUser(mobileOrUsername: String, password: String): Result<UserEntity> =
        withContext(Dispatchers.IO) {
            runCatching {
                val lockSec = getLoginLockoutRemainingSeconds()
                if (lockSec > 0) {
                    throw IllegalStateException("Too many wrong attempts. Please wait ${lockSec}s and try again.")
                }

                val rawId = mobileOrUsername.trim()
                val digits = rawId.filter { it.isDigit() }
                val isMobile = digits.length == 10
                if (rawId.isBlank() || password.length < 4) {
                    throw IllegalArgumentException("Enter valid 10-digit mobile number and password (min 6 characters).")
                }

                val driveService = DriveService()
                val canQuerySheet = isMobile && prefs.isDriveConfigured

                // Step A: Try Google Sheet verification first when connected
                if (canQuerySheet) {
                    if (password.length >= 6) {
                        val remoteRes = driveService.authenticateWithSheet(
                            webhookUrl = prefs.driveWebhookUrl,
                            secret = prefs.driveSyncSecret,
                            mobileNumber = digits,
                            password = password
                        )
                        if (remoteRes.isSuccess) {
                            val remoteUser = remoteRes.getOrThrow()
                            val existing = db.userDao().getUserByMobile(digits)
                                ?: db.userDao().getUserByUsername("u_$digits")
                            val salt = PinSecurity.generateSaltHex()
                            val hash = PinSecurity.hashPin(password, salt)
                            val now = System.currentTimeMillis()
                            val saved = if (existing != null) {
                                val updated = existing.copy(
                                    displayName = remoteUser.name.ifBlank { existing.displayName },
                                    role = remoteUser.role,
                                    pinSalt = salt,
                                    pinHash = hash,
                                    isActive = remoteUser.isActive,
                                    mobileNumber = digits,
                                    authSource = "SHEET",
                                    updatedAt = now
                                )
                                db.userDao().updateUser(updated)
                                updated
                            } else {
                                val inserted = UserEntity(
                                    userUuid = UUID.randomUUID().toString(),
                                    username = "u_$digits",
                                    displayName = remoteUser.name.ifBlank { digits },
                                    role = remoteUser.role,
                                    pinSalt = salt,
                                    pinHash = hash,
                                    isActive = remoteUser.isActive,
                                    createdAt = now,
                                    updatedAt = now,
                                    mobileNumber = digits,
                                    authSource = "SHEET"
                                )
                                db.userDao().insertUser(inserted)
                                inserted
                            }
                            clearLoginFailures()
                            prefs.operatorName = saved.displayName.ifBlank { saved.mobileNumber }
                            return@runCatching saved
                        } else {
                            val msg = remoteRes.exceptionOrNull()?.message.orEmpty()
                            // Explicit rejection from Sheet (wrong password, deactivated, or not listed)
                            val isExplicitRejection = msg.contains("Invalid", ignoreCase = true) ||
                                msg.contains("deactivated", ignoreCase = true) ||
                                msg.contains("not in the Authorized", ignoreCase = true)
                            if (isExplicitRejection) {
                                // If local user exists with matching Sheet deactivation, deactivate locally too
                                if (msg.contains("deactivated", ignoreCase = true)) {
                                    db.userDao().getUserByMobile(digits)?.let { local ->
                                        db.userDao().updateUser(local.copy(isActive = false, updatedAt = System.currentTimeMillis()))
                                    }
                                    throw IllegalStateException(msg)
                                }
                                // Fall through to local check only if user is a LOCAL offline-created user
                                val localCheck = db.userDao().getUserByMobile(digits)
                                if (localCheck == null || localCheck.authSource == "SHEET") {
                                    recordLoginFailure()
                                    throw IllegalArgumentException(msg.ifBlank { "Invalid mobile number or password." })
                                }
                            }
                            // Otherwise likely offline / transient network issue -> fall back to local cache below
                        }
                    }
                }

                // Step B: Local offline authentication (cached Sheet users + Admin offline users + legacy v2 accounts)
                val localUser = (if (isMobile) db.userDao().getUserByMobile(digits) else null)
                    ?: db.userDao().getUserByUsername(rawId)
                if (localUser == null) {
                    recordLoginFailure()
                    if (isMobile && !prefs.isDriveConfigured && db.userDao().countAllUsers() == 0) {
                        throw IllegalStateException("Center Drive URL is not linked yet. Tap 'Center Connection Setup' below first.")
                    }
                    throw IllegalArgumentException("Invalid mobile number or password.")
                }
                if (!localUser.isActive) {
                    throw IllegalStateException("This user account has been disabled by Admin.")
                }
                if (!PinSecurity.verifyPin(password, localUser.pinSalt, localUser.pinHash)) {
                    recordLoginFailure()
                    throw IllegalArgumentException("Invalid mobile number or password.")
                }

                // Transparently upgrade legacy SHA-256 hash to PBKDF2WithHmacSHA256
                val finalUser = if (PinSecurity.isLegacyHash(localUser.pinHash)) {
                    val newSalt = PinSecurity.generateSaltHex()
                    val newHash = PinSecurity.hashPin(password, newSalt)
                    val upgraded = localUser.copy(
                        pinSalt = newSalt,
                        pinHash = newHash,
                        updatedAt = System.currentTimeMillis()
                    )
                    db.userDao().updateUser(upgraded)
                    upgraded
                } else {
                    localUser
                }

                clearLoginFailures()
                prefs.operatorName = finalUser.displayName.ifBlank { finalUser.username }
                finalUser
            }
        }

    private fun recordLoginFailure() {
        val next = prefs.failedLoginAttempts + 1
        if (next >= 5) {
            prefs.failedLoginAttempts = 0
            prefs.loginLockoutUntilMillis = System.currentTimeMillis() + 30_000L
        } else {
            prefs.failedLoginAttempts = next
        }
    }

    private fun clearLoginFailures() {
        prefs.failedLoginAttempts = 0
        prefs.loginLockoutUntilMillis = 0L
    }

    suspend fun refreshSheetUsersStatus(): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            if (!prefs.isDriveConfigured) {
                throw IllegalStateException("Drive / Google Sheet connection is not configured.")
            }
            val sheetUsers = db.userDao().getSheetUsersOnce()
            if (sheetUsers.isEmpty()) return@runCatching 0
            val map = DriveService().checkUsersStatus(
                webhookUrl = prefs.driveWebhookUrl,
                secret = prefs.driveSyncSecret,
                mobileNumbers = sheetUsers.map { it.mobileNumber }
            ).getOrThrow()
            var updatedCount = 0
            val now = System.currentTimeMillis()
            for (local in sheetUsers) {
                val remote = map[local.mobileNumber] ?: continue
                if (remote.isActive != local.isActive || remote.role != local.role || remote.name != local.displayName) {
                    db.userDao().updateUser(
                        local.copy(
                            isActive = remote.isActive,
                            role = remote.role,
                            displayName = remote.name.ifBlank { local.displayName },
                            updatedAt = now
                        )
                    )
                    updatedCount++
                }
            }
            updatedCount
        }
    }

    suspend fun isCurrentUserStillActive(userUuid: String): Boolean = withContext(Dispatchers.IO) {
        db.userDao().getUserByUuid(userUuid)?.isActive == true
    }

    suspend fun adminCreateUser(
        actor: UserEntity,
        mobileNumber: String,
        displayName: String,
        role: UserRole,
        password: String,
        syncToSheet: Boolean = false
    ): Result<UserEntity> = withContext(Dispatchers.IO) {
        runCatching {
            require(actor.role == UserRole.ADMIN) { "Only Admin can create user accounts." }
            val cleanMobile = mobileNumber.filter { it.isDigit() }
            require(cleanMobile.length == 10) { "Enter a valid 10-digit mobile number." }
            require(displayName.trim().length >= 2) { "Enter full name." }
            require(password.length >= 6) { "Password must be at least 6 characters." }
            if (db.userDao().getUserByMobile(cleanMobile) != null) {
                throw IllegalStateException("Mobile number '$cleanMobile' already exists.")
            }

            var syncedSource = "LOCAL"
            if (syncToSheet && prefs.isDriveConfigured) {
                val sheetRes = DriveService().upsertUserInSheet(
                    webhookUrl = prefs.driveWebhookUrl,
                    secret = prefs.driveSyncSecret,
                    mobileNumber = cleanMobile,
                    name = displayName.trim(),
                    role = role,
                    password = password,
                    isActive = true
                )
                if (sheetRes.isSuccess) syncedSource = "SHEET"
            }

            val salt = PinSecurity.generateSaltHex()
            val hash = PinSecurity.hashPin(password, salt)
            val now = System.currentTimeMillis()
            val entity = UserEntity(
                userUuid = UUID.randomUUID().toString(),
                username = "u_$cleanMobile",
                displayName = displayName.trim(),
                role = role,
                pinSalt = salt,
                pinHash = hash,
                isActive = true,
                createdAt = now,
                updatedAt = now,
                mobileNumber = cleanMobile,
                authSource = syncedSource
            )
            db.userDao().insertUser(entity)
            logAudit(
                actionType = AuditActionType.USER_MANAGED,
                entityType = "User",
                entityId = entity.userUuid,
                summary = "Account created: ${entity.displayName} ($cleanMobile, ${role.label})",
                actorOverride = actor.displayName
            )
            entity
        }
    }

    suspend fun adminResetUserPassword(
        actor: UserEntity,
        targetUserUuid: String,
        newMobileNumber: String?,
        newPassword: String,
        syncToSheet: Boolean = false
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(actor.role == UserRole.ADMIN) { "Only Admin can reset passwords." }
            require(newPassword.length >= 6) { "Password must be at least 6 characters." }
            val user = db.userDao().getUserByUuid(targetUserUuid)
                ?: throw IllegalStateException("User not found.")
            val cleanMobile = newMobileNumber?.filter { it.isDigit() }?.takeIf { it.length == 10 }
                ?: user.mobileNumber
            if (cleanMobile.length == 10) {
                val other = db.userDao().getUserByMobile(cleanMobile)
                if (other != null && other.userUuid != user.userUuid) {
                    throw IllegalStateException("Mobile number '$cleanMobile' is already assigned to another user.")
                }
            }
            val salt = PinSecurity.generateSaltHex()
            val hash = PinSecurity.hashPin(newPassword, salt)
            var nextSource = user.authSource
            if (syncToSheet && cleanMobile.length == 10 && prefs.isDriveConfigured) {
                val res = DriveService().upsertUserInSheet(
                    webhookUrl = prefs.driveWebhookUrl,
                    secret = prefs.driveSyncSecret,
                    mobileNumber = cleanMobile,
                    name = user.displayName,
                    role = user.role,
                    password = newPassword,
                    isActive = user.isActive
                )
                if (res.isSuccess) nextSource = "SHEET"
            }
            db.userDao().updateUser(
                user.copy(
                    mobileNumber = cleanMobile,
                    pinSalt = salt,
                    pinHash = hash,
                    authSource = nextSource,
                    updatedAt = System.currentTimeMillis()
                )
            )
            logAudit(
                actionType = AuditActionType.USER_MANAGED,
                entityType = "User",
                entityId = user.userUuid,
                summary = "Password reset for ${user.displayName} (${cleanMobile.ifBlank { user.username }})",
                actorOverride = actor.displayName
            )
        }
    }

    suspend fun adminToggleUserActive(actor: UserEntity, targetUserUuid: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(actor.role == UserRole.ADMIN) { "Only Admin can manage users." }
                val user = db.userDao().getUserByUuid(targetUserUuid)
                    ?: throw IllegalStateException("User not found.")
                if (user.userUuid == actor.userUuid) {
                    throw IllegalStateException("You cannot disable your own active Admin account.")
                }
                val nextActive = !user.isActive
                if (user.mobileNumber.length == 10 && prefs.isDriveConfigured) {
                    DriveService().upsertUserInSheet(
                        webhookUrl = prefs.driveWebhookUrl,
                        secret = prefs.driveSyncSecret,
                        mobileNumber = user.mobileNumber,
                        name = user.displayName,
                        role = user.role,
                        password = null,
                        isActive = nextActive
                    )
                }
                db.userDao().updateUser(user.copy(isActive = nextActive, updatedAt = System.currentTimeMillis()))
                logAudit(
                    actionType = AuditActionType.USER_MANAGED,
                    entityType = "User",
                    entityId = user.userUuid,
                    summary = "${user.displayName} marked ${if (nextActive) "Active" else "Disabled"}",
                    actorOverride = actor.displayName
                )
            }
        }

    // ==================== GEOGRAPHY CASCADE (Block -> Cluster -> Village) ====================
    fun observeAllBlocks(): Flow<List<BlockEntity>> = db.geoDao().observeAllBlocks()
    fun observeClustersForBlock(blockId: String): Flow<List<ClusterEntity>> = db.geoDao().observeClustersForBlock(blockId)
    fun observeVillagesForCluster(clusterId: String): Flow<List<VillageEntity>> = db.geoDao().observeVillagesForCluster(clusterId)
    fun observeAllClusters(): Flow<List<ClusterEntity>> = db.geoDao().observeAllClusters()
    fun observeAllVillages(): Flow<List<VillageEntity>> = db.geoDao().observeAllVillages()

    suspend fun addBlock(blockName: String): BlockEntity = withContext(Dispatchers.IO) {
        val clean = blockName.trim()
        val existing = db.geoDao().findBlockByName(clean)
        if (existing != null) return@withContext existing
        val block = BlockEntity("blk_${UUID.randomUUID().toString().take(8)}", clean, System.currentTimeMillis())
        db.geoDao().insertBlock(block)
        block
    }

    suspend fun addCluster(blockId: String, clusterName: String): ClusterEntity = withContext(Dispatchers.IO) {
        val clean = clusterName.trim()
        val existing = db.geoDao().findClusterByName(blockId, clean)
        if (existing != null) return@withContext existing
        val cluster = ClusterEntity("cls_${UUID.randomUUID().toString().take(8)}", blockId, clean, System.currentTimeMillis())
        db.geoDao().insertCluster(cluster)
        cluster
    }

    suspend fun addVillage(clusterId: String, villageName: String): VillageEntity = withContext(Dispatchers.IO) {
        val clean = villageName.trim()
        val existing = db.geoDao().findVillageByName(clusterId, clean)
        if (existing != null) return@withContext existing
        val village = VillageEntity("vil_${UUID.randomUUID().toString().take(8)}", clusterId, clean, System.currentTimeMillis())
        db.geoDao().insertVillage(village)
        village
    }

    suspend fun deleteBlock(blockId: String) = withContext(Dispatchers.IO) {
        db.geoDao().deleteBlock(blockId)
    }

    suspend fun deleteCluster(clusterId: String) = withContext(Dispatchers.IO) {
        db.geoDao().deleteCluster(clusterId)
    }

    suspend fun deleteVillage(villageId: String) = withContext(Dispatchers.IO) {
        db.geoDao().deleteVillage(villageId)
    }

    // ==================== EXCEL MASTER DATA IMPORT ====================
    suspend fun importFarmersFromExcel(actor: UserEntity, uri: Uri): Result<FarmerImportSummary> =
        withContext(Dispatchers.IO) {
            if (actor.role != UserRole.ADMIN) {
                return@withContext Result.failure(SecurityException("Only Admin can import Master Data from Excel."))
            }
            val result = excelImporter.importFromUri(uri, prefs.deviceCode)
            result.onSuccess { summary ->
                logAudit(
                    actionType = AuditActionType.FARMERS_IMPORTED,
                    entityType = "FarmerMaster",
                    entityId = "excel_import",
                    summary = "Excel import: ${summary.addedCount} added, ${summary.updatedCount} updated, ${summary.pendingAadhaarCount} Aadhaar pending, ${summary.blocksAdded} blocks, ${summary.clustersAdded} clusters, ${summary.villagesAdded} villages",
                    actorOverride = actor.displayName
                )
            }
            result
        }

    // ==================== FARMERS ====================
    fun observeAllFarmers(): Flow<List<FarmerEntity>> = db.farmerDao().observeAllFarmers()
    fun searchFarmers(query: String): Flow<List<FarmerEntity>> =
        if (query.isBlank()) db.farmerDao().observeAllFarmers() else db.farmerDao().searchFarmers(query.trim())

    fun searchFarmersByAadhaarNameVillage(query: String): Flow<List<FarmerEntity>> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return flowOf(emptyList())
        val compact = trimmed.replace(" ", "").replace("-", "")
        val isDigitsOnly = compact.isNotEmpty() && compact.all { it.isDigit() }
        val textQuery = if (isDigitsOnly) "\u0000" else trimmed
        val digitQuery = if (isDigitsOnly) compact else ""
        return db.farmerDao().searchFarmersByAadhaarNameVillage(textQuery, digitQuery)
    }


    fun observeFarmerCount(): Flow<Int> = db.farmerDao().observeFarmerCount()
    suspend fun getFarmerByUuid(uuid: String): FarmerEntity? = db.farmerDao().getFarmerByUuid(uuid)
    suspend fun getFarmerByAadhaar(aadhaar: String): FarmerEntity? {
        val digits = aadhaar.filter { it.isDigit() }
        if (digits.length != 12) return null
        return db.farmerDao().getFarmerByAadhaar(digits)
    }
    suspend fun getFarmerByMemberCode(code: String): FarmerEntity? =
        db.farmerDao().getFarmerByMemberCode(code.trim())

    suspend fun saveFarmer(farmer: FarmerEntity, isUpdate: Boolean, actorName: String = prefs.operatorName): Result<FarmerEntity> =
        withContext(Dispatchers.IO) {
            runCatching {
                val rawTrimmed = farmer.aadhaarNumber.trim()
                val isPlaceholder = rawTrimmed.isBlank() || rawTrimmed.startsWith("PENDING-", ignoreCase = true)
                val cleanedAadhaar = if (isPlaceholder) {
                    if (isUpdate) {
                        val existingRecord = db.farmerDao().getFarmerByUuid(farmer.farmerUuid)
                        existingRecord?.aadhaarNumber?.takeIf {
                            it.startsWith("PENDING-", ignoreCase = true) || it.filter { c -> c.isDigit() }.length != 12
                        } ?: "PENDING-${java.util.UUID.randomUUID().toString().replace("-", "").take(8).uppercase()}"
                    } else {
                        "PENDING-${java.util.UUID.randomUUID().toString().replace("-", "").take(8).uppercase()}"
                    }
                } else {
                    val digits = rawTrimmed.filter { it.isDigit() }
                    if (digits.length != 12) {
                        throw IllegalArgumentException("Aadhaar number must be exactly 12 digits (or leave blank if pending).")
                    }
                    val existingByAadhaar = db.farmerDao().getFarmerByAadhaar(digits)
                    if (existingByAadhaar != null && existingByAadhaar.farmerUuid != farmer.farmerUuid) {
                        throw IllegalStateException("A farmer with Aadhaar $digits is already registered (${existingByAadhaar.farmerName}).")
                    }
                    digits
                }

                // Ensure selected Block -> Cluster -> Village exists in Geo tables
                if (farmer.block.isNotBlank()) {
                    val blk = addBlock(farmer.block)
                    val clsName = farmer.cluster.ifBlank { "-" }
                    val cls = addCluster(blk.blockId, clsName)
                    if (farmer.village.isNotBlank()) {
                        addVillage(cls.clusterId, farmer.village)
                    }
                }

                val now = System.currentTimeMillis()
                val normalized = farmer.copy(
                    aadhaarNumber = cleanedAadhaar,
                    ifsc = farmer.ifsc.trim().uppercase(),
                    updatedAt = now,
                    deviceId = prefs.deviceCode
                )

                if (isUpdate) {
                    val previous = db.farmerDao().getFarmerByUuid(farmer.farmerUuid)
                    db.farmerDao().updateFarmer(normalized)
                    val bankChanged = previous != null && (
                        previous.fullAccountNumber != normalized.fullAccountNumber ||
                            previous.ifsc != normalized.ifsc ||
                            previous.bankAccountType != normalized.bankAccountType
                        )
                    logAudit(
                        actionType = if (bankChanged) AuditActionType.BANK_DETAILS_UPDATED else AuditActionType.FARMER_UPDATED,
                        entityType = "Farmer",
                        entityId = normalized.farmerUuid,
                        summary = "${normalized.farmerName} (${normalized.village}, ${normalized.block}) updated",
                        actorOverride = actorName
                    )
                } else {
                    db.farmerDao().insertFarmer(normalized.copy(createdAt = now))
                    logAudit(
                        actionType = AuditActionType.FARMER_ADDED,
                        entityType = "Farmer",
                        entityId = normalized.farmerUuid,
                        summary = "${normalized.farmerName} registered from ${normalized.village}, ${normalized.block}",
                        actorOverride = actorName
                    )
                }
                normalized
            }
        }

    suspend fun updateFarmerDocuments(
        farmerUuid: String,
        farmerPhotoPath: String,
        idDocPhotoPath: String,
        bankPassbookPhotoPath: String,
        actorName: String = prefs.operatorName
    ): Result<FarmerEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val existing = db.farmerDao().getFarmerByUuid(farmerUuid)
                ?: throw IllegalStateException("Farmer record not found.")
            val updated = existing.copy(
                farmerPhotoPath = farmerPhotoPath,
                idDocPhotoPath = idDocPhotoPath,
                bankPassbookPhotoPath = bankPassbookPhotoPath,
                updatedAt = System.currentTimeMillis(),
                syncStatus = SyncStatus.PENDING
            )
            db.farmerDao().updateFarmer(updated)
            logAudit(
                actionType = AuditActionType.FARMER_UPDATED,
                entityType = "Farmer",
                entityId = updated.farmerUuid,
                summary = "Verification documents updated for ${updated.farmerName}",
                actorOverride = actorName
            )
            updated
        }
    }

    // ==================== MASTER DATA ====================
    fun observeAllProducts(): Flow<List<ProductEntity>> = db.masterDao().observeAllProducts()
    fun observeActiveProducts(): Flow<List<ProductEntity>> = db.masterDao().observeProductsByStatus(RecordStatus.ACTIVE)
    fun observeAllLocations(): Flow<List<LocationEntity>> = db.masterDao().observeAllLocations()
    fun observeActiveLocations(): Flow<List<LocationEntity>> = db.masterDao().observeActiveLocations(RecordStatus.ACTIVE)
    fun observeAllGodowns(): Flow<List<GodownEntity>> = db.masterDao().observeAllGodowns()
    fun observeActiveGodownsForLocation(locationId: String): Flow<List<GodownEntity>> =
        db.masterDao().observeActiveGodownsForLocation(locationId, RecordStatus.ACTIVE)

    suspend fun upsertProduct(product: ProductEntity) = withContext(Dispatchers.IO) {
        db.masterDao().upsertProduct(product)
    }

    suspend fun upsertLocation(location: LocationEntity) = withContext(Dispatchers.IO) {
        db.masterDao().upsertLocation(location)
    }

    suspend fun upsertGodown(godown: GodownEntity) = withContext(Dispatchers.IO) {
        db.masterDao().upsertGodown(godown)
    }

    suspend fun deleteProduct(productId: String) = withContext(Dispatchers.IO) {
        db.masterDao().deleteProduct(productId)
    }

    suspend fun deleteLocation(locationId: String) = withContext(Dispatchers.IO) {
        db.masterDao().deleteLocation(locationId)
    }

    suspend fun deleteGodown(godownId: String) = withContext(Dispatchers.IO) {
        db.masterDao().deleteGodown(godownId)
    }

    fun observeAllBankBranches(): Flow<List<BankBranchEntity>> = db.masterDao().observeAllBankBranches()

    suspend fun addBankBranch(
        bankName: String,
        branchName: String,
        ifscCode: String
    ): Result<BankBranchEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBank = bankName.trim()
            val cleanBranch = branchName.trim()
            val cleanIfsc = ifscCode.trim().uppercase()
            require(cleanBank.isNotEmpty()) { "Bank name is required." }
            require(cleanBranch.isNotEmpty()) { "Branch name is required." }
            require(cleanIfsc.length == 11) { "IFSC code must be exactly 11 characters." }
            val existing = db.masterDao().findBankBranchByIfsc(cleanIfsc)
            val entity = BankBranchEntity(
                branchId = existing?.branchId ?: "bnk_${UUID.randomUUID().toString().take(8)}",
                bankName = cleanBank,
                branchName = cleanBranch,
                ifscCode = cleanIfsc,
                createdAt = existing?.createdAt ?: System.currentTimeMillis()
            )
            db.masterDao().upsertBankBranch(entity)
            entity
        }
    }

    suspend fun deleteBankBranch(branchId: String) = withContext(Dispatchers.IO) {
        db.masterDao().deleteBankBranch(branchId)
    }

    suspend fun syncMastersFromSheet(actorName: String = prefs.operatorName): Result<MasterSyncSummary> {
        val result = MasterDataSync.pullAndApply(db, prefs)
        result.onSuccess { summary ->
            logAudit(
                actionType = AuditActionType.MASTERS_SYNCED,
                entityType = "MasterData",
                entityId = "sheet_pull",
                summary = "Pulled from Google Sheet: ${summary.toDisplayString()}",
                actorOverride = actorName
            )
        }
        return result
    }

    suspend fun pushMastersToSheet(actor: UserEntity): Result<MasterSyncSummary> {
        if (actor.role != UserRole.ADMIN) {
            return Result.failure(SecurityException("Only Admin can upload master lists to Google Sheet."))
        }
        val result = MasterDataSync.collectAndPush(db, prefs)
        result.onSuccess { summary ->
            logAudit(
                actionType = AuditActionType.MASTERS_SYNCED,
                entityType = "MasterData",
                entityId = "sheet_push",
                summary = "Uploaded to Google Sheet: ${summary.toDisplayString()}",
                actorOverride = actor.displayName
            )
        }
        return result
    }

    // ==================== BILLS (CREATE, AUDITED EDIT, CANCEL) ====================
    fun observeAllBills(): Flow<List<BillWithItems>> = db.billDao().observeAllBillsWithItems()
    fun observeBill(billUuid: String): Flow<BillWithItems?> = db.billDao().observeBillWithItems(billUuid)
    suspend fun getBillOnce(billUuid: String): BillWithItems? = db.billDao().getBillWithItemsOnce(billUuid)
    fun observeBillsForFarmer(farmerUuid: String): Flow<List<BillWithItems>> = db.billDao().observeBillsForFarmer(farmerUuid)
    fun observeAuditLogs(limit: Int = 50): Flow<List<AuditLogEntity>> = db.auditLogDao().observeRecentLogs(limit)
    fun observeAuditLogsForEntity(entityId: String): Flow<List<AuditLogEntity>> = db.auditLogDao().observeLogsForEntity(entityId)

    /**
     * Policy confirmed by user:
     * - Cancelled/Void bills cannot be edited.
     * - Admin can edit any finalized bill anytime.
     * - Procurement Officer can edit a finalized bill only on the same calendar day it was created.
     */
    fun canUserEditBill(bill: BillHeaderEntity, user: UserEntity?): Boolean {
        if (user == null || bill.billStatus == BillStatus.CANCELLED) return false
        if (user.role == UserRole.ADMIN) return true
        val todayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        return bill.billDateIso == todayIso
    }

    suspend fun createOrUpdateBillFromDraft(draft: BillDraft, actor: UserEntity): Result<BillWithItems> =
        if (draft.isEditMode) updateBillFromDraft(draft, actor) else createBillFromDraft(draft, actor)

    suspend fun createBillFromDraft(draft: BillDraft, actor: UserEntity): Result<BillWithItems> =
        withContext(Dispatchers.IO) {
            runCatching {
                val farmer = draft.selectedFarmer ?: throw IllegalArgumentException("Please select a farmer.")
                val location = draft.selectedLocation ?: throw IllegalArgumentException("Please select a procurement location.")
                val godown = draft.selectedGodown ?: throw IllegalArgumentException("Please select a temporary godown.")
                if (draft.lines.isEmpty()) throw IllegalArgumentException("Please add at least one produce item.")
                if (draft.hasInsufficientProduceForMembership) {
                    throw IllegalArgumentException(
                        "Produce amount (Rs. ${String.format(Locale.US, "%.2f", draft.procurementAmountInr)}) is less than share membership fee (Rs. ${String.format(Locale.US, "%.2f", draft.appliedMembershipAmount)}). Cannot deduct from produce."
                    )
                }

                val now = System.currentTimeMillis()
                val billMillis = draft.procurementDateMillis
                val year = prefs.procurementYear
                val device = prefs.deviceCode
                val seriesStart = prefs.billSeriesStart
                val seriesEnd = prefs.billSeriesEnd
                val queryEnd = if (seriesEnd > 0) seriesEnd else Int.MAX_VALUE
                val maxDbSeq = db.billDao().getMaxSequenceInRange(year, device, seriesStart, queryEnd)
                val rawPrefSeq = prefs.getLastBillSequence(year)
                val usablePrefSeq = if (rawPrefSeq < seriesStart - 1 || (seriesEnd > 0 && rawPrefSeq > seriesEnd)) {
                    seriesStart - 1
                } else {
                    rawPrefSeq
                }
                val baseSeq = maxOf(maxDbSeq, usablePrefSeq, seriesStart - 1)
                val nextSeq = baseSeq + 1
                if (seriesEnd > 0 && nextSeq > seriesEnd) {
                    throw IllegalStateException(
                        "Assigned bill series ($seriesStart–$seriesEnd) is exhausted for $device ($year). Ask Admin to assign a new Bill Series in Settings."
                    )
                }
                val billNumber = prefs.formatBillNumber(device, year, nextSeq)
                val billUuid = UUID.randomUUID().toString()
                val dateIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(billMillis))

                val effectiveMembershipStatus = if (draft.membershipEnrolled) MembershipStatus.MEMBER else farmer.membershipStatus
                val header = BillHeaderEntity(
                    billUuid = billUuid,
                    billNumber = billNumber,
                    sequenceNumber = nextSeq,
                    procurementYear = year,
                    deviceCode = device,
                    billDateMillis = billMillis,
                    billDateIso = dateIso,
                    farmerUuid = farmer.farmerUuid,
                    farmerNameSnapshot = farmer.farmerName,
                    farmerFatherOrHusbandSnapshot = farmer.fatherOrHusbandName,
                    farmerShgNameSnapshot = farmer.shgName,
                    farmerAadhaarSnapshot = farmer.aadhaarNumber,
                    farmerVillageSnapshot = farmer.village,
                    farmerBlockSnapshot = farmer.block,
                    farmerMembershipSnapshot = effectiveMembershipStatus,
                    farmerMemberCodeSnapshot = farmer.bmgdMemberCode,
                    bankAccountTypeSnapshot = farmer.bankAccountType,
                    accountHolderSnapshot = farmer.accountHolderName,
                    bankNameSnapshot = farmer.bankName,
                    accountNumberSnapshot = farmer.fullAccountNumber,
                    ifscSnapshot = farmer.ifsc,
                    locationId = location.locationId,
                    locationNameSnapshot = location.locationName,
                    godownId = godown.godownId,
                    godownNameSnapshot = godown.godownName,
                    totalBags = draft.totalBags,
                    totalQuantityKg = draft.totalQuantityKg,
                    procurementAmountInr = draft.procurementAmountInr,
                    membershipEnrolled = draft.membershipEnrolled,
                    membershipAmountInr = draft.appliedMembershipAmount,
                    membershipPaymentMode = if (draft.membershipEnrolled) draft.membershipPaymentMode.name else "",
                    totalAmountInr = draft.grandTotalAmount,
                    weighingSlipRef = "",
                    remarks = draft.remarks.trim(),
                    operatorName = actor.displayName,
                    qualityManagerSnapshot = prefs.qualityManager,
                    authorizedSignatory = prefs.authorizedSignatory,
                    billStatus = BillStatus.CONFIRMED,
                    revisionNumber = 0,
                    lastEditedAtMillis = null,
                    lastEditedBy = "",
                    lastEditReason = "",
                    cancellationReason = null,
                    cancellationNotes = "",
                    cancelledAtMillis = null,
                    pdfFilePath = "",
                    publicPdfDisplayPath = "",
                    driveUploadStatus = DriveUploadStatus.PENDING,
                    driveFileId = "",
                    createdAt = now,
                    updatedAt = now
                )

                val items = draft.lines.mapIndexed { index, line ->
                    BillItemEntity(
                        billItemUuid = UUID.randomUUID().toString(),
                        billUuid = billUuid,
                        lineOrder = index + 1,
                        productId = line.product.productId,
                        stockItemNameSnapshot = line.product.stockItemName,
                        bagCount = line.bagCount,
                        weightPerBagKg = line.weightPerBagKg,
                        grossWeightKg = line.grossWeightKg,
                        tareWeightKg = line.tareWeightKg,
                        netQuantityKg = line.netQuantityKg,
                        ratePerKg = line.ratePerKg,
                        lineAmountInr = line.lineAmount,
                        qualityGrade = line.qualityGrade,
                        moisturePercent = line.moisturePercent
                    )
                }

                db.billDao().insertBillAtomic(header, items)
                prefs.setLastBillSequence(year, nextSeq)

                // If Non-Member opted into Membership on this bill, update Farmer Master automatically
                if (draft.membershipEnrolled && farmer.membershipStatus == MembershipStatus.NON_MEMBER) {
                    db.farmerDao().updateFarmer(
                        farmer.copy(
                            membershipStatus = MembershipStatus.MEMBER,
                            membershipPaymentMode = draft.membershipPaymentMode.name,
                            updatedAt = now
                        )
                    )
                }

                val createdBill = BillWithItems(header, items)
                val pdfResult = BillPdfGenerator.generateAndSaveBillPdf(context, createdBill)
                db.billDao().updatePdfPaths(
                    billUuid = billUuid,
                    pdfPath = pdfResult.internalFile.absolutePath,
                    publicPath = pdfResult.publicDisplayPath,
                    updatedAt = System.currentTimeMillis()
                )

                logAudit(
                    actionType = AuditActionType.BILL_CREATED,
                    entityType = "Bill",
                    entityId = billUuid,
                    summary = "Bill $billNumber for ${farmer.farmerName} — ${String.format(Locale.US, "%.2f", draft.totalQuantityKg)} kg (Rs. ${String.format(Locale.US, "%.2f", draft.grandTotalAmount)})",
                    actorOverride = actor.displayName
                )

                if (prefs.autoQueueDriveUpload) {
                    DriveUploadWorker.enqueue(context)
                }

                createdBill.copy(
                    header = header.copy(
                        pdfFilePath = pdfResult.internalFile.absolutePath,
                        publicPdfDisplayPath = pdfResult.publicDisplayPath
                    )
                )
            }
        }

    suspend fun updateBillFromDraft(draft: BillDraft, actor: UserEntity): Result<BillWithItems> =
        withContext(Dispatchers.IO) {
            runCatching {
                val billUuid = draft.editingBillUuid ?: throw IllegalArgumentException("Missing bill reference for edit.")
                val existing = db.billDao().getBillWithItemsOnce(billUuid)
                    ?: throw IllegalStateException("Original bill not found.")
                if (!canUserEditBill(existing.header, actor)) {
                    throw SecurityException("Officers can edit bills only on the same day. Contact Admin to edit older bills.")
                }
                val reason = draft.editReason.trim()
                if (reason.length < 3) {
                    throw IllegalArgumentException("Please enter a short reason for editing this bill.")
                }
                if (draft.lines.isEmpty()) throw IllegalArgumentException("Bill must contain at least one item.")
                if (draft.hasInsufficientProduceForMembership) {
                    throw IllegalArgumentException(
                        "Produce amount (Rs. ${String.format(Locale.US, "%.2f", draft.procurementAmountInr)}) is less than share membership fee (Rs. ${String.format(Locale.US, "%.2f", draft.appliedMembershipAmount)}). Cannot deduct from produce."
                    )
                }

                val location = draft.selectedLocation ?: throw IllegalArgumentException("Please select a location.")
                val godown = draft.selectedGodown ?: throw IllegalArgumentException("Please select a temporary godown.")
                val now = System.currentTimeMillis()
                val nextRevision = existing.header.revisionNumber + 1
                val dateIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(draft.procurementDateMillis))

                val updatedHeader = existing.header.copy(
                    billDateMillis = draft.procurementDateMillis,
                    billDateIso = dateIso,
                    locationId = location.locationId,
                    locationNameSnapshot = location.locationName,
                    godownId = godown.godownId,
                    godownNameSnapshot = godown.godownName,
                    totalBags = draft.totalBags,
                    totalQuantityKg = draft.totalQuantityKg,
                    procurementAmountInr = draft.procurementAmountInr,
                    membershipEnrolled = draft.membershipEnrolled,
                    membershipAmountInr = draft.appliedMembershipAmount,
                    membershipPaymentMode = if (draft.membershipEnrolled) draft.membershipPaymentMode.name else "",
                    totalAmountInr = draft.grandTotalAmount,
                    weighingSlipRef = "",
                    remarks = draft.remarks.trim(),
                    revisionNumber = nextRevision,
                    lastEditedAtMillis = now,
                    lastEditedBy = actor.displayName,
                    lastEditReason = reason,
                    driveUploadStatus = DriveUploadStatus.PENDING,
                    updatedAt = now
                )

                val newItems = draft.lines.mapIndexed { index, line ->
                    BillItemEntity(
                        billItemUuid = UUID.randomUUID().toString(),
                        billUuid = billUuid,
                        lineOrder = index + 1,
                        productId = line.product.productId,
                        stockItemNameSnapshot = line.product.stockItemName,
                        bagCount = line.bagCount,
                        weightPerBagKg = line.weightPerBagKg,
                        grossWeightKg = line.grossWeightKg,
                        tareWeightKg = line.tareWeightKg,
                        netQuantityKg = line.netQuantityKg,
                        ratePerKg = line.ratePerKg,
                        lineAmountInr = line.lineAmount,
                        qualityGrade = line.qualityGrade,
                        moisturePercent = line.moisturePercent
                    )
                }

                db.billDao().updateBillAtomic(updatedHeader, newItems)

                val updatedBill = BillWithItems(updatedHeader, newItems)
                val pdfResult = BillPdfGenerator.generateAndSaveBillPdf(context, updatedBill)
                db.billDao().updatePdfPaths(
                    billUuid = billUuid,
                    pdfPath = pdfResult.internalFile.absolutePath,
                    publicPath = pdfResult.publicDisplayPath,
                    updatedAt = System.currentTimeMillis()
                )

                logAudit(
                    actionType = AuditActionType.BILL_EDITED,
                    entityType = "Bill",
                    entityId = billUuid,
                    summary = "Rev $nextRevision of ${updatedHeader.billNumber}: Rs. ${String.format(Locale.US, "%.2f", existing.header.totalAmountInr)} -> Rs. ${String.format(Locale.US, "%.2f", updatedHeader.totalAmountInr)} | Reason: $reason",
                    actorOverride = actor.displayName
                )

                updatedBill.copy(
                    header = updatedHeader.copy(
                        pdfFilePath = pdfResult.internalFile.absolutePath,
                        publicPdfDisplayPath = pdfResult.publicDisplayPath
                    )
                )
            }
        }

    suspend fun cancelBill(
        billUuid: String,
        reason: CancellationReason,
        notes: String,
        actor: UserEntity
    ): Result<BillWithItems> = withContext(Dispatchers.IO) {
        runCatching {
            val now = System.currentTimeMillis()
            db.billDao().cancelBill(
                billUuid = billUuid,
                reason = reason,
                notes = notes.trim(),
                cancelledAt = now
            )
            val updated = db.billDao().getBillWithItemsOnce(billUuid)
                ?: throw IllegalStateException("Bill not found.")
            val pdfResult = BillPdfGenerator.generateAndSaveBillPdf(context, updated)
            db.billDao().updatePdfPaths(
                billUuid = billUuid,
                pdfPath = pdfResult.internalFile.absolutePath,
                publicPath = pdfResult.publicDisplayPath,
                updatedAt = System.currentTimeMillis()
            )

            logAudit(
                actionType = AuditActionType.BILL_CANCELLED,
                entityType = "Bill",
                entityId = billUuid,
                summary = "Bill ${updated.header.billNumber} voided by ${actor.displayName}: ${reason.label}",
                actorOverride = actor.displayName
            )
            updated.copy(
                header = updated.header.copy(
                    pdfFilePath = pdfResult.internalFile.absolutePath,
                    publicPdfDisplayPath = pdfResult.publicDisplayPath
                )
            )
        }
    }

    suspend fun regeneratePdf(billUuid: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val bill = db.billDao().getBillWithItemsOnce(billUuid)
                ?: throw IllegalStateException("Bill not found.")
            val pdfResult = BillPdfGenerator.generateAndSaveBillPdf(context, bill)
            db.billDao().updatePdfPaths(
                billUuid = billUuid,
                pdfPath = pdfResult.internalFile.absolutePath,
                publicPath = pdfResult.publicDisplayPath,
                updatedAt = System.currentTimeMillis()
            )
            pdfResult.internalFile.absolutePath
        }
    }

    suspend fun syncBillSequenceToRange(
        year: Int,
        deviceCode: String,
        seriesStart: Int,
        seriesEnd: Int
    ): Int = withContext(Dispatchers.IO) {
        val cleanStart = seriesStart.coerceAtLeast(1)
        val cleanEnd = seriesEnd.coerceAtLeast(0)
        val queryEnd = if (cleanEnd > 0) cleanEnd else Int.MAX_VALUE
        val maxInRange = db.billDao().getMaxSequenceInRange(year, deviceCode.trim().uppercase(), cleanStart, queryEnd)
        val newLast = maxOf(maxInRange, cleanStart - 1)
        prefs.setLastBillSequence(year, newLast)
        newLast + 1
    }

    // ==================== DASHBOARD ====================
    fun observeDashboardSummary(fromMillis: Long, locationName: String): Flow<DashboardSummary> =
        db.dashboardDao().observeSummaryFiltered(fromMillis, locationName)

    fun observeProductBreakdown(fromMillis: Long, locationName: String): Flow<List<ProductBreakdownItem>> =
        db.dashboardDao().observeProductBreakdownFiltered(fromMillis, locationName)

    fun observeLocationBreakdown(fromMillis: Long, locationName: String): Flow<List<LocationBreakdownItem>> =
        db.dashboardDao().observeLocationBreakdownFiltered(fromMillis, locationName)

    fun observeRecentDailyTotals(fromMillis: Long, locationName: String): Flow<List<DailyProcurementItem>> =
        db.dashboardDao().observeRecentDailyTotalsFiltered(fromMillis, locationName)

    private suspend fun logAudit(
        actionType: AuditActionType,
        entityType: String,
        entityId: String,
        summary: String,
        actorOverride: String = prefs.operatorName
    ) {
        db.auditLogDao().insertLog(
            AuditLogEntity(
                auditId = UUID.randomUUID().toString(),
                actionType = actionType,
                entityType = entityType,
                entityId = entityId,
                summary = summary,
                performedBy = actorOverride,
                deviceCode = prefs.deviceCode,
                timestampMillis = System.currentTimeMillis()
            )
        )
    }
}
