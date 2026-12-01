package com.passpony.android.ui.edit

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.passpony.android.R

/**
 * 3.0: one website of an entry while it is being edited. An entry holds
 * one `url:` line per website, the repeated-key form pass tools read.
 * The id keeps a row's text with the row when another one is removed.
 */
data class WebsiteRow(val id: Long, val text: String)

object Websites {
    /**
     * The key the lines are written under. Matching is exact, as it is
     * in the entry codec, so a `URL:` line typed elsewhere stays an
     * ordinary field.
     */
    const val KEY = "url"

    private var nextId = 0L

    fun row(text: String = ""): WebsiteRow = WebsiteRow(nextId++, text)

    fun rows(values: List<String>): List<WebsiteRow> = values.map { row(it) }

    /** What gets written: trimmed, no blanks, no repeats, order kept. */
    fun cleaned(rows: List<WebsiteRow>): List<String> =
        rows.map { it.text.trim() }.filter { it.isNotEmpty() }.distinct()
}

/** One field per address, a button to remove each, and one to add another. */
@Composable
fun WebsiteRowsEditor(rows: List<WebsiteRow>, onChange: (List<WebsiteRow>) -> Unit) {
    for (row in rows) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
        ) {
            OutlinedTextField(
                value = row.text,
                onValueChange = { text -> onChange(rows.map { if (it.id == row.id) it.copy(text = text) else it }) },
                // The literal on-disk key, like the other field labels.
                label = { Text(stringResource(R.string.xc_url)) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { onChange(rows.filter { it.id != row.id }) }) {
                Icon(
                    Icons.Filled.RemoveCircleOutline,
                    contentDescription = stringResource(R.string.websites_remove)
                )
            }
        }
    }
    TextButton(onClick = { onChange(rows + Websites.row()) }) {
        Icon(Icons.Filled.Add, contentDescription = null)
        Text(stringResource(R.string.websites_add), modifier = Modifier.padding(start = 4.dp))
    }
}
