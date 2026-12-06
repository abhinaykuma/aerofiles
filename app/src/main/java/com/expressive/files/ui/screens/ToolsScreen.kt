package com.expressive.files.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CallMerge
import androidx.compose.material.icons.rounded.CallSplit
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expressive.files.data.FileManagerUiState
import com.expressive.files.data.ImageEditMode
import com.expressive.files.ui.components.BouncyButton
import com.expressive.files.ui.components.BouncyIconButton
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.theme.LocalExpressiveCornerRadius

enum class DocsToolCategory(val title: String) {
    CONVERT_TO_PDF("Convert to PDF"),
    CONVERT_FROM_PDF("Convert from PDF"),
    SECURITY_AND_ORGANIZE("Security & organize")
}

enum class DocsToolEntry(
    val label: String,
    val category: DocsToolCategory,
    val icon: ImageVector
) {
    IMAGE_TO_PDF("Image to PDF", DocsToolCategory.CONVERT_TO_PDF, Icons.Rounded.Image),
    WORD_TO_PDF("Word to PDF", DocsToolCategory.CONVERT_TO_PDF, Icons.Rounded.Description),
    EXCEL_TO_PDF("Excel to PDF", DocsToolCategory.CONVERT_TO_PDF, Icons.Rounded.TableChart),
    PPT_TO_PDF("PPT to PDF", DocsToolCategory.CONVERT_TO_PDF, Icons.Rounded.Slideshow),
    TXT_TO_PDF("TXT to PDF", DocsToolCategory.CONVERT_TO_PDF, Icons.Rounded.Article),
    HTML_TO_PDF("HTML to PDF", DocsToolCategory.CONVERT_TO_PDF, Icons.Rounded.Code),

    PDF_TO_WORD("PDF to Word", DocsToolCategory.CONVERT_FROM_PDF, Icons.Rounded.Description),
    PDF_TO_EXCEL("PDF to Excel", DocsToolCategory.CONVERT_FROM_PDF, Icons.Rounded.TableChart),
    PDF_TO_PPT("PDF to PPT", DocsToolCategory.CONVERT_FROM_PDF, Icons.Rounded.Slideshow),

    LOCK_PDF("Lock PDF", DocsToolCategory.SECURITY_AND_ORGANIZE, Icons.Rounded.Lock),
    UNLOCK_PDF("Unlock PDF", DocsToolCategory.SECURITY_AND_ORGANIZE, Icons.Rounded.LockOpen),
    EDIT_PDF("Edit PDF", DocsToolCategory.SECURITY_AND_ORGANIZE, Icons.Rounded.EditNote),
    SPLIT_PDF("Split PDF", DocsToolCategory.SECURITY_AND_ORGANIZE, Icons.Rounded.CallSplit),
    MERGE_PDF("Merge PDF", DocsToolCategory.SECURITY_AND_ORGANIZE, Icons.Rounded.CallMerge),
    PRINT_PDF("Print PDF", DocsToolCategory.SECURITY_AND_ORGANIZE, Icons.Rounded.Print)
}

/**
 * Categorized Tools Screen:
 * - Convert to PDF (Image, Word, Excel, PPT, TXT, HTML -> PDF)
 * - Convert from PDF (PDF -> Word, Excel, PPT)
 * - Security & organize (Lock, Unlock, Edit, Split, Merge, Print PDF)
 * - Image Edit Studio (Target KB Compressor, Pixel Compressor, Dimension Resizer)
 * - Utilities (APK Inspector, Automation Hub, Compress Docs)
 * - Security & Vault (Private AES-256 Vault + Lock Settings)
 * - Privacy Policy & Support Footer (On-Device Privacy Policy + Buy Me a Coffee + Signature)
 */
@Composable
fun ToolsScreen(
    state: FileManagerUiState,
    onLaunchDocumentScanner: () -> Unit,
    onOpenImageTool: (ImageEditMode) -> Unit,
    onOpenDocsTool: (DocsToolEntry) -> Unit,
    onOpenCompressDocs: () -> Unit,
    onOpenApkInspector: () -> Unit,
    onOpenAutomation: () -> Unit = {},
    onOpenVault: () -> Unit,
    onOpenVaultSettings: () -> Unit,
    onLockVault: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    modifier: Modifier = Modifier
) {
    val corner = LocalExpressiveCornerRadius.current
    val uriHandler = LocalUriHandler.current

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 128.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "tools_header", contentType = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Tools", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        text = "Scan with OCR, Docs, Images & Vault",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                BouncyIconButton(
                    onClick = onLaunchDocumentScanner,
                    icon = Icons.Rounded.DocumentScanner,
                    contentDescription = "Document Scanner with OCR",
                    active = true
                )
            }
        }

        // Category 1: PDF & Docs Studio (3 categorized 3-column grids)
        DocsToolCategory.entries.forEach { category ->
            val entries = DocsToolEntry.entries.filter { it.category == category }
            item(key = "cat_${category.name}", contentType = "cat_header") {
                Text(
                    text = category.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(start = 4.dp, top = 6.dp)
                )
            }

            item(key = "grid_${category.name}", contentType = "docs_grid") {
                DocsToolSectionGrid(
                    entries = entries,
                    onClick = onOpenDocsTool
                )
            }
        }

        // Category 2: Image Edit Studio
        item(key = "cat_image_edit", contentType = "cat_header") {
            ToolsCategoryLabel("Image Edit Studio")
        }

        item(key = "image_edit_tools", contentType = "card") {
            ToolTile(
                title = "Image Edit",
                subtitle = "Target KB • Pixel Scale • Dimension Resizer • Format Converter",
                icon = Icons.Rounded.PhotoLibrary,
                active = false,
                corner = corner,
                onClick = { onOpenImageTool(ImageEditMode.TARGET_KB) },
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Category 3: Utilities & Automation
        item(key = "cat_utilities", contentType = "cat_header") {
            ToolsCategoryLabel("Utilities")
        }

        item(key = "apk_automation_row", contentType = "grid") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ToolTile(
                        title = "APK Inspector",
                        subtitle = "Export & signatures",
                        icon = Icons.Rounded.Android,
                        active = false,
                        corner = corner,
                        onClick = onOpenApkInspector,
                        modifier = Modifier.weight(1f)
                    )
                    ToolTile(
                        title = "Automation Hub",
                        subtitle = "Smart rules, Drive & WhatsApp",
                        icon = Icons.Rounded.AutoFixHigh,
                        active = false,
                        corner = corner,
                        onClick = onOpenAutomation,
                        modifier = Modifier.weight(1f)
                    )
                }
                ToolTile(
                    title = "Compress Docs",
                    subtitle = "Shrink PDF, Excel & PPT to target KB size",
                    icon = Icons.Rounded.Compress,
                    active = false,
                    corner = corner,
                    onClick = onOpenCompressDocs,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Category 4: Vault
        item(key = "cat_security", contentType = "cat_header") {
            ToolsCategoryLabel("Security")
        }

        item(key = "vault_card", contentType = "vault") {
            val vs = state.vaultSettings
            val bioSummary = buildList {
                if (vs.useFingerprint) add("Fingerprint")
                if (vs.useFaceLock) add("Face Lock")
            }.joinToString(" + ")
            val lockSubtitle = when {
                state.isVaultUnlocked -> "Unlocked • Tap to browse"
                !vs.isConfigured -> "Tap to create PIN, Password or Pattern"
                bioSummary.isNotBlank() -> "${vs.lockType.label} • $bioSummary"
                else -> "Protected by ${vs.lockType.label} only"
            }

            Surface(
                shape = RoundedCornerShape(corner),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(corner))
                    .bouncyClick(pressedScale = 0.97f, onClick = onOpenVault)
            ) {
                Row(modifier = Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(if (state.isVaultUnlocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock, contentDescription = null)
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Vault", style = MaterialTheme.typography.titleMedium)
                        Text(text = lockSubtitle, style = MaterialTheme.typography.bodyMedium)
                    }
                    BouncyIconButton(
                        onClick = onOpenVaultSettings,
                        icon = Icons.Rounded.Security,
                        contentDescription = "Vault lock settings",
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        size = 40.dp
                    )
                    if (state.isVaultUnlocked) {
                        Spacer(modifier = Modifier.width(8.dp))
                        BouncyButton(
                            onClick = onLockVault,
                            text = "Lock",
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        // Category 5: Privacy Policy & Support
        item(key = "cat_privacy_support", contentType = "cat_header") {
            ToolsCategoryLabel("Privacy & Support")
        }

        item(key = "privacy_policy_card", contentType = "privacy") {
            Surface(
                shape = RoundedCornerShape(corner),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(corner))
                    .bouncyClick(pressedScale = 0.97f, onClick = onOpenPrivacyPolicy)
            ) {
                Row(
                    modifier = Modifier.padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Policy,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Privacy Policy • 100% On-Device", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Your entire files, indexing, and vault data remain strictly on your device. Tap to read our Privacy Policy.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Developer Support Footer
        item(key = "developer_footer", contentType = "footer") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .bouncyClick(pressedScale = 0.96f) {
                            runCatching {
                                uriHandler.openUri("https://buymeacoffee.com/abhinaykumh")
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.tertiaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LocalCafe,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = "Buy Me a Coffee", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Support AeroFiles development",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = "Open link",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Text(
                    text = "Made with time by Abhinay",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun DocsToolSectionGrid(
    entries: List<DocsToolEntry>,
    onClick: (DocsToolEntry) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        entries.chunked(3).forEach { rowEntries ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                rowEntries.forEach { entry ->
                    DocsGridTile(
                        entry = entry,
                        onClick = { onClick(entry) },
                        modifier = Modifier.weight(1f)
                    )
                }
                repeat(3 - rowEntries.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun DocsGridTile(
    entry: DocsToolEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isHighlighted = entry == DocsToolEntry.IMAGE_TO_PDF
    val badgeBg = if (isHighlighted) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
    }
    val iconTint = when {
        isHighlighted -> MaterialTheme.colorScheme.onPrimary
        entry.category == DocsToolCategory.CONVERT_FROM_PDF -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.primary
    }
    val tileShape = RoundedCornerShape(18.dp)

    Surface(
        shape = tileShape,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = modifier
            .clip(tileShape)
            .bouncyClick(pressedScale = 0.94f, onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(badgeBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = entry.icon,
                    contentDescription = entry.label,
                    tint = iconTint,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = entry.label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ToolsCategoryLabel(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 6.dp)
    )
}

@Composable
private fun ToolTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    active: Boolean,
    corner: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(corner),
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
            .clip(RoundedCornerShape(corner))
            .bouncyClick(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Box(
                modifier = Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = title, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
