package com.manu.txnkeeper

/** One line of the app's own history: when, what happened, and which version of the app it was. */
data class AppEvent(
    val time: Long,
    val kind: String,
    val versionName: String,
    val versionCode: Long,
    val note: String = ""
)

/**
 * The rules behind the app history (ActivityLog.kt keeps the file). Plain Kotlin, so it can be tested.
 *
 * Kinds: INSTALL (the first time the app was opened), UPDATE (opened after the version changed), REINSTALL
 * (the phone says the app was installed again, but an older history was restored), FIRST_ENTRY (the first
 * transaction the user added on a day) and SEED (the days before this history existed, taken once from
 * the transactions that were already there).
 */
object AppEvents {
    const val INSTALL = "INSTALL"
    const val UPDATE = "UPDATE"
    const val REINSTALL = "REINSTALL"
    const val FIRST_ENTRY = "FIRST_ENTRY"
    const val SEED = "SEED"

    private val VERSION_KINDS = setOf(INSTALL, UPDATE, REINSTALL)

    /** One event as a line of text (fields separated by tabs; tabs and line breaks inside a field become spaces). */
    fun encode(e: AppEvent): String =
        listOf(e.time.toString(), e.kind, e.versionName, e.versionCode.toString(), e.note)
            .joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ') }

    /** The event in a line, or null when the line is not one (a half-written line is skipped, never fatal). */
    fun decode(line: String): AppEvent? {
        val p = line.split('\t')
        if (p.size < 4) return null
        return AppEvent(
            time = p[0].toLongOrNull() ?: return null,
            kind = p[1].ifBlank { return null },
            versionName = p[2],
            versionCode = p[3].toLongOrNull() ?: return null,
            note = p.getOrElse(4) { "" }
        )
    }

    /** The phone's "installed at" time that an event noted, or null. */
    fun installTime(e: AppEvent): Long? =
        Regex("(?:^|;)install=(\\d+)").find(e.note)?.groupValues?.get(1)?.toLongOrNull()

    /** The version an UPDATE came from, or null. */
    fun cameFrom(e: AppEvent): String? =
        Regex("(?:^|;)from=([^;]*)").find(e.note)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }

    /**
     * What to write when the app is opened, or null when nothing changed. [firstInstallTime] is when the
     * phone says this install began; it changes if the app is removed and installed again.
     */
    fun onLaunch(
        history: List<AppEvent>,
        now: Long,
        versionName: String,
        versionCode: Long,
        firstInstallTime: Long
    ): AppEvent? {
        val last = history.lastOrNull { it.kind in VERSION_KINDS }
            ?: return AppEvent(now, INSTALL, versionName, versionCode, "install=$firstInstallTime")
        val noted = installTime(last)
        return when {
            noted != null && noted != firstInstallTime ->
                AppEvent(now, REINSTALL, versionName, versionCode, "install=$firstInstallTime;from=${last.versionName}")
            last.versionCode != versionCode ->
                AppEvent(now, UPDATE, versionName, versionCode, "install=$firstInstallTime;from=${last.versionName}")
            else -> null
        }
    }

    /** The days (day numbers, see ProfileStats.dayNumber) on which an entry was added, from the history. */
    fun entryDays(history: List<AppEvent>): Set<Long> {
        val out = HashSet<Long>()
        for (e in history) {
            when (e.kind) {
                FIRST_ENTRY -> e.note.trim().toLongOrNull()?.let { out += it }
                SEED -> e.note.split(',').mapNotNullTo(out) { it.trim().toLongOrNull() }
            }
        }
        return out
    }

    /** The first moment recorded, or null for an empty history. */
    fun firstOpened(history: List<AppEvent>): Long? =
        history.firstOrNull { it.kind in VERSION_KINDS }?.time

    /** The events worth showing as "App history": installs, updates and reinstalls. */
    fun versionHistory(history: List<AppEvent>): List<AppEvent> = history.filter { it.kind in VERSION_KINDS }
}
