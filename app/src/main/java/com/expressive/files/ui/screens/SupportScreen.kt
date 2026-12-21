package com.expressive.files.ui.screens

import androidx.core.net.toUri
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.expressive.files.data.Support
import com.expressive.files.ui.components.BouncyButton
import com.expressive.files.ui.components.BouncyFilterChip
import com.expressive.files.ui.components.BouncyIconButton
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.motion.predictiveBackGesture

private fun Context.launchSupport(intent: Intent, failure: String) {
    try {
        startActivity(intent)
    } catch (_: android.content.ActivityNotFoundException) {
        Toast.makeText(this, failure, Toast.LENGTH_LONG).show()
    } catch (_: SecurityException) {
        Toast.makeText(this, failure, Toast.LENGTH_LONG).show()
    }
}

@Composable
internal fun SupportEntry(onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    SupportRow(
        "Support AeroFiles", "Share the app or leave a tip", Icons.Rounded.Favorite,
        colors.tertiaryContainer, colors.onTertiaryContainer, Icons.Rounded.ChevronRight, onOpen
    )
}

@Composable
private fun SupportRow(
    title: String, detail: String, icon: ImageVector,
    tint: Color, ink: Color, trailing: ImageVector, action: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
            .background(colors.surfaceContainerLow)
            .bouncyClick(role = Role.Button, pressedScale = 0.97f, onClick = action)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.size(44.dp).background(tint, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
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
private fun ThankYouCard() {
    val colors = MaterialTheme.colorScheme
    val arrival = remember { Animatable(0f) }
    LaunchedEffect(Unit) { arrival.animateTo(1f, MotionSpecs.smoothBouncySpring()) }
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp))
        .background(Brush.linearGradient(listOf(colors.primary, colors.primary, colors.tertiary)))) {
        Canvas(Modifier.matchParentSize()) {
            val center = Offset(size.width * 0.94f, size.height * 0.06f)
            for (radius in listOf(58, 94, 130)) {
                drawCircle(colors.onPrimary.copy(alpha = 0.055f), radius.dp.toPx(), center)
            }
        }
        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(52.dp).graphicsLayer {
                scaleX = 0.6f + 0.4f * arrival.value
                scaleY = scaleX
                rotationZ = -32f + 23f * arrival.value
            }.background(colors.onPrimary, RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Favorite, contentDescription = null, tint = colors.primary, modifier = Modifier.size(30.dp))
            }
            Text("Thanks for using AeroFiles", style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold, color = colors.onPrimary)
            Text("I’m Abhinay. Your support helps me fix bugs and build new tools. Every feature is free, whether you contribute or not.",
                style = MaterialTheme.typography.bodyMedium, color = colors.onPrimary)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UpiOptions() {
    val context = LocalContext.current
    var choice by rememberSaveable { mutableStateOf("99") }
    var custom by rememberSaveable { mutableStateOf("") }
    val amount = if (choice == "Custom") custom else choice
    val link = Support.upiLink(Support.upiId, Support.payee, amount)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Choose a one-time tip", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("49", "99", "199", "499", "Custom").forEach { value ->
                BouncyFilterChip(selected = choice == value, onClick = { choice = value },
                    label = if (value == "Custom") value else "₹$value")
            }
        }
        if (choice == "Custom") {
            OutlinedTextField(
                value = custom, onValueChange = { if (it.length <= 9) custom = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                label = { Text("Amount in rupees") },
                isError = custom.isNotBlank() && link == null
            )
            if (custom.isNotBlank() && link == null) {
                Text("Enter a positive amount with up to two decimal places.", color = MaterialTheme.colorScheme.error)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(Support.payee, style = MaterialTheme.typography.titleSmall)
                Text(Support.upiId, style = MaterialTheme.typography.bodyMedium)
            }
            BouncyIconButton(onClick = {
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                clipboard?.setPrimaryClip(ClipData.newPlainText("AeroFiles UPI ID", Support.upiId))
                if (clipboard != null && android.os.Build.VERSION.SDK_INT < 33)
                    Toast.makeText(context, "UPI ID copied", Toast.LENGTH_SHORT).show()
            }, icon = Icons.Rounded.ContentCopy, contentDescription = "Copy UPI ID")
        }
        Text("Verify the recipient and amount in your UPI app before paying.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        BouncyButton(
            onClick = {
                if (link != null) context.launchSupport(Intent(Intent.ACTION_VIEW, link.toUri()),
                    "No UPI app available. You can copy the UPI ID instead.")
            },
            enabled = link != null,
            text = if (link == null) "Open UPI app" else "Continue with ₹$amount",
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
internal fun SupportScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var showUpi by rememberSaveable { mutableStateOf(false) }
    val external = Icons.AutoMirrored.Rounded.OpenInNew
    fun open(url: String) = context.launchSupport(Intent(Intent.ACTION_VIEW, url.toUri()),
        "Couldn’t open the link. Check your browser settings.")
    Surface(Modifier.fillMaxSize().predictiveBackGesture(onBack = onBack), color = colors.background) {
        Column(Modifier.safeDrawingPadding().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BouncyIconButton(onClick = onBack, icon = Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                Text("Support AeroFiles", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() })
            }
            ThankYouCard()
            Text("Spread the word", style = MaterialTheme.typography.titleMedium, color = colors.primary,
                modifier = Modifier.padding(top = 6.dp))
            SupportRow("Share AeroFiles", "Send a friend the download link", Icons.Rounded.Share,
                colors.primaryContainer, colors.onPrimaryContainer, Icons.Rounded.ChevronRight) {
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "AeroFiles for Android")
                    putExtra(Intent.EXTRA_TEXT, Support.shareText)
                }
                context.launchSupport(Intent.createChooser(share, "Share AeroFiles"), "No sharing app available.")
            }
            SupportRow("Star on GitHub", "Help others discover AeroFiles", Icons.Rounded.Star,
                colors.secondaryContainer, colors.onSecondaryContainer, external) { open(Support.repository) }
            Text("Optional contributions", style = MaterialTheme.typography.titleMedium, color = colors.primary,
                modifier = Modifier.padding(top = 6.dp))
            SupportRow("UPI", "One-time tip in Indian rupees", Icons.Rounded.CurrencyRupee,
                colors.tertiaryContainer, colors.onTertiaryContainer,
                if (showUpi) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore) { showUpi = !showUpi }
            AnimatedVisibility(showUpi, enter = MotionSpecs.BouncyEnter, exit = MotionSpecs.BouncyExit) {
                UpiOptions()
            }
            SupportRow("Buy Me a Coffee", "Leave a tip or a message", Icons.Rounded.LocalCafe,
                colors.secondaryContainer, colors.onSecondaryContainer, external) { open(Support.coffee) }
            SupportRow("GitHub Sponsors", "Opens my profile if sponsorships are unavailable", Icons.Rounded.Favorite,
                colors.primaryContainer, colors.onPrimaryContainer, external) { open(Support.sponsors) }
            Text("Payments happen outside AeroFiles. The app doesn’t collect payment details or track contributions.",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp))
        }
    }
}
