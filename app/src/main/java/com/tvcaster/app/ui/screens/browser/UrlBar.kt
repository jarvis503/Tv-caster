package com.tvcaster.app.ui.screens.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tvcaster.app.ui.theme.Spacing
import com.tvcaster.app.ui.theme.TVCasterThemeTokens
import com.tvcaster.app.ui.theme.UrlBarShape
import com.tvcaster.app.util.UrlUtils
import kotlinx.coroutines.delay

@Composable
fun UrlBar(
    currentUrl: String,
    onSubmit: (String) -> Unit,
    onSearchEngineClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = TVCasterThemeTokens.colors
    val focusManager = LocalFocusManager.current
    var isFocused by remember { mutableStateOf(false) }
    var textValue by remember { mutableStateOf(TextFieldValue(currentUrl)) }

    LaunchedEffect(currentUrl, isFocused) {
        if (!isFocused && textValue.text != currentUrl) {
            textValue = TextFieldValue(currentUrl)
        }
    }

    LaunchedEffect(isFocused) {
        if (isFocused) {
            // Brief delay keeps the initial tap from collapsing full-text selection.
            delay(16)
            val current = textValue.text
            textValue = textValue.copy(selection = TextRange(0, current.length))
        }
    }

    val isHttps = UrlUtils.isHttps(currentUrl)
    val leadingIcon = when {
        currentUrl.isBlank() -> Icons.Rounded.Search
        isHttps -> Icons.Rounded.Lock
        else -> Icons.Rounded.Public
    }
    val leadingTint = when {
        isHttps -> colors.successGreen
        else -> colors.textSecondary
    }

    Row(
        modifier = modifier
            .height(44.dp)
            .clip(UrlBarShape)
            .background(colors.surfaceHigh)
            .padding(horizontal = Spacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = leadingIcon,
            contentDescription = "Search engine or security info",
            tint = leadingTint,
            modifier = Modifier
                .size(18.dp)
                .clickable(onClick = onSearchEngineClick)
        )

        Spacer(modifier = Modifier.width(Spacing.sm))

        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart
        ) {
            if (textValue.text.isEmpty()) {
                Text(
                    text = "search or type URL",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = textValue,
                onValueChange = { textValue = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.textPrimary),
                cursorBrush = SolidColor(colors.glowAmber),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Go
                ),
                keyboardActions = KeyboardActions(
                    onGo = {
                        val submitted = textValue.text
                        focusManager.clearFocus()
                        onSubmit(submitted)
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focusState ->
                        isFocused = focusState.isFocused
                    }
            )
        }

        if (isFocused && textValue.text.isNotEmpty()) {
            IconButton(
                onClick = { textValue = TextFieldValue("") },
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Clear URL",
                    tint = colors.textSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}
