package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.local.dao.*
import com.example.data.local.entities.*

@Database(
    entities = [
        UserEntity::class,
        BlockEntity::class,
        ClusterEntity::class,
        VillageEntity::class,
        FarmerEntity::class,
        ProductEntity::class,
        LocationEntity::class,
        GodownEntity::class,
        BankBranchEntity::class,
        BillHeaderEntity::class,
        BillItemEntity::class,
        AuditLogEntity::class
    ],
    version = 7,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class BhoomgaadiDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun geoDao(): GeoDao
    abstract fun farmerDao(): FarmerDao
    abstract fun masterDao(): MasterDao
    abstract fun billDao(): BillDao
    abstract fun dashboardDao(): DashboardDao
    abstract fun auditLogDao(): AuditLogDao

    companion object {
        const val DB_NAME = "bhoomgaadi_procurement.db"

        @Volatile
        private var INSTANCE: BhoomgaadiDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS Users (
                        userUuid TEXT NOT NULL PRIMARY KEY,
                        username TEXT NOT NULL,
                        displayName TEXT NOT NULL,
                        role TEXT NOT NULL,
                        pinSalt TEXT NOT NULL,
                        pinHash TEXT NOT NULL,
                        isActive INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_Users_username ON Users (username)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS Blocks (
                        blockId TEXT NOT NULL PRIMARY KEY,
                        blockName TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_Blocks_blockName ON Blocks (blockName)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS Clusters (
                        clusterId TEXT NOT NULL PRIMARY KEY,
                        blockId TEXT NOT NULL,
                        clusterName TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        FOREIGN KEY(blockId) REFERENCES Blocks(blockId) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_Clusters_blockId ON Clusters (blockId)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_Clusters_blockId_clusterName ON Clusters (blockId, clusterName)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS Villages (
                        villageId TEXT NOT NULL PRIMARY KEY,
                        clusterId TEXT NOT NULL,
                        villageName TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        FOREIGN KEY(clusterId) REFERENCES Clusters(clusterId) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_Villages_clusterId ON Villages (clusterId)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_Villages_clusterId_villageName ON Villages (clusterId, villageName)")

                db.execSQL("ALTER TABLE BillHeaders ADD COLUMN procurementAmountInr REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE BillHeaders ADD COLUMN membershipEnrolled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE BillHeaders ADD COLUMN membershipAmountInr REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE BillHeaders ADD COLUMN revisionNumber INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE BillHeaders ADD COLUMN lastEditedAtMillis INTEGER")
                db.execSQL("ALTER TABLE BillHeaders ADD COLUMN lastEditedBy TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE BillHeaders ADD COLUMN lastEditReason TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE BillHeaders ADD COLUMN publicPdfDisplayPath TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE BillHeaders SET procurementAmountInr = totalAmountInr WHERE procurementAmountInr = 0.0")

                db.execSQL("ALTER TABLE BillItems ADD COLUMN weightPerBagKg REAL NOT NULL DEFAULT 0.0")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE Farmers ADD COLUMN farmerPhotoPath TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE Users ADD COLUMN mobileNumber TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE Users ADD COLUMN authSource TEXT NOT NULL DEFAULT 'LOCAL'")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_Users_mobileNumber ON Users (mobileNumber)")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE Farmers ADD COLUMN membershipPaymentMode TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE Farmers ADD COLUMN aadhaarConsentGiven INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS BankBranches (
                        branchId TEXT NOT NULL PRIMARY KEY,
                        bankName TEXT NOT NULL,
                        branchName TEXT NOT NULL,
                        ifscCode TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_BankBranches_ifscCode ON BankBranches (ifscCode)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_BankBranches_bankName ON BankBranches (bankName)")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE BillHeaders ADD COLUMN farmerFatherOrHusbandSnapshot TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE BillHeaders ADD COLUMN farmerShgNameSnapshot TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE BillHeaders ADD COLUMN qualityManagerSnapshot TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE BillHeaders ADD COLUMN membershipPaymentMode TEXT NOT NULL DEFAULT ''")
            }
        }

        fun getInstance(context: Context): BhoomgaadiDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: buildDatabase(context.applicationContext).also { INSTANCE = it }
            }
        }

        fun closeAndClearInstance() {
            synchronized(this) {
                INSTANCE?.close()
                INSTANCE = null
            }
        }

        private fun buildDatabase(appContext: Context): BhoomgaadiDatabase {
            return Room.databaseBuilder(
                appContext,
                BhoomgaadiDatabase::class.java,
                DB_NAME
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                .build()
        }

        /**
         * One-time cleanup for existing installations that previously received pre-seeded
         * default blocks, clusters, villages, locations, godowns, or products/rates.
         * Deletes only untouched legacy default IDs that are not referenced by any bill,
         * farmer, or custom child record.
         */
        suspend fun clearUnusedLegacyDefaultMasters(db: BhoomgaadiDatabase) {
            val legacyProductIds = listOf(
                "prod_little_millet", "prod_kodo", "prod_ragi", "prod_paddy", "prod_black_rice",
                "prod_mahua", "prod_tamarind", "prod_cashew", "prod_maize", "prod_turmeric"
            )
            val legacyLocationIds = listOf(
                "loc_katekalyan", "loc_dantewada", "loc_geedam", "loc_kuakonda"
            )
            val legacyGodownIds = listOf(
                "gdw_ktk_01", "gdw_ktk_02", "gdw_dtw_01", "gdw_dtw_02", "gdw_gdm_01", "gdw_kkn_01"
            )
            val legacyBlockIds = listOf(
                "blk_katekalyan", "blk_dantewada", "blk_geedam", "blk_kuakonda"
            )
            val legacyClusterIds = listOf(
                "cls_ktk_1", "cls_ktk_2", "cls_dtw_1", "cls_gdm_1", "cls_kkn_1"
            )
            val legacyVillageIds = listOf(
                "vil_muchnar", "vil_gatam", "vil_parcheli", "vil_kumharas", "vil_jawanga", "vil_nakulnar"
            )

            val sqlite = db.openHelper.writableDatabase
            sqlite.beginTransaction()
            try {
                // Remove unused legacy products
                legacyProductIds.forEach { id ->
                    sqlite.execSQL(
                        "DELETE FROM Products WHERE productId = ? AND NOT EXISTS (SELECT 1 FROM BillItems WHERE productId = ?)",
                        arrayOf(id, id)
                    )
                }

                // Remove unused legacy temporary godowns first (children of locations)
                legacyGodownIds.forEach { id ->
                    sqlite.execSQL(
                        "DELETE FROM TemporaryGodowns WHERE godownId = ? AND NOT EXISTS (SELECT 1 FROM BillHeaders WHERE godownId = ?)",
                        arrayOf(id, id)
                    )
                }

                // Remove unused legacy procurement locations
                legacyLocationIds.forEach { id ->
                    sqlite.execSQL(
                        """
                        DELETE FROM ProcurementLocations
                        WHERE locationId = ?
                          AND NOT EXISTS (SELECT 1 FROM BillHeaders WHERE locationId = ?)
                          AND NOT EXISTS (SELECT 1 FROM TemporaryGodowns WHERE locationId = ?)
                        """.trimIndent(),
                        arrayOf(id, id, id)
                    )
                }

                // Remove unused legacy villages (children of clusters)
                legacyVillageIds.forEach { id ->
                    sqlite.execSQL(
                        """
                        DELETE FROM Villages
                        WHERE villageId = ?
                          AND NOT EXISTS (SELECT 1 FROM Farmers WHERE LOWER(village) = LOWER(Villages.villageName))
                        """.trimIndent(),
                        arrayOf(id)
                    )
                }

                // Remove unused legacy clusters (children of blocks)
                legacyClusterIds.forEach { id ->
                    sqlite.execSQL(
                        """
                        DELETE FROM Clusters
                        WHERE clusterId = ?
                          AND NOT EXISTS (SELECT 1 FROM Villages WHERE clusterId = ?)
                          AND NOT EXISTS (SELECT 1 FROM Farmers WHERE LOWER(cluster) = LOWER(Clusters.clusterName))
                        """.trimIndent(),
                        arrayOf(id, id)
                    )
                }

                // Remove unused legacy blocks
                legacyBlockIds.forEach { id ->
                    sqlite.execSQL(
                        """
                        DELETE FROM Blocks
                        WHERE blockId = ?
                          AND NOT EXISTS (SELECT 1 FROM Clusters WHERE blockId = ?)
                          AND NOT EXISTS (SELECT 1 FROM Farmers WHERE LOWER(block) = LOWER(Blocks.blockName))
                        """.trimIndent(),
                        arrayOf(id, id)
                    )
                }

                // Also clean up any unreferenced English default cluster/block names left from older builds
                val legacyVillageNames = listOf("muchnar", "gatam", "parcheli", "kumharas", "jawanga", "nakulnar")
                legacyVillageNames.forEach { name ->
                    sqlite.execSQL(
                        """
                        DELETE FROM Villages
                        WHERE LOWER(TRIM(villageName)) = ?
                          AND NOT EXISTS (SELECT 1 FROM Farmers WHERE LOWER(TRIM(village)) = ?)
                        """.trimIndent(),
                        arrayOf(name, name)
                    )
                }

                val legacyClusterNames = listOf(
                    "general cluster", "muchnar cluster", "gatam cluster", "parcheli cluster",
                    "kumharas cluster", "jawanga cluster", "nakulnar cluster", "cluster 1", "cluster 2"
                )
                legacyClusterNames.forEach { name ->
                    sqlite.execSQL(
                        """
                        DELETE FROM Clusters
                        WHERE LOWER(TRIM(clusterName)) = ?
                          AND NOT EXISTS (SELECT 1 FROM Villages WHERE clusterId = Clusters.clusterId)
                          AND NOT EXISTS (SELECT 1 FROM Farmers WHERE LOWER(TRIM(cluster)) = ?)
                        """.trimIndent(),
                        arrayOf(name, name)
                    )
                }

                val legacyBlockNames = listOf("katekalyan", "dantewada", "geedam", "kuakonda")
                legacyBlockNames.forEach { name ->
                    sqlite.execSQL(
                        """
                        DELETE FROM Blocks
                        WHERE LOWER(TRIM(blockName)) = ?
                          AND NOT EXISTS (SELECT 1 FROM Clusters WHERE blockId = Blocks.blockId)
                          AND NOT EXISTS (SELECT 1 FROM Farmers WHERE LOWER(TRIM(block)) = ?)
                        """.trimIndent(),
                        arrayOf(name, name)
                    )
                }
                sqlite.setTransactionSuccessful()
            } finally {
                sqlite.endTransaction()
            }
        }
    }
}
