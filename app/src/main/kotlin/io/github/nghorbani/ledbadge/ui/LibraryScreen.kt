package io.github.nghorbani.ledbadge.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.nghorbani.ledbadge.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * The sprites the app knows: your own (edit, copy, delete), then the badge emojis and the other
 * built-ins, which are copied before editing. Deleting a sprite first says how many projects use it
 * ([uses]); its shortcodes then show as plain text. A count or a delete that fails says so and leaves
 * the screen as it was.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    contents: LibraryContents,
    uses: suspend (String) -> Int,
    onEdit: (String) -> Unit,
    onCopy: (String) -> Unit,
    onDraw: () -> Unit,
    onDelete: suspend (String) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.library)) },
                actions = { TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            section(":own", R.string.library_own)
            if (contents.own.isEmpty()) {
                item(key = ":own-empty") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.library_own_empty), Modifier.weight(1f))
                        Button(onClick = onDraw, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.draw_one)) }
                    }
                }
            } else {
                items(contents.own, key = { "own:${it.name}" }) { choice ->
                    // The name of an own sprite stays; a copy is how it gets another one.
                    SpriteRow(choice) {
                        TextButton(onClick = { onEdit(choice.name) }) { Text(stringResource(R.string.edit)) }
                        TextButton(onClick = { onCopy(choice.name) }) { Text(stringResource(R.string.copy_to_edit)) }
                        TextButton(onClick = { deleting = choice.name }) { Text(stringResource(R.string.delete)) }
                    }
                }
                item(key = ":draw") {
                    TextButton(onClick = onDraw, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.draw_sprite)) }
                }
            }
            section(":emoji", R.string.library_badge_emojis, R.string.library_badge_emojis_about)
            items(contents.badgeEmojis, key = { "emoji:${it.name}" }) { choice ->
                SpriteRow(choice) { TextButton(onClick = { onCopy(choice.name) }) { Text(stringResource(R.string.copy_to_edit)) } }
            }
            section(":builtin", R.string.library_built_in)
            items(contents.builtIns, key = { "builtin:${it.name}" }) { choice ->
                SpriteRow(choice) { TextButton(onClick = { onCopy(choice.name) }) { Text(stringResource(R.string.copy_to_edit)) } }
            }
        }
    }

    deleting?.let { name ->
        // The count is read when the dialog opens; Delete waits for it, so the warning is never skipped.
        // A count that fails says so and leaves the choice to you.
        var count by remember(name) { mutableStateOf<Int?>(null) }
        var unknown by remember(name) { mutableStateOf(false) }
        LaunchedEffect(name) {
            try {
                count = uses(name)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                unknown = true
            }
        }
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.sprite_delete_question, name)) },
            text = {
                when (val n = count) {
                    null -> Text(if (unknown) stringResource(R.string.sprite_uses_unknown) else "")
                    0 -> Text(stringResource(R.string.sprite_delete_unused))
                    else -> Text(pluralStringResource(R.plurals.sprite_delete_used, n, n))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleting = null
                        scope.launch {
                            try {
                                onDelete(name)
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                snackbar.showSnackbar(resources.getString(R.string.sprite_delete_failed, name))
                            }
                        }
                    },
                    enabled = count != null || unknown,
                ) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.keep)) } },
        )
    }
}

private fun LazyListScope.section(key: String, title: Int, about: Int? = null) {
    item(key = key) {
        Spacer(Modifier.size(8.dp))
        Text(stringResource(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        about?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
    }
}

/** One drawing: its lights, then its phone emoji if any and its shortcode with the [actions] under them. */
@Composable
private fun SpriteRow(choice: EmojiChoice, actions: @Composable RowScope.() -> Unit) {
    val shortcode = ":${choice.name}:"
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        PixelArt(choice.bitmap, Modifier.size(width = 72.dp, height = 24.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(choice.emoji?.let { stringResource(R.string.library_item, it, shortcode) } ?: shortcode)
            Row(content = actions)
        }
    }
}
