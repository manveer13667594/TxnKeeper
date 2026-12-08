package com.manu.txnkeeper.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.manu.txnkeeper.MAX_PAISE

@Database(
    entities = [
        TransactionEntity::class,
        AccountEntity::class,
        TagEntity::class,
        TransactionTagCrossRef::class,
        TransactionItemEntity::class
    ],
    version = 7,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun transactionDao(): TransactionDao
}

/** Name of the account every existing transaction is moved into (the user can rename it). */
const val DEFAULT_ACCOUNT_NAME = "Main account"

/**
 * Version 1 -> 2: adds accounts. All existing transactions go into account 1, so nothing is lost.
 * This produces the version-2 tables (amounts still decimal); MIGRATION_2_3 then converts them.
 * Never edit an old migration: people upgrading from an old version run every step in order.
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `accounts` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`name` TEXT NOT NULL, " +
                    "`type` TEXT NOT NULL, " +
                    "`openingBalance` REAL NOT NULL)"
        )
        db.execSQL(
            "INSERT INTO `accounts` (`id`, `name`, `type`, `openingBalance`) " +
                    "VALUES (1, '$DEFAULT_ACCOUNT_NAME', 'BANK', 0.0)"
        )
        db.execSQL("ALTER TABLE `transactions` ADD COLUMN `accountId` INTEGER NOT NULL DEFAULT 1")
    }
}

/**
 * Version 2 -> 3: money is stored as whole paise (a Long) instead of rupees (a Double), so that
 * adding many amounts never drifts. 12.35 becomes 1235. Nothing else changes.
 *
 * SQLite cannot change a column's type in place, so each table is rebuilt: create the new table,
 * copy every row across (rounding to the nearest paisa), drop the old table, rename the new one.
 * The SQL must produce exactly the tables Room expects for the entities above.
 */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // ---- accounts: openingBalance (REAL rupees) -> openingBalancePaise (INTEGER)
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `accounts_new` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`name` TEXT NOT NULL, " +
                    "`type` TEXT NOT NULL, " +
                    "`openingBalancePaise` INTEGER NOT NULL)"
        )
        db.execSQL(
            "INSERT INTO `accounts_new` (`id`, `name`, `type`, `openingBalancePaise`) " +
                    "SELECT `id`, `name`, `type`, CAST(ROUND(`openingBalance` * 100) AS INTEGER) FROM `accounts`"
        )
        db.execSQL("DROP TABLE `accounts`")
        db.execSQL("ALTER TABLE `accounts_new` RENAME TO `accounts`")

        // ---- transactions: amount (REAL rupees) -> amountPaise (INTEGER)
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `transactions_new` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`title` TEXT NOT NULL, " +
                    "`amountPaise` INTEGER NOT NULL, " +
                    "`type` TEXT NOT NULL, " +
                    "`dateTime` INTEGER NOT NULL, " +
                    "`paymentMethod` TEXT NOT NULL, " +
                    "`description` TEXT NOT NULL, " +
                    "`accountId` INTEGER NOT NULL DEFAULT 1)"
        )
        db.execSQL(
            "INSERT INTO `transactions_new` " +
                    "(`id`, `title`, `amountPaise`, `type`, `dateTime`, `paymentMethod`, `description`, `accountId`) " +
                    "SELECT `id`, `title`, CAST(ROUND(`amount` * 100) AS INTEGER), `type`, `dateTime`, " +
                    "`paymentMethod`, `description`, `accountId` FROM `transactions`"
        )
        db.execSQL("DROP TABLE `transactions`")
        db.execSQL("ALTER TABLE `transactions_new` RENAME TO `transactions`")
    }
}

/**
 * Version 3 -> 4: a transaction can keep a receipt image. Adds one nullable column holding the image
 * file's name; every existing transaction simply has no image (NULL). Nothing else changes.
 */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `transactions` ADD COLUMN `imageFile` TEXT")
    }
}

/**
 * Version 4 -> 5: tags. Adds the tag list and the table that says which transaction has which tag.
 * The transactions table is not touched, so nothing can be lost. The starting tags are added too.
 * (The SQL must produce exactly the tables Room expects for TagEntity and TransactionTagCrossRef.)
 */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `tags` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`name` TEXT NOT NULL, " +
                    "`colorIndex` INTEGER NOT NULL)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `transaction_tags` (" +
                    "`transactionId` INTEGER NOT NULL, " +
                    "`tagId` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`transactionId`, `tagId`), " +
                    "FOREIGN KEY(`transactionId`) REFERENCES `transactions`(`id`) " +
                    "ON UPDATE NO ACTION ON DELETE CASCADE, " +
                    "FOREIGN KEY(`tagId`) REFERENCES `tags`(`id`) " +
                    "ON UPDATE NO ACTION ON DELETE CASCADE)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_transaction_tags_tagId` ON `transaction_tags` (`tagId`)")
        seedDefaultTags(db)
    }
}

/**
 * Version 5 -> 6: bill items. Adds one table with the lines of a bill; the transactions table is not
 * touched, so nothing can be lost. (The SQL must produce exactly the table Room expects for TransactionItemEntity.)
 */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `transaction_items` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`transactionId` INTEGER NOT NULL, " +
                    "`name` TEXT NOT NULL, " +
                    "`quantity` REAL NOT NULL, " +
                    "`unitPricePaise` INTEGER NOT NULL, " +
                    "`position` INTEGER NOT NULL, " +
                    "FOREIGN KEY(`transactionId`) REFERENCES `transactions`(`id`) " +
                    "ON UPDATE NO ACTION ON DELETE CASCADE)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_transaction_items_transactionId` ON `transaction_items` (`transactionId`)")
    }
}

/**
 * Version 6 -> 7: currencies. Every account gets a currency code; all existing accounts are INR, so
 * nothing changes for current users. One column is added and no row is touched.
 * (The SQL must produce exactly the column Room expects for AccountEntity.currency.)
 */
val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `accounts` ADD COLUMN `currency` TEXT NOT NULL DEFAULT 'INR'")
    }
}

/** Adds the starting tags (see DEFAULT_TAGS). Used by the 4 -> 5 migration and by a new install. */
private fun seedDefaultTags(db: SupportSQLiteDatabase) {
    DEFAULT_TAGS.forEach { (name, color) ->
        db.execSQL("INSERT INTO `tags` (`name`, `colorIndex`) VALUES ('$name', $color)")
    }
}

/** A brand-new install has no migration to run, so the first account and the starting tags are added when the file is created. */
val SEED_DEFAULT_ACCOUNT = object : RoomDatabase.Callback() {
    override fun onCreate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "INSERT INTO `accounts` (`id`, `name`, `type`, `openingBalancePaise`) " +
                    "VALUES (1, '$DEFAULT_ACCOUNT_NAME', 'BANK', 0)"
        )
        seedDefaultTags(db)
    }
}

/**
 * Brings amounts above [MAX_PAISE] down to it, every time the database is opened. Older versions let
 * a bill with a huge quantity be saved with the largest number a Long can hold; adding that to any
 * other amount overflows SQLite's SUM, so the app closed on every start. Running this before anything
 * is read lets the app open again, and the entry can then be edited or deleted. Normal data is not
 * touched.
 */
val REPAIR_OVERSIZED_AMOUNTS = object : RoomDatabase.Callback() {
    override fun onOpen(db: SupportSQLiteDatabase) {
        db.execSQL("UPDATE `transactions` SET `amountPaise` = $MAX_PAISE WHERE `amountPaise` > $MAX_PAISE")
        db.execSQL(
            "UPDATE `transaction_items` SET `quantity` = 1, " +
                    "`unitPricePaise` = MIN(`unitPricePaise`, $MAX_PAISE) " +
                    "WHERE `unitPricePaise` > $MAX_PAISE OR `quantity` * `unitPricePaise` > $MAX_PAISE"
        )
    }
}
