package com.expressive.files.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.expressive.files.data.ColorTag
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.motion.bouncyContentSize
import com.expressive.files.ui.theme.ExpressiveRadius
import com.expressive.files.ui.theme.LocalExpressiveCornerRadius

@Composable
fun BouncyButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
    leadingIcon: ImageVector? = null,
    text: String
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val cornerRadius by animateDpAsState(
        targetValue = if (isPressed) ExpressiveRadius.MorphPressed else 28.dp,
        animationSpec = MotionSpecs.effectsDpSpring(),
        label = "buttonCornerMorph"
    )
    val animatedBg by animateColorAsState(
        targetValue = if (enabled) containerColor else MaterialTheme.colorScheme.surfaceContainerHigh,
        animationSpec = MotionSpecs.colorSpring(),
        label = "buttonBgColor"
    )
    val animatedContent by animateColorAsState(
        targetValue = if (enabled) contentColor else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = MotionSpecs.colorSpring(),
        label = "buttonContentColor"
    )

    val shape = RoundedCornerShape(cornerRadius.coerceAtLeast(0.dp))

    Surface(
        modifier = modifier
            .clip(shape)
            .bouncyClick(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                onClick = onClick
            ),
        shape = shape,
        color = animatedBg,
        contentColor = animatedContent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun BouncyFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    dotColor: Color? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current

    val targetCorner = when {
        isPressed -> 12.dp
        selected -> ExpressiveRadius.MorphActive
        else -> 28.dp
    }
    val cornerRadius by animateDpAsState(
        targetValue = targetCorner,
        animationSpec = MotionSpecs.effectsDpSpring(),
        label = "chipCornerMorph"
    )
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = MotionSpecs.colorSpring(),
        label = "chipBg"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = MotionSpecs.colorSpring(),
        label = "chipContent"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
        } else {
            MaterialTheme.colorScheme.outlineVariant
        },
        animationSpec = MotionSpecs.colorSpring(),
        label = "chipBorder"
    )

    val shape = RoundedCornerShape(cornerRadius.coerceAtLeast(0.dp))

    Surface(
        modifier = modifier
            .clip(shape)
            .bouncyClick(
                role = Role.Checkbox,
                interactionSource = interactionSource,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            ),
        shape = shape,
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Spacer(modifier = Modifier.width(6.dp))
            } else if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1
            )
        }
    }
}

@Composable
fun BouncyFab(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    expanded: Boolean = label != null,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val cornerRadius by animateDpAsState(
        targetValue = if (isPressed) 16.dp else 29.dp,
        animationSpec = MotionSpecs.effectsDpSpring(),
        label = "fabCornerMorph"
    )

    val iconRotation by animateFloatAsState(
        targetValue = if (isPressed) 12f else 0f,
        animationSpec = MotionSpecs.expressiveSpring(visibilityThreshold = 0.1f),
        label = "fabIconTilt"
    )

    val shape = RoundedCornerShape(cornerRadius.coerceAtLeast(0.dp))
    val isCircularIconOnly = !expanded || label == null

    Surface(
        modifier = modifier
            .then(if (isCircularIconOnly) Modifier.size(58.dp) else Modifier)
            .clip(shape)
            .bouncyClick(
                pressedScale = 0.89f,
                role = Role.Button,
                interactionSource = interactionSource,
                onClick = onClick
            ),
        shape = shape,
        color = containerColor,
        contentColor = contentColor,
        tonalElevation = 2.dp,
        shadowElevation = 4.dp
    ) {
        if (isCircularIconOnly) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    modifier = Modifier
                        .size(24.dp)
                        .graphicsLayer { rotationZ = iconRotation }
                )
            }
        } else {
            Row(
                modifier = Modifier.padding(
                    horizontal = 20.dp,
                    vertical = 16.dp
                ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    modifier = Modifier
                        .size(24.dp)
                        .graphicsLayer { rotationZ = iconRotation }
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun BouncyIconButton(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    active: Boolean = false,
    size: Dp = 44.dp
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val cornerRadius by animateDpAsState(
        targetValue = when {
            isPressed -> 12.dp
            active -> 16.dp
            else -> size / 2
        },
        animationSpec = MotionSpecs.effectsDpSpring(),
        label = "iconBtnCorner"
    )
    val bg by animateColorAsState(
        targetValue = if (active) MaterialTheme.colorScheme.primaryContainer else containerColor,
        animationSpec = MotionSpecs.colorSpring(),
        label = "iconBtnBg"
    )
    val fg by animateColorAsState(
        targetValue = if (active) MaterialTheme.colorScheme.onPrimaryContainer else contentColor,
        animationSpec = MotionSpecs.colorSpring(),
        label = "iconBtnFg"
    )

    val shape = RoundedCornerShape(cornerRadius.coerceAtLeast(0.dp))

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(bg)
            .bouncyClick(
                role = Role.Button,
                interactionSource = interactionSource,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = fg,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
fun BouncySwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current

    val trackColor by animateColorAsState(
        targetValue = if (checked) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
        animationSpec = MotionSpecs.colorSpring(),
        label = "switchTrack"
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outline
        },
        animationSpec = MotionSpecs.colorSpring(),
        label = "switchBorder"
    )
    val thumbColor by animateColorAsState(
        targetValue = if (checked) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.outline
        },
        animationSpec = MotionSpecs.colorSpring(),
        label = "switchThumb"
    )

    val startPx = with(density) { 4.dp.toPx() }
    val endPx = with(density) { 26.dp.toPx() }
    val thumbTranslationPx by animateFloatAsState(
        targetValue = if (checked) endPx else startPx,
        animationSpec = MotionSpecs.smoothBouncySpring(visibilityThreshold = 0.5f),
        label = "switchThumbTranslation"
    )
    val thumbScale by animateFloatAsState(
        targetValue = when {
            isPressed -> 1.12f
            checked -> 1.0f
            else -> 0.78f
        },
        animationSpec = MotionSpecs.expressiveSpring(visibilityThreshold = 0.005f),
        label = "switchThumbScale"
    )

    Box(
        modifier = modifier
            .width(54.dp)
            .height(32.dp)
            .clip(CircleShape)
            .background(trackColor)
            .border(width = 1.5.dp, color = borderColor, shape = CircleShape)
            .bouncyClick(
                pressedScale = 0.94f,
                role = Role.Switch,
                interactionSource = interactionSource,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onCheckedChange(!checked)
                }
            ),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .graphicsLayer {
                    translationX = thumbTranslationPx
                    scaleX = thumbScale
                    scaleY = thumbScale
                }
                .clip(CircleShape)
                .background(thumbColor)
        )
    }
}

@Composable
fun BouncyProgressBar(
    fraction: Float,
    color: Color,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    height: Dp = 10.dp,
    modifier: Modifier = Modifier
) {
    val animatedFraction by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = MotionSpecs.smoothBouncySpring(visibilityThreshold = 0.002f),
        label = "progressFraction"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(trackColor)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .graphicsLayer {
                    scaleX = animatedFraction
                    transformOrigin = TransformOrigin(0f, 0.5f)
                }
                .clip(CircleShape)
                .background(color)
        )
    }
}

@Composable
fun BouncyExpandableCard(
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    header: @Composable () -> Unit,
    expandedContent: @Composable ColumnScope.() -> Unit
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = MotionSpecs.smoothBouncySpring(visibilityThreshold = 0.5f),
        label = "expandChevronRotation"
    )

    val corner = LocalExpressiveCornerRadius.current
    val shape = RoundedCornerShape(corner)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape),
        shape = shape,
        color = containerColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .bouncyClick(
                        pressedScale = 0.98f,
                        onClick = onToggleExpand
                    )
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    header()
                }
                Spacer(modifier = Modifier.width(12.dp))
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse" else "Expand",
                        modifier = Modifier.graphicsLayer { rotationZ = chevronRotation }
                    )
                }
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = expanded,
                enter = MotionSpecs.BouncyEnter,
                exit = MotionSpecs.BouncyExit
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, bottom = 20.dp)
                ) {
                    expandedContent()
                }
            }
        }
    }
}

@Composable
fun ColorTagBadge(
    tag: ColorTag,
    modifier: Modifier = Modifier
) {
    val tagColor = Color(tag.colorHex)
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = tagColor.copy(alpha = 0.16f),
        contentColor = tagColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(tagColor)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = tag.label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

data class ExpressiveNavDestination<T>(
    val route: T,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

/**
 * AeroFiles Expressive Navigation Bar supporting both Floating Pill and Docked styles
 * with GPU-only spring pill sliding and optional labels.
 */
@Composable
fun <T> ExpressiveNavigationBar(
    destinations: List<ExpressiveNavDestination<T>>,
    currentRoute: T,
    floating: Boolean,
    showLabels: Boolean = true,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val selectedIndex = destinations.indexOfFirst { it.route == currentRoute }.coerceAtLeast(0)
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current

    val outerHorizontalPadding by animateDpAsState(
        targetValue = if (floating) 16.dp else 0.dp,
        animationSpec = MotionSpecs.effectsDpSpring(),
        label = "navOuterPad"
    )
    val outerCorner by animateDpAsState(
        targetValue = if (floating) 32.dp else 0.dp,
        animationSpec = MotionSpecs.effectsDpSpring(),
        label = "navOuterCorner"
    )

    val containerShape = if (floating) {
        RoundedCornerShape(outerCorner.coerceAtLeast(0.dp))
    } else {
        RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (floating) {
                    Modifier
                        .navigationBarsPadding()
                        .padding(horizontal = outerHorizontalPadding.coerceAtLeast(0.dp), vertical = 10.dp)
                } else {
                    Modifier
                }
            )
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = containerShape,
            border = if (floating) {
                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f))
            } else {
                null
            },
            tonalElevation = if (floating) 4.dp else 0.dp,
            shadowElevation = if (floating) 8.dp else 0.dp
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (!floating) Modifier.navigationBarsPadding() else Modifier)
                    .padding(horizontal = 12.dp, vertical = if (showLabels) 10.dp else 8.dp)
                    .height(if (showLabels) 62.dp else 50.dp)
            ) {
                val itemWidth = maxWidth / destinations.size.coerceAtLeast(1)
                val pillWidth = (itemWidth - 10.dp).coerceAtLeast(56.dp)
                val targetPillXPx = with(density) {
                    (itemWidth * selectedIndex + (itemWidth - pillWidth) / 2f).toPx()
                }

                val animatedPillXPx by animateFloatAsState(
                    targetValue = targetPillXPx,
                    animationSpec = MotionSpecs.expressiveSpring(visibilityThreshold = 0.5f),
                    label = "navPillX"
                )

                Box(
                    modifier = Modifier
                        .graphicsLayer { translationX = animatedPillXPx }
                        .width(pillWidth)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer)
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    destinations.forEachIndexed { index, dest ->
                        val isSelected = index == selectedIndex
                        val iconScale by animateFloatAsState(
                            targetValue = if (isSelected) 1.14f else 1.0f,
                            animationSpec = MotionSpecs.expressiveSpring(visibilityThreshold = 0.005f),
                            label = "navIconScale_$index"
                        )
                        val contentColor by animateColorAsState(
                            targetValue = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            animationSpec = MotionSpecs.colorSpring(),
                            label = "navItemColor_$index"
                        )

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .bouncyClick(
                                    pressedScale = 0.92f,
                                    showIndication = false,
                                    role = Role.Tab,
                                    onClick = {
                                        if (!isSelected) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onSelect(dest.route)
                                        }
                                    }
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            CompositionLocalProvider(LocalContentColor provides contentColor) {
                                AnimatedContent(
                                    targetState = isSelected,
                                    transitionSpec = {
                                        MotionSpecs.PopEnter togetherWith MotionSpecs.PopExit
                                    },
                                    label = "navIconSwap_$index"
                                ) { selected ->
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label,
                                        modifier = Modifier
                                            .size(21.dp)
                                            .graphicsLayer {
                                                scaleX = iconScale
                                                scaleY = iconScale
                                            }
                                    )
                                }
                                if (showLabels) {
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = dest.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
