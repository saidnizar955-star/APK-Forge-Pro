package com.apkforge.pro.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private enum class GateKind { PASS, FAIL, RUNNING, NOT_RUN }
private data class GateState(val label: String, val kind: GateKind, val icon: ImageVector, val color: Color)

@Composable
fun VerificationDashboard(
    logs: List<String>,
    onBuild: () -> Unit,
    onRuntime: () -> Unit,
    onMission: () -> Unit
) {
    fun gate(prefix: String): GateState {
        val text = logs.joinToString("\n")
        return when {
            text.contains("$prefix: PASS", true) || text.contains("$prefix PASS", true) ||
                (prefix == "BUILD VERIFIED" && text.contains("BUILD_VERIFIED: PASS", true)) ||
                (prefix == "RUNTIME VERIFIED" && text.contains("RUNTIME VERIFIED: PASS", true)) ->
                GateState("PASS", GateKind.PASS, Icons.Filled.CheckCircle, MaterialTheme.colorScheme.primary)
            text.contains("$prefix: FAIL", true) || text.contains("$prefix FAIL", true) ||
                text.contains("$prefix: FAILED", true) || text.contains("$prefix FAILED", true) ->
                GateState("FAIL", GateKind.FAIL, Icons.Filled.ErrorOutline, MaterialTheme.colorScheme.error)
            logs.any { it.contains(prefix, true) && (it.contains("running", true) || it.contains("starting", true) || it.contains("testing", true)) } ->
                GateState("RUNNING", GateKind.RUNNING, Icons.Filled.Refresh, MaterialTheme.colorScheme.secondary)
            else -> GateState("NOT RUN", GateKind.NOT_RUN, Icons.Filled.Timer, MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    val build = gate("BUILD VERIFIED")
    val runtime = gate("RUNTIME VERIFIED")
    val mission = when {
        logs.any { it.contains("FINAL STATUS: VERIFIED", true) || it.contains("MISSION_VERIFIED: PASS", true) } ->
            GateState("VERIFIED", GateKind.PASS, Icons.Filled.CheckCircle, MaterialTheme.colorScheme.primary)
        logs.any { it.contains("FAILED_VERIFICATION", true) || it.contains("MISSION_VERIFIED: FAIL", true) } ->
            GateState("FAIL", GateKind.FAIL, Icons.Filled.ErrorOutline, MaterialTheme.colorScheme.error)
        logs.any { it.contains("MISSION", true) && (it.contains("running", true) || it.contains("starting", true)) } ->
            GateState("RUNNING", GateKind.RUNNING, Icons.Filled.Refresh, MaterialTheme.colorScheme.secondary)
        else -> GateState("NOT RUN", GateKind.NOT_RUN, Icons.Filled.Timer, MaterialTheme.colorScheme.onSurfaceVariant)
    }

    val passed = listOf(build, runtime, mission).count { it.kind == GateKind.PASS }
    val hasFailure = listOf(build, runtime, mission).any { it.kind == GateKind.FAIL }
    val progress = passed / 3f
    val evidence = logs.asReversed().firstOrNull { it.contains("evidence", true) || it.contains("report", true) || it.contains("sha256", true) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text("Verification Center", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(
                        if (hasFailure) "A verification gate needs attention."
                        else "$passed / 3 verification gates have evidence.",
                        fontSize = 11.sp,
                        color = if (hasFailure) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(Icons.Filled.SmartToy, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }

            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GateChip("BUILD", build, Modifier.weight(1f))
                GateChip("RUNTIME", runtime, Modifier.weight(1f))
                GateChip("MISSION", mission, Modifier.weight(1f))
            }

            if (evidence != null) {
                Text("Latest evidence", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(evidence, fontSize = 11.sp, maxLines = 2, color = MaterialTheme.colorScheme.onSurface)
            }

            Spacer(Modifier.height(1.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = onBuild, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Build, contentDescription = null); Text(" Build")
                }
                OutlinedButton(onClick = onRuntime, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null); Text(" Runtime")
                }
                Button(onClick = onMission, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.SmartToy, contentDescription = null); Text(" Agent")
                }
            }
        }
    }
}

@Composable
private fun GateChip(name: String, state: GateState, modifier: Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(name, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(state.icon, contentDescription = null, tint = state.color)
                Text(state.label, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = state.color)
            }
        }
    }
}
