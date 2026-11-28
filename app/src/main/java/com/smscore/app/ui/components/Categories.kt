package com.smscore.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.smscore.app.R
import com.smscore.app.data.AppDatabase.Category

/** Name a new category or rename one. */
@Composable
fun CategoryNameDialog(initial: String = "", onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial.isEmpty()) R.string.category_new else R.string.category_rename)) },
        text = {
            OutlinedTextField(name, { name = it.take(30) }, singleLine = true,
                label = { Text(stringResource(R.string.category_name)) }, modifier = Modifier.fillMaxWidth())
        },
        confirmButton = { TextButton({ onSave(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Rename or delete a category (its conversations are kept). */
@Composable
fun CategoryManageDialog(category: Category, onDismiss: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(category.name) },
        text = { Text(stringResource(R.string.category_delete_note)) },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onRename) { Text(stringResource(R.string.category_rename)) }
                TextButton(onDelete) { Text(stringResource(R.string.category_delete), color = MaterialTheme.colorScheme.error) }
                TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    )
}

/** Pick a category for the selected conversations. [onPick] gets 0 for "none", -1 for "new". */
@Composable
fun MoveToCategoryDialog(categories: List<Category>, current: Long?, onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.category_move)) },
        text = {
            Column {
                @Composable
                fun option(label: String, id: Long) = Row(
                    Modifier.fillMaxWidth().clickable { onPick(id) }.padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = current == id, onClick = { onPick(id) })
                    Text(label)
                }
                option(stringResource(R.string.category_none), 0)
                categories.forEach { option(it.name, it.id) }
                TextButton({ onPick(-1) }) { Text("+ " + stringResource(R.string.category_new)) }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
