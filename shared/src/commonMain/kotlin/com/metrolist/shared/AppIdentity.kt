package com.metrolist.shared

/** What sets MetroQueue apart from an installed Metrolist. See docs/metroqueue-identity.md. */
object AppIdentity {
    const val NAME = "MetroQueue"
    const val REPOSITORY_URL = "https://github.com/Combustion-Robotics/metroqueue-kmp"
    const val REPOSITORY_API_URL = "https://api.github.com/repos/Combustion-Robotics/metroqueue-kmp"

    /** Reverse-DNS name for the desktop app's keyring entries, bus names and package metadata. */
    const val DESKTOP_APP_ID = "com.combustion.metroqueue.next"
}
