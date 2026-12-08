package com.manu.txnkeeper.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * One account (a bank account, a cash wallet, a card...). Every transaction belongs to exactly one.
 * The balance is not stored: it is [openingBalancePaise] + income - expense, worked out by the database.
 */
@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    val name: String,
    val type: String = "BANK",              // one of ACCOUNT_TYPES
    val openingBalancePaise: Long = 0L,  // whole hundredths of the currency: 1250 = 12.50

    // 3-letter code of this account's currency (see Currencies.kt). Every transaction in the account
    // is in this currency. Accounts made before currencies existed are INR.
    @ColumnInfo(defaultValue = "INR")
    val currency: String = "INR"
)
