package com.apkforge.pro.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Handyman
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.apkforge.pro.core.Axml
import com.apkforge.pro.core.Files2
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apkforge.pro.core.AnalysisResult
import com.apkforge.pro.core.ApkAnalyzer
import com.apkforge.pro.core.BuildPipeline
import com.apkforge.pro.core.BundledTools
import com.apkforge.pro.core.BuildProfile
import com.apkforge.pro.core.DeviceKey
import com.apkforge.pro.core.DiffEngine
import com.apkforge.pro.core.InstalledApp
import com.apkforge.pro.core.InstalledApps
import com.apkforge.pro.core.ProjectManager
import com.apkforge.pro.core.ProjectGraph
import com.apkforge.pro.core.SearchEngine
import com.apkforge.pro.core.SplitApks
import com.apkforge.pro.core.Storage
import com.apkforge.pro.core.Validator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

enum class Screen(val title: String, val icon: ImageVector) {
    HOME("Home", Icons.Filled.Home),
    QUICK("Quick Edit", Icons.Filled.PlayArrow),
    ANALYZER("APK Analyzer", Icons.Filled.Search),
    EXPLORER("Project Explorer", Icons.Filled.FolderOpen),
    EDITOR("Editor", Icons.Filled.Code),
    TOOLS("Tools", Icons.Filled.Handyman),
    APKEDIT("APK Editor", Icons.Filled.Tune),
    AI("AI Assistant", Icons.Filled.Code),
    AILAB("AI Lab", Icons.Filled.Tune),
    ABOUT("About", Icons.Filled.Home),
    SEARCH("Search / Replace", Icons.Filled.Search),
    DIFF("APK Diff", Icons.Filled.CompareArrows),
    BUILD("Build Pipeline", Icons.Filled.Build),
    APPS("Installed Apps", Icons.Filled.InstallMobile),
    SETTINGS("Settings & Profiles", Icons.Filled.Settings)
}

class AppState {
    var currentApk by mutableStateOf<File?>(null)
    var analysis by mutableStateOf<AnalysisResult?>(null)
    var projectDir by mutableStateOf<File?>(null)
    var project by mutableStateOf<ProjectManager?>(null)
    var openFile by mutableStateOf<File?>(null)
    var editorText by mutableStateOf("")
    var logLines by mutableStateOf<List<String>>(emptyList())
    var busy by mutableStateOf(false)
    var busyLabel by mutableStateOf("")
    var profile by mutableStateOf<BuildProfile?>(null)
    var profiles by mutableStateOf<List<BuildProfile>>(emptyList())
    var profileIndex by mutableStateOf(0)
    var recentProjects by mutableStateOf<List<String>>(emptyList())

    var scope: kotlinx.coroutines.CoroutineScope? = null
    var loadedFile by mutableStateOf<File?>(null)
    var savedText by mutableStateOf("")
    var patchFile by mutableStateOf<File?>(null)
    var patchEntry by mutableStateOf<String?>(null)
    var changes by mutableStateOf<Map<String, File?>>(emptyMap())
    var changesFor by mutableStateOf<File?>(null)
    var toolOutput by mutableStateOf("")
    var agentPending by mutableStateOf<PendingEdit?>(null)
    var agentAnswer by mutableStateOf("")
    @Volatile var agentStop = false
    var lastReplace by mutableStateOf<Pair<File, File>?>(null) // project source to backup
    var aiHistory by mutableStateOf(listOf<Pair<String, String>>())
    var aiAnswer by mutableStateOf("")
    var editable by mutableStateOf(false)
    val dirty: Boolean get() = editable && editorText != savedText

    @Synchronized
    fun log(msg: String) {
        logLines = (logLines + msg).takeLast(500)
    }

    fun open(file: File): Boolean {
        if (dirty && file != loadedFile) {
            log("Unsaved changes in ${loadedFile?.name}: save or reload it first.")
            return false
        }
        openFile = file
        return true
    }
}

@Composable
fun AppRoot(state: AppState) {
    var screen by remember { mutableStateOf(Screen.HOME) }
    val ctx = LocalContext.current
    state.scope = rememberCoroutineScope()

    LaunchedInit(state, ctx)
    BackHandler(enabled = screen != Screen.HOME) { screen = Screen.HOME }

    Scaffold(
        topBar = {
            TopBar(
                title = screen.title,
                onBack = if (screen != Screen.HOME) ({ screen = Screen.HOME }) else null,
                busy = state.busy
            )
        },
        bottomBar = {
            BottomNav(current = screen, onSelect = { screen = it })
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (screen) {
                Screen.HOME -> HomeScreen(state,
                    go = { screen = it },
                    onApkPicked = { f -> pickApk(state, f) })
                Screen.ANALYZER -> AnalyzerScreen(state,
                    onApkPicked = { f -> pickApk(state, f) })
                Screen.EXPLORER -> ExplorerScreen(state,
                    onOpenFile = { f -> if (state.open(f)) screen = Screen.EDITOR })
                Screen.EDITOR -> EditorScreen(state)
                Screen.SEARCH -> SearchScreen(state,
                    onOpenFile = { f -> if (state.open(f)) screen = Screen.EDITOR })
                Screen.TOOLS -> ToolsScreen(state)
                Screen.AI -> AiScreen(state)
                Screen.AILAB -> AiLabScreen(state)
                Screen.ABOUT -> AboutScreen(state)
                Screen.APKEDIT -> ApkEditorScreen(state,
                    onEdit = { f -> if (state.open(f)) screen = Screen.EDITOR })
                Screen.QUICK -> QuickEditScreen(state, go = { screen = it })
                Screen.DIFF -> DiffScreen(state)
                Screen.BUILD -> BuildScreen(state)
                Screen.APPS -> AppsScreen(state)
                Screen.SETTINGS -> SettingsScreen(state)
            }
            if (state.busy) {
                Box(
                    // The empty clickable swallows touches meant for the screen underneath.
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.65f))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(10.dp))
                        Text(state.busyLabel, color = Color.White, fontSize = 14.sp)
                        if (screen == Screen.BUILD) {
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = { BuildPipeline.cancel(); state.log("Cancel requested.") }) { Text("Cancel") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LaunchedInit(state: AppState, ctx: android.content.Context) {
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (state.profile == null) {
            state.profile = Storage.loadSettings(ctx)
            state.profiles = Storage.loadProfiles(ctx)
            state.profileIndex = state.profiles.indexOfFirst { it.name == state.profile?.name }.coerceAtLeast(0)
            state.recentProjects = Storage.recentProjects(ctx)
            state.log("APK Forge Pro V41 ready.")
        }
    }
}

fun pickApk(state: AppState, file: File) {
    state.runTask("Analyzing ${file.name}…") {
        val result = withContext(Dispatchers.IO) { ApkAnalyzer.analyze(file) }
        state.currentApk = file
        state.analysis = result
        state.log("Loaded ${file.name}: ${result.entryCount} entries" + (result.error?.let { " (error: $it)" } ?: ""))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopBar(title: String, onBack: (() -> Unit)?, busy: Boolean) {
    TopAppBar(
        title = { Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp) },
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface
        )
    )
}

@Composable
fun BottomNav(current: Screen, onSelect: (Screen) -> Unit) {
    val items = listOf(
        Screen.HOME to "Home", Screen.ANALYZER to "Analyze", Screen.EXPLORER to "Files",
        Screen.TOOLS to "Tools", Screen.AILAB to "AI Lab", Screen.BUILD to "Build"
    )
    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
        items.forEach { (screen, label) ->
            NavigationBarItem(
                selected = screen == current,
                onClick = { onSelect(screen) },
                icon = { Icon(screen.icon, contentDescription = null) },
                label = { Text(label) }
            )
        }
    }
}

fun Modifier.clickableRow(onClick: () -> Unit): Modifier = this.clickable(onClick = onClick)

@Composable
fun rememberApkPicker(state: AppState, onPicked: (File) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            state.runThen("Copying file…", { withContext(Dispatchers.IO) { copyUriToCache(ctx, uri) } }, onPicked)
        }
    }
    return { launcher.launch(arrayOf("*/*")) }
}

@Composable
fun rememberDirPicker(state: AppState, onPicked: (File) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            state.runTask("Importing folder…") {
                val dest = File(Storage.defaultProjectsDir(ctx), "Imported_${System.currentTimeMillis() / 1000}")
                withContext(Dispatchers.IO) { importTree(ctx, uri, dest) }
                onPicked(dest)
            }
        }
    }
    return { launcher.launch(null) }
}

@Composable
fun HomeScreen(state: AppState, go: (Screen) -> Unit, onApkPicked: (File) -> Unit) {
    val ctx = LocalContext.current
    val pickApk = rememberApkPicker(state, onApkPicked)
    val pickDir = rememberDirPicker(state) { dir ->
        state.projectDir = dir
        state.project = ProjectManager(dir)
        Storage.addRecentProject(ctx, dir.absolutePath)
        state.recentProjects = Storage.recentProjects(ctx)
        state.log("Project opened: ${dir.absolutePath}")
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Box(
                Modifier.fillMaxWidth()
                    .background(
                        Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary)),
                        RoundedCornerShape(26.dp)
                    )
                    .padding(22.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("APK Forge Pro", fontSize = 29.sp, fontWeight = FontWeight.Black, color = Color.White)
                    Text("V42 • AI Build Studio", fontSize = 13.sp, color = Color.White.copy(alpha = 0.88f))
                    Text(
                        "Build. Verify. Test. Repair.",
                        fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        listOf("AI TEAM", "EVIDENCE", "RUNTIME").forEach { label ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.14f)),
                                shape = RoundedCornerShape(50.dp)
                            ) {
                                Text(label, Modifier.padding(horizontal = 10.dp, vertical = 6.dp), fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            }
                        }
                    }
                }
            }
        }

        VerificationDashboard(
            logs = state.logLines,
            onBuild = { go(Screen.BUILD) },
            onRuntime = { go(Screen.TOOLS) },
            onMission = { go(Screen.AILAB) }
        )

        state.analysis?.let { r ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(14.dp)) {
                    Text("Current APK", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(r.file.name, fontSize = 14.sp)
                    Text("Size: ${"%.2f".format(r.sizeBytes / 1024.0 / 1024.0)} MB • Entries: ${r.entryCount} • DEX: ${r.dexFiles.size}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("SHA-256: ${r.sha256.take(24)}…", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        state.projectDir?.let { p ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(14.dp)) {
                    Text("Current Project", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(p.absolutePath, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = pickApk, modifier = Modifier.weight(1f)) { Text("Open APK") }
            OutlinedButton(onClick = pickDir, modifier = Modifier.weight(1f)) { Text("Open Project") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                state.runTask("Creating project…") {
                    val pm = withContext(Dispatchers.IO) {
                        val proj = File(Storage.defaultProjectsDir(ctx), "Forge_${System.currentTimeMillis() / 1000}")
                        ProjectManager(proj).also { it.init(state.currentApk?.absolutePath) }
                    }
                    state.projectDir = pm.root; state.project = pm
                    Storage.addRecentProject(ctx, pm.root.absolutePath)
                    state.recentProjects = Storage.recentProjects(ctx)
                    state.log("Project created in app storage.")
                }
            }, modifier = Modifier.weight(1f)) { Text("New Project") }
            OutlinedButton(onClick = { go(Screen.BUILD) }, modifier = Modifier.weight(1f)) { Text("Build Pipeline") }
        }

        Text("Workspace", fontWeight = FontWeight.Bold, fontSize = 17.sp)
        val tiles = listOf(
            Screen.APKEDIT to "Screens, flags, any file",
            Screen.ANALYZER to "Manifest, signatures, hashes",
            Screen.EXPLORER to "Project files and export",
            Screen.EDITOR to "Smali, XML, JSON",
            Screen.SEARCH to "Find and replace",
            Screen.DIFF to "Compare two APKs",
            Screen.APPS to "Installed packages",
            Screen.SETTINGS to "Tools and signing",
            Screen.TOOLS to "Patch lib.so, DEX, hex",
            Screen.AI to "Ask about the APK or code",
            Screen.AILAB to "Architecture graph + guided AI workflows",
            Screen.ABOUT to "CTX Cortex • channel"
        )
        tiles.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (s, desc) ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.weight(1f).height(112.dp).clickable { go(s) }
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(s.icon, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            Text(s.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
                            Text(desc, fontSize = 11.sp, maxLines = 2, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        if (state.recentProjects.isNotEmpty()) {
            Text("Recent Projects", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            state.recentProjects.take(5).forEach { path ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth().clickable {
                        val pm = ProjectManager(File(path))
                        state.projectDir = File(path); state.project = pm
                        state.log("Project reopened: $path")
                    }) {
                    Text(path, Modifier.padding(10.dp), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }

        Text("Console", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        ConsoleBox(state)
        Text(
            "Use only APKs and devices you own or are authorized to analyze/modify.",
            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun ConsoleBox(state: AppState) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.fillMaxWidth().height(170.dp).padding(10.dp).verticalScroll(rememberScrollState())) {
            if (state.logLines.isEmpty()) {
                Text("> Ready", fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                state.logLines.forEach { line ->
                    Text("> $line", fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

@Composable
fun AnalyzerScreen(state: AppState, onApkPicked: (File) -> Unit) {
    val ctx = LocalContext.current
    val pickApk = rememberApkPicker(state, onApkPicked)
    var report by remember { mutableStateOf("") }
    var integrity by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<com.apkforge.pro.core.SearchHit>>(emptyList()) }
    var entryQuery by remember { mutableStateOf("") }
    var entryResults by remember { mutableStateOf<List<String>>(emptyList()) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Button(onClick = pickApk, modifier = Modifier.fillMaxWidth()) { Text("Open APK") }

        val r = state.analysis
        if (r == null) {
            Text("No APK loaded yet. Open an APK to see inventory, SHA-256, DEX/native/assets, permissions, duplicates and largest files.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(r.file.name, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text("Size: ${"%.2f".format(r.sizeBytes / 1024.0 / 1024.0)} MB", fontSize = 13.sp)
                    Text("SHA-256: ${r.sha256}", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Entries: ${r.entryCount} • DEX: ${r.dexFiles.size} • Native: ${r.nativeLibs.size} • Assets: ${r.assets.size}", fontSize = 13.sp)
                    Text("Manifest: ${r.hasManifest} • resources.arsc: ${r.hasResources} • ZIP valid: ${r.isValidZip}", fontSize = 13.sp)
                    Text("Certificates: ${r.certificates.joinToString(", ").ifEmpty { "—" }}", fontSize = 12.sp)
                    Text("Signature schemes (not verified): ${r.signatureSchemes.joinToString(", ").ifEmpty { "none" }}", fontSize = 12.sp)
                    r.manifest?.let { m ->
                        Text("${m.packageName} ${m.versionName ?: ""} (${m.versionCode ?: "?"})", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text("min SDK ${m.minSdk ?: "?"} • target ${m.targetSdk ?: "?"} • debuggable ${m.debuggable} • exported ${m.exported.size}", fontSize = 12.sp)
                        OutlinedButton(onClick = { report = m.xml.take(40_000) }) { Text("View manifest") }
                    }
                    r.warnings.take(10).forEach { Text("⚠ $it", fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
                    if (r.permissions.isNotEmpty()) {
                        Text("Permissions (${r.permissions.size})", fontWeight = FontWeight.SemiBold)
                        r.permissions.take(30).forEach { Text("• $it", fontSize = 12.sp, fontFamily = FontFamily.Monospace) }
                    }
                    com.apkforge.pro.core.PermissionAudit.flagged(r.permissions).forEach {
                        Text("⚠ ${it.first}: ${it.second}", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                    }
                    if (r.duplicates.isNotEmpty()) {
                        Text("Duplicate groups: ${r.duplicates.size}", fontWeight = FontWeight.SemiBold)
                        r.duplicates.take(10).forEach { Text(it.joinToString("  =  "), fontSize = 11.sp, fontFamily = FontFamily.Monospace) }
                    }
                    Text("Largest entries", fontWeight = FontWeight.SemiBold)
                    r.largest.take(12).forEach { Text("${it.size}  ${it.name}", fontSize = 12.sp, fontFamily = FontFamily.Monospace) }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    report = ApkAnalyzer.summaryText(r) + com.apkforge.pro.core.PermissionAudit.report(r.permissions)
                    state.log("Report generated.")
                }, modifier = Modifier.weight(1f)) { Text("Full Report") }
                OutlinedButton(onClick = {
                    state.runTask("Checking integrity…") {
                        integrity = withContext(Dispatchers.IO) { ApkAnalyzer.checkIntegrity(r.file) }
                    }
                }, modifier = Modifier.weight(1f)) { Text("Integrity") }
                OutlinedButton(onClick = {
                    state.runTask("Validating…") {
                        val v = withContext(Dispatchers.IO) { Validator.validateApk(r.file) }
                        report = v.toText()
                        state.log("Validation: ${if (v.ok) "OK" else "issues found"}")
                    }
                }, modifier = Modifier.weight(1f)) { Text("Validate") }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    state.runTask("Exporting report…") {
                        val f = withContext(Dispatchers.IO) {
                            Storage.exportReport(ctx, "report_${r.file.nameWithoutExtension}.txt", ApkAnalyzer.summaryText(r) + com.apkforge.pro.core.PermissionAudit.report(r.permissions))
                        }
                        report = "Exported: ${f.absolutePath}"
                        InstalledApps.shareFile(ctx, f, "text/plain")
                    }
                }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp)); Text("Export + Share")
                }
                OutlinedButton(onClick = {
                    state.runTask("Extracting APK…") {
                        val dest = File(Storage.defaultProjectsDir(ctx), r.file.nameWithoutExtension + "_extracted")
                        withContext(Dispatchers.IO) { ApkAnalyzer.extractApk(r.file, dest) }
                        state.projectDir = dest; state.project = ProjectManager(dest)
                        report = "Extracted to ${dest.absolutePath}"
                    }
                }, modifier = Modifier.weight(1f)) { Text("Extract APK") }
                OutlinedButton(onClick = {
                    state.runTask("Merging split APKs…") {
                        val outDir = File(Storage.defaultProjectsDir(ctx), "merged")
                        val merged = withContext(Dispatchers.IO) {
                            SplitApks.maybeMerge(r.file, outDir) { line -> state.log(line) }
                        }
                        if (merged.absolutePath == r.file.absolutePath) {
                            report = "No sibling splits found next to ${r.file.name}."
                        } else {
                            val result = withContext(Dispatchers.IO) { ApkAnalyzer.analyze(merged) }
                            state.currentApk = merged
                            state.analysis = result
                            report = "Merged → ${merged.absolutePath}\n${ApkAnalyzer.summaryText(result)}"
                            state.log("Merged splits into ${merged.name}")
                        }
                    }
                }, modifier = Modifier.weight(1f)) { Text("Merge Splits") }
            }

            if (integrity.isNotEmpty()) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Text(integrity, Modifier.padding(12.dp), fontSize = 13.sp)
                }
            }

            Text("Search inside APK (text entries)", fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(searchQuery, { searchQuery = it }, label = { Text("Text to find") }, modifier = Modifier.weight(1f), singleLine = true)
                Button(onClick = {
                    state.runTask("Searching APK…") {
                        searchResults = withContext(Dispatchers.IO) { ApkAnalyzer.searchInApk(r.file, searchQuery) }
                    }
                }) { Icon(Icons.Filled.Search, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Search") }
            }
            if (searchResults.isNotEmpty()) {
                Text("${searchResults.size} hit(s)", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                searchResults.take(60).forEach { hit ->
                    Text("${hit.file}:${hit.line}: ${hit.text}", fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                }
            }

            Text("Search entry names", fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(entryQuery, { entryQuery = it }, label = { Text("Entry substring") }, modifier = Modifier.weight(1f), singleLine = true)
                Button(onClick = {
                    state.runTask("Searching entries…") {
                        entryResults = withContext(Dispatchers.IO) { ApkAnalyzer.searchEntryNames(r.file, entryQuery) }
                    }
                }) { Text("Find") }
            }
            entryResults.take(80).forEach { Text(it, fontSize = 11.sp, fontFamily = FontFamily.Monospace) }

            if (report.isNotEmpty()) {
                Text("Report", fontWeight = FontWeight.Bold)
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Text(report, Modifier.padding(12.dp), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
        ConsoleBox(state)
    }
}

@Composable
fun ExplorerScreen(state: AppState, onOpenFile: (File) -> Unit) {
    val ctx = LocalContext.current
    var files by remember { mutableStateOf<List<File>>(emptyList()) }
    var filter by remember { mutableStateOf("") }

    androidx.compose.runtime.LaunchedEffect(state.projectDir) {
        val pm = state.project
        files = if (pm != null) withContext(Dispatchers.IO) { pm.listFiles() } else emptyList()
    }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            state.projectDir?.absolutePath ?: "No project opened. Open one from Home or extract an APK in Analyzer.",
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                val pm = state.project ?: return@OutlinedButton
                state.runTask("Creating snapshot…") {
                    val snap = withContext(Dispatchers.IO) { pm.snapshot() }
                    state.log("Snapshot: ${snap.absolutePath}")
                    files = withContext(Dispatchers.IO) { pm.listFiles() }
                }
            }, modifier = Modifier.weight(1f)) { Text("Snapshot") }
            OutlinedButton(onClick = {
                val pm = state.project ?: return@OutlinedButton
                state.runTask("Validating project…") {
                    val v = withContext(Dispatchers.IO) { Validator.validateProject(pm) }
                    state.log(v.toText().replace("\n", " | "))
                }
            }, modifier = Modifier.weight(1f)) { Text("Validate") }
        }
        OutlinedButton(onClick = {
            val pm = state.project ?: return@OutlinedButton
            state.runTask("Exporting ZIP…") {
                withContext(Dispatchers.IO) {
                    val out = File(Storage.defaultProjectsDir(ctx), "output/${pm.root.name}.zip")
                    zipFolder(pm.source, out)
                    InstalledApps.shareFile(ctx, out, "application/zip")
                }
            }
        }, modifier = Modifier.fillMaxWidth()) { Text("Export project as ZIP") }
        OutlinedTextField(filter, { filter = it }, label = { Text("Filter files") }, modifier = Modifier.fillMaxWidth(), singleLine = true)

        val shown = files.filter { filter.isBlank() || it.name.lowercase().contains(filter.lowercase()) }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(shown) { f ->
                val rel = try { f.relativeTo(state.project?.source ?: f.parentFile!!).path } catch (_: Exception) { f.name }
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth().clickable { if (f.isFile) onOpenFile(f) }) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (f.isDirectory) "📁" else "📄", fontSize = 16.sp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(rel, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            if (f.isFile) Text("${f.length()} bytes", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (f.isFile) {
                            IconButton(onClick = {
                                state.runTask("Sharing…") { withContext(Dispatchers.IO) { InstalledApps.shareFile(ctx, f) } }
                            }) {
                                Icon(Icons.Filled.Share, contentDescription = "Share", modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        }
        ConsoleBox(state)
    }
}

private const val MAX_EDIT = 512L * 1024

private fun loadForEditor(f: File): Pair<String, Boolean> {
    if (f.length() > MAX_EDIT) return "File is larger than 512 KB. Use Search, or Tools > Hex." to false
    val bytes = f.readBytes()
    if (Axml.isBinaryXml(bytes)) return Axml.toXml(Axml.parse(bytes)) to false
    val text = Files2.decodeText(bytes) ?: return "Binary file. Use Tools > Hex." to false
    return text to true
}

@Composable
fun EditorScreen(state: AppState) {
    fun load(f: File) = state.runTask("Opening ${f.name}…") {
        val (text, editable) = withContext(Dispatchers.IO) { loadForEditor(f) }
        state.editorText = text; state.savedText = text; state.editable = editable; state.loadedFile = f
    }
    androidx.compose.runtime.LaunchedEffect(state.openFile) {
        val f = state.openFile
        if (f != null && f != state.loadedFile) load(f)
    }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            state.openFile?.absolutePath ?: "No file open. Pick a file in Files.",
            fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (state.loadedFile != null && !state.editable) Text("Read only", color = MaterialTheme.colorScheme.secondary, fontSize = 12.sp)
        if (state.dirty) Text("● Unsaved changes", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                val f = state.loadedFile ?: return@Button
                val text = state.editorText
                state.runTask("Saving…") {
                    withContext(Dispatchers.IO) { f.writeText(text, Charsets.UTF_8) }
                    state.savedText = text
                    state.log("Saved ${f.name}")
                }
            }, modifier = Modifier.weight(1f), enabled = state.dirty) {
                Icon(Icons.Filled.Save, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Save")
            }
            OutlinedButton(onClick = { state.loadedFile?.let { load(it) } }, modifier = Modifier.weight(1f),
                enabled = state.loadedFile != null) { Text("Reload") }
        }
        OutlinedTextField(
            value = state.editorText,
            onValueChange = { state.editorText = it },
            readOnly = !state.editable,
            modifier = Modifier.fillMaxWidth().weight(1f),
            textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
            placeholder = { Text("Open a file from Files") }
        )
    }
}

@Composable
fun SearchScreen(state: AppState, onOpenFile: (File) -> Unit) {
    var query by remember { mutableStateOf("") }
    var replaceWith by remember { mutableStateOf("") }
    var useRegex by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<com.apkforge.pro.core.SearchHit>>(emptyList()) }
    var inApk by remember { mutableStateOf(true) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { inApk = true }, modifier = Modifier.weight(1f)) { Text(if (inApk) "● In APK" else "In APK") }
            OutlinedButton(onClick = { inApk = false }, modifier = Modifier.weight(1f)) { Text(if (!inApk) "● In Project" else "In Project") }
        }
        OutlinedTextField(query, { query = it }, label = { Text("Search text") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(replaceWith, { replaceWith = it }, label = { Text("Replace with (project only)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Button(onClick = {
            state.runTask("Searching…") {
                results = withContext(Dispatchers.IO) {
                    if (inApk && state.currentApk != null) ApkAnalyzer.searchInApk(state.currentApk!!, query)
                    else if (!inApk && state.project != null) SearchEngine.search(state.project!!.source, query)
                    else emptyList()
                }
                state.log("Search finished: ${results.size} match(es).")
            }
        }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Search, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Search")
        }
        OutlinedButton(onClick = { useRegex = !useRegex }, modifier = Modifier.fillMaxWidth()) {
            Text(if (useRegex) "● Regex replace" else "Regex replace: off")
        }
        OutlinedButton(onClick = {
            val pm = state.project ?: return@OutlinedButton
            state.runTask("Previewing…") {
                val r = withContext(Dispatchers.IO) {
                    SearchEngine.replace(pm.source, query, replaceWith, File(pm.backups, "preview"), useRegex, dryRun = true)
                }
                state.log("Preview: ${r.occurrences} match(es) in ${r.files} file(s). Nothing changed.")
            }
        }, modifier = Modifier.fillMaxWidth()) { Text("Preview Replace") }
        OutlinedButton(onClick = {
            val pm = state.project ?: return@OutlinedButton
            if (state.dirty) { state.log("Save or reload the open file first."); return@OutlinedButton }
            state.runTask("Replacing…") {
                val backup = pm.newBackupDir("replace")
                val r = withContext(Dispatchers.IO) {
                    SearchEngine.replace(pm.source, query, replaceWith, backup, useRegex)
                }
                if (r.files > 0) state.lastReplace = pm.source to backup
                state.loadedFile = null
                state.log("Replaced ${r.occurrences} in ${r.files} file(s). Originals are in ${pm.backups.absolutePath}")
                r.failed.forEach { state.log("Not replaced: $it") }
            }
        }, modifier = Modifier.fillMaxWidth()) { Text("Replace in Project") }
        OutlinedButton(enabled = state.lastReplace?.first == state.project?.source && state.lastReplace != null, onClick = {
            val (root, backup) = state.lastReplace ?: return@OutlinedButton
            if (state.dirty) { state.log("Save or reload the open file first."); return@OutlinedButton }
            state.runTask("Restoring…") {
                val n = withContext(Dispatchers.IO) { SearchEngine.restore(backup, root) }
                state.lastReplace = null
                state.loadedFile = null
                state.log("Restored $n file(s) to their state before the last replace.")
            }
        }, modifier = Modifier.fillMaxWidth()) { Text("Undo Last Replace") }

        Text("${results.size} result(s)", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        results.take(120).forEach { hit ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth().clickable {
                    val f = File(hit.file)
                    if (f.isAbsolute && f.exists()) onOpenFile(f)
                }) {
                Text("${hit.file}:${hit.line}\n${hit.text}", Modifier.padding(10.dp), fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            }
        }
        ConsoleBox(state)
    }
}

@Composable
fun DiffScreen(state: AppState) {
    var apkB by remember { mutableStateOf<File?>(null) }
    var resultText by remember { mutableStateOf("") }
    var changedEntries by remember { mutableStateOf<List<String>>(emptyList()) }
    var textDiffOut by remember { mutableStateOf("") }

    val pickB = rememberApkPicker(state) { f -> apkB = f; state.log("APK-B: ${f.name}") }
    val pickA = rememberApkPicker(state) { f -> pickApk(state, f) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("APK-A: ${state.currentApk?.name ?: "not selected"}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text("APK-B: ${apkB?.name ?: "not selected"}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = pickA, modifier = Modifier.weight(1f)) { Text("Pick APK-A") }
            OutlinedButton(onClick = pickB, modifier = Modifier.weight(1f)) { Text("Pick APK-B") }
        }
        Button(onClick = {
            val a = state.currentApk; val b = apkB
            if (a == null || b == null) { state.log("Pick both APKs first."); return@Button }
            state.runTask("Computing diff…") {
                val d = withContext(Dispatchers.IO) { DiffEngine.apkDiff(a, b) }
                changedEntries = d.changed
                resultText = DiffEngine.summary(d, a.name, b.name)
                state.log("Diff complete: +${d.added.size} -${d.removed.size} ~${d.changed.size}")
            }
        }, modifier = Modifier.fillMaxWidth()) { Text("Compare APKs") }

        if (resultText.isNotEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Text(resultText, Modifier.padding(12.dp), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
            }
        }
        if (changedEntries.isNotEmpty()) {
            Text("Changed entries — tap to view text diff", fontWeight = FontWeight.Bold)
            changedEntries.take(60).forEach { entry ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth().clickable {
                        val a = state.currentApk!!; val b = apkB!!
                        state.runTask("Building text diff…") {
                            textDiffOut = withContext(Dispatchers.IO) { DiffEngine.entryTextDiff(a, b, entry) }
                        }
                    }) {
                    Text(entry, Modifier.padding(10.dp), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
        if (textDiffOut.isNotEmpty()) {
            Text("Text diff", fontWeight = FontWeight.Bold)
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Text(textDiffOut.take(12000), Modifier.padding(12.dp), fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            }
        }
        ConsoleBox(state)
    }
}

@Composable
fun BuildScreen(state: AppState) {
    val ctx = LocalContext.current
    var baseName by remember { mutableStateOf("forge_output") }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        val profile = state.profile
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("Active profile: ${profile?.name ?: "—"}", fontWeight = FontWeight.Bold)
                Text("keystore: ${profile?.keystorePath?.ifEmpty { "not configured" }}", fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                Text("Project: ${state.projectDir?.absolutePath ?: "none"}", fontSize = 12.sp)
            }
        }
        OutlinedTextField(baseName, { baseName = it }, label = { Text("Output base name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                val apk = state.currentApk ?: run { state.log("Open an APK first."); return@OutlinedButton }
                val out = File(Storage.defaultProjectsDir(ctx), "${apk.nameWithoutExtension}_decoded_${System.currentTimeMillis() / 1000}")
                state.runTask("Decompiling with apktool…") {
                    val rc = withContext(Dispatchers.IO) { BuildPipeline.decompile(ctx, apk, out) { line -> state.log(line) } }
                    if (rc == 0 && out.isDirectory) {
                        state.projectDir = out; state.project = ProjectManager(out)
                        state.log("Decoded to ${out.absolutePath}")
                    } else {
                        state.log("Decompile failed (exit $rc).")
                    }
                }
            }, modifier = Modifier.weight(1f)) { Text("Decompile") }
        }

        Button(onClick = {
            val p = state.profile ?: return@Button
            val pm = state.project ?: run { state.log("Open a decoded project first."); return@Button }
            if (state.dirty) { state.log("Save or reload the open file first."); return@Button }
            val outDir = File(Storage.defaultProjectsDir(ctx), "output")
            state.runTask("Building…") {
                val signed = withContext(Dispatchers.IO) {
                    BuildPipeline.fullBuild(ctx, pm.source, outDir, baseName) { line -> state.log(line) }?.let { apk ->
                        runCatching {
                            if (p.keystorePath.isBlank()) DeviceKey.sign(apk)
                            else DeviceKey.signWithKeystore(apk, File(p.keystorePath), p.alias, p.keyPassword)
                        }.onFailure { state.log("Signing failed: ${it.message}") }.getOrNull()
                    }
                }
                if (signed == null) {
                    state.log("Build failed, see the console.")
                    com.apkforge.pro.core.BuildNotifier.post(ctx, "Build failed", "Open APK Forge Pro to see the log.")
                }
                else {
                    state.log("Signed: ${signed.absolutePath}")
                    InstalledApps.shareFile(ctx, signed, "application/vnd.android.package-archive")
                    com.apkforge.pro.core.BuildNotifier.post(ctx, "Build finished", signed.name)
                }
            }
        }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Full Build (Build → Align → Sign)")
        }
        ConsoleBox(state)
    }
}

@Composable
fun AppsScreen(state: AppState) {
    val ctx = LocalContext.current
    var apps by remember { mutableStateOf<List<InstalledApp>>(emptyList()) }
    var includeSystem by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                state.runTask("Listing apps…") {
                    apps = withContext(Dispatchers.IO) { InstalledApps.list(ctx, includeSystem) }
                    loaded = true
                }
            }) { Text("Load Apps") }
            OutlinedButton(onClick = {
                includeSystem = !includeSystem
                state.runTask("Listing apps…") {
                    apps = withContext(Dispatchers.IO) { InstalledApps.list(ctx, includeSystem) }
                    loaded = true
                }
            }) { Text(if (includeSystem) "System: ON" else "System: OFF") }
        }
        OutlinedTextField(filter, { filter = it }, label = { Text("Filter by name / package") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedButton(onClick = {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                ctx.startActivity(intent)
            } catch (_: Exception) { }
        }, modifier = Modifier.fillMaxWidth()) { Text("Grant All-Files Access (for APK browsing)") }

        val shown = apps.filter {
            filter.isBlank() || it.label.lowercase().contains(filter.lowercase()) || it.packageName.lowercase().contains(filter.lowercase())
        }
        Text("${shown.size} app(s)${if (loaded) "" else " — tap Load Apps"}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(shown) { app ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp)) {
                        Text(app.label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("${app.packageName} • v${app.versionName}${if (app.isSystem) " • system" else ""}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, fontFamily = FontFamily.Monospace)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState())) {
                            OutlinedButton(onClick = { InstalledApps.openApp(ctx, app.packageName) }) { Text("Open", fontSize = 12.sp) }
                            OutlinedButton(enabled = app.splitCount == 0, onClick = {
                                state.runTask("Preparing installer…") {
                                    withContext(Dispatchers.IO) { InstalledApps.installApk(ctx, app.sourceApk, "${app.packageName}.apk") }
                                }
                            }) { Text(if (app.splitCount == 0) "Reinstall APK" else "Split APK (${app.splitCount})", fontSize = 12.sp) }
                            OutlinedButton(onClick = {
                                state.runTask("Preparing APK…") {
                                    withContext(Dispatchers.IO) {
                                        InstalledApps.shareFile(ctx, app.sourceApk, "application/vnd.android.package-archive", "${app.packageName}.apk")
                                    }
                                }
                            }) { Text("Share APK", fontSize = 12.sp) }
                            OutlinedButton(onClick = {
                                state.runTask("Analyzing ${app.label}…") {
                                    val r = withContext(Dispatchers.IO) { ApkAnalyzer.analyze(app.sourceApk) }
                                    state.currentApk = app.sourceApk; state.analysis = r
                                    state.log("Analyzed ${app.label}: ${r.entryCount} entries")
                                }
                            }) { Text("Analyze", fontSize = 12.sp) }
                            if (!app.isSystem) {
                                OutlinedButton(onClick = { InstalledApps.uninstallApp(ctx, app.packageName) }) {
                                    Icon(Icons.Filled.Delete, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Uninstall", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
        ConsoleBox(state)
    }
}

@Composable
fun SettingsScreen(state: AppState) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf("") }
    var keystore by remember { mutableStateOf("") }
    var alias by remember { mutableStateOf("androiddebugkey") }
    var keypass by remember { mutableStateOf("android") }
    var newProfileName by remember { mutableStateOf("") }

    androidx.compose.runtime.LaunchedEffect(state.profile) {
        val p = state.profile ?: return@LaunchedEffect
        name = p.name; keystore = p.keystorePath; alias = p.alias; keypass = p.keyPassword
    }

    fun currentFromFields(n: String = name) = BuildProfile(
        name = n.ifBlank { "Default" }, keystorePath = keystore.trim(), alias = alias.trim(), keyPassword = keypass
    )

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Build Profiles (${state.profiles.size})", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        state.profiles.forEachIndexed { idx, pr ->
            Card(colors = CardDefaults.cardColors(containerColor = if (idx == state.profileIndex) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth().clickable {
                    state.profileIndex = idx
                    state.profile = pr
                    Storage.saveSettings(ctx, pr)
                    state.log("Active profile: ${pr.name}")
                }) {
                Column(Modifier.padding(10.dp)) {
                    Text(pr.name, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(newProfileName, { newProfileName = it }, label = { Text("New profile name") }, modifier = Modifier.weight(1f), singleLine = true)
            Button(onClick = {
                if (newProfileName.isBlank()) return@Button
                val np = currentFromFields(newProfileName)
                state.profiles = state.profiles + np
                state.profile = np
                state.profileIndex = state.profiles.lastIndex
                Storage.saveProfiles(ctx, state.profiles)
                Storage.saveSettings(ctx, np)
                state.log("Profile saved: ${np.name}")
            }) { Text("Add Profile") }
        }

        Text("Signing (empty keystore = device key)", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        OutlinedTextField(name, { name = it }, label = { Text("Profile name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(keystore, { keystore = it }, label = { Text("Keystore (.p12/.pfx) path") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(alias, { alias = it }, label = { Text("Key alias") }, modifier = Modifier.weight(1f), singleLine = true)
            OutlinedTextField(keypass, { keypass = it }, label = { Text("Key password") }, modifier = Modifier.weight(1f), singleLine = true, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
        }
        Button(onClick = {
            val p = currentFromFields()
            state.profile = p
            val idx = state.profileIndex
            if (idx in state.profiles.indices) {
                state.profiles = state.profiles.toMutableList().also { it[idx] = p }
            }
            Storage.saveSettings(ctx, p)
            Storage.saveProfiles(ctx, state.profiles)
            state.log("Settings saved.")
        }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Save, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Save Settings")
        }
        OutlinedButton(onClick = {
            state.runTask("Checking tools…") {
                val v = withContext(Dispatchers.IO) { BundledTools.report(ctx) }
                state.log(v.replace("\n", " | "))
            }
        }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Tune, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Check Bundled Tools")
        }

        DesignPicker()
        StorageCard(state)
        ConsoleBox(state)
    }
}

/** Four steps in one screen. Each step unlocks when the previous one is done. */
@Composable
fun QuickEditScreen(state: AppState, go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val pick = rememberApkPicker(state) { f -> pickApk(state, f) }
    val step = when {
        state.currentApk == null -> 1
        state.projectDir == null -> 2
        else -> 3
    }
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Quick Edit", fontWeight = FontWeight.Bold)
        SectionCard("1. Open APK") {
            Text(state.currentApk?.name ?: "No APK opened yet.", fontSize = 12.sp)
            Button(onClick = pick, modifier = Modifier.fillMaxWidth()) { Text("Choose APK") }
        }
        SectionCard("2. Decode") {
            Text(if (step >= 2) "Decoded." else "Turn the APK into editable files.", fontSize = 12.sp)
            Button(enabled = step == 2 && !state.busy, modifier = Modifier.fillMaxWidth(), onClick = {
                val apk = state.currentApk ?: return@Button
                val out = File(Storage.defaultProjectsDir(ctx), "${apk.nameWithoutExtension}_decoded_${System.currentTimeMillis() / 1000}")
                state.runTask("Decompiling with apktool…") {
                    val rc = withContext(Dispatchers.IO) { BuildPipeline.decompile(ctx, apk, out) { line -> state.log(line) } }
                    if (rc == 0 && out.isDirectory) {
                        state.projectDir = out; state.project = ProjectManager(out)
                        state.log("Decoded to ${out.absolutePath}")
                    } else {
                        state.log("Decompile failed (exit $rc).")
                    }
                }
            }) { Text("Decode") }
        }
        SectionCard("3. Edit") {
            Text(if (step == 3) "Project ready: ${state.projectDir?.name}" else "Available after decoding.", fontSize = 12.sp)
            OutlinedButton(enabled = step == 3, modifier = Modifier.fillMaxWidth(), onClick = { go(Screen.EXPLORER) }) { Text("Browse files") }
            OutlinedButton(enabled = step == 3, modifier = Modifier.fillMaxWidth(), onClick = { go(Screen.SEARCH) }) { Text("Search and replace") }
            OutlinedButton(enabled = step == 3, modifier = Modifier.fillMaxWidth(), onClick = { go(Screen.AI) }) { Text("Ask the AI agent") }
        }
        SectionCard("4. Build and sign") {
            Button(enabled = step == 3 && !state.busy, modifier = Modifier.fillMaxWidth(), onClick = { go(Screen.BUILD) }) { Text("Go to Build") }
        }
    }
}
