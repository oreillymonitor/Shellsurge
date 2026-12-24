@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package io.github.lordofpolls.shellwave.desktop.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.lordofpolls.shellwave.core.GPLV3_SUMMARY
import io.github.lordofpolls.shellwave.core.SHELLSURGE_DESCRIPTION
import io.github.lordofpolls.shellwave.core.SHELLSURGE_RELEASES_URL
import io.github.lordofpolls.shellwave.core.SHELLSURGE_REPO_URL
import io.github.lordofpolls.shellwave.core.TERMUX_PINNED_COMMIT
import io.github.lordofpolls.shellwave.core.UPSTREAM_SHELLWAVE_ATTRIBUTION
import io.github.lordofpolls.shellwave.core.UPSTREAM_SHELLWAVE_FDROID_URL
import io.github.lordofpolls.shellwave.core.UPSTREAM_SHELLWAVE_PLAY_URL
import io.github.lordofpolls.shellwave.core.UPSTREAM_SHELLWAVE_REPO_URL
import io.github.lordofpolls.shellwave.core.UPSTREAM_SHELLWAVE_SPONSORS_URL
import io.github.lordofpolls.shellwave.core.UPSTREAM_SHELLWAVE_SUPPORT_NOTE
import io.github.lordofpolls.shellwave.shared.ui.resources.Res
import io.github.lordofpolls.shellwave.ui.design.ActionTrayChip
import io.github.lordofpolls.shellwave.ui.design.ChromeMonoFontFamily
import io.github.lordofpolls.shellwave.ui.design.MachineText
import io.github.lordofpolls.shellwave.ui.design.Wordmark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads the version baked into `/shellsurge-version.txt` by `:desktop:generateDesktopVersionResource`,
 * falling back to `jpackage.app-version` or `"dev"`.
 */
fun readDesktopAppVersion(): String {
    val fromResource = runCatching {
        DesktopAboutDialogMarker::class.java.classLoader
            ?.getResourceAsStream("shellsurge-version.txt")
            ?.bufferedReader(Charsets.UTF_8)
            ?.use { it.readText().trim() }
            ?.takeIf { it.isNotEmpty() }
    }.getOrNull()
    return fromResource
        ?: System.getProperty("jpackage.app-version")?.trim()?.takeIf { it.isNotEmpty() }
        ?: "dev"
}

private object DesktopAboutDialogMarker

private suspend fun loadSharedNoticeText(): String =
    withContext(Dispatchers.IO) {
        runCatching { Res.readBytes("files/notice.txt").decodeToString() }
            .getOrElse { "Unable to load bundled NOTICE file. See the NOTICE file in the source repository: $SHELLSURGE_REPO_URL" }
    }

private suspend fun loadSharedGplv3Text(): String =
    withContext(Dispatchers.IO) {
        runCatching { Res.readBytes("files/license_gplv3.txt").decodeToString() }
            .getOrElse { "Unable to load bundled GPLv3 licence text. See LICENSE in the source repository: $SHELLSURGE_REPO_URL" }
    }

@Composable
fun DesktopAboutDialog(
    version: String,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit,
    noticeLoader: suspend () -> String = ::loadSharedNoticeText,
    licenseLoader: suspend () -> String = ::loadSharedGplv3Text,
) {
    var noticeExpanded by remember { mutableStateOf(false) }
    var licenseExpanded by remember { mutableStateOf(false) }
    var noticeText by remember { mutableStateOf<String?>(null) }
    var licenseText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(noticeExpanded) {
        if (noticeExpanded && noticeText == null) {
            noticeText = noticeLoader()
        }
    }
    LaunchedEffect(licenseExpanded) {
        if (licenseExpanded && licenseText == null) {
            licenseText = licenseLoader()
        }
    }

    val versionBadge = if (version.isNotBlank() && version != "dev") {
        "v$version · Linux Desktop"
    } else {
        "Linux Desktop"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("About ShellSurge") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Wordmark()
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        MachineText(
                            text = versionBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
                Text(
                    text = SHELLSURGE_DESCRIPTION,
                    style = MaterialTheme.typography.bodyMedium,
                )

                // Built on Shellwave (upstream attribution + sponsor/store links)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Built on Shellwave",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = UPSTREAM_SHELLWAVE_ATTRIBUTION,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = UPSTREAM_SHELLWAVE_SUPPORT_NOTE,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalButton(
                                onClick = { onOpenUrl(UPSTREAM_SHELLWAVE_SPONSORS_URL) },
                            ) {
                                Text("Sponsor LordOfPolls")
                            }
                            ActionTrayChip(
                                label = "Shellwave on GitHub",
                                onClick = { onOpenUrl(UPSTREAM_SHELLWAVE_REPO_URL) },
                            )
                            ActionTrayChip(
                                label = "Google Play",
                                onClick = { onOpenUrl(UPSTREAM_SHELLWAVE_PLAY_URL) },
                            )
                            ActionTrayChip(
                                label = "F-Droid",
                                onClick = { onOpenUrl(UPSTREAM_SHELLWAVE_FDROID_URL) },
                            )
                        }
                    }
                }

                // Source Code & Releases (GPLv3 §6 written offer)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "Source code & releases",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Text(
                            text = "GPLv3 requires that anyone who receives this app also be told how to " +
                                "get the corresponding source code for the exact version they're running:",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        DesktopSettingsRow(
                            title = "Source code",
                            description = SHELLSURGE_REPO_URL,
                            chevron = true,
                            onClick = { onOpenUrl(SHELLSURGE_REPO_URL) },
                        )
                        DesktopSettingsDivider()
                        DesktopSettingsRow(
                            title = "Releases page",
                            description = SHELLSURGE_RELEASES_URL,
                            chevron = true,
                            onClick = { onOpenUrl(SHELLSURGE_RELEASES_URL) },
                        )
                    }
                }

                // Licence & vendored terminal engine
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Licence & vendored terminal engine",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Text(
                            text = GPLV3_SUMMARY,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = "The terminal-emulation engine (module :terminal-core) is vendored, " +
                                "with minimal changes, from the Termux project (termux/termux-app), " +
                                "licensed under GPLv3 only — the same licence as Shellwave itself. " +
                                "Pinned to upstream commit $TERMUX_PINNED_COMMIT; see NOTICE below " +
                                "and terminal-core/VENDORING.md in the source tree.",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = ChromeMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Expandable Third-party notices
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "Third-party notices",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { noticeExpanded = !noticeExpanded }) {
                                Text(if (noticeExpanded) "Hide" else "Show")
                            }
                        }
                        Text(
                            text = "Per-file attribution for the vendored engine, bundled fonts, and third-party libraries reproduced verbatim from NOTICE.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (noticeExpanded) {
                            Text(
                                text = noticeText ?: "Loading…",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = ChromeMonoFontFamily,
                            )
                        }
                    }
                }

                // Expandable Full GPLv3 text
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "Full licence text (GPLv3)",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { licenseExpanded = !licenseExpanded }) {
                                Text(if (licenseExpanded) "Hide" else "Show")
                            }
                        }
                        if (licenseExpanded) {
                            Text(
                                text = licenseText ?: "Loading…",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = ChromeMonoFontFamily,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}
