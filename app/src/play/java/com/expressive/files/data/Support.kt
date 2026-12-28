package com.expressive.files.data

import com.expressive.files.BuildConfig

/**
 * Play Store edition links & safe store intent builders generated dynamically from BuildConfig.APPLICATION_ID.
 * Excludes external payment, UPI, Buy Me a Coffee, and GitHub Sponsors links for Google Play compliance.
 */
object Support {
    const val entryTitle = "Share & feedback"
    const val entrySubtitle = "Share the app, review source, or report a bug"
    const val repository = "https://github.com/abhinaykuma/aerofiles"
    const val bugReport = "https://github.com/abhinaykuma/aerofiles/issues/new"

    val hasPublishedPlayListing: Boolean
        get() = BuildConfig.PLAY_STORE_URL.isNotBlank()

    val playStoreWebUrl: String
        get() = BuildConfig.PLAY_STORE_URL.ifBlank {
            "https://play.google.com/store/apps/details?id=${BuildConfig.APPLICATION_ID}"
        }

    val playStoreMarketUri: String
        get() = "market://details?id=${BuildConfig.APPLICATION_ID}"

    val shareText: String
        get() = if (hasPublishedPlayListing) {
            "Try AeroFiles, an offline-first Android file manager:\n$playStoreWebUrl"
        } else {
            "Try AeroFiles, an offline-first Material 3 file manager for Android:\n$repository"
        }
}
