package io.github.lordofpolls.shellwave.feature.session

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Lightweight built-in remote text editor for desktop (T045): monospace editing with
 * line numbers, find-next, and dirty tracking; saving is delegated to the caller
 * (typically an SFTP upload back to the same remote path). Android keeps its
 * Sora-backed editor in `:app` behind the same conceptual slot — this composable is
 * the shared-ui/desktop realization and intentionally has no syntax highlighting
 * dependency (TextMate grammars ship as resources for a future highlighter pass).
 */
@Composable
fun RemoteTextEditorDialog(
    title: String,
    initialText: String,
    onSave: (String) -> Unit,
    onClose: () -> Unit,
) {
    var field by remember(title) { mutableStateOf(TextFieldValue(initialText)) }
    var findText by remember { mutableStateOf("") }
    var findStatus by remember { mutableStateOf<String?>(null) }
    val dirty = field.text != initialText
    val lineCount = remember(field.text) { field.text.count { it == '\n' } + 1 }

    fun findNext() {
        if (findText.isEmpty()) {
            findStatus = null
            return
        }
        val from = field.selection.end.coerceIn(0, field.text.length)
        val idx = (field.text.indexOf(findText, from).takeIf { it >= 0 }
            ?: field.text.indexOf(findText, 0).takeIf { it >= 0 }) ?: -1
        if (idx < 0) {
            findStatus = "Not found: $findText"
        } else {
            findStatus = null
            field = field.copy(selection = TextRange(idx, idx + findText.length))
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = findText,
                        onValueChange = { findText = it },
                        label = { Text("Find") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { findNext() }) { Text("Find next") }
                }
                findStatus?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(320.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(8.dp),
                ) {
                    Column(
                        Modifier
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        for (line in 1..lineCount) {
                            Text(
                                line.toString(),
                                style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    BasicTextField(
                        value = field,
                        onValueChange = { field = it },
                        textStyle = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                    )
                }
                if (dirty) {
                    Text(
                        "Unsaved changes",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = dirty, onClick = { onSave(field.text) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text("Close") }
        },
    )
}
