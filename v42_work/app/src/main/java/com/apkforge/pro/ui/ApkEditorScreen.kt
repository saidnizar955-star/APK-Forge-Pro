package com.apkforge.pro.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apkforge.pro.core.ApkRebuilder
import com.apkforge.pro.core.DeviceKey
import com.apkforge.pro.core.Files2
import com.apkforge.pro.core.InstalledApps
import com.apkforge.pro.core.ManifestEditor
import com.apkforge.pro.core.Storage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipFile

private const val MANIFEST = "AndroidManifest.xml"

@Composable
fun ApkEditorScreen(state: AppState, onEdit: (File) -> Unit) {
    val ctx = LocalContext.current
    var names by remember { mutableStateOf<List<String>>(emptyList()) }
    var screens by remember { mutableStateOf<List<ManifestEditor.Screen>>(emptyList()) }
    var filter by remember { mutableStateOf("") }
    var newName by remember { mutableStateOf("") }
    var replaceTarget by remember { mutableStateOf<String?>(null) }

    fun workFile(entry: String): File {
        val root = File(Storage.defaultProjectsDir(ctx), "apkedit/${System.nanoTime()}")
        return Files2.safeResolve(root, entry).also { it.parentFile?.mkdirs() }
    }

    fun extract(apk: File, entry: String): File = workFile(entry).also { out ->
        ZipFile(apk).use { z ->
            z.getInputStream(z.getEntry(entry)).use { i -> out.outputStream().use { i.copyTo(it) } }
        }
    }

    /** The manifest as it stands, including edits that are still pending. */
    fun manifestBytes(apk: File): ByteArray =
        state.changes[MANIFEST]?.readBytes()
            ?: ZipFile(apk).use { z -> z.getInputStream(z.getEntry(MANIFEST)).use { it.readBytes() } }

    var loaded by remember { mutableStateOf<File?>(null) }
    // Keyed on busy too: a rebuild changes currentApk while its own task is still running.
    LaunchedEffect(state.currentApk, state.busy) {
        val apk = state.currentApk ?: return@LaunchedEffect
        if (state.busy || loaded == apk) return@LaunchedEffect
        loaded = apk
        if (state.changesFor != apk) {
            state.changes = emptyMap()
            state.changesFor = apk
        }
        state.runTask("Reading APK…") {
            names = withContext(Dispatchers.IO) { ZipFile(apk).use { z -> z.entries().asSequence().map { it.name }.toList() } }
            screens = try {
                withContext(Dispatchers.IO) { ManifestEditor.screens(manifestBytes(apk)) }
            } catch (e: Exception) {
                state.log("Manifest not editable: ${e.message}")
                emptyList()
            }
        }
    }

    val pickFile = rememberApkPicker(state) { picked ->
        val entry = replaceTarget ?: return@rememberApkPicker
        state.changes = state.changes + (entry to picked)
        replaceTarget = null
    }

    fun editManifest(label: String, edit: (ByteArray) -> ByteArray) {
        val apk = state.currentApk ?: return
        state.runTask(label) {
            val (file, list) = withContext(Dispatchers.IO) {
                val bytes = edit(manifestBytes(apk))
                workFile(MANIFEST).also { it.writeBytes(bytes) } to ManifestEditor.screens(bytes)
            }
            state.changes = state.changes + (MANIFEST to file)
            screens = list
            state.log("$label done. Build the APK to apply it.")
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val apk = state.currentApk
        if (apk == null) {
            Text("Open an APK from Home first.")
            return@Column
        }
        Text(apk.name, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

        SectionCard("Screens (${screens.size})") {
            screens.forEach { s ->
                Text((if (s.launcher) "▶ " else "") + s.name, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(enabled = !s.launcher, onClick = {
                        editManifest("Delete screen") { ManifestEditor.removeScreen(it, s.name) }
                    }) { Text("Delete") }
                    TextButton(enabled = !s.launcher, onClick = {
                        editManifest("Set start screen") { ManifestEditor.setStartScreen(it, s.name) }
                    }) { Text("Start here") }
                    TextButton(enabled = s.exported != null, onClick = {
                        editManifest("Change exported") { ManifestEditor.setExported(it, s.name, s.exported != "true") }
                    }) { Text("exported=${s.exported ?: "unset"}") }
                }
            }
        }

        SectionCard("App flags") {
            listOf("debuggable", "allowBackup").forEach { flag ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        editManifest("$flag=true") { ManifestEditor.setApplicationFlag(it, flag, true) }
                    }) { Text("$flag on") }
                    OutlinedButton(onClick = {
                        editManifest("$flag=false") { ManifestEditor.setApplicationFlag(it, flag, false) }
                    }) { Text("off") }
                }
            }
        }

        SectionCard("Files (${names.size})") {
            OutlinedTextField(filter, { filter = it }, label = { Text("Filter entries") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            names.filter { it.contains(filter, ignoreCase = true) }.take(60).forEach { name ->
                Text(name, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { state.changes = state.changes + (name to null) }) { Text("Delete") }
                    TextButton(onClick = { replaceTarget = name; pickFile() }) { Text("Replace") }
                    TextButton(onClick = {
                        state.runThen("Extracting…", {
                            withContext(Dispatchers.IO) { state.changes[name] ?: extract(apk, name) }
                        }) { file ->
                            state.changes = state.changes + (name to file)
                            onEdit(file)
                        }
                    }) { Text("Edit") }
                }
            }
            OutlinedTextField(newName, { newName = it }, label = { Text("New entry path, e.g. assets/a.json") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedButton(enabled = newName.isNotBlank(), onClick = { replaceTarget = newName.trim(); pickFile() }) {
                Text("Add file")
            }
        }

        SectionCard("Pending changes (${state.changes.size})") {
            state.changes.forEach { (name, file) ->
                Row {
                    Text((if (file == null) "− " else "~ ") + name, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { state.changes = state.changes - name }) { Text("Drop") }
                }
            }
            Button(enabled = state.changes.isNotEmpty() && !state.dirty, modifier = Modifier.fillMaxWidth(), onClick = {
                val changes = state.changes
                state.runTask("Rebuilding APK…") {
                    val out = withContext(Dispatchers.IO) {
                        val out = File(Storage.defaultProjectsDir(ctx), "output/edited_${System.currentTimeMillis() / 1000}_unsigned.apk")
                        out.parentFile?.mkdirs()
                        ApkRebuilder.rebuild(apk, changes, out)
                        val signed = DeviceKey.sign(out)
                        out.delete()
                        InstalledApps.shareFile(ctx, signed, "application/vnd.android.package-archive")
                        signed
                    }
                    state.changes = emptyMap()
                    state.changesFor = out
                    state.currentApk = out
                    state.analysis = null
                    state.log("Signed APK: ${out.absolutePath}. Uninstall the original first: the signature differs.")
                }
            }) { Text("Build and sign APK") }
        }
        ConsoleBox(state)
    }
}
