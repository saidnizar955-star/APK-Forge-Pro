package com.apkforge.pro.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apkforge.pro.core.DeviceKey
import com.apkforge.pro.core.ElfInspector
import com.apkforge.pro.core.Files2
import com.apkforge.pro.core.InstalledApps
import com.apkforge.pro.core.SoPatcher
import com.apkforge.pro.core.Storage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipFile

@Composable
private fun Field(value: String, label: String, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, label = { Text(label) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
}

private fun parseAddress(text: String): Long =
    text.trim().removePrefix("0x").toLongOrNull(16) ?: error("Not a hex number: $text")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PatchPanel(state: AppState) {
    val ctx = LocalContext.current
    var libs by remember { mutableStateOf<List<String>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var symbols by remember { mutableStateOf<List<ElfInspector.Symbol>>(emptyList()) }
    var offset by remember { mutableStateOf("") }
    var bytes by remember { mutableStateOf("") }
    var expected by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("1") }
    var arch by remember { mutableStateOf(SoPatcher.Arch.ARM64) }
    var view by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<Long>>(emptyList()) }

    fun workDir() = File(Storage.defaultProjectsDir(ctx), "patch/${System.currentTimeMillis()}")

    fun opened(file: File, entry: String?) {
        state.patchFile = file
        state.patchEntry = entry
        symbols = emptyList(); hits = emptyList(); view = ""; offset = ""
        arch = when {
            entry == null -> arch
            entry.contains("arm64") -> SoPatcher.Arch.ARM64
            entry.contains("armeabi") -> SoPatcher.Arch.THUMB
            entry.contains("x86_64") -> SoPatcher.Arch.X64
            else -> arch
        }
    }

    fun show(at: Long) {
        val f = state.patchFile ?: return
        offset = "%x".format(at)
        state.runTask("Reading…") {
            view = withContext(Dispatchers.IO) {
                val n = minOf(16L, f.length() - at).toInt()
                val current = SoPatcher.toHex(SoPatcher.read(f, at, n))
                "file offset 0x%x: %s".format(at, current)
            }
        }
    }

    val pick = rememberApkPicker(state) { picked ->
        state.runTask("Copying…") {
            val copy = withContext(Dispatchers.IO) { picked.copyTo(File(workDir(), picked.name)) }
            libs = emptyList()
            opened(copy, null)
        }
    }

    SectionCard("1 • Library") {
        Text(state.patchFile?.let { state.patchEntry ?: it.name } ?: "No library opened", fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = pick) { Text("Pick .so") }
            OutlinedButton(enabled = state.currentApk != null, onClick = {
                val apk = state.currentApk ?: return@OutlinedButton
                state.runTask("Listing libraries…") {
                    libs = withContext(Dispatchers.IO) {
                        ZipFile(apk).use { z ->
                            z.entries().asSequence().map { it.name }.filter { it.endsWith(".so") }.toList()
                        }
                    }
                    if (libs.isEmpty()) state.log("The APK has no .so entries.")
                }
            }) { Text("From current APK") }
        }
        libs.forEach { name ->
            Text(
                name, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                modifier = Modifier.fillMaxWidth().clickableRow {
                    val apk = state.currentApk ?: return@clickableRow
                    state.runTask("Extracting…") {
                        val out = withContext(Dispatchers.IO) {
                            val out = Files2.safeResolve(workDir(), name)
                            out.parentFile?.mkdirs()
                            ZipFile(apk).use { z ->
                                z.getInputStream(z.getEntry(name)).use { i -> out.outputStream().use { i.copyTo(it) } }
                            }
                            out
                        }
                        libs = emptyList()
                        opened(out, name)
                    }
                }.padding(vertical = 6.dp)
            )
        }
    }

    val lib = state.patchFile ?: return

    SectionCard("2 • Find") {
        Field(query, "Symbol name, or byte pattern (1F 20 ?? D5)") { query = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                state.runTask("Reading symbols…") {
                    symbols = withContext(Dispatchers.IO) {
                        ElfInspector.parse(lib).symbols.filter { it.exported && it.name.contains(query, true) }.take(60)
                    }
                    if (symbols.isEmpty()) state.log("No exported symbol matches.")
                }
            }) { Text("Symbols") }
            OutlinedButton(onClick = {
                state.runTask("Searching bytes…") {
                    hits = withContext(Dispatchers.IO) { SoPatcher.find(lib, query) }
                    state.log("${hits.size} match(es).")
                }
            }) { Text("Byte pattern") }
        }
        symbols.forEach { s ->
            Text(
                "0x%x  %s (%d bytes)".format(s.address, s.name, s.size),
                fontSize = 11.sp, fontFamily = FontFamily.Monospace,
                modifier = Modifier.fillMaxWidth().clickableRow {
                    state.runThen("Mapping address…", {
                        // On 32-bit ARM an odd symbol address marks Thumb code.
                        val thumb = arch != SoPatcher.Arch.ARM64 && arch != SoPatcher.Arch.X64 && s.address % 2 == 1L
                        val va = if (thumb) s.address - 1 else s.address
                        if (arch == SoPatcher.Arch.ARM32 || arch == SoPatcher.Arch.THUMB) {
                            arch = if (thumb) SoPatcher.Arch.THUMB else SoPatcher.Arch.ARM32
                        }
                        withContext(Dispatchers.IO) { SoPatcher.vaToOffset(lib, va) }
                    }) { at -> show(at) }
                }.padding(vertical = 5.dp)
            )
        }
        hits.take(60).forEach { at ->
            Text("offset 0x%x".format(at), fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                modifier = Modifier.fillMaxWidth().clickableRow { show(at) }.padding(vertical = 5.dp))
        }
    }

    SectionCard("3 • Patch") {
        Field(offset, "File offset (hex)") { offset = it }
        OutlinedButton(onClick = {
            try { show(parseAddress(offset)) } catch (e: Exception) { state.log(e.message ?: "Bad offset") }
        }) { Text("Show bytes") }
        if (view.isNotEmpty()) Text(view, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.secondary)

        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SoPatcher.Arch.values().forEach { a ->
                FilterChip(selected = a == arch, onClick = { arch = a }, label = { Text(a.label) })
            }
        }
        Field(value, "Return value (decimal)") { value = it }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                try {
                    bytes = SoPatcher.toHex(SoPatcher.returnValue(arch, value.trim().toInt()))
                } catch (e: Exception) { state.log(e.message ?: "Bad value") }
            }) { Text("return value") }
            OutlinedButton(onClick = { bytes = SoPatcher.toHex(SoPatcher.returnVoid(arch)) }) { Text("return") }
            OutlinedButton(onClick = { bytes = SoPatcher.toHex(SoPatcher.nop(arch)) }) { Text("NOP") }
        }
        Field(bytes, "New bytes (hex)") { bytes = it }
        Field(expected, "Expected old bytes (optional check)") { expected = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                state.runThen("Patching…", {
                    val at = parseAddress(offset)
                    withContext(Dispatchers.IO) {
                        SoPatcher.patch(
                            lib, at, SoPatcher.parseHex(bytes),
                            expected.takeIf { it.isNotBlank() }?.let { SoPatcher.parseHex(it) }
                        )
                    }
                    state.log("Patched at 0x%x.".format(at))
                    at
                }) { at -> show(at) }
            }) { Text("Apply") }
            OutlinedButton(onClick = {
                state.runTask("Undoing…") {
                    val undone = withContext(Dispatchers.IO) { SoPatcher.undo(lib) }
                    state.log(if (undone) "Last patch reverted." else "Nothing to undo.")
                    view = ""
                }
            }) { Text("Undo") }
            OutlinedButton(onClick = {
                state.runTask("Reading journal…") {
                    view = withContext(Dispatchers.IO) { SoPatcher.history(lib).joinToString("\n").ifEmpty { "No patches." } }
                }
            }) { Text("History") }
        }
    }

    SectionCard("4 • Save") {
        Button(enabled = state.patchEntry != null && state.currentApk != null, modifier = Modifier.fillMaxWidth(), onClick = {
            val apk = state.currentApk ?: return@Button
            val entry = state.patchEntry ?: return@Button
            state.runTask("Rebuilding APK…") {
                val out = withContext(Dispatchers.IO) {
                    val out = File(Storage.defaultProjectsDir(ctx), "output/patched_${System.currentTimeMillis() / 1000}_unsigned.apk")
                    out.parentFile?.mkdirs()
                    SoPatcher.repack(apk, entry, lib, out)
                    DeviceKey.sign(out).also { out.delete() }
                }
                // Further patches must build on this output, not on the untouched input.
                state.currentApk = out
                state.analysis = null
                state.log("Signed APK: ${out.absolutePath}. Uninstall the original first: the signature differs.")
            }
        }) { Text("Put back into APK and sign") }
        OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
            state.runTask("Sharing…") { withContext(Dispatchers.IO) { InstalledApps.shareFile(ctx, lib) } }
        }) { Text("Share patched .so") }
        state.currentApk?.takeIf { it.name.startsWith("patched_") }?.let { apk ->
            OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                state.runTask("Sharing…") { withContext(Dispatchers.IO) { InstalledApps.shareFile(ctx, apk) } }
            }) { Text("Share patched APK") }
        }
    }
}
