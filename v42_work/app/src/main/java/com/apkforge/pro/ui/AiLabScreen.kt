package com.apkforge.pro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apkforge.pro.core.AiMission
import com.apkforge.pro.core.AiRunStore
import com.apkforge.pro.core.ProjectGraph
import com.apkforge.pro.core.SecretBox
import com.apkforge.pro.core.WebTools
import com.apkforge.pro.core.AiWebWorkspace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun AiLabScreen(state: AppState) {
    var graph by remember { mutableStateOf<ProjectGraph.Result?>(null) }
    var health by remember { mutableStateOf<AiMission.Health?>(null) }
    var mission by remember { mutableStateOf<List<AiMission.Step>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var graphQueryResult by remember { mutableStateOf("") }
    var goal by remember { mutableStateOf("Diagnose the project, map the architecture, and prepare a safe verified modification plan") }
    val root = state.project?.source
    val context = LocalContext.current
    var history by remember { mutableStateOf(AiRunStore.load(context)) }
    var webQuery by remember { mutableStateOf("") }
    var webResults by remember { mutableStateOf("") }
    var downloads by remember { mutableStateOf("") }
    var artifactReport by remember { mutableStateOf("") }
    val prefs = context.getSharedPreferences("apk_forge_ai", android.content.Context.MODE_PRIVATE)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary)), RoundedCornerShape(24.dp)).padding(20.dp)) {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary); Text("AI Mission Lab", color = MaterialTheme.colorScheme.onPrimary, fontSize = 25.sp, fontWeight = FontWeight.Black) }
                Text("A visual control room for analysis, planning and verification.", color = MaterialTheme.colorScheme.onPrimary.copy(alpha=.85f), fontSize = 12.sp)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LabMetric("Health", health?.score?.toString() ?: "—", Icons.Filled.HealthAndSafety, Modifier.weight(1f))
            LabMetric("Nodes", graph?.nodes?.size?.toString() ?: "—", Icons.Filled.Hub, Modifier.weight(1f))
            LabMetric("Steps", mission.size.toString(), Icons.Filled.AutoAwesome, Modifier.weight(1f))
        }
        SectionCard("Mission Control") {
            val running = state.busy
            Text(if (running) "● Agent active — monitor the live activity log." else "● Agent idle — ready for a new mission.", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(onClick = { history = AiRunStore.load(context) }, label = { Text("Refresh history") })
                if (history.isNotEmpty()) AssistChip(onClick = { AiRunStore.clear(context); history = emptyList() }, label = { Text("Clear") })
            }
            if (history.isEmpty()) Text("No missions recorded yet.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            history.takeLast(4).asReversed().forEach { r ->
                Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("${r.preset} · ${r.mode}", fontWeight = FontWeight.SemiBold); Text(r.status, fontSize = 10.sp) }
                    Text(r.task, maxLines = 2, fontSize = 11.sp)
                    Text("${r.edits} edits · ${r.durationMs / 1000}s", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } }
            }
            if (state.logLines.isNotEmpty()) {
                Text("Live activity", fontWeight = FontWeight.SemiBold)
                Text(state.logLines.takeLast(12).joinToString("\n"), fontSize = 9.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
            }
        }
        SectionCard("Preflight") {
            Text("Run offline checks before asking the remote model to edit anything.", fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = root != null && !state.busy, onClick = { state.runTask("Scanning health…") { health = withContext(Dispatchers.IO) { AiMission.health(root!!) } } }) { Text("Health scan") }
                OutlinedButton(enabled = root != null && !state.busy, onClick = { state.runTask("Mapping architecture…") { graph = withContext(Dispatchers.IO) { ProjectGraph.analyze(root!!) } } }) { Text("Map project") }
            }
            health?.let { h -> Text("${h.score}/100 · ${h.files} files · ${h.smali} smali · ${h.xml} XML · ${h.native} native", fontSize = 11.sp) }
        }
        SectionCard("Web Research & Tool Library") {
            Text("Let the Agent research official docs, libraries and tools, then bring approved artifacts into the project.", fontSize = 12.sp)
            OutlinedTextField(webQuery, { webQuery = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Search web") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                Button(enabled = webQuery.isNotBlank() && !state.busy, onClick = {
                    state.runTask("Web research…") {
                        webResults = withContext(Dispatchers.IO) { WebTools.search(SecretBox.open(prefs.getString("dskey", "") ?: ""), webQuery, 8) }
                    }
                }) { Text("Search") }
                OutlinedButton(enabled = webQuery.isNotBlank() && !state.busy, onClick = {
                    state.runTask("Building research checklist…") {
                        webResults = withContext(Dispatchers.IO) {
                            "RESEARCH FLOW\n1 Search official sources\n2 Read documentation\n3 Compare candidates\n4 Approve download\n5 Inspect + hash\n6 Verify compatibility\n7 Adopt only after evidence"
                        }
                    }
                }) { Text("Research flow") }
                OutlinedButton(enabled = root != null && !state.busy, onClick = {
                    downloads = WebTools.listDownloads(root!!)
                    artifactReport = AiWebWorkspace.report(root!!)
                }) { Text("Verify artifacts") }
            }
            if (webResults.isNotBlank()) {
                Card(Modifier.fillMaxWidth()) { Text(webResults.take(14000), Modifier.padding(10.dp), fontSize = 10.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace) }
            }
            if (downloads.isNotBlank()) {
                Text("Downloaded artifacts", fontWeight = FontWeight.SemiBold)
                Text(downloads.take(7000), fontSize = 10.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
            }
            if (artifactReport.isNotBlank()) {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Artifact Evidence", fontWeight = FontWeight.Bold)
                        Text(artifactReport.take(9000), fontSize = 10.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                    }
                }
            }
            Text("Downloads require approval. Artifacts are hashed and archive paths are inspected; nothing downloaded is executed automatically.", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SectionCard("AI Fusion Center") {
            Text("All enabled agents share one evidence workspace: research → acquire → inspect → execute → verify.", fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                AssistChip(onClick = {}, label = { Text("Local") })
                AssistChip(onClick = {}, label = { Text("DeepSeek") })
                AssistChip(onClick = {}, label = { Text("Claude") })
                AssistChip(onClick = {}, label = { Text("OpenAI") })
                AssistChip(onClick = {}, label = { Text("xAI") })
            }
            Text("Evidence gate: opinions never mark a mission successful. Build/validation/verification results do.", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SectionCard("Mission blueprint") {
            OutlinedTextField(goal, { goal = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Goal") }, minLines = 3)
            Button(enabled = root != null && !state.busy, onClick = { state.runTask("Planning mission…") { mission = withContext(Dispatchers.IO) { AiMission.plan(root!!, goal) } } }, modifier = Modifier.fillMaxWidth()) { Text("Generate execution plan") }
            mission.forEachIndexed { i, step ->
                Card(Modifier.fillMaxWidth()) { Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { Text("${i+1}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary); Column { Text(step.title, fontWeight = FontWeight.SemiBold); Text("${if(step.readOnly) "READ" else "WRITE"} · ${step.detail}", fontSize = 11.sp) } } }
            }
        }
        SectionCard("Architecture explorer") {
            OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Search class / component / path") })
            Button(enabled = graph != null && !state.busy, onClick = { state.runTask("Querying graph…") { graphQueryResult = withContext(Dispatchers.IO) { AiMission.graphQuery(root!!, query) } } }) { Text("Explore") }
            if (graphQueryResult.isNotBlank()) Text(graphQueryResult.take(18000), fontSize = 10.sp)
            graph?.let { g -> Text(g.summary, fontSize = 12.sp); g.nodes.take(70).forEach { n -> Text("• ${n.type}: ${n.label}" + if(n.path.isNotBlank()) " · ${n.path}" else "", fontSize = 10.sp) } }
        }
    }
}

@Composable private fun LabMetric(title: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier) {
    Card(modifier) { Column(Modifier.padding(12.dp)) { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary); Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black); Text(title, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
}
