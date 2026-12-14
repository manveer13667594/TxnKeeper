package com.manu.txnkeeper

import android.content.Context
import android.os.Build
import java.io.File
import java.util.TimeZone

/**
 * The app's own history, kept in a small text file on the phone: the first time the app was opened, every
 * update (with its version), and the first entry added on each day. A new
 * version never replaces what is there; it only adds a line. The rules are in AppEvents.kt.
 *
 * Note: Android deletes the app's files when the app is removed. If the app is installed again the log
 * starts again, unless a backup of it was restored (then the new install is added as a REINSTALL line).
 */
object ActivityLog {
    private const val FILE_NAME = "app_events.tsv"
    private const val DAYS_FILE = "app_days.txt"
    private val lock = Any()

    private fun file(context: Context) = File(context.applicationContext.filesDir, FILE_NAME)

    /** Everything in the history, oldest first. */
    fun events(context: Context): List<AppEvent> = synchronized(lock) {
        val f = file(context)
        if (!f.exists()) emptyList() else f.readLines().mapNotNull { AppEvents.decode(it) }
    }

    private fun append(context: Context, event: AppEvent) {
        file(context).appendText(AppEvents.encode(event) + "\n")
    }

    /** Call when the app is opened: writes an INSTALL, UPDATE or REINSTALL line when there is something new. */
    fun recordLaunch(context: Context, now: Long = System.currentTimeMillis()) = synchronized(lock) {
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
            val event = AppEvents.onLaunch(
                history = events(context),
                now = now,
                versionName = info.versionName.orEmpty(),
                versionCode = code,
                firstInstallTime = info.firstInstallTime
            )
            if (event != null) append(context, event)
        }
        Unit
    }

    private fun daysFile(context: Context) = File(context.applicationContext.filesDir, DAYS_FILE)

    /** The days the app was opened (day numbers), one per line in its own small file. */
    private fun openDays(context: Context): Set<Long> {
        val f = daysFile(context)
        return if (!f.exists()) emptySet() else f.readLines().mapNotNull { it.trim().toLongOrNull() }.toSet()
    }

    /** Call when the app is opened: notes today, once. The count of these days is "used for N days". */
    fun recordOpenDay(context: Context, now: Long = System.currentTimeMillis()) = synchronized(lock) {
        runCatching {
            val today = todayNumber(now)
            if (today !in openDays(context)) daysFile(context).appendText("$today\n")
        }
        Unit
    }

    /**
     * How many different days the app has been used: the days it was opened, plus the days an entry was
     * added (the same day is never counted twice).
     */
    fun daysUsed(context: Context): Int = synchronized(lock) {
        runCatching {
            val entered = events(context)
                .filter { it.kind == AppEvents.FIRST_ENTRY }
                .mapNotNull { it.note.toLongOrNull() }
            (openDays(context) + entered).size
        }.getOrDefault(0)
    }

    /**
     * The days the streak counts: the days the app was really opened (an entry added on a day also
     * means it was opened). The dates written on transactions, and the SEED line taken from them, do
     * not count.
     */
    fun streakDays(context: Context): Set<Long> = synchronized(lock) {
        runCatching {
            openDays(context) + events(context)
                .filter { it.kind == AppEvents.FIRST_ENTRY }
                .mapNotNull { it.note.trim().toLongOrNull() }
        }.getOrDefault(emptySet())
    }

    /** The phone's own record of when the app was first installed (null if it can't be read). */
    fun osFirstInstall(context: Context): Long? =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime }.getOrNull()

    /**
     * Once: the days that already had transactions before this history existed, so the streak does not
     * start from zero for people who were using the app. [days] are day numbers (see ProfileStats.dayNumber).
     */
    fun seedOnce(context: Context, days: List<Long>, now: Long = System.currentTimeMillis()) = synchronized(lock) {
        if (events(context).any { it.kind == AppEvents.SEED }) return@synchronized
        runCatching {
            append(context, AppEvent(now, AppEvents.SEED, "", 0, days.joinToString(",")))
        }
        Unit
    }

    /** Call after the user adds a transaction: the first one on a day writes a FIRST_ENTRY line. */
    fun recordEntry(context: Context, now: Long = System.currentTimeMillis()) = synchronized(lock) {
        runCatching {
            val today = todayNumber(now)
            if (today in AppEvents.entryDays(events(context))) return@runCatching
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
            append(context, AppEvent(now, AppEvents.FIRST_ENTRY, info.versionName.orEmpty(), code, today.toString()))
        }
        Unit
    }

    /** The days on which the user added an entry. */
    fun entryDays(context: Context): Set<Long> = AppEvents.entryDays(events(context))

    /** Today as a day number in the phone's time zone. */
    fun todayNumber(now: Long = System.currentTimeMillis()): Long =
        ProfileStats.dayNumber(now, TimeZone.getDefault().getOffset(now) / 1000)
}