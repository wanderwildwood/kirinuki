package com.wanderwildwood.kirinuki.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mudita.mmd.components.text.TextMMD
import com.wanderwildwood.kirinuki.R
import com.wanderwildwood.kirinuki.ui.PagedColumn
import com.wanderwildwood.kirinuki.ui.compose.theme.DialogButtons
import com.wanderwildwood.kirinuki.ui.compose.theme.EInkDialog
import com.wanderwildwood.kirinuki.ui.compose.theme.HouseButton

/** A row that opens a page or a screen: the name, what it is on under it, and a chevron. */
@Composable
internal fun PageRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    value: String? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            TextMMD(text = title)
            value?.let { TextMMD(text = it, style = MaterialTheme.typography.bodySmall) }
        }
        TextMMD(text = "\u203A", modifier = Modifier.padding(start = 12.dp).clearAndSetSemantics {})
    }
}

/** One value a setting can be on, with what it means where the name does not say. */
internal class SettingChoice(
    val label: String,
    val note: String? = null,
)

/**
 * One setting opened: its name, the explanation, and the values, the current one filled. A press
 * on a value sets it and closes.
 */
@Composable
internal fun ChoiceDialog(
    title: String,
    options: List<SettingChoice>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    explanation: String? = null,
) {
    EInkDialog(onDismiss = onDismiss) {
        PagedColumn(modifier = Modifier.weight(1f, fill = false).fillMaxWidth()) {
            item { DialogTitle(title) }
            explanation?.let { item { DialogText(it) } }
            options.forEachIndexed { i, option ->
                item {
                    Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        HouseButton(
                            label = option.label,
                            onClick = {
                                onSelect(i)
                                onDismiss()
                            },
                            on = i == selected,
                            modifier = Modifier.fillMaxWidth().semantics { this.selected = i == selected },
                        )
                        option.note?.let { DialogText(it) }
                    }
                }
            }
        }
        HouseButton(
            label = stringResource(R.string.about_close),
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        )
    }
}

/** An explanation to read before going somewhere else to act on it. */
@Composable
internal fun ContinueDialog(
    title: String,
    explanation: String,
    onContinue: () -> Unit,
    onDismiss: () -> Unit,
) {
    EInkDialog(onDismiss = onDismiss) {
        PagedColumn(modifier = Modifier.weight(1f, fill = false).fillMaxWidth()) {
            item { DialogTitle(title) }
            item { DialogText(explanation) }
        }
        DialogButtons(
            cancel = stringResource(R.string.cancel),
            confirm = stringResource(R.string.settings_continue),
            onCancel = onDismiss,
            onConfirm = onContinue,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}

@Composable
private fun DialogTitle(text: String) {
    TextMMD(
        text = text,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.fillMaxWidth().semantics { heading() },
    )
}

@Composable
private fun DialogText(text: String) {
    TextMMD(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
}
