package com.apkforge.pro.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val CHANNEL = "https://t.me/CTX_Team_X"

@Composable
fun AboutScreen(state: AppState) {
    val ctx = LocalContext.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionCard {
            Text("APK Forge Pro", fontSize = 26.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
            Text("Version 16.0.0", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SectionCard("Developer") {
            Text("CTX Cortex", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        SectionCard("Channel") {
            Text(CHANNEL, fontSize = 13.sp)
            Button(modifier = Modifier.fillMaxWidth(), onClick = {
                try {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(CHANNEL)))
                } catch (_: Exception) {
                    state.log("No app can open $CHANNEL")
                }
            }) { Text("Open Telegram channel") }
        }
        ConsoleBox(state)
    }
}
