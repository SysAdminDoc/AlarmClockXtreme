package com.sysadmindoc.alarmclock.service

/** The apps that get alarm events, as typed in Settings: package names with commas between them. */
object AutomationApps {
    const val MAX_CHARS = 512

    /** What a package name looks like, shown in the empty field. */
    const val EXAMPLE = "net.dinglisch.android.taskerm"
    private const val OWN_PREFIX = "com.sysadmindoc.alarmclock"
    private val PACKAGE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")
    private val SEPARATORS = Regex("[,;\\s]+")

    fun isPackageName(name: String): Boolean =
        PACKAGE.matches(name) && name != OWN_PREFIX && !name.startsWith("$OWN_PREFIX.")

    fun parse(typed: String): List<String> = entries(typed).filter(::isPackageName).distinct()

    /** The first entry that can't be an app, for the message under the field. */
    fun firstInvalid(typed: String): String? = entries(typed).firstOrNull { !isPackageName(it) }

    private fun entries(typed: String) = typed.split(SEPARATORS).filter { it.isNotEmpty() }
}
