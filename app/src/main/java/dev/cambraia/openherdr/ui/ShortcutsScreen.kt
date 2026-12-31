package dev.cambraia.openherdr.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.cambraia.openherdr.data.KeyModifier
import dev.cambraia.openherdr.data.Shortcut
import dev.cambraia.openherdr.data.moved

/** Edits the row of keys above the message field. Every change is saved as it is made. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShortcutsScreen(row: List<Shortcut>, onChange: (List<Shortcut>) -> Unit, onBack: () -> Unit) {
    var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var modifier by rememberSaveable { mutableStateOf(KeyModifier.None) }
    var typed by rememberSaveable { mutableStateOf("") }
    var confirmRestore by remember { mutableStateOf(false) }
    val selected = row.firstOrNull { it.key == selectedKey }

    fun add(shortcut: Shortcut) {
        onChange(row + shortcut)
        selectedKey = shortcut.key
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Shortcut buttons") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            SectionLabel("Your buttons")
            Keys {
                row.forEach { shortcut ->
                    key(shortcut) {
                        val active = shortcut == selected
                        KeyButton(shortcut, Modifier.semantics { this.selected = active }, active = active) { selectedKey = shortcut.key }
                    }
                }
            }
            Box(Modifier.heightIn(min = 48.dp).padding(top = 4.dp), contentAlignment = Alignment.CenterStart) {
                if (selected != null) {
                    Keys {
                        Action("Move left", enabled = selected != row.first()) { onChange(row.moved(selected, -1)) }
                        Action("Move right", enabled = selected != row.last()) { onChange(row.moved(selected, 1)) }
                        Action("Remove") { onChange(row - selected); selectedKey = null }
                    }
                } else {
                    Text(
                        if (row.isEmpty()) "No buttons, so the row is hidden." else "Tap a button to move or remove it.",
                        style = MaterialTheme.typography.bodySmall, color = Graphite.muted, modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }

            SectionLabel("Add a button")
            Segmented(KeyModifier.entries.map { it.name }, modifier.ordinal, { modifier = KeyModifier.entries[it] }, Modifier.padding(bottom = 8.dp))
            Keys {
                Shortcut.named(modifier).forEach { shortcut -> KeyButton(shortcut, enabled = shortcut !in row) { add(shortcut) } }
            }
            val shortcut = typed.singleOrNull()?.let { Shortcut.typed(modifier, it) }
            val addTyped = { if (shortcut != null && shortcut !in row) add(shortcut) }
            val unusable = typed.isNotEmpty() && shortcut == null
            val accepts = when (modifier) {
                KeyModifier.None -> "Use a to z, 0 to 9 or one of ` - = [ ] \\ ; ' , . /"
                KeyModifier.Ctrl -> "Use a to z. Ctrl+I and Ctrl+M are the same as Tab and Enter."
                KeyModifier.Alt -> "Use a to z or 0 to 9."
                KeyModifier.Shift -> "Use a to z."
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    // A second character replaces the first.
                    typed, { typed = it.trim().takeLast(1) }, label = { Text("Letter, digit or symbol") }, singleLine = true,
                    isError = unusable,
                    supportingText = {
                        Text(
                            when {
                                unusable -> "This cannot be added. $accepts"
                                shortcut != null && shortcut in row -> "${shortcut.label} is in your buttons."
                                else -> accepts
                            },
                        )
                    },
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { addTyped(); defaultKeyboardAction(ImeAction.Done) }),
                    modifier = Modifier.weight(1f),
                )
                // Level with the field's box, which starts below its label.
                Button(enabled = shortcut != null && shortcut !in row, onClick = addTyped, modifier = Modifier.padding(top = 12.dp)) { Text("Add") }
            }

            OutlinedButton(enabled = row != Shortcut.Default, onClick = { confirmRestore = true }, modifier = Modifier.fillMaxWidth().padding(top = 24.dp)) {
                Text("Restore default")
            }
        }
    }

    if (confirmRestore) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            title = { Text("Restore the default buttons?") },
            text = { Text("Your own row of buttons is discarded.") },
            confirmButton = { TextButton(onClick = { confirmRestore = false; onChange(Shortcut.Default) }) { Text("Restore") } },
            dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Keys(content: @Composable () -> Unit) =
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { content() }

@Composable
private fun Action(label: String, enabled: Boolean = true, onClick: () -> Unit) =
    OutlinedButton(onClick, enabled = enabled, contentPadding = ButtonDefaults.SmallContentPadding) { Text(label) }
