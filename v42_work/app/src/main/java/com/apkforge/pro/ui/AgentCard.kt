package com.apkforge.pro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apkforge.pro.core.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class PendingEdit(val path: String, val old: String, val new: String, val answer: CompletableDeferred<Boolean>)

@Composable
fun AgentCard(state: AppState, provider: String, apiKey: String, model: String) {
    var task by remember { mutableStateOf("") }
    var auto by remember { mutableStateOf(false) }
    var powerMode by remember { mutableStateOf(false) }
    var maxStepsText by remember { mutableStateOf("60") }
    var mode by remember { mutableStateOf("edit") }
    var preset by remember { mutableStateOf("architect") }
    var agentModel by remember { mutableStateOf(model.trim()) }
    var deepSeekThinking by remember { mutableStateOf(true) }
    var deepSeekEffort by remember { mutableStateOf("high") }
    var teamMode by remember { mutableStateOf(false) }
    var teamLead by remember { mutableStateOf("deepseek") }
    val context = LocalContext.current
    var history by remember { mutableStateOf(AiRunStore.load(context)) }
    var interrupted by remember { mutableStateOf(MissionJournal.load(context)) }
    val prefs = context.getSharedPreferences(AiSystemConfig.PREFS, android.content.Context.MODE_PRIVATE)
    val systemProfile = prefs.getString(AiSystemConfig.KEY_PROFILE, "balanced") ?: "balanced"
    val customSystem = prefs.getString(AiSystemConfig.KEY_CUSTOM, "") ?: ""
    LaunchedEffect(Unit) {
        powerMode = prefs.getBoolean(AiSystemConfig.KEY_POWER_MODE, false)
        auto = prefs.getBoolean(AiSystemConfig.KEY_AUTO_APPLY, false)
        maxStepsText = prefs.getInt(AiSystemConfig.KEY_MAX_STEPS, 60).toString()
        preset = prefs.getString(AiSystemConfig.KEY_AGENT_PRESET, "architect") ?: "architect"
        agentModel = prefs.getString("agent_model_${provider}", model.trim())?.ifBlank { model.trim() } ?: model.trim()
        deepSeekThinking = prefs.getBoolean("deepseek_thinking", true)
        deepSeekEffort = prefs.getString("deepseek_effort", "high") ?: "high"
        teamMode = prefs.getBoolean("ai_team_mode", false)
        teamLead = prefs.getString("ai_team_lead", "deepseek") ?: "deepseek"
    }
    val systemInstructions = AiSystemConfig.compose(systemProfile, customSystem, powerMode) +
        "\n\nAGENT PRESET: $preset. Follow a visible workflow: PREFLIGHT → DISCOVER → PLAN → PATCH → VERIFY → BUILD/VALIDATE → REPORT."
    val modeText = when (mode) {
        "analyze" -> "Read-only mode: do not edit files. Explain findings with file paths and line numbers."
        "security" -> "Read-only mode: perform a security review. Rank findings by severity and give verification steps."
        else -> ""
    }
    val agentReady = provider in listOf("local", "claude", "deepseek", "openai", "xai")
    val defaultModel = when (provider) {
        "local" -> LocalAi.MODEL
        "deepseek" -> AiClient.DEEPSEEK_DEFAULT
        "openai" -> AiClient.OPENAI_DEFAULT
        "xai" -> AiClient.XAI_DEFAULT
        else -> AiClient.DEFAULT_MODEL
    }

    interrupted?.takeIf { it.status != "DONE" }?.let { journal ->
        SectionCard("Recovery checkpoint") {
            Text("An interrupted agent mission was detected.", fontWeight = FontWeight.SemiBold)
            Text("${journal.task}", maxLines = 3, fontSize = 12.sp)
            Text("Status: ${journal.status} · phase: ${journal.phase}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !state.busy && state.project != null, onClick = {
                    val pm = state.project ?: return@Button
                    val snapshot = java.io.File(journal.checkpoint)
                    state.runTask("Restoring checkpoint…") {
                        withContext(Dispatchers.IO) { pm.restoreSnapshot(snapshot) }
                        MissionJournal.clear(context)
                        interrupted = null
                        state.lastReplace = null
                        state.loadedFile = null
                        state.log("Recovery restored checkpoint: ${snapshot.name}")
                    }
                }) { Text("Restore checkpoint") }
                TextButton(enabled = !state.busy, onClick = { MissionJournal.clear(context); interrupted = null }) { Text("Dismiss") }
            }
        }
    }

    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary)), RoundedCornerShape(20.dp)).padding(18.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text("AI Agent Command Center", color = MaterialTheme.colorScheme.onPrimary, fontSize = 21.sp, fontWeight = FontWeight.Black)
                        Text("Plan • execute • verify • recover • ship", color = MaterialTheme.colorScheme.onPrimary.copy(alpha = .82f), fontSize = 12.sp)
                    }
                    Icon(Icons.Filled.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(onClick = {}, label = { Text(if (provider == "deepseek") AiClient.DEEPSEEK_FLASH_LABEL else provider.uppercase()) }, leadingIcon = { Icon(Icons.Filled.AutoAwesome, contentDescription = null) })
                AssistChip(onClick = {}, label = { Text("${AgentTools.all.size} tools") })
            }
            Text("${if (provider == "deepseek") AiClient.DEEPSEEK_FLASH_LABEL else if (provider == "local") LocalAi.LABEL else provider} · ${agentModel.ifBlank { defaultModel }}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

            if (provider == "local") {
                Text("Local Agent", fontWeight = FontWeight.SemiBold)
                Text("No API key • Offline project analysis • Existing tools preserved", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            if (provider == "deepseek") {
                Text("DeepSeek Agent", fontWeight = FontWeight.SemiBold)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = agentModel == AiClient.DEEPSEEK_DEFAULT, onClick = { agentModel = AiClient.DEEPSEEK_DEFAULT; prefs.edit().putString("agent_model_${provider}", agentModel).apply() }, label = { Text("V4.1 Flash") })
                    FilterChip(selected = deepSeekThinking, onClick = { deepSeekThinking = !deepSeekThinking; prefs.edit().putBoolean("deepseek_thinking", deepSeekThinking).apply() }, label = { Text(if (deepSeekThinking) "Thinking ON" else "Thinking OFF") })
                    if (deepSeekThinking) {
                        listOf("low", "high", "max").forEach { effort ->
                            FilterChip(selected = deepSeekEffort == effort, onClick = { deepSeekEffort = effort; prefs.edit().putString("deepseek_effort", effort).apply() }, label = { Text(effort.replaceFirstChar { it.uppercase() }) })
                        }
                    }
                }
                Text("Official API model: deepseek-flash · current V4.1 Flash", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Text("AI Team", fontWeight = FontWeight.SemiBold)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = teamMode, onClick = { teamMode = !teamMode; prefs.edit().putBoolean("ai_team_mode", teamMode).apply() }, label = { Text("🤝 Team Agent") })
                if (teamMode) {
                    listOf("local" to "Local", "claude" to "Claude", "deepseek" to "DeepSeek", "openai" to "OpenAI", "xai" to "Grok").forEach { (id, label) ->
                        FilterChip(selected = teamLead == id, onClick = { teamLead = id; prefs.edit().putString("ai_team_lead", id).apply() }, label = { Text("Lead: $label") })
                    }
                }
            }
            if (teamMode) {
                Text("Collaborative Team: agents discover in parallel → peer-review each other → lead executes → all agents QA → lead repairs when needed.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AssistChip(onClick = {}, label = { Text("Parallel Discovery") })
                    AssistChip(onClick = {}, label = { Text("Peer Review") })
                    AssistChip(onClick = {}, label = { Text("Shared QA") })
                    AssistChip(onClick = {}, label = { Text("Auto Repair") })
                }
            }

            Text("Mission preset", fontWeight = FontWeight.SemiBold)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("architect" to "Architect", "debug" to "Debugger", "builder" to "Builder", "reverse" to "Reverse").forEach { (id, label) ->
                    FilterChip(selected = preset == id, onClick = { preset = id; prefs.edit().putString(AiSystemConfig.KEY_AGENT_PRESET, id).apply() }, label = { Text(label) })
                }
            }

            OutlinedTextField(task, { task = it }, label = { Text("Mission") }, placeholder = { Text("Example: find why the login screen crashes and propose a verified fix") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("edit" to "Edit", "analyze" to "Analyze", "security" to "Security").forEach { (id, label) ->
                    FilterChip(selected = mode == id, onClick = { mode = id }, label = { Text(label) })
                }
                FilterChip(selected = powerMode, onClick = { powerMode = !powerMode; prefs.edit().putBoolean(AiSystemConfig.KEY_POWER_MODE, powerMode).apply() }, label = { Text("⚡ Power") })
                FilterChip(selected = auto, onClick = { auto = !auto; prefs.edit().putBoolean(AiSystemConfig.KEY_AUTO_APPLY, auto).apply() }, label = { Text("Auto-apply") })
            }
            OutlinedTextField(maxStepsText, { v -> maxStepsText = v.filter(Char::isDigit).take(3); v.toIntOrNull()?.coerceIn(1, 100)?.let { prefs.edit().putInt(AiSystemConfig.KEY_MAX_STEPS, it).apply() } }, label = { Text("Max agent steps (1–100)") }, singleLine = true, modifier = Modifier.fillMaxWidth())

            Button(enabled = !state.busy && (teamMode || provider == "local" || apiKey.isNotBlank()) && task.isNotBlank() && state.project != null && agentReady, modifier = Modifier.fillMaxWidth(), onClick = {
                val pm = state.project ?: return@Button
                if (state.dirty) { state.log("Save or reload the open file first."); return@Button }
                val backup = pm.newBackupDir("agent")
                val job = task; val p = provider; val key = apiKey; val m = agentModel.trim().ifEmpty { defaultModel }
                state.agentStop = false; state.agentAnswer = ""
                MissionJournal.start(context, job, mode, if (teamMode) "team:$teamLead" else p, backup.absolutePath)
                state.runTask("Agent mission running…") {
                    if (teamMode) {
                        val allMembers = listOf(
                            AiTeamAgent.Member("local", "Local AI", LocalAi.MODEL, "local"),
                            AiTeamAgent.Member("claude", "Claude", prefs.getString("agent_model_claude", AiClient.DEFAULT_MODEL) ?: AiClient.DEFAULT_MODEL, SecretBox.open(prefs.getString("key", "") ?: "")),
                            AiTeamAgent.Member("deepseek", "DeepSeek V4.1 Flash", prefs.getString("agent_model_deepseek", AiClient.DEEPSEEK_DEFAULT) ?: AiClient.DEEPSEEK_DEFAULT, SecretBox.open(prefs.getString("dskey", "") ?: "")),
                            AiTeamAgent.Member("openai", "OpenAI", prefs.getString("agent_model_openai", AiClient.OPENAI_DEFAULT) ?: AiClient.OPENAI_DEFAULT, SecretBox.open(prefs.getString("openaikey", "") ?: "")),
                            AiTeamAgent.Member("xai", "Grok", prefs.getString("agent_model_xai", AiClient.XAI_DEFAULT) ?: AiClient.XAI_DEFAULT, SecretBox.open(prefs.getString("xaikey", "") ?: ""))
                        )
                        val lead = allMembers.firstOrNull { it.id == teamLead && (it.id == "local" || it.key.isNotBlank()) }?.id ?: allMembers.firstOrNull { it.id != "local" && it.key.isNotBlank() }?.id ?: "local"
                        val started = System.currentTimeMillis()
                        try {
                            state.agentAnswer = withContext(Dispatchers.IO) {
                                AiTeamAgent.run(context, pm.source, backup, job, lead, allMembers, systemInstructions + "\nMODE: $modeText", maxStepsText.toIntOrNull()?.coerceIn(1, 100) ?: 60, deepSeekThinking, deepSeekEffort, { path, old, new -> auto || if (path.startsWith("CHECKPOINT/")) true else { val d = CompletableDeferred<Boolean>(); state.agentPending = PendingEdit(path, old, new, d); d.await() } }, { line -> state.log(line) }, { state.agentStop }, { name -> BuildPipeline.fullBuild(context, pm.source, pm.source.parentFile?.resolve("output") ?: pm.source.resolve("output"), name, { line -> state.log(line) }) }, { apk -> Validator.validateApk(apk).lines.joinToString("\n") }, SecretBox.open(prefs.getString("dskey", "") ?: ""))
                            }
                            val duration = System.currentTimeMillis() - started
                            val verified = state.agentAnswer.contains("FINAL STATUS: VERIFIED")
                            val status = if (verified) "VERIFIED" else "FAILED_VERIFICATION"
                            MissionJournal.finish(context, status)
                            if (status == "VERIFIED") MissionJournal.clear(context)
                            interrupted = MissionJournal.load(context)
                            AiRunStore.add(context, AiRunStore.Run(System.currentTimeMillis(), "team:$lead", mode, job, status, 0, started, duration))
                            history = AiRunStore.load(context)
                        } catch (e: Exception) {
                            val duration = System.currentTimeMillis() - started
                            MissionJournal.finish(context, "ERROR")
                            AiRunStore.add(context, AiRunStore.Run(System.currentTimeMillis(), "team:$lead", mode, job, "ERROR", 0, started, duration))
                            history = AiRunStore.load(context)
                            interrupted = MissionJournal.load(context)
                            state.agentAnswer = "Team error: ${e.message}"
                            state.log("TEAM ERROR: ${e.message}")
                        }
                    } else if (p == "local") {
                        val startedLocal = System.currentTimeMillis()
                        try {
                            state.agentAnswer = withContext(Dispatchers.IO) {
                                LocalAgent.run(pm.source, job, backup, { line -> state.log(line) }, { state.agentStop })
                            }
                            val duration = System.currentTimeMillis() - startedLocal
                            val status = if (state.agentAnswer.contains("mission finished", ignoreCase = true)) "COMPLETED" else "FAILED"
                            MissionJournal.finish(context, status)
                            if (status == "COMPLETED") MissionJournal.clear(context)
                            interrupted = MissionJournal.load(context)
                            AiRunStore.add(context, AiRunStore.Run(System.currentTimeMillis(), preset, mode, job, status, 0, startedLocal, duration))
                            history = AiRunStore.load(context)
                            state.log("Local mission finished. duration=${duration}ms")
                            MissionJournal.clear(context)
                        } finally {
                            state.loadedFile = null
                        }
                        return@runTask
                    }
                    val sendFn: (String) -> String = when (p) {
                        "deepseek" -> { body -> AiClient.postOpenAi(key, body, AiClient.DEEPSEEK_ENDPOINT) }
                        "openai" -> { body -> AiClient.postOpenAi(key, body, AiClient.OPENAI_ENDPOINT) }
                        "xai" -> { body -> AiClient.postOpenAi(key, body, AiClient.XAI_ENDPOINT) }
                        else -> { body -> AiClient.post(key, body) }
                    }
                    val agent = AiAgent(pm.source, backup, sendFn, context, File(pm.root, "output"),
                        approve = { path, old, new -> auto || CompletableDeferred<Boolean>().also { state.agentPending = PendingEdit(path, old, new, it) }.await() },
                        log = { line -> state.log(line) }, stopped = { state.agentStop }, readOnly = mode != "edit", focus = modeText,
                        systemInstructions = systemInstructions, maxSteps = maxStepsText.toIntOrNull()?.coerceIn(1, 100) ?: 60,
                        deepSeekThinking = p == "deepseek" && deepSeekThinking,
                        deepSeekReasoningEffort = deepSeekEffort,
                        webApiKey = SecretBox.open(prefs.getString("dskey", "") ?: ""))
                    val started = System.currentTimeMillis()
                    var status = "SUCCESS"
                    try {
                        state.agentAnswer = withContext(Dispatchers.IO) { if (p == "claude") agent.run(m, job) else agent.runOpenAi(m, job) }
                    } catch (t: Throwable) {
                        status = "FAILED"
                        MissionJournal.finish(context, "FAILED")
                        interrupted = MissionJournal.load(context)
                        throw t
                    } finally {
                        if (agent.edits > 0) state.lastReplace = pm.source to backup
                        state.loadedFile = null
                        val duration = System.currentTimeMillis() - started
                        AiRunStore.add(context, AiRunStore.Run(System.currentTimeMillis(), preset, mode, job, status, agent.edits, started, duration))
                        history = AiRunStore.load(context)
                        state.log("Mission finished. edits=${agent.edits} status=$status duration=${duration}ms")
                    }
                }
            }) { Text(if (state.busy) "Agent running…" else "Launch mission") }

            if (state.busy) {
                OutlinedButton(onClick = { state.agentStop = true; state.agentPending?.answer?.complete(false); state.agentPending = null }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.StopCircle, contentDescription = null); Spacer(Modifier.width(8.dp)); Text("Stop safely")
                }
            }
            if (state.agentAnswer.isNotBlank()) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) { Text(state.agentAnswer, Modifier.padding(12.dp), fontSize = 13.sp) }
            }
            if (history.isNotEmpty()) {
                Text("Recent missions", fontWeight = FontWeight.SemiBold)
                history.takeLast(5).asReversed().forEach { run ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${run.preset} · ${run.mode}", fontWeight = FontWeight.SemiBold)
                                Text(run.status, fontSize = 10.sp, color = if (run.status == "SUCCESS") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                            }
                            Text(run.task, maxLines = 2, fontSize = 11.sp)
                            Text("${run.edits} edits · ${run.durationMs / 1000}s", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                TextButton(onClick = { AiRunStore.clear(context); history = emptyList() }) { Text("Clear mission history") }
            }
        }
    }

    state.agentPending?.let { edit ->
        AlertDialog(onDismissRequest = { edit.answer.complete(false); state.agentPending = null }, title = { Text("Review patch") }, text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) { Text(edit.path, fontWeight = FontWeight.Bold); Text("REMOVE:\n${edit.old}\n\nADD:\n${edit.new}", fontSize = 12.sp) } }, confirmButton = { TextButton(onClick = { state.agentPending = null; edit.answer.complete(true) }) { Text("Apply") } }, dismissButton = { TextButton(onClick = { state.agentPending = null; edit.answer.complete(false) }) { Text("Reject") } })
    }
}
