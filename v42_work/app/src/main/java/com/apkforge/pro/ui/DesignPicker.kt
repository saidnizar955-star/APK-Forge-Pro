package com.apkforge.pro.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp

@Composable
fun DesignPicker() {
    val ctx = LocalContext.current
    var editing by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    SectionCard("Design") {
        Text("Choose a look. It applies at once and is remembered.", fontSize = 12.sp)
        Look.presets.forEach { p ->
            val selected = p.id == Look.current.id
            OutlinedButton(onClick = { Look.select(ctx, p.id) }, modifier = Modifier.fillMaxWidth()) {
                Text((if (selected) "● " else "○ ") + p.name)
            }
        }
        OutlinedButton(onClick = {
            draft = Look.currentJson(ctx)
            error = ""
            editing = !editing
        }, modifier = Modifier.fillMaxWidth()) {
            Text(if (editing) "Close editor" else "Edit themes (no rebuild needed)")
        }
        if (editing) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier.fillMaxWidth(),
                minLines = 8,
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            )
            if (error.isNotEmpty()) {
                Text(error, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
            }
            Row {
                Button(onClick = {
                    runCatching { Look.saveOverride(ctx, draft) }
                        .onSuccess { error = "" }
                        .onFailure { error = "Not saved: ${it.message}" }
                }) { Text("Save") }
                TextButton(onClick = {
                    Look.resetOverride(ctx)
                    draft = Look.currentJson(ctx)
                    error = ""
                }) { Text("Reset to default") }
            }
        }
    }
}
