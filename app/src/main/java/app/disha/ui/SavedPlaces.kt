package app.disha.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.disha.MainViewModel
import app.disha.data.Place
import app.disha.data.sameAs

/** The colour of saved places: stars on the map, icons in lists. */
val Gold = Color(0xFFFFB300)

/** A house for Home, a briefcase for Work, a star for anything else. */
fun savedIcon(nickname: String): ImageVector = when (nickname.trim().lowercase()) {
    "home" -> Icons.Rounded.Home
    "work" -> Icons.Rounded.Work
    else -> Icons.Rounded.Star
}

/** Save [place] under a nickname, or rename or remove it if it's already saved. */
@Composable
fun SavePlaceDialog(vm: MainViewModel, place: Place, onDismiss: () -> Unit) {
    val existing = vm.savedFor(place)
    val start = existing?.nickname ?: place.name
    var nick by remember { mutableStateOf(TextFieldValue(start, TextRange(0, start.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    // Only offer Home and Work if no other place has that name already.
    val taken = vm.saved.filterNot { it.place.sameAs(place) }.map { it.nickname.trim().lowercase() }.toSet()
    val save = { vm.save(place, nick.text); onDismiss() }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Star, null, tint = Gold) },
        title = { Text(if (existing == null) "Save place" else "Edit saved place") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    listOf(place.name, place.address).filter { it.isNotEmpty() }.joinToString(", "),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                OutlinedTextField(
                    value = nick, onValueChange = { nick = it }, label = { Text("Nickname") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                val picks = listOf("Home", "Work").filter { it.lowercase() !in taken }
                if (picks.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    picks.forEach { n ->
                        SuggestionChip(
                            onClick = { nick = TextFieldValue(n, TextRange(n.length)) },
                            label = { Text(n) },
                            icon = { Icon(savedIcon(n), null, Modifier.size(18.dp)) },
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = save) { Text("Save") } },
        dismissButton = {
            Row {
                if (existing != null) TextButton(onClick = { vm.unsave(place); onDismiss() }) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
