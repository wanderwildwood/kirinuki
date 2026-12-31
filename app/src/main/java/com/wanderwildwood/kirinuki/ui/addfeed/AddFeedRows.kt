package com.wanderwildwood.kirinuki.ui.addfeed

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.mudita.mmd.components.switcher.SwitchMMD
import com.mudita.mmd.components.text.TextMMD
import com.wanderwildwood.kirinuki.R
import com.wanderwildwood.kirinuki.ui.PagedColumn
import com.wanderwildwood.kirinuki.ui.compose.components.DottedRule
import com.wanderwildwood.kirinuki.ui.compose.theme.EInkDialog
import com.wanderwildwood.kirinuki.ui.compose.theme.HouseButton

/*
 * The quiet rows of the add and edit feed form: a box that looks like the words in it, a
 * switch, a row that opens something, and the folders already in use.
 */

/**
 * One line to type in, with its name small above it, or in its place while it is empty. The
 * name is part of the box, so a tap on it types and a screen reader says it.
 */
@Composable
internal fun QuietField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
) {
    val style = textStyle.copy(color = MaterialTheme.colorScheme.onSurface)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = style,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = modifier.fillMaxWidth(),
        decorationBox = { field ->
            Column(
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.heightIn(min = 56.dp).padding(vertical = 6.dp),
            ) {
                if (label != null) {
                    TextMMD(text = label, style = MaterialTheme.typography.bodySmall)
                }
                Box {
                    if (value.isEmpty() && placeholder != null) {
                        TextMMD(text = placeholder, style = style)
                    }
                    field()
                }
            }
        },
    )
}

/** A switch and what it is for; the whole row takes the press. */
@Composable
internal fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier =
            Modifier
                .fillMaxWidth()
                .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
                .heightIn(min = 56.dp)
                .padding(vertical = 8.dp),
    ) {
        TextMMD(text = title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        SwitchMMD(checked = checked, onCheckedChange = null)
    }
}

/** A row that opens something, with a second line only when there is something to say. */
@Composable
internal fun OpenRow(
    title: String,
    onClick: () -> Unit,
    note: String? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = 56.dp)
                .padding(vertical = 8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            TextMMD(text = title, style = MaterialTheme.typography.bodyLarge)
            if (note != null) {
                TextMMD(text = note, style = MaterialTheme.typography.bodySmall)
            }
        }
        TextMMD(
            text = "›",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

/** At the end of the folder box: the folders already in use. */
@Composable
internal fun OpenFoldersButton(onClick: () -> Unit) {
    val name = stringResource(R.string.folders_in_use)
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier
                .size(48.dp)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = name },
    ) {
        TextMMD(
            text = "›",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

/** The folders that exist, a row each, so that putting a feed in one is not a spelling test. */
@Composable
internal fun FolderDialog(
    folders: List<String>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    // As tall as the folders need, up to about half the screen; past that the list turns pages.
    val room = min(49.dp * folders.size, (LocalConfiguration.current.screenHeightDp * 0.5f).dp)
    EInkDialog(onDismiss = onDismiss) {
        TextMMD(
            text = stringResource(R.string.folders_in_use),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 6.dp).semantics { heading() },
        )
        PagedColumn(modifier = Modifier.fillMaxWidth().height(room)) {
            items(folders.size) { index ->
                Column {
                    Box(
                        contentAlignment = Alignment.CenterStart,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) { onPick(folders[index]) }
                                .heightIn(min = 48.dp)
                                .padding(vertical = 4.dp),
                    ) {
                        TextMMD(text = folders[index], style = MaterialTheme.typography.bodyLarge)
                    }
                    DottedRule(start = 0.dp)
                }
            }
        }
        HouseButton(
            label = stringResource(R.string.cancel),
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
    }
}
