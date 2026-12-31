package com.wanderwildwood.kirinuki.ui.addfeed

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mudita.mmd.components.text.TextMMD
import com.mudita.mmd.components.text_field.TextFieldMMD
import com.wanderwildwood.kirinuki.R
import com.wanderwildwood.kirinuki.model.ArticleRuleError
import com.wanderwildwood.kirinuki.model.ArticleRuleSet

/**
 * The rules for what comes in: the block and allow boxes with all there is to know about
 * them, and what fetching the full text of every article costs.
 */
@Composable
internal fun FeedRules(
    blockRules: String,
    onBlockRules: (String) -> Unit,
    allowRules: String,
    onAllowRules: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        // The rule boxes grow with what is typed into them, so the page can outgrow the panel.
        modifier =
            modifier
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
    ) {
        // Two boxes rather than a rule editor: a rule is one line of text, and a
        // builder for FieldName=pattern would be more screens to walk than the thing
        // it builds. Invalid lines warn but never block saving -- a regular expression
        // is invalid for most of the time it is being typed.
        TextFieldMMD(
            value = blockRules,
            onValueChange = onBlockRules,
            label = { TextMMD(text = stringResource(R.string.block_rules)) },
            placeholder = { TextMMD(text = stringResource(R.string.article_rules_placeholder)) },
            singleLine = false,
            modifier = Modifier.fillMaxWidth(),
        )
        TextMMD(
            text = stringResource(R.string.block_rules_desc),
            style = MaterialTheme.typography.bodySmall,
        )
        RuleErrors(rules = blockRules)
        TextFieldMMD(
            value = allowRules,
            onValueChange = onAllowRules,
            label = { TextMMD(text = stringResource(R.string.allow_rules)) },
            placeholder = { TextMMD(text = stringResource(R.string.article_rules_placeholder)) },
            singleLine = false,
            modifier = Modifier.fillMaxWidth(),
        )
        TextMMD(
            text = stringResource(R.string.allow_rules_desc),
            style = MaterialTheme.typography.bodySmall,
        )
        RuleErrors(rules = allowRules)
        TextMMD(
            text = stringResource(R.string.article_rules_effect),
            style = MaterialTheme.typography.bodySmall,
        )
        TextMMD(
            text = stringResource(R.string.full_text_by_default),
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() },
        )
        TextMMD(
            text = stringResource(R.string.full_text_by_default_detail),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** What the form says on its rules line. */
internal enum class RulesNote { NONE, SET, LINES_IGNORED }

/** Whether either box holds rules, and whether any of their lines will be dropped. */
internal fun rulesNote(
    blockRules: String,
    allowRules: String,
): RulesNote =
    when {
        blockRules.isBlank() && allowRules.isBlank() -> RulesNote.NONE
        listOf(blockRules, allowRules).any { ArticleRuleSet.parse(it).errors.isNotEmpty() } -> RulesNote.LINES_IGNORED
        else -> RulesNote.SET
    }

/**
 * The parse errors for one rule box, a line each.
 *
 * Parsed on every keystroke rather than on save: a rule is wrong for most of the time it
 * is being typed, and a warning that only appears after saving would arrive once the
 * screen has already been left. Nothing here prevents saving -- an invalid line is
 * dropped at fetch time and the rest of the box still works.
 */
@Composable
private fun RuleErrors(rules: String) {
    val errors = remember(rules) { ArticleRuleSet.parse(rules).errors }
    errors.forEach { error ->
        TextMMD(
            text =
                when (error) {
                    is ArticleRuleError.MissingSeparator ->
                        stringResource(R.string.rule_error_missing_separator, error.lineNumber)
                    is ArticleRuleError.UnknownField ->
                        stringResource(R.string.rule_error_unknown_field, error.lineNumber, error.fieldName)
                    is ArticleRuleError.EmptyPattern ->
                        stringResource(R.string.rule_error_empty_pattern, error.lineNumber)
                    is ArticleRuleError.InvalidRegex ->
                        stringResource(R.string.rule_error_invalid_regex, error.lineNumber)
                    is ArticleRuleError.TooManyRules ->
                        stringResource(R.string.rule_error_too_many_rules, error.lineNumber, error.maxRules)
                },
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
