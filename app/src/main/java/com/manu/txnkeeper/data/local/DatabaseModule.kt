package com.manu.txnkeeper.data.local

import android.content.Context
import androidx.room.Room

object DatabaseModule {
    @Volatile
    private var instance: AppDatabase? = null

    /** One shared database for the whole app (Room is meant to be used as a singleton). */
    fun provideDatabase(context: Context): AppDatabase =
        instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "txnkeeper_database"
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                .addCallback(SEED_DEFAULT_ACCOUNT)
                .addCallback(REPAIR_OVERSIZED_AMOUNTS)
                .build().also { instance = it }
        }
}
