package com.apkforge.pro.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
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
import com.apkforge.pro.core.BinaryTools
import com.apkforge.pro.core.DeviceKey
import com.apkforge.pro.core.DexInspector
import com.apkforge.pro.core.ElfInspector
import com.apkforge.pro.core.Files2
import com.apkforge.pro.core.InstalledApps
import com.apkforge.pro.core.JavaExporter
import com.apkforge.pro.core.ProjectManager
import com.apkforge.pro.core.Storage
import com.apkforge.pro.core.ZipAlign
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipFile

private enum class Tool(val label: String) {
    PATCH("Patch .so"), JAVA("Java source"), ELF(".so symbols"), DEX("DEX"), HEX("Hex"), STRINGS("Strings"), HASH("Hashes"), ALIGN("Zipalign"), SIGN("Sign APK"), LINKS("Links"), SDKS("SDKs"), PAGE16("16KB check"), SIZE("APK size"), AUDIT("Security")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsScreen(state: AppState) {
    val ctx = LocalContext.current
    var tool by remember { mutableStateOf(Tool.PATCH) }
    var target by remember { mutableStateOf(state.currentApk) }
    var input by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<String>>(emptyList()) }
    val pick = rememberApkPicker(state) { f -> target = f; entries = emptyList(); output = "" }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tool.values().forEach { t ->
                FilterChip(selected = t == tool, onClick = { tool = t; output = "" }, label = { Text(t.label) })
            }
        }

        if (tool == Tool.PATCH) {
            PatchPanel(state)
            ConsoleBox(state)
            return@Column
        }

        if (tool == Tool.JAVA) {
            Text(
                "Pick an APK or DEX, or use the current APK, then press Run. The code is reconstructed by jadx: " +
                    "names may be obfuscated, some methods may fail, and large apps can run out of memory.",
                fontSize = 12.sp
            )
            state.currentApk?.let { apk -> OutlinedButton(onClick = { target = apk }) { Text("Use current APK") } }
        }

        SectionCard("Target") {
            Text(target?.name ?: "No file selected", fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = pick) { Text("Pick file") }
                OutlinedButton(enabled = state.currentApk != null, onClick = {
                    val apk = state.currentApk ?: return@OutlinedButton
                    state.runTask("Listing entries…") {
                        entries = withContext(Dispatchers.IO) {
                            ZipFile(apk).use { z ->
                                z.entries().asSequence().map { it.name }
                                    .filter { it.endsWith(".so") || it.endsWith(".dex") }.toList()
                            }
                        }
                    }
                }) { Text("From current APK") }
            }
            entries.forEach { name ->
                Text(
                    name, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                    modifier = Modifier.fillMaxWidth().clickableRow {
                        val apk = state.currentApk ?: return@clickableRow
                        state.runTask("Extracting $name…") {
                            target = withContext(Dispatchers.IO) {
                                val out = Files2.safeResolve(File(ctx.cacheDir, "tools/${System.nanoTime()}"), name)
                                out.parentFile?.mkdirs()
                                ZipFile(apk).use { z ->
                                    z.getInputStream(z.getEntry(name)).use { i -> out.outputStream().use { i.copyTo(it) } }
                                }
                                out
                            }
                            entries = emptyList()
                        }
                    }.padding(vertical = 6.dp)
                )
            }
        }

        val hint = when (tool) {
            Tool.HEX -> "Offset (hex, e.g. 1a0)"
            Tool.ELF, Tool.DEX, Tool.STRINGS, Tool.LINKS -> "Filter (optional)"
            else -> null
        }
        hint?.let {
            OutlinedTextField(input, { v -> input = v }, label = { Text(it) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        }

        Button(enabled = target != null, modifier = Modifier.fillMaxWidth(), onClick = {
            val f = target ?: return@Button
            val chosen = tool
            val arg = input.trim()
            state.runTask("Running ${chosen.label}…") {
                output = ""
                output = withContext(Dispatchers.IO) {
                    when (chosen) {
                        Tool.PATCH -> ""
                        Tool.JAVA -> {
                            val projects = Storage.defaultProjectsDir(ctx)
                            val dir = File(projects, "java_${f.nameWithoutExtension}_${System.currentTimeMillis() / 1000}")
                            val r = JavaExporter.export(f, dir)
                            val zip = File(projects, "output/${dir.name}.zip")
                            zipFolder(dir, zip)
                            state.projectDir = dir
                            state.project = ProjectManager(dir)
                            InstalledApps.shareFile(ctx, zip, "application/zip")
                            "Java files: ${r.javaFiles}\nDecompile errors: ${r.errors}\n" +
                                "Browse them in Files, or share the ZIP:\n${zip.absolutePath}"
                        }
                        Tool.SIGN -> {
                            // Sign a copy in app storage so the result has a shareable, writable folder.
                            val dir = File(Storage.defaultProjectsDir(ctx), "output").apply { mkdirs() }
                            val copy = f.copyTo(File(dir, "${f.nameWithoutExtension}_unsigned.apk"), overwrite = true)
                            val signed = DeviceKey.sign(copy)
                            copy.delete()
                            InstalledApps.shareFile(ctx, signed, "application/vnd.android.package-archive")
                            "Signed (v2, device key): ${signed.absolutePath}"
                        }
                        Tool.ELF -> ElfInspector.report(f, arg)
                        Tool.DEX -> DexInspector.report(f, arg)
                        Tool.HEX -> {
                            val offset = if (arg.isEmpty()) 0L else arg.removePrefix("0x").toLongOrNull(16)
                                ?: error("Not a hex offset: $arg")
                            BinaryTools.hexDump(f, offset)
                        }
                        Tool.STRINGS -> BinaryTools.strings(f, arg)
                            .joinToString("\n") { "%08x  %s".format(it.first, it.second) }.ifEmpty { "(no matches)" }
                        Tool.HASH -> com.apkforge.pro.core.DexScanner.hashes(f)
                        Tool.LINKS -> com.apkforge.pro.core.DexScanner.links(f, arg)
                        Tool.SDKS -> com.apkforge.pro.core.DexScanner.sdks(f)
                        Tool.PAGE16 -> com.apkforge.pro.core.ApkTools.pageSizeReport(f)
                        Tool.SIZE -> com.apkforge.pro.core.ApkTools.sizeReport(f)
                        Tool.AUDIT -> com.apkforge.pro.core.SecurityAudit.report(f)
                        Tool.ALIGN -> {
                            val before = ZipAlign.misaligned(f)
                            val out = File(Storage.defaultProjectsDir(ctx), "output/${f.nameWithoutExtension}_aligned.apk")
                            out.parentFile?.mkdirs()
                            ZipAlign.align(f, out)
                            InstalledApps.shareFile(ctx, out, "application/vnd.android.package-archive")
                            "Misaligned before: ${before.size}\nMisaligned after: ${ZipAlign.misaligned(out).size}\n" +
                                "Saved: ${out.absolutePath}\nAligning removes v2+ signatures: sign the file again before installing."
                        }
                    }
                }
                state.toolOutput = output
            }
        }) { Text("Run") }

        if (output.isNotEmpty()) {
            SectionCard("Result") {
                SelectionContainer {
                    Column(Modifier.horizontalScroll(rememberScrollState())) {
                        Text(output.take(40_000), fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
        ConsoleBox(state)
    }
}
