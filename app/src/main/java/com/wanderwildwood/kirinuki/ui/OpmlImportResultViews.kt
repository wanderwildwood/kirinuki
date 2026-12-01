package com.wanderwildwood.kirinuki.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mudita.mmd.components.text.TextMMD
import com.wanderwildwood.kirinuki.R
import com.wanderwildwood.kirinuki.model.opml.OpmlImportResult
import com.wanderwildwood.kirinuki.model.opml.OpmlSkipWhy
import com.wanderwildwood.kirinuki.ui.compose.theme.EInkDialog
import com.wanderwildwood.kirinuki.ui.compose.theme.HouseButton

/** "3 feeds added, 2 already here, 1 could not be used." -- the parts that are not nothing. */
@Composable
fun opmlResultWords(result: OpmlImportResult): String {
    val parts =
        buildList {
            add(pluralStringResource(R.plurals.opml_result_added, result.added, result.added))
            if (result.known > 0) add(stringResource(R.string.opml_result_known, result.known))
            if (result.skipped.isNotEmpty()) add(stringResource(R.string.opml_result_unusable, result.skipped.size))
        }
    return stringResource(R.string.opml_result_sentence, parts.joinToString(", "))
}

/**
 * What an import did, then whether its new feeds are being fetched or wait for Wi-Fi -- so a
 * podcast not yet fetched does not look lost -- then each address it could not use, and why,
 * in a paged list that gives way to what is around it.
 */
@Composable
fun ColumnScope.OpmlImportSummary(result: OpmlImportResult) {
    TextMMD(text = opmlResultWords(result), modifier = Modifier.fillMaxWidth())
    if (result.added > 0) {
        TextMMD(
            text = stringResource(if (result.waitsForWifi) R.string.opml_result_wifi else R.string.opml_result_fetching),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
    }
    if (result.skipped.isNotEmpty()) {
        TextMMD(
            text = stringResource(R.string.opml_result_unusable_heading),
            fontWeight = FontWeight.Bold,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
        )
        // Settings, About and dialog lists keep whole-row pages (STYLE.md, Lists).
        PagedColumn(modifier = Modifier.fillMaxWidth().weight(1f, fill = false)) {
            items(count = result.skipped.size) { index ->
                val skipped = result.skipped[index]
                TextMMD(
                    text =
                        stringResource(
                            R.string.opml_result_unusable_row,
                            skipped.address,
                            stringResource(
                                when (skipped.why) {
                                    OpmlSkipWhy.NOT_A_WEB_ADDRESS -> R.string.opml_why_not_web
                                    OpmlSkipWhy.BAD_ADDRESS -> R.string.opml_why_bad
                                },
                            ),
                        ),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                )
            }
        }
    }
}

/** [OpmlImportSummary] in a dialog, for an import started from Settings. Stays until closed. */
@Composable
fun OpmlImportResultDialog(
    result: OpmlImportResult,
    onDismiss: () -> Unit,
) {
    EInkDialog(onDismiss = onDismiss) {
        TextMMD(
            text = stringResource(R.string.import_feeds_from_opml),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OpmlImportSummary(result)
        Spacer(Modifier.height(12.dp))
        HouseButton(
            label = stringResource(R.string.qr_close),
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
