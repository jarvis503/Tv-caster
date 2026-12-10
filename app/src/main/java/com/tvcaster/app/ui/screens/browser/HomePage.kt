package com.tvcaster.app.ui.screens.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tvcaster.app.data.BookmarkEntity
import com.tvcaster.app.data.HistoryEntryEntity
import com.tvcaster.app.ui.theme.SheetCardShape
import com.tvcaster.app.ui.theme.Spacing
import com.tvcaster.app.ui.theme.TVCasterThemeTokens
import com.tvcaster.app.util.SearchEngine
import com.tvcaster.app.util.UrlUtils

data class HomeShortcut(
    val title: String,
    val url: String,
    val badgeText: String,
    val badgeColor: Color
)

private val defaultShortcuts = listOf(
    HomeShortcut("Google", "https://www.google.com", "G", Color(0xFF4285F4)),
    HomeShortcut("YouTube", "https://m.youtube.com", "YT", Color(0xFFFF0033)),
    HomeShortcut("DuckDuckGo", "https://duckduckgo.com", "D", Color(0xFFDE5833)),
    HomeShortcut("Wikipedia", "https://en.wikipedia.org", "W", Color(0xFF6B7280)),
    HomeShortcut("Dailymotion", "https://www.dailymotion.com", "DM", Color(0xFF0066DC)),
    HomeShortcut("Internet Archive", "https://archive.org", "IA", Color(0xFF4B5563)),
    HomeShortcut("Vimeo", "https://vimeo.com", "V", Color(0xFF1AB7EA)),
    HomeShortcut("Reddit", "https://www.reddit.com", "R", Color(0xFFFF4500))
)

@Composable
fun HomePage(
    searchEngine: SearchEngine,
    bookmarks: List<BookmarkEntity> = emptyList(),
    mostVisited: List<HistoryEntryEntity> = emptyList(),
    recentVideos: List<HistoryEntryEntity> = emptyList(),
    onSubmitQuery: (String) -> Unit,
    onOpenShortcut: (String) -> Unit,
    onSelectSearchEngine: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = TVCasterThemeTokens.colors

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.lg, vertical = Spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(Spacing.md))

        Icon(
            imageVector = Icons.Rounded.Public,
            contentDescription = null,
            tint = colors.glowAmber,
            modifier = Modifier.size(40.dp)
        )
        Spacer(modifier = Modifier.height(Spacing.sm))
        Text(
            text = "TV Caster",
            style = MaterialTheme.typography.titleLarge,
            color = colors.textPrimary
        )
        Spacer(modifier = Modifier.height(Spacing.xs))
        Text(
            text = "Browse a video site, press play, then tap the glowing icon to cast.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(Spacing.lg))

        UrlBar(
            currentUrl = "",
            onSubmit = onSubmitQuery,
            onSearchEngineClick = onSelectSearchEngine,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(Spacing.sm))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(SheetCardShape)
                .clickable(onClick = onSelectSearchEngine)
                .padding(horizontal = Spacing.sm, vertical = Spacing.xs)
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = " Search engine: ${searchEngine.label}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
        }

        Spacer(modifier = Modifier.height(Spacing.xl))

        val gridTiles = if (bookmarks.isNotEmpty()) {
            bookmarks.map { bm ->
                HomeShortcut(
                    title = bm.title,
                    url = bm.url,
                    badgeText = bm.title.take(2).uppercase().ifBlank { "BM" },
                    badgeColor = colors.glowAmber
                )
            }
        } else {
            defaultShortcuts
        }

        if (bookmarks.isNotEmpty()) {
            SectionRowHeader(title = "Bookmarks", icon = Icons.Rounded.Bookmark)
            Spacer(modifier = Modifier.height(Spacing.sm))
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            gridTiles.chunked(4).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
                ) {
                    rowItems.forEach { shortcut ->
                        ShortcutTile(
                            shortcut = shortcut,
                            onClick = { onOpenShortcut(shortcut.url) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(4 - rowItems.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        if (mostVisited.isNotEmpty()) {
            Spacer(modifier = Modifier.height(Spacing.xl))
            SectionRowHeader(title = "Most visited")
            Spacer(modifier = Modifier.height(Spacing.sm))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                contentPadding = PaddingValues(end = Spacing.sm),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(mostVisited, key = { "mv_${it.id}" }) { entry ->
                    HistoryChipCard(
                        title = entry.title,
                        subtitle = UrlUtils.extractHost(entry.url),
                        onClick = { onOpenShortcut(entry.url) }
                    )
                }
            }
        }

        if (recentVideos.isNotEmpty()) {
            Spacer(modifier = Modifier.height(Spacing.xl))
            SectionRowHeader(title = "Recent videos", icon = Icons.Rounded.PlayCircleOutline)
            Spacer(modifier = Modifier.height(Spacing.sm))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                contentPadding = PaddingValues(end = Spacing.sm),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(recentVideos, key = { "rv_${it.id}" }) { entry ->
                    HistoryChipCard(
                        title = entry.title,
                        subtitle = UrlUtils.extractHost(entry.url),
                        accent = colors.glowAmber,
                        onClick = { onOpenShortcut(entry.url) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionRowHeader(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null
) {
    val colors = TVCasterThemeTokens.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.glowAmber,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(Spacing.xs))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = colors.textPrimary
        )
    }
}

@Composable
private fun HistoryChipCard(
    title: String,
    subtitle: String,
    accent: Color? = null,
    onClick: () -> Unit
) {
    val colors = TVCasterThemeTokens.colors
    Surface(
        color = colors.surface,
        shape = SheetCardShape,
        modifier = Modifier
            .width(156.dp)
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(Spacing.md)) {
            Text(
                text = title.ifBlank { subtitle },
                style = MaterialTheme.typography.bodyMedium,
                color = accent ?: colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ShortcutTile(
    shortcut: HomeShortcut,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = TVCasterThemeTokens.colors
    Column(
        modifier = modifier
            .clip(SheetCardShape)
            .clickable(onClick = onClick)
            .padding(vertical = Spacing.sm, horizontal = Spacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            color = colors.surfaceHigh,
            shape = CircleShape,
            modifier = Modifier.size(48.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Surface(
                    color = shortcut.badgeColor.copy(alpha = 0.22f),
                    shape = CircleShape,
                    modifier = Modifier.size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = shortcut.badgeText,
                            color = shortcut.badgeColor,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(Spacing.xs))
        Text(
            text = shortcut.title,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}
