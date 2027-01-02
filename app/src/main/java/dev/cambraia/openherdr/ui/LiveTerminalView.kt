package dev.cambraia.openherdr.ui

import android.content.ClipData
import android.content.Context
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.cambraia.openherdr.data.LiveTerminal
import dev.cambraia.openherdr.data.Shortcut
import dev.cambraia.openherdr.protocol.AnsiStyle
import dev.cambraia.openherdr.protocol.TerminalInput.Mouse
import dev.cambraia.openherdr.protocol.TerminalRow
import dev.cambraia.openherdr.protocol.TerminalRun
import dev.cambraia.openherdr.protocol.TerminalScreen
import dev.cambraia.openherdr.protocol.TerminalSize
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val CellText = TextStyle(fontFamily = Mono, fontSize = 12.sp)

/** The size of one cell in pixels. Rows have a whole number of them, so that no gap shows between two. */
private data class Cell(val width: Float, val height: Int)

/** The phone's keyboard, typing straight into a terminal. */
internal class TerminalKeyboard(private val live: LiveTerminal) {
    internal var view: View? = null
    /** Ctrl is held for the next character. */
    var ctrl by mutableStateOf(false)
    /** Counts what was typed, so that the screen can go back to its end. */
    var typed by mutableIntStateOf(0)
        private set

    private val input get() = view?.context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager

    fun show() {
        val target = view ?: return
        target.requestFocus()
        input?.showSoftInput(target, 0)
    }

    fun hide() { view?.let { input?.hideSoftInputFromWindow(it.windowToken, 0) } }

    fun type(text: String) {
        typed++
        val held = ctrl && text.length == 1
        ctrl = false
        if (held && live.press("ctrl+" + text.lowercase())) return
        // A whole clipboard from the keyboard: the program must be able to tell its line breaks from Enter.
        if (text.length > 1 && text.any { it.isISOControl() }) { live.paste(text); return }
        text.split('\n').forEachIndexed { index, line ->
            if (index > 0) live.press("enter")
            if (line.isNotEmpty()) live.type(line)
        }
    }

    fun press(key: String): Boolean {
        typed++
        val held = ctrl && '+' !in key
        ctrl = false
        return held && live.press("ctrl+$key") || live.press(key)
    }

    /** From a button beside the keyboard, which still holds the word that it was composing. */
    fun pressBeside(key: String): Boolean {
        view?.let { input?.restartInput(it) }
        return press(key)
    }
}

/** Takes the focus for the keyboard. What is typed shows when the program draws it, so it holds no text of its own. */
private class KeyboardView(context: Context, private val keyboard: TerminalKeyboard) : View(context) {
    init {
        isFocusable = true
        isFocusableInTouchMode = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private var composing = ""

    override fun onCheckIsTextEditor() = true

    override fun onCreateInputConnection(info: EditorInfo): InputConnection {
        // No suggestions, corrections or learning: a shell needs exactly what was typed, and it may be a password.
        info.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        info.imeOptions = EditorInfo.IME_ACTION_NONE or EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        composing = ""
        return object : BaseInputConnection(this, false) {
            /** Some keyboards compose a word all the same: only what changed in it is typed. */
            private fun replace(next: String) {
                val same = composing.commonPrefixWith(next)
                repeat(composing.codePointCount(same.length, composing.length)) { keyboard.press("backspace") }
                if (next.length > same.length) keyboard.type(next.substring(same.length))
                composing = next
            }

            override fun setComposingText(text: CharSequence, newCursorPosition: Int): Boolean {
                replace(text.toString())
                return true
            }

            override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
                replace(text.toString())
                composing = ""
                return true
            }

            override fun finishComposingText(): Boolean {
                composing = ""
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                composing = ""
                repeat(beforeLength.coerceAtMost(1_000)) { keyboard.press("backspace") }
                return true
            }

            override fun performEditorAction(actionCode: Int): Boolean {
                composing = ""
                return keyboard.press("enter")
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        composing = ""
        val name = KEYS[keyCode]
        val prefix = if (event.isCtrlPressed) "ctrl+" else if (event.isAltPressed) "alt+" else if (event.isShiftPressed) "shift+" else ""
        if (name != null) return keyboard.press(prefix + name) || keyboard.press(name)
        val code = event.getUnicodeChar(event.metaState and (KeyEvent.META_CTRL_MASK or KeyEvent.META_ALT_LEFT_ON or KeyEvent.META_ALT_ON).inv())
        if (code == 0 || code and android.view.KeyCharacterMap.COMBINING_ACCENT != 0) return super.onKeyDown(keyCode, event)
        val typed = String(Character.toChars(code))
        if (event.isCtrlPressed) return keyboard.press("ctrl+" + typed.lowercase())
        if (event.isAltPressed && !event.hasModifiers(KeyEvent.META_ALT_RIGHT_ON)) return keyboard.press("alt+$typed")
        keyboard.type(typed)
        return true
    }

    private companion object {
        val KEYS = mapOf(
            KeyEvent.KEYCODE_ENTER to "enter", KeyEvent.KEYCODE_NUMPAD_ENTER to "enter", KeyEvent.KEYCODE_DEL to "backspace",
            KeyEvent.KEYCODE_TAB to "tab", KeyEvent.KEYCODE_ESCAPE to "esc", KeyEvent.KEYCODE_DPAD_UP to "up",
            KeyEvent.KEYCODE_DPAD_DOWN to "down", KeyEvent.KEYCODE_DPAD_LEFT to "left", KeyEvent.KEYCODE_DPAD_RIGHT to "right",
        ) + (0..11).associate { KeyEvent.KEYCODE_F1 + it to "f${it + 1}" }
    }
}

/**
 * A terminal as its program draws it, at the phone's own size. A tap is a click for a program that asked for the mouse,
 * and opens the keyboard otherwise. [elsewhere] is the size the terminal has now, when another viewer gave it one.
 */
@Composable
internal fun LiveTerminalView(
    live: LiveTerminal,
    keyboard: TerminalKeyboard,
    elsewhere: TerminalSize?,
    onSelect: (String) -> Unit,
    presented: @Composable () -> Unit,
) {
    val newest by live.screen.collectAsStateWithLifecycle()
    val problem by live.problem.collectAsStateWithLifecycle()
    val connected by live.connected.collectAsStateWithLifecycle(false)
    val size = remember(live) { MutableStateFlow<TerminalSize?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(live) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { live.run(size.filterNotNull()) } }
    val clipboard = LocalClipboard.current
    LaunchedEffect(live) { live.copied.collect { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Terminal", it))) } }

    // A hardware keyboard types here at once, and not into the button that had the focus.
    LaunchedEffect(keyboard) { keyboard.view?.requestFocus() }

    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // Scrolled up, the screen holds still to be read. The list starts at its end, so "backward" is down.
    val atEnd by remember { derivedStateOf { !list.canScrollBackward } }
    var held by remember { mutableStateOf<TerminalScreen?>(null) }
    LaunchedEffect(atEnd) { held = if (atEnd) null else newest }
    LaunchedEffect(keyboard.typed) { if (keyboard.typed > 0) list.scrollToItem(0) }
    val screen = held ?: newest
    if (connected && held == null) presented()

    val measurer = rememberTextMeasurer(cacheSize = 256)
    val density = LocalDensity.current
    val cell = remember(measurer, density) {
        Cell(measurer.measure("0".repeat(100), CellText).size.width / 100f, with(density) { 17.sp.toPx().roundToInt() })
    }

    Box(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Surface(color = Terminal.background, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxSize()) {
            AndroidView(factory = { KeyboardView(it, keyboard).also { view -> keyboard.view = view } }, modifier = Modifier.size(1.dp))
            BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 10.dp)) {
                val fits = TerminalSize((constraints.maxWidth / cell.width).toInt().coerceAtLeast(2), (constraints.maxHeight / cell.height).coerceAtLeast(2))
                LaunchedEffect(fits) {
                    // The keyboard slides in over many sizes, and each would make the program draw itself again.
                    if (size.value != null) delay(250)
                    size.value = fits
                }
                if (screen == null) {
                    Text("…", style = CellText, color = Terminal.dim)
                    return@BoxWithConstraints
                }
                val shown by rememberUpdatedState(screen)
                val area = constraints.maxHeight
                fun at(offset: Offset): Pair<Int, Int> {
                    val top = area - shown.rows.size * cell.height
                    return (offset.x / cell.width).toInt().coerceIn(0, shown.size.columns - 1) to
                        ((offset.y - top) / cell.height).toInt().coerceIn(0, shown.size.rows - 1)
                }
                val wantsMouse = screen.modes.mouse != 0
                val scrolls = !screen.alternate && !wantsMouse
                // A finger's minimum size would stretch a button's label over the rows around it, which are other buttons.
                val exact = LocalViewConfiguration.current.let { remember(it) { object : ViewConfiguration by it { override val minimumTouchTargetSize = DpSize.Zero } } }
                CompositionLocalProvider(LocalViewConfiguration provides exact) { LazyColumn(
                    state = list,
                    reverseLayout = true,
                    userScrollEnabled = scrolls,
                    modifier = Modifier.fillMaxSize()
                        .pointerInput(live, area, cell) {
                            detectTapGestures(
                                onLongPress = { onSelect(shown.text) },
                                onTap = { offset ->
                                    val (column, row) = at(offset)
                                    when {
                                        shown.modes.mouse == 0 -> keyboard.show()
                                        // Scrolled up, the program draws something else than what is under the finger.
                                        held != null -> scope.launch { list.scrollToItem(0) }
                                        // Without a link, as just after coming back to the app, nothing happens: a
                                        // keyboard instead of the click would move the buttons from under the finger.
                                        else -> live.mouse(Mouse.Click, column, row)
                                    }
                                },
                            )
                        }
                        .then(if (scrolls) Modifier else Modifier.pointerInput(live, area, cell) {
                            var travelled = 0f
                            detectVerticalDragGestures(onDragStart = { travelled = 0f }) { change, by ->
                                change.consume()
                                travelled += by
                                val (column, row) = at(change.position)
                                while (travelled >= cell.height || travelled <= -cell.height) {
                                    val up = travelled > 0
                                    travelled += if (up) -cell.height else cell.height
                                    // Without the mouse, a full-screen program scrolls with the arrow keys.
                                    if (!live.mouse(if (up) Mouse.WheelUp else Mouse.WheelDown, column, row)) live.press(if (up) "up" else "down")
                                }
                            }
                        }),
                ) {
                    val rows = screen.rows
                    items(rows.size + screen.history.size) { fromEnd ->
                        val index = rows.lastIndex - fromEnd
                        if (index >= 0) TerminalLine(
                            rows[index], cell, measurer, screen.cursor?.takeIf { it.row == index }?.column,
                            onClick = { column: Int -> live.mouse(Mouse.Click, column, index); Unit }.takeIf { wantsMouse },
                        ) else TerminalLine(screen.history[screen.history.size + index], cell, measurer, null, null)
                    }
                } }
                if (!atEnd) FilledTonalIconButton(
                    onClick = { scope.launch { list.animateScrollToItem(0) } },
                    colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = Graphite.highest),
                    modifier = Modifier.align(Alignment.BottomCenter).size(40.dp),
                ) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Go to the end") }
            }
        }
        // Over the screen: beside it, a notice would change the size that the terminal gets.
        Notices(live, newest, problem, elsewhere)
    }
}

/** What is wrong, but only once it lasted: a new link or a new size takes a moment. */
@Composable
private fun Notices(live: LiveTerminal, screen: TerminalScreen?, problem: String?, elsewhere: TerminalSize?) {
    val taken = elsewhere?.takeIf { screen != null && it != screen.size }
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(problem != null, taken) {
        late = false
        if (problem != null || taken != null) { delay(1_500); late = true }
    }
    if (!late) return
    val notice = problem ?: taken?.let { "Another window shows this terminal at ${it.columns} × ${it.rows}." } ?: return
    Panel(Modifier.fillMaxWidth().padding(8.dp).semantics { liveRegion = LiveRegionMode.Polite }, shape = MaterialTheme.shapes.medium) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(notice, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f).padding(vertical = 12.dp))
            TextButton(onClick = live::takeOver) { Text(if (problem != null) "Try again" else "Use it here") }
        }
    }
}

private fun AnsiStyle.colors(): Pair<Color, Color?> {
    val front = fg?.let(Terminal::color) ?: if (dim) Terminal.dim else Terminal.foreground
    val back = bg?.let(Terminal::color)
    return if (inverse) (back ?: Terminal.background) to front else front to back
}

private fun TerminalRun.measure(measurer: TextMeasurer): TextLayoutResult? = if (text.isBlank() && !style.underline) null else measurer.measure(
    text.drawable(),
    CellText.copy(
        color = style.colors().first,
        fontWeight = if (style.bold) FontWeight.Bold else null,
        fontStyle = if (style.italic) FontStyle.Italic else null,
        textDecoration = if (style.underline) TextDecoration.Underline else null,
    ),
    softWrap = false, maxLines = 1,
)

/** One row. With [onClick], what the program set apart as a button is one for a screen reader too. */
@Composable
private fun TerminalLine(row: TerminalRow, cell: Cell, measurer: TextMeasurer, cursor: Int?, onClick: ((Int) -> Unit)?) {
    val runs = remember(row, cell) { row.runs.map { it to it.measure(measurer) } }
    val density = LocalDensity.current
    val height = with(density) { cell.height.toDp() }
    Box(
        Modifier.fillMaxWidth().height(height)
            .drawBehind {
                runs.forEach { (run, layout) ->
                    val left = run.column * cell.width
                    run.style.colors().second?.let { drawRect(it, Offset(left, 0f), Size(run.columns * cell.width, size.height)) }
                    if (layout == null) return@forEach
                    val top = (size.height - layout.size.height) / 2
                    // Lines and blocks fill their cell, so that they meet across rows.
                    if (run.text[0] in '\u2500'..'\u259f') scale(1f, size.height / layout.size.height, Offset(left, size.height / 2)) { drawText(layout, topLeft = Offset(left, top)) }
                    else drawText(layout, topLeft = Offset(left, top))
                }
                cursor?.let { drawRect(Terminal.foreground.copy(alpha = 0.5f), Offset(it * cell.width, 0f), Size(cell.width, size.height)) }
            }
            .then(if (row.text.isBlank()) Modifier else Modifier.semantics { text = AnnotatedString(row.text) }),
    ) {
        if (onClick != null) row.marked.forEach { run ->
            Box(
                Modifier.offset { IntOffset((run.column * cell.width).roundToInt(), 0) }
                    .width(with(density) { (run.columns * cell.width).toDp() }).height(height)
                    .semantics {
                        contentDescription = run.text
                        role = Role.Button
                        onClick { onClick(run.column + run.columns / 2); true }
                    },
            )
        }
    }
}

/** The screen as plain text, held still to select from. */
@Composable
internal fun TerminalSelection(text: String, onDone: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Hold on a word to select it", style = MaterialTheme.typography.bodySmall, color = Graphite.muted, modifier = Modifier.weight(1f))
            CopyButton(text, "Copy all")
            TextButton(onClick = onDone) { Text("Done") }
        }
        Surface(color = Terminal.background, shape = MaterialTheme.shapes.large, modifier = Modifier.weight(1f).fillMaxWidth()) {
            val scroll = rememberScrollState(Int.MAX_VALUE)
            Box(Modifier.verticalScroll(scroll).padding(16.dp)) { TerminalText(text, ansi = false) }
        }
    }
}

/** The keys a phone's keyboard lacks, in the order the user chose, between the keyboard and the message field. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun TerminalKeys(
    keyboard: TerminalKeyboard,
    shortcuts: List<Shortcut>,
    online: Boolean,
    onShortcut: (Shortcut) -> Unit,
    messageOpen: Boolean,
    onMessage: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val open = WindowInsets.isImeVisible
    Row(modifier.fillMaxWidth().padding(horizontal = 4.dp).padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { if (open) keyboard.hide() else keyboard.show() }, enabled = online) {
            Icon(Glyphs.Keyboard, contentDescription = if (open) "Hide keyboard" else "Show keyboard", tint = if (open) Graphite.text else Graphite.muted)
        }
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val colors = MaterialTheme.colorScheme
            FilledTonalButton(
                enabled = online,
                onClick = { keyboard.ctrl = !keyboard.ctrl },
                modifier = Modifier.semantics { selected = keyboard.ctrl },
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = if (keyboard.ctrl) colors.primary else Graphite.high,
                    contentColor = if (keyboard.ctrl) colors.onPrimary else Graphite.text,
                ),
                contentPadding = ButtonDefaults.SmallContentPadding,
            ) { Text("Ctrl") }
            shortcuts.forEach { KeyButton(it, enabled = online) { onShortcut(it) } }
        }
        if (onMessage != null) IconButton(onClick = onMessage) {
            Icon(Glyphs.Message, contentDescription = if (messageOpen) "Hide text field" else "Show text field", tint = if (messageOpen) Graphite.text else Graphite.muted)
        }
    }
}
