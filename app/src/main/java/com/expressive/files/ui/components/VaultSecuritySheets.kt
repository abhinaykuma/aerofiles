package com.expressive.files.ui.components

import android.content.pm.PackageManager
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Grid3x3
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.Pin
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.expressive.files.data.security.VaultUnlockAttemptResult
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.expressive.files.data.VaultAuthType
import com.expressive.files.data.VaultSecuritySettings
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.motion.predictiveBackGesture
import kotlin.math.hypot

@Composable
fun VaultSetupSheetContent(
    currentSettings: VaultSecuritySettings,
    isChanging: Boolean,
    onSave: (
        lockType: VaultAuthType,
        newSecret: String?,
        useFingerprint: Boolean,
        useFaceLock: Boolean
    ) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val pm = context.packageManager
    val biometricManager = remember { BiometricManager.from(context) }

    val hasStrongBio = biometricManager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
        BiometricManager.BIOMETRIC_SUCCESS
    val hasWeakBio = biometricManager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
        BiometricManager.BIOMETRIC_SUCCESS
    val hasFingerprintHw = pm.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT) || hasStrongBio
    val hasFaceHw = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && pm.hasSystemFeature(PackageManager.FEATURE_FACE)) ||
        hasWeakBio

    var selectedType by remember(currentSettings) {
        mutableStateOf(
            if (currentSettings.lockType != VaultAuthType.NONE) currentSettings.lockType else VaultAuthType.PIN
        )
    }
    var useFingerprint by remember(currentSettings) {
        mutableStateOf(
            if (currentSettings.isConfigured) currentSettings.useFingerprint else hasFingerprintHw
        )
    }
    var useFaceLock by remember(currentSettings) {
        mutableStateOf(
            if (currentSettings.isConfigured) currentSettings.useFaceLock else false
        )
    }

    var primarySecret by remember { mutableStateOf("") }
    var confirmSecret by remember { mutableStateOf("") }
    var confirmStep by remember { mutableStateOf(false) }
    var passwordVisible by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.tertiaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onTertiaryContainer
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isChanging && currentSettings.isConfigured) "Vault Lock Settings" else "Create Private Vault Lock",
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = "Set a PIN, Password, or Pattern. Fingerprint & Face Lock are optional.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Method Selector Chips: PIN / Password / Pattern
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                Triple(VaultAuthType.PIN, "PIN", Icons.Rounded.Pin),
                Triple(VaultAuthType.PASSWORD, "Password", Icons.Rounded.Password),
                Triple(VaultAuthType.PATTERN, "Pattern", Icons.Rounded.Grid3x3)
            ).forEach { (type, label, icon) ->
                BouncyFilterChip(
                    selected = selectedType == type,
                    onClick = {
                        selectedType = type
                        primarySecret = ""
                        confirmSecret = ""
                        confirmStep = false
                        errorMessage = null
                    },
                    label = label,
                    leadingIcon = icon,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Credential Input Area
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                when (selectedType) {
                    VaultAuthType.PIN -> {
                        val activeValue = if (confirmStep) confirmSecret else primarySecret
                        Text(
                            text = when {
                                isChanging && currentSettings.isConfigured && primarySecret.isEmpty() && !confirmStep ->
                                    "Enter new PIN (or leave blank to keep current PIN)"
                                confirmStep -> "Re-enter PIN to confirm"
                                else -> "Enter 4–8 digit PIN"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        VaultPinDotsRow(length = activeValue.length)
                        VaultPinPad(
                            onDigit = { digit ->
                                errorMessage = null
                                if (confirmStep) {
                                    if (confirmSecret.length < 8) confirmSecret += digit
                                } else {
                                    if (primarySecret.length < 8) primarySecret += digit
                                }
                            },
                            onBackspace = {
                                errorMessage = null
                                if (confirmStep) {
                                    if (confirmSecret.isNotEmpty()) confirmSecret = confirmSecret.dropLast(1)
                                } else {
                                    if (primarySecret.isNotEmpty()) primarySecret = primarySecret.dropLast(1)
                                }
                            },
                            onClear = {
                                errorMessage = null
                                if (confirmStep) confirmSecret = "" else primarySecret = ""
                            }
                        )
                        if (!confirmStep && primarySecret.length >= 4) {
                            BouncyButton(
                                onClick = {
                                    confirmStep = true
                                    confirmSecret = ""
                                    errorMessage = null
                                },
                                text = "Next: Confirm PIN",
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    VaultAuthType.PASSWORD -> {
                        OutlinedTextField(
                            value = primarySecret,
                            onValueChange = {
                                primarySecret = it
                                errorMessage = null
                            },
                            label = {
                                Text(
                                    if (isChanging && currentSettings.isConfigured && selectedType == currentSettings.lockType)
                                        "New password (optional)"
                                    else "Create password (min 4 chars)"
                                )
                            },
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Icon(
                                        imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = "Toggle visibility"
                                    )
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = confirmSecret,
                            onValueChange = {
                                confirmSecret = it
                                errorMessage = null
                            },
                            label = { Text("Confirm password") },
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    VaultAuthType.PATTERN -> {
                        Text(
                            text = when {
                                confirmStep -> "Draw pattern again to confirm"
                                primarySecret.isNotEmpty() -> "Pattern recorded (${primarySecret.split(',').size} dots)"
                                isChanging && currentSettings.isConfigured && selectedType == currentSettings.lockType ->
                                    "Draw new pattern (or leave unchanged)"
                                else -> "Connect at least 4 dots"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        VaultPatternGrid(
                            onPatternComplete = { seq ->
                                errorMessage = null
                                if (seq.size < 4) {
                                    errorMessage = "Connect at least 4 dots"
                                    return@VaultPatternGrid
                                }
                                val encoded = seq.joinToString(",")
                                if (!confirmStep) {
                                    primarySecret = encoded
                                    confirmStep = true
                                } else {
                                    confirmSecret = encoded
                                    if (confirmSecret != primarySecret) {
                                        errorMessage = "Patterns didn't match. Draw again."
                                        confirmSecret = ""
                                    }
                                }
                            }
                        )
                        if (primarySecret.isNotEmpty() || confirmStep) {
                            BouncyButton(
                                onClick = {
                                    primarySecret = ""
                                    confirmSecret = ""
                                    confirmStep = false
                                    errorMessage = null
                                },
                                text = "Redraw Pattern",
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    VaultAuthType.NONE -> Unit
                }
            }
        }

        // Optional Fingerprint & Face Lock Toggles
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Biometric Unlock Options", style = MaterialTheme.typography.titleSmall)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Rounded.Fingerprint, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Use Fingerprint", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Text(
                            text = if (hasFingerprintHw) "Quick fingerprint unlock alongside ${selectedType.label}" else "Enable if supported by device",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    BouncySwitch(
                        checked = useFingerprint,
                        onCheckedChange = { useFingerprint = it }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Rounded.Face, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Use Face Lock", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Text(
                            text = if (hasFaceHw) "Allow Face Unlock alongside ${selectedType.label}" else "Disable to skip face authentication",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    BouncySwitch(
                        checked = useFaceLock,
                        onCheckedChange = { useFaceLock = it }
                    )
                }
            }
        }

        // Hardware Key-Loss Notice
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "Hardware Key Notice: Vault encryption keys are bound to Android Keystore with cloud backup disabled. Uninstalling AeroFiles or factory-resetting this device will make encrypted Vault files permanently unrecoverable.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }

        errorMessage?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            BouncyButton(
                onClick = onCancel,
                text = "Cancel",
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            BouncyButton(
                onClick = {
                    val keepingExistingSecret = isChanging &&
                        currentSettings.isConfigured &&
                        selectedType == currentSettings.lockType &&
                        primarySecret.isEmpty()

                    if (keepingExistingSecret) {
                        onSave(selectedType, null, useFingerprint, useFaceLock)
                        return@BouncyButton
                    }

                    when (selectedType) {
                        VaultAuthType.PIN -> {
                            if (primarySecret.length < 4) {
                                errorMessage = "Enter at least a 4-digit PIN"
                            } else if (!confirmStep) {
                                confirmStep = true
                                confirmSecret = ""
                            } else if (primarySecret != confirmSecret) {
                                errorMessage = "PINs do not match"
                                confirmSecret = ""
                            } else {
                                onSave(VaultAuthType.PIN, primarySecret, useFingerprint, useFaceLock)
                            }
                        }

                        VaultAuthType.PASSWORD -> {
                            if (primarySecret.length < 4) {
                                errorMessage = "Password must be at least 4 characters"
                            } else if (primarySecret != confirmSecret) {
                                errorMessage = "Passwords do not match"
                            } else {
                                onSave(VaultAuthType.PASSWORD, primarySecret, useFingerprint, useFaceLock)
                            }
                        }

                        VaultAuthType.PATTERN -> {
                            if (primarySecret.isEmpty()) {
                                errorMessage = "Draw a pattern of at least 4 dots"
                            } else if (confirmSecret != primarySecret) {
                                errorMessage = "Draw the same pattern again to confirm"
                            } else {
                                onSave(VaultAuthType.PATTERN, primarySecret, useFingerprint, useFaceLock)
                            }
                        }

                        VaultAuthType.NONE -> Unit
                    }
                },
                text = if (isChanging) "Save Vault Lock" else "Save & Open Vault",
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
fun VaultUnlockFullScreen(
    settings: VaultSecuritySettings,
    onVerifyCredential: suspend (String) -> VaultUnlockAttemptResult,
    onTriggerBiometric: () -> Unit,
    onCancel: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var enteredPin by remember(settings.lockType) { mutableStateOf("") }
    var enteredPassword by remember(settings.lockType) { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isVerifying by remember { mutableStateOf(false) }
    var remaining by remember(settings) { mutableLongStateOf(settings.remainingMs()) }
    LaunchedEffect(settings) {
        while (remaining > 0L) {
            delay(500L)
            remaining = settings.remainingMs()
        }
    }
    val remainingLockoutSec = (remaining + 999L) / 1000L
    val isLockedOut = remaining > 0L

    fun submitCandidate(candidate: String, clearInput: () -> Unit) {
        if (isVerifying || isLockedOut) return
        scope.launch {
            isVerifying = true
            try {
                when (val result = onVerifyCredential(candidate)) {
                    VaultUnlockAttemptResult.Success -> {
                        errorMessage = null
                        clearInput()
                    }
                    is VaultUnlockAttemptResult.Invalid -> {
                        clearInput()
                        errorMessage = if (result.attemptsUntilLockout > 0) {
                            "Incorrect ${settings.lockType.label}. ${result.attemptsUntilLockout} attempt(s) left before cooldown."
                        } else {
                            "Incorrect ${settings.lockType.label}."
                        }
                    }
                    is VaultUnlockAttemptResult.LockedOut -> {
                        clearInput()
                        remaining = result.remainingMs
                        errorMessage = null
                    }
                }
            } finally {
                isVerifying = false
            }
        }
    }

    val canvasBg = Color(0xFF07090F)
    val padSurface = Color(0xFF141824)
    val accentBlue = MaterialTheme.colorScheme.primary
    val textPrimary = Color(0xFFF3F6FC)
    val textMuted = Color(0xFF9BA4B5)

    Surface(
        color = canvasBg,
        contentColor = textPrimary,
        modifier = Modifier
            .fillMaxSize()
            .zIndex(58f)
            .predictiveBackGesture(onBack = onCancel)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Surface(
                    shape = CircleShape,
                    color = padSurface,
                    contentColor = textPrimary,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .bouncyClick(pressedScale = 0.9f, onClick = onCancel)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close Vault Unlock")
                    }
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(padSurface),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = accentBlue,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Text(
                    text = "Vault",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = textPrimary
                )
                Text(
                    text = "Enter your ${settings.lockType.label} to unlock",
                    style = MaterialTheme.typography.bodyMedium,
                    color = textMuted
                )

                Spacer(modifier = Modifier.height(6.dp))

                when (settings.lockType) {
                    VaultAuthType.PIN -> {
                        VaultPinDotsRow(length = enteredPin.length, darkCanvas = true)
                        Spacer(modifier = Modifier.height(8.dp))
                        VaultPinPad(
                            darkLarge = true,
                            onDigit = { d ->
                                if (!isLockedOut && !isVerifying) {
                                    errorMessage = null
                                    if (enteredPin.length < 8) {
                                        enteredPin += d
                                    }
                                }
                            },
                            onBackspace = {
                                errorMessage = null
                                if (enteredPin.isNotEmpty()) enteredPin = enteredPin.dropLast(1)
                            },
                            onClear = {
                                errorMessage = null
                                enteredPin = ""
                            }
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        BouncyButton(
                            onClick = { submitCandidate(enteredPin) { enteredPin = "" } },
                            enabled = enteredPin.length >= 4 && !isLockedOut && !isVerifying,
                            text = if (isVerifying) "Checking…" else "Unlock Vault",
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    VaultAuthType.PASSWORD -> {
                        OutlinedTextField(
                            value = enteredPassword,
                            onValueChange = {
                                enteredPassword = it
                                errorMessage = null
                            },
                            enabled = !isLockedOut && !isVerifying,
                            label = { Text("Vault password", color = textMuted) },
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Icon(
                                        imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = "Toggle password",
                                        tint = textMuted
                                    )
                                }
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = textPrimary,
                                unfocusedTextColor = textPrimary,
                                focusedBorderColor = accentBlue,
                                unfocusedBorderColor = Color(0xFF2B3245),
                                focusedContainerColor = padSurface,
                                unfocusedContainerColor = padSurface
                            ),
                            singleLine = true,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        BouncyButton(
                            onClick = { submitCandidate(enteredPassword) { enteredPassword = "" } },
                            enabled = enteredPassword.isNotBlank() && !isLockedOut && !isVerifying,
                            text = if (isVerifying) "Checking…" else "Unlock Vault",
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    VaultAuthType.PATTERN -> {
                        VaultPatternGrid(
                            darkCanvas = true,
                            onPatternComplete = { seq ->
                                if (!isLockedOut && !isVerifying) {
                                    submitCandidate(seq.joinToString(",")) {}
                                }
                            }
                        )
                    }

                    VaultAuthType.NONE -> Unit
                }

                if (isLockedOut) {
                    val mins = remainingLockoutSec / 60L
                    val secs = remainingLockoutSec % 60L
                    Text(
                        text = String.format(
                            java.util.Locale.US,
                            "Too many failed attempts. Try again in %02d:%02d",
                            mins,
                            secs
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                } else {
                    errorMessage?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (!isLockedOut && (settings.useFingerprint || settings.useFaceLock)) {
                    val bioText = when {
                        settings.useFingerprint && settings.useFaceLock -> "Use Fingerprint / Face Lock"
                        settings.useFingerprint -> "Use Fingerprint"
                        else -> "Use Face Lock"
                    }
                    BouncyButton(
                        onClick = onTriggerBiometric,
                        leadingIcon = if (settings.useFingerprint) Icons.Rounded.Fingerprint else Icons.Rounded.Face,
                        text = bioText,
                        containerColor = padSurface,
                        contentColor = textPrimary,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun VaultPinDotsRow(length: Int, darkCanvas: Boolean = false) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(vertical = 6.dp)
    ) {
        val slots = length.coerceAtLeast(4).coerceAtMost(8)
        for (i in 0 until slots) {
            val filled = i < length
            Box(
                modifier = Modifier
                    .size(if (darkCanvas) 16.dp else 14.dp)
                    .clip(CircleShape)
                    .background(
                        if (filled) MaterialTheme.colorScheme.primary
                        else if (darkCanvas) Color(0xFF1A2030)
                        else MaterialTheme.colorScheme.surfaceContainerHighest
                    )
                    .border(
                        1.8.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = if (filled) 1f else 0.45f),
                        CircleShape
                    )
            )
        }
    }
}

@Composable
private fun VaultPinPad(
    darkLarge: Boolean = false,
    onDigit: (String) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit
) {
    val rows = listOf(
        listOf("1", "2", "3"),
        listOf("4", "5", "6"),
        listOf("7", "8", "9"),
        listOf("CLR", "0", "DEL")
    )
    val btnColor = if (darkLarge) Color(0xFF141926) else MaterialTheme.colorScheme.surfaceContainerHigh
    val actionColor = if (darkLarge) Color(0xFF1D2436) else MaterialTheme.colorScheme.surfaceContainerHighest
    val contentCol = if (darkLarge) Color(0xFFF3F6FC) else MaterialTheme.colorScheme.onSurface
    val btnWidth = if (darkLarge) 92.dp else 76.dp
    val btnHeight = if (darkLarge) 72.dp else 52.dp
    val rowGap = if (darkLarge) 14.dp else 10.dp

    Column(
        verticalArrangement = Arrangement.spacedBy(if (darkLarge) 12.dp else 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth()
    ) {
        rows.forEach { row ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(rowGap),
                verticalAlignment = Alignment.CenterVertically
            ) {
                row.forEach { key ->
                    val isUtility = key == "CLR" || key == "DEL"
                    Surface(
                        shape = CircleShape,
                        color = if (isUtility) actionColor else btnColor,
                        contentColor = contentCol,
                        modifier = Modifier
                            .size(width = btnWidth, height = btnHeight)
                            .clip(CircleShape)
                            .bouncyClick(pressedScale = 0.88f) {
                                when (key) {
                                    "CLR" -> onClear()
                                    "DEL" -> onBackspace()
                                    else -> onDigit(key)
                                }
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            when (key) {
                                "CLR" -> Text(
                                    "Clear",
                                    style = if (darkLarge) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                "DEL" -> Icon(
                                    Icons.AutoMirrored.Rounded.Backspace,
                                    contentDescription = "Backspace",
                                    modifier = Modifier.size(if (darkLarge) 24.dp else 20.dp)
                                )
                                else -> Text(
                                    key,
                                    fontSize = if (darkLarge) 26.sp else 18.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VaultPatternGrid(
    darkCanvas: Boolean = false,
    onPatternComplete: (List<Int>) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var activeNodes by remember { mutableStateOf<List<Int>>(emptyList()) }
    var dragPos by remember { mutableStateOf<Offset?>(null) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val trackColor = if (darkCanvas) Color(0xFF283044) else MaterialTheme.colorScheme.surfaceContainerHighest
    val activeDotFill = MaterialTheme.colorScheme.primaryContainer

    Box(
        modifier = Modifier
            .fillMaxWidth(if (darkCanvas) 0.84f else 0.74f)
            .aspectRatio(1f)
            .clip(RoundedCornerShape(24.dp))
            .background(if (darkCanvas) Color(0xFF141926) else MaterialTheme.colorScheme.surfaceContainerLow)
            .pointerInput(Unit) {
                val centers = Array(9) { idx ->
                    val col = idx % 3
                    val row = idx / 3
                    val cellW = size.width / 3f
                    val cellH = size.height / 3f
                    Offset(cellW * col + cellW / 2f, cellH * row + cellH / 2f)
                }
                val hitRadius = (size.width / 6f) * 0.85f

                fun hitTest(pt: Offset): Int? {
                    for (i in 0 until 9) {
                        if (hypot(pt.x - centers[i].x, pt.y - centers[i].y) <= hitRadius) {
                            return i
                        }
                    }
                    return null
                }

                detectDragGestures(
                    onDragStart = { start ->
                        dragPos = start
                        val first = hitTest(start)
                        activeNodes = if (first != null) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            listOf(first)
                        } else emptyList()
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val pos = change.position
                        dragPos = pos
                        val hit = hitTest(pos)
                        if (hit != null && hit !in activeNodes) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            activeNodes = activeNodes + hit
                        }
                    },
                    onDragEnd = {
                        dragPos = null
                        if (activeNodes.isNotEmpty()) {
                            onPatternComplete(activeNodes)
                        }
                        activeNodes = emptyList()
                    },
                    onDragCancel = {
                        dragPos = null
                        activeNodes = emptyList()
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val centers = Array(9) { idx ->
                val col = idx % 3
                val row = idx / 3
                val cellW = size.width / 3f
                val cellH = size.height / 3f
                Offset(cellW * col + cellW / 2f, cellH * row + cellH / 2f)
            }

            if (activeNodes.size > 1) {
                for (i in 0 until activeNodes.lastIndex) {
                    drawLine(
                        color = primaryColor,
                        start = centers[activeNodes[i]],
                        end = centers[activeNodes[i + 1]],
                        strokeWidth = 8.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
            val currentDrag = dragPos
            if (activeNodes.isNotEmpty() && currentDrag != null) {
                drawLine(
                    color = primaryColor.copy(alpha = 0.55f),
                    start = centers[activeNodes.last()],
                    end = currentDrag,
                    strokeWidth = 6.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            for (i in 0 until 9) {
                val selected = i in activeNodes
                drawCircle(
                    color = if (selected) activeDotFill else trackColor,
                    radius = if (selected) 20.dp.toPx() else 13.dp.toPx(),
                    center = centers[i]
                )
                drawCircle(
                    color = if (selected) primaryColor else primaryColor.copy(alpha = 0.45f),
                    radius = if (selected) 8.dp.toPx() else 5.dp.toPx(),
                    center = centers[i]
                )
            }
        }
    }
}
