package com.expressive.files.ui.screens

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.RateReview
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.expressive.files.BuildConfig
import com.expressive.files.data.Support
import com.expressive.files.ui.components.BouncyIconButton
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.motion.predictiveBackGesture

private fun Context.launchSafeIntent(intent: Intent, failure: String): Boolean {
    return try {
        startActivity(intent)
        true
    } catch (_: android.content.ActivityNotFoundException) {
        Toast.makeText(this, failure, Toast.LENGTH_LONG).show()
        false
    } catch (_: SecurityException) {
        Toast.makeText(this, failure, Toast.LENGTH_LONG).show()
        false
    }
}

@Composable
internal fun SupportEntry(onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    PlaySupportRow(
        title = Support.entryTitle,
        detail = Support.entrySubtitle,
        icon = Icons.Rounded.Favorite,
        tint = colors.tertiaryContainer,
        ink = colors.onTertiaryContainer,
        trailing = Icons.Rounded.ChevronRight,
        action = onOpen
    )
}

@Composable
private fun PlaySupportRow(
    title: String,
    detail: String,
    icon: ImageVector,
    tint: Color,
    ink: Color,
    trailing: ImageVector,
    action: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(colors.surfaceContainerLow)
            .bouncyClick(role = Role.Button, pressedScale = 0.97f, onClick = action)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier
                .size(44.dp)
                .background(tint, RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = ink)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Icon(trailing, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(19.dp))
    }
}

@Composable
private fun PlayThankYouCard() {
    val colors = MaterialTheme.colorScheme
    val arrival = remember { Animatable(0f) }
    LaunchedEffect(Unit) { arrival.animateTo(1f, MotionSpecs.smoothBouncySpring()) }
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(30.dp))
            .background(Brush.linearGradient(listOf(colors.primary, colors.primary, colors.tertiary)))
    ) {
        Canvas(Modifier.matchParentSize()) {
            val center = Offset(size.width * 0.94f, size.height * 0.06f)
            for (radius in listOf(58, 94, 130)) {
                drawCircle(colors.onPrimary.copy(alpha = 0.055f), radius.dp.toPx(), center)
            }
        }
        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier
                    .size(52.dp)
                    .graphicsLayer {
                        scaleX = 0.6f + 0.4f * arrival.value
                        scaleY = scaleX
                        rotationZ = -32f + 23f * arrival.value
                    }
                    .background(colors.onPrimary, RoundedCornerShape(18.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Favorite, contentDescription = null, tint = colors.primary, modifier = Modifier.size(30.dp))
            }
            Text(
                "Thanks for using AeroFiles",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = colors.onPrimary
            )
            Text(
                "Every feature in AeroFiles is free with zero ads, subscriptions, or paywalls. Your feedback helps improve stability and speed.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onPrimary
            )
        }
    }
}

@Composable
internal fun SupportScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val external = Icons.AutoMirrored.Rounded.OpenInNew

    fun openUrl(url: String, failureMessage: String = "Couldn’t open the link. Check your browser settings.") {
        context.launchSafeIntent(Intent(Intent.ACTION_VIEW, url.toUri()), failureMessage)
    }

    Surface(Modifier.fillMaxSize().predictiveBackGesture(onBack = onBack), color = colors.background) {
        Column(
            Modifier
                .safeDrawingPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BouncyIconButton(onClick = onBack, icon = Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                Text(
                    Support.entryTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() }
                )
            }
            PlayThankYouCard()
            Text(
                "Community & feedback",
                style = MaterialTheme.typography.titleMedium,
                color = colors.primary,
                modifier = Modifier.padding(top = 6.dp)
            )
            PlaySupportRow(
                title = "Share AeroFiles",
                detail = if (Support.hasPublishedPlayListing) {
                    "Send the Google Play link (${BuildConfig.APPLICATION_ID})"
                } else {
                    "Share project link (${BuildConfig.APPLICATION_ID})"
                },
                icon = Icons.Rounded.Share,
                tint = colors.primaryContainer,
                ink = colors.onPrimaryContainer,
                trailing = Icons.Rounded.ChevronRight
            ) {
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "AeroFiles for Android")
                    putExtra(Intent.EXTRA_TEXT, Support.shareText)
                }
                context.launchSafeIntent(Intent.createChooser(share, "Share AeroFiles"), "No sharing app available.")
            }
            if (Support.hasPublishedPlayListing) {
                PlaySupportRow(
                    title = "Rate on Google Play",
                    detail = "Leave a review on Google Play",
                    icon = Icons.Rounded.RateReview,
                    tint = colors.tertiaryContainer,
                    ink = colors.onTertiaryContainer,
                    trailing = external
                ) {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Support.playStoreMarketUri.toUri()))
                    } catch (_: android.content.ActivityNotFoundException) {
                        openUrl(Support.playStoreWebUrl, "Google Play listing could not be opened.")
                    } catch (_: SecurityException) {
                        openUrl(Support.playStoreWebUrl, "Google Play listing could not be opened.")
                    }
                }
            }
            PlaySupportRow(
                title = "View source code",
                detail = "Inspect the open-source repository on GitHub",
                icon = Icons.Rounded.Code,
                tint = colors.secondaryContainer,
                ink = colors.onSecondaryContainer,
                trailing = external
            ) {
                openUrl(Support.repository)
            }
            PlaySupportRow(
                title = "Report a bug",
                detail = "Public GitHub issue tracker — never post private files or personal data",
                icon = Icons.Rounded.BugReport,
                tint = colors.secondaryContainer,
                ink = colors.onSecondaryContainer,
                trailing = external
            ) {
                openUrl(Support.bugReport)
            }
            Text(
                "Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) • Google Play edition",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp)
            )
        }
    }
}
