package com.tvcaster.app.ui.components

import android.animation.ValueAnimator
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tvcaster.app.ui.theme.TVCasterThemeTokens

@Composable
fun GlowIcon(
    sourceCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = TVCasterThemeTokens.colors
    val isActive = sourceCount > 0
    val animationsEnabled = remember { ValueAnimator.areAnimatorsEnabled() }

    val scaleState: State<Float>?
    val alphaState: State<Float>?
    if (isActive && animationsEnabled) {
        val transition = rememberInfiniteTransition(label = "glow_pulse")
        scaleState = transition.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.15f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "glow_scale"
        )
        alphaState = transition.animateFloat(
            initialValue = 0.6f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "glow_alpha"
        )
    } else {
        scaleState = null
        alphaState = null
    }
    val iconTint = if (isActive) colors.glowAmber else colors.textSecondary
    val description = if (isActive) {
        "$sourceCount video sources detected"
    } else {
        "No videos detected"
    }

    Box(
        modifier = modifier
            .size(44.dp)
            .semantics { contentDescription = description }
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        if (isActive) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .graphicsLayer {
                        val s = scaleState?.value ?: 1.0f
                        scaleX = s
                        scaleY = s
                        alpha = alphaState?.value ?: 1.0f
                    }
                    .background(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                colors.glowAmber.copy(alpha = 0.36f),
                                colors.glowAmber.copy(alpha = 0.10f),
                                Color.Transparent
                            )
                        ),
                        shape = CircleShape
                    )
            )
        }

        Icon(
            imageVector = Icons.Rounded.PlayArrow,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier
                .size(26.dp)
                .graphicsLayer {
                    val s = if (isActive) (scaleState?.value ?: 1.0f) else 1.0f
                    scaleX = s
                    scaleY = s
                    alpha = if (isActive) (alphaState?.value ?: 1.0f) else 0.75f
                }
        )

        if (isActive) {
            Surface(
                shape = CircleShape,
                color = colors.glowAmber,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-2).dp, y = 4.dp)
            ) {
                Text(
                    text = if (sourceCount > 99) "99+" else sourceCount.toString(),
                    color = Color(0xFF1A1200),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
        }
    }
}
