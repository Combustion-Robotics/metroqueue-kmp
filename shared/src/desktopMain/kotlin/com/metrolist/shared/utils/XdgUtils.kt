/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.utils

import java.io.File

/** Parent of every per-user directory, so MetroQueue never shares settings, logins or caches with an installed Metrolist. */
private const val USER_DIR_NAME = "metroqueue"

object XdgUtils {
    fun getXdgDataHome(): File = portable("data") ?: File(getSystemXdgDataHome(), USER_DIR_NAME)

    /** The user's real data home, for desktop integration that must stay visible to the system in portable mode. */
    fun getSystemXdgDataHome(): File = xdgHome("XDG_DATA_HOME", ".local/share")

    fun getXdgCacheHome(): File = portable("cache") ?: File(xdgHome("XDG_CACHE_HOME", ".cache"), USER_DIR_NAME)

    fun getXdgStateHome(): File = portable("state") ?: getSystemXdgStateHome()

    /** The user's own state directory, for data that must not live on portable media. */
    fun getSystemXdgStateHome(): File = File(xdgHome("XDG_STATE_HOME", ".local/state"), USER_DIR_NAME)

    fun getXdgConfigHome(): File = portable("config") ?: File(xdgHome("XDG_CONFIG_HOME", ".config"), USER_DIR_NAME)

    private fun portable(name: String): File? = PortableMode.directory?.let { File(it, name) }

    private fun xdgHome(
        variable: String,
        fallback: String,
    ): File {
        val env = System.getenv(variable)
        return if (env != null && File(env).isAbsolute) {
            File(env)
        } else {
            File(System.getProperty("user.home"), fallback)
        }
    }
}
