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
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.material3.Switch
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.cambraia.openherdr.data.KeyModifier
import dev.cambraia.openherdr.data.Shortcut
import dev.cambraia.openherdr.data.moved

/** Edits the row of buttons above the message field. Every change is saved as it is made. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShortcutsScreen(row: List<Shortcut>, onChange: (List<Shortcut>) -> Unit, onBack: () -> Unit) {
    var selectedIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    // The button whose text is being edited, or the end of the row for a new one.
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    var modifier by rememberSaveable { mutableStateOf(KeyModifier.None) }
    var typed by rememberSaveable { mutableStateOf("") }
    var confirmRestore by remember { mutableStateOf(false) }
    val selected = selectedIndex?.let(row::getOrNull)

    fun add(shortcut: Shortcut) {
        selectedIndex = row.size
        onChange(row + shortcut)
    }

    fun move(shortcut: Shortcut, by: Int) {
        val moved = row.moved(shortcut, by)
        selectedIndex = moved.indexOf(shortcut)
        onChange(moved)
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
                row.forEachIndexed { index, shortcut ->
                    key(shortcut) {
                        val active = shortcut == selected
                        KeyButton(shortcut, Modifier.semantics { this.selected = active }, active = active) { selectedIndex = index }
                    }
                }
            }
            Box(Modifier.padding(top = 4.dp).heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                if (selected != null) {
                    Keys {
                        if (selected is Shortcut.Text) Action("Edit") { editing = selectedIndex }
                        Action("Move left", enabled = selected != row.first()) { move(selected, -1) }
                        Action("Move right", enabled = selected != row.last()) { move(selected, 1) }
                        Action("Remove") { onChange(row - selected); selectedIndex = null }
                    }
                } else {
                    Text(
                        if (row.isEmpty()) "No buttons, so the row is hidden." else "Tap a button to move or remove it.",
                        style = MaterialTheme.typography.bodySmall, color = Graphite.muted, modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }

            SectionLabel("Add a button")
            OutlinedButton(onClick = { editing = row.size }, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) { Text("Add text or command") }
            Segmented(KeyModifier.entries.map { it.name }, modifier.ordinal, { modifier = KeyModifier.entries[it] })
            val shortcut = typed.singleOrNull()?.let { Shortcut.typed(modifier, it) }
            val addTyped = { if (shortcut != null && shortcut !in row) add(shortcut) }
            val unusable = typed.isNotEmpty() && shortcut == null
            val accepts = when (modifier) {
                KeyModifier.None -> "Use a to z, 0 to 9 or one of ` - = [ ] \\ ; ' , . /"
                KeyModifier.Ctrl -> "Use a to z. Ctrl+I and Ctrl+M are the same as Tab and Enter."
                KeyModifier.Alt -> "Use a to z or 0 to 9."
                KeyModifier.Shift -> "Use a to z."
            }
            Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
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
            Keys {
                Shortcut.named(modifier).forEach { shortcut -> KeyButton(shortcut, enabled = shortcut !in row) { add(shortcut) } }
            }

            OutlinedButton(enabled = row != Shortcut.Default, onClick = { confirmRestore = true }, modifier = Modifier.fillMaxWidth().padding(top = 24.dp)) {
                Text("Restore default")
            }
        }
    }

    editing?.let { index ->
        TextShortcutDialog(
            initial = row.getOrNull(index) as? Shortcut.Text,
            others = row.filterIndexed { i, _ -> i != index },
            onSave = {
                onChange(row.take(index) + it + row.drop(index + 1))
                selectedIndex = index
                editing = null
            },
            onDismiss = { editing = null },
        )
    }
    if (confirmRestore) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            title = { Text("Restore the default buttons?") },
            text = { Text("Your own row of buttons is discarded.") },
            confirmButton = { TextButton(onClick = { confirmRestore = false; selectedIndex = null; onChange(Shortcut.Default) }) { Text("Restore") } },
            dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun TextShortcutDialog(initial: Shortcut.Text?, others: List<Shortcut>, onSave: (Shortcut) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial?.text.orEmpty()) }
    var name by rememberSaveable { mutableStateOf(initial?.name.orEmpty()) }
    var send by rememberSaveable { mutableStateOf(initial?.send ?: true) }
    val shortcut = Shortcut.text(text, name, send)
    val taken = shortcut != null && shortcut in others
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add text or command" else "Edit button") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    text, { text = it }, label = { Text("Text or command") }, maxLines = 6, isError = taken,
                    supportingText = if (taken) ({ Text("You already have this button.") }) else null,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = Mono),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(name, { name = it }, label = { Text("Name (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(
                    Modifier.fillMaxWidth().toggleable(send, role = Role.Switch) { send = it },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Send right away", color = Graphite.text)
                        Text(
                            if (send) "A tap sends it and presses Enter." else "A tap puts it in the message field, for you to finish.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Switch(send, onCheckedChange = null)
                }
            }
        },
        confirmButton = { TextButton(enabled = shortcut != null && !taken, onClick = { shortcut?.let(onSave) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Keys(content: @Composable () -> Unit) =
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { content() }

@Composable
private fun Action(label: String, enabled: Boolean = true, onClick: () -> Unit) =
    OutlinedButton(onClick, enabled = enabled, contentPadding = ButtonDefaults.SmallContentPadding) { Text(label) }
