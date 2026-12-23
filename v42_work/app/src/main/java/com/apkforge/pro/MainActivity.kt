package com.apkforge.pro

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.apkforge.pro.core.CrashReporter
import com.apkforge.pro.ui.AppRoot
import com.apkforge.pro.ui.AppState
import com.apkforge.pro.ui.ApkForgeTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashReporter.install(this)
        val state = AppState()
        setContent {
            ApkForgeTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AppRoot(state)
                }
            }
        }
    }
}
