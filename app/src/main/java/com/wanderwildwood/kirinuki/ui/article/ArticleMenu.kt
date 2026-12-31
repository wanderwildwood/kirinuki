package com.wanderwildwood.kirinuki.ui.article

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mudita.mmd.components.divider.HorizontalDividerMMD
import com.mudita.mmd.components.text.TextMMD
import com.wanderwildwood.kirinuki.R
import com.wanderwildwood.kirinuki.ui.compose.components.DottedRule

/** One line of the article's menu. */
class MenuEntry(
    val label: String,
    val onClick: () -> Unit,
)

/**
 * The article's menu: a panel up from the foot of the screen, with a solid line at its head and
 * no dimming. A press on the page above it, or Back (the caller's), puts it away. A press on a
 * line puts it away and then does what the line says.
 */
@Composable
fun ArticleMenu(
    entries: List<MenuEntry>,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val close = stringResource(R.string.article_menu_close)
    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .semantics { contentDescription = close }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
        )
        Surface(
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.align(Alignment.BottomCenter).statusBarsPadding().fillMaxWidth(),
        ) {
            Column(modifier = Modifier.navigationBarsPadding()) {
                HorizontalDividerMMD(thickness = 3.dp, color = MaterialTheme.colorScheme.onSurface)
                // Scrolls only where the screen is too short for it (sideways with large text).
                Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
                    entries.forEachIndexed { i, entry ->
                        if (i > 0) DottedRule()
                        TextMMD(
                            text = entry.label,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clickable(role = Role.Button) {
                                        onDismiss()
                                        entry.onClick()
                                    }.heightIn(min = 48.dp)
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }
    }
}
