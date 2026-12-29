package app.aaps.core.ui.compose

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics

/**
 * AAPS card component that stands out from the background in light and dark mode.
 *
 * A card is white on the grey ground, and a little lighter than the ground at night, as on the home page. It has no shadow.
 *
 * @param modifier Modifier to be applied to the card
 * @param selected Whether the card is in selected state (uses secondaryContainer color)
 * @param enabled False greys out a clickable card and switches its button off
 * @param onClick Makes the whole card one button; null for a card that is not clickable
 * @param content The content of the card
 *
 * @see AapsCardPreview
 * @see AapsCardSelectedPreview
 */
@Composable
fun AapsCard(
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    // Selected was only the container colour. Said only when on: "not selected" on every card
    // of every list, outside remove mode, would bury the content.
    val cardModifier = if (selected) modifier.semantics { this.selected = true } else modifier
    val colors = CardDefaults.cardColors(
        containerColor = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        }
    )
    if (onClick != null) Card(onClick = onClick, modifier = cardModifier, enabled = enabled, colors = colors, content = content)
    else Card(modifier = cardModifier, colors = colors, content = content)
}
