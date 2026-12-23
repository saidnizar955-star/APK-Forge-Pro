package com.apkforge.pro.ui

import android.content.Context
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apkforge.pro.core.AiClient
import com.apkforge.pro.core.AiSystemConfig
import com.apkforge.pro.core.LocalAi
import com.apkforge.pro.core.ApkAnalyzer
import com.apkforge.pro.core.SecretBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class Source(val label: String) {
    NONE("No context"),
    REPORT("APK report"),
    MANIFEST("Manifest"),
    FILE("Open file"),
    TOOL("Last tool result")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiScreen(state: AppState) {
    val prefs = LocalContext.current.getSharedPreferences("apk_forge_ai", Context.MODE_PRIVATE)

    var provider by remember { mutableStateOf(prefs.getString("provider", "local") ?: "local") }
    var key by remember { mutableStateOf(SecretBox.open(prefs.getString("key", "") ?: "")) }
    var dsKey by remember { mutableStateOf(SecretBox.open(prefs.getString("dskey", "") ?: "")) }
    var openaiKey by remember { mutableStateOf(SecretBox.open(prefs.getString("openaikey", "") ?: "")) }
    var xaiKey by remember { mutableStateOf(SecretBox.open(prefs.getString("xaikey", "") ?: "")) }
    var model by remember {
        mutableStateOf(
            prefs.getString("model", AiClient.DEFAULT_MODEL) ?: AiClient.DEFAULT_MODEL
        )
    }
    var source by remember { mutableStateOf(Source.NONE) }
    var question by remember { mutableStateOf("") }
    var systemProfile by remember { mutableStateOf(prefs.getString(AiSystemConfig.KEY_PROFILE, "balanced") ?: "balanced") }
    var customSystem by remember { mutableStateOf(prefs.getString(AiSystemConfig.KEY_CUSTOM, "") ?: "") }

    val currentKey = when (provider) {
        "local" -> "local"
        "deepseek" -> dsKey
        "openai" -> openaiKey
        "xai" -> xaiKey
        else -> key
    }

    val defaultModel = when (provider) {
        "local" -> LocalAi.MODEL
        "deepseek" -> AiClient.DEEPSEEK_DEFAULT
        "openai" -> AiClient.OPENAI_DEFAULT
        "xai" -> AiClient.XAI_DEFAULT
        else -> AiClient.DEFAULT_MODEL
    }

    val context = when (source) {
        Source.NONE -> ""
        Source.REPORT -> state.analysis?.let { ApkAnalyzer.summaryText(it) }.orEmpty()
        Source.MANIFEST -> state.analysis?.manifest?.xml.orEmpty()
        Source.FILE -> if (state.loadedFile != null) state.editorText else ""
        Source.TOOL -> state.toolOutput
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionCard("Account") {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "local" to "Local AI",
                    "claude" to "Claude",
                    "deepseek" to "DeepSeek",
                    "openai" to "OpenAI",
                    "xai" to "Grok (xAI)"
                ).forEach { (id, label) ->
                    FilterChip(
                        selected = provider == id,
                        onClick = {
                            provider = id
                            prefs.edit().putString("provider", id).apply()
                            val newDefault = when (id) {
                                "local" -> LocalAi.MODEL
                                "deepseek" -> AiClient.DEEPSEEK_DEFAULT
                                "openai" -> AiClient.OPENAI_DEFAULT
                                "xai" -> AiClient.XAI_DEFAULT
                                else -> AiClient.DEFAULT_MODEL
                            }
                            if (model == AiClient.DEFAULT_MODEL ||
                                model == LocalAi.MODEL ||
                                model == AiClient.DEEPSEEK_DEFAULT ||
                                model == AiClient.OPENAI_DEFAULT ||
                                model == AiClient.XAI_DEFAULT
                            ) {
                                model = newDefault
                                prefs.edit().putString("model", newDefault).apply()
                            }
                        },
                        label = { Text(label) }
                    )
                }
            }

            when (provider) {
                "local" -> {
                    Text("Offline AI • no API key required", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
                    Text("Uses APK Forge's local project analysis and mission tools. Cloud providers remain available when you add a key.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                "deepseek" -> {
                    OutlinedTextField(
                        value = dsKey,
                        onValueChange = {
                            dsKey = it
                            prefs.edit().putString("dskey", SecretBox.seal(it.trim())).apply()
                        },
                        label = { Text("DeepSeek API key") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                "openai" -> {
                    OutlinedTextField(
                        value = openaiKey,
                        onValueChange = {
                            openaiKey = it
                            prefs.edit().putString("openaikey", SecretBox.seal(it.trim())).apply()
                        },
                        label = { Text("OpenAI API key") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                "xai" -> {
                    OutlinedTextField(
                        value = xaiKey,
                        onValueChange = {
                            xaiKey = it
                            prefs.edit().putString("xaikey", SecretBox.seal(it.trim())).apply()
                        },
                        label = { Text("xAI API key") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                else -> {
                    OutlinedTextField(
                        value = key,
                        onValueChange = {
                            key = it
                            prefs.edit().putString("key", SecretBox.seal(it.trim())).apply()
                        },
                        label = { Text("Anthropic API key") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            OutlinedTextField(
                value = model,
                onValueChange = {
                    model = it
                    prefs.edit().putString("model", it.trim()).apply()
                },
                label = { Text("Model (default: $defaultModel)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        SectionCard("System AI") {
            Text(
                "Customize the AI's role and working style. Provider safety policies still apply; this does not bypass them.",
                fontSize = 12.sp
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "balanced" to "Balanced",
                    "reverse" to "Reverse engineering",
                    "builder" to "Build engineer",
                    "research" to "Research",
                    "custom" to "Custom"
                ).forEach { (id, label) ->
                    FilterChip(
                        selected = systemProfile == id,
                        onClick = {
                            systemProfile = id
                            prefs.edit().putString(AiSystemConfig.KEY_PROFILE, id).apply()
                        },
                        label = { Text(label) }
                    )
                }
            }
            OutlinedTextField(
                value = customSystem,
                onValueChange = {
                    customSystem = it
                    prefs.edit().putString(AiSystemConfig.KEY_CUSTOM, it).apply()
                },
                label = { Text("Custom system instructions") },
                placeholder = { Text("Example: always explain assumptions and show a verification step.") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 4
            )
        }

        SectionCard("Context") {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Source.entries.forEach { s ->
                    FilterChip(
                        selected = source == s,
                        onClick = { source = s },
                        label = { Text(s.label) }
                    )
                }
            }
            if (source != Source.NONE) {
                Text(
                    "Context length: ${context.length} chars" +
                        if (context.length > AiClient.MAX_CONTEXT) " (will be truncated)" else "",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        SectionCard("Ask") {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "Explain" to "Explain this step by step.",
                    "Security" to "Review this content and list potential security issues and how to fix them.",
                    "Error" to "Explain the cause of this error and suggest a fix.",
                    "شرح" to "اشرح المحتوى ده خطوة خطوة.",
                    "مشاكل أمنية" to "راجع المحتوى ده وطلّع المشاكل الأمنية المحتملة وإزاي تتصلح.",
                    "حل الخطأ" to "اشرح سبب الخطأ ده واقترح حل."
                ).forEach { (label, text) ->
                    FilterChip(
                        selected = question == text,
                        onClick = { question = text },
                        label = { Text(label) }
                    )
                }
            }

            if (state.aiHistory.isNotEmpty()) {
                Text(
                    "Your last ${minOf(state.aiHistory.size, AiClient.MAX_TURNS)} questions and answers are sent too.",
                    fontSize = 12.sp
                )
                TextButton(onClick = { state.aiHistory = emptyList() }) {
                    Text("New chat")
                }
            }

            OutlinedTextField(
                value = question,
                onValueChange = { question = it },
                label = { Text("Question") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3
            )

            Button(
                enabled = question.isNotBlank() &&
                    (provider == "local" || currentKey.isNotBlank()) &&
                    (source == Source.NONE || context.isNotEmpty()),
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val p = provider
                    val k = currentKey
                    val m = model.trim().ifEmpty { defaultModel }
                    val q = question
                    val c = context
                    val h = state.aiHistory
                    state.aiAnswer = ""
                    state.runTask("Streaming answer…") {
                        val answer = withContext(Dispatchers.IO) {
                            AiClient.askProviderStream(p, k, m, q, c, h, { delta ->
                                // Compose state updates from IO thread are usually ok for simple strings
                                state.aiAnswer += delta
                            }, AiSystemConfig.compose(systemProfile, customSystem)
                        }
                        state.aiHistory = h + (q to answer)
                        state.aiAnswer = ""
                        question = ""
                    }
                }
            ) {
                Text("Send")
            }
        }

        if (state.aiAnswer.isNotEmpty()) {
            SectionCard("Streaming…") {
                SelectionContainer {
                    Text(state.aiAnswer, fontSize = 13.sp)
                }
            }
        }

        if (state.aiHistory.isNotEmpty()) {
            SectionCard("Chat") {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.aiHistory.forEach { (q, a) ->
                            Text(q, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                            Text(a, fontSize = 13.sp)
                        }
                    }
                }
                Text(
                    "AI output can be wrong. Check offsets and bytes before patching.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        AgentCard(state, provider, currentKey, model)
        ConsoleBox(state)
    }
}
