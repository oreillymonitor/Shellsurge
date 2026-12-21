package io.github.lordofpolls.shellwave.feature.settings

/** Parsed metadata for the latest GitHub Release of this repository. */
data class AppReleaseInfo(
    val tagName: String,
    val versionName: String,
    val releaseName: String,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val notesPreview: String?,
)
