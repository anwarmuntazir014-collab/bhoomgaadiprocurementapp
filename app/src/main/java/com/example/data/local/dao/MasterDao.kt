package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.local.entities.BankBranchEntity
import com.example.data.local.entities.GodownEntity
import com.example.data.local.entities.LocationEntity
import com.example.data.local.entities.ProductEntity
import com.example.domain.model.RecordStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface MasterDao {
    // Products
    @Query("SELECT * FROM Products ORDER BY displayOrder ASC, stockItemName ASC")
    fun observeAllProducts(): Flow<List<ProductEntity>>

    @Query("SELECT * FROM Products ORDER BY displayOrder ASC, stockItemName ASC")
    suspend fun getAllProductsOnce(): List<ProductEntity>

    @Query("SELECT * FROM Products WHERE status = :status ORDER BY displayOrder ASC, stockItemName ASC")
    fun observeProductsByStatus(status: RecordStatus = RecordStatus.ACTIVE): Flow<List<ProductEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProduct(product: ProductEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertProducts(products: List<ProductEntity>)

    @Update
    suspend fun updateProduct(product: ProductEntity)

    @Query("DELETE FROM Products WHERE productId = :productId")
    suspend fun deleteProduct(productId: String)

    // Locations
    @Query("SELECT * FROM ProcurementLocations ORDER BY locationName ASC")
    fun observeAllLocations(): Flow<List<LocationEntity>>

    @Query("SELECT * FROM ProcurementLocations ORDER BY locationName ASC")
    suspend fun getAllLocationsOnce(): List<LocationEntity>

    @Query("SELECT * FROM ProcurementLocations WHERE status = :status ORDER BY locationName ASC")
    fun observeActiveLocations(status: RecordStatus = RecordStatus.ACTIVE): Flow<List<LocationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLocation(location: LocationEntity)

    @Update
    suspend fun updateLocation(location: LocationEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertLocations(locations: List<LocationEntity>)

    @Query("DELETE FROM ProcurementLocations WHERE locationId = :locationId")
    suspend fun deleteLocation(locationId: String)

    // Godowns
    @Query("SELECT * FROM TemporaryGodowns ORDER BY godownName ASC")
    fun observeAllGodowns(): Flow<List<GodownEntity>>

    @Query("SELECT * FROM TemporaryGodowns ORDER BY godownName ASC")
    suspend fun getAllGodownsOnce(): List<GodownEntity>

    @Query("SELECT * FROM TemporaryGodowns WHERE locationId = :locationId AND status = :status ORDER BY godownName ASC")
    fun observeActiveGodownsForLocation(
        locationId: String,
        status: RecordStatus = RecordStatus.ACTIVE
    ): Flow<List<GodownEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGodown(godown: GodownEntity)

    @Update
    suspend fun updateGodown(godown: GodownEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertGodowns(godowns: List<GodownEntity>)

    @Query("DELETE FROM TemporaryGodowns WHERE godownId = :godownId")
    suspend fun deleteGodown(godownId: String)

    // Bank Branches (Bank Name -> Branch -> IFSC master)
    @Query("SELECT * FROM BankBranches ORDER BY bankName ASC, branchName ASC")
    fun observeAllBankBranches(): Flow<List<BankBranchEntity>>

    @Query("SELECT * FROM BankBranches ORDER BY bankName ASC, branchName ASC")
    suspend fun getAllBankBranchesOnce(): List<BankBranchEntity>

    @Query("SELECT * FROM BankBranches WHERE UPPER(TRIM(ifscCode)) = UPPER(TRIM(:ifsc)) LIMIT 1")
    suspend fun findBankBranchByIfsc(ifsc: String): BankBranchEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBankBranch(branch: BankBranchEntity)

    @Query("DELETE FROM BankBranches WHERE branchId = :branchId")
    suspend fun deleteBankBranch(branchId: String)
}
