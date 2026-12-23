package com.apkforge.pro.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import com.apkforge.pro.core.Storage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Shows how much space each project folder takes and deletes one after confirmation. */
@Composable
fun StorageCard(state: AppState) {
    val ctx = LocalContext.current
    var items by remember { mutableStateOf<List<Pair<File, Long>>>(emptyList()) }
    var doomed by remember { mutableStateOf<File?>(null) }

    fun scan(): List<Pair<File, Long>> = Storage.defaultProjectsDir(ctx).listFiles().orEmpty()
        .map { f -> f to f.walkTopDown().filter { it.isFile }.sumOf { it.length() } }
        .sortedByDescending { it.second }

    SectionCard("Project storage") {
        TextButton(onClick = {
            state.runTask("Measuring projects…") { items = withContext(Dispatchers.IO) { scan() } }
        }) { Text("Scan") }
        items.forEach { (dir, size) ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("${dir.name}\n${"%.1f".format(size / 1048576.0)} MB", Modifier.weight(1f), fontSize = 12.sp)
                TextButton(enabled = !state.busy, onClick = { doomed = dir }) { Text("Delete") }
            }
        }
    }

    doomed?.let { dir ->
        AlertDialog(
            onDismissRequest = { doomed = null },
            title = { Text("Delete ${dir.name}?") },
            text = { Text("All files and unsaved edits in this folder will be lost. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    doomed = null
                    if (state.projectDir?.absolutePath?.startsWith(dir.absolutePath) == true) {
                        state.projectDir = null
                        state.project = null
                    }
                    state.runTask("Deleting ${dir.name}…") {
                        items = withContext(Dispatchers.IO) {
                            if (!dir.deleteRecursively()) error("Could not delete everything")
                            scan()
                        }
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { doomed = null }) { Text("Cancel") } }
        )
    }
}
