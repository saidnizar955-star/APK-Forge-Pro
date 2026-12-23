package com.apkforge.pro.ui

import android.content.Context
import java.io.File
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.apkforge.pro.core.Json

/** One complete design. Colors are ARGB values. */
data class DesignPreset(
    val id: String,
    val name: String,
    val dark: Boolean,
    val background: Long,
    val surface: Long,
    val surfaceVariant: Long,
    val onSurface: Long,
    val onSurfaceVariant: Long,
    val outline: Long,
    val primary: Long,
    val onPrimary: Long,
    val secondary: Long,
    val error: Long
)

/**
 * Design presets. To add one, copy a line in [presets] and change its values.
 * The user picks one in Settings > Design, and the choice is saved.
 */
object Look {
    /** Used when assets/themes.json is missing or broken. */
    private val builtIn = listOf(
        DesignPreset(
            id = "midnight", name = "Midnight (teal)", dark = true,
            background = 0xFF080B10L, surface = 0xFF10151DL, surfaceVariant = 0xFF19212DL,
            onSurface = 0xFFE8EDF4L, onSurfaceVariant = 0xFF9DACC0L, outline = 0xFF222D3DL,
            primary = 0xFF5EE6C5L, onPrimary = 0xFF00271FL, secondary = 0xFF8EA8FFL, error = 0xFFFF7A85L
        ),
        DesignPreset(
            id = "graphite", name = "Graphite (blue)", dark = true,
            background = 0xFF0E1013L, surface = 0xFF16191EL, surfaceVariant = 0xFF1E2228L,
            onSurface = 0xFFE6E8EBL, onSurfaceVariant = 0xFF9AA1ACL, outline = 0xFF2A2F37L,
            primary = 0xFF9CB8FFL, onPrimary = 0xFF0A1430L, secondary = 0xFFB0B8C4L, error = 0xFFFF8A80L
        ),
        DesignPreset(
            id = "ocean", name = "Ocean (cyan)", dark = true,
            background = 0xFF061018L, surface = 0xFF0B1B26L, surfaceVariant = 0xFF102635L,
            onSurface = 0xFFE3F1F8L, onSurfaceVariant = 0xFF8FB0C2L, outline = 0xFF18344AL,
            primary = 0xFF4FC3F7L, onPrimary = 0xFF002433L, secondary = 0xFF80CBC4L, error = 0xFFFF8A80L
        ),
        DesignPreset(
            id = "aurora", name = "Aurora (violet)", dark = true,
            background = 0xFF0B0812L, surface = 0xFF15101EL, surfaceVariant = 0xFF21172CL,
            onSurface = 0xFFF3EAF8L, onSurfaceVariant = 0xFFBCA8C9L, outline = 0xFF3A2B46L,
            primary = 0xFFD6A8FFL, onPrimary = 0xFF28063CL, secondary = 0xFF7FE7D4L, error = 0xFFFF8A9BL
        ),
        DesignPreset(
            id = "obsidian", name = "Obsidian (amber)", dark = true,
            background = 0xFF0D0C0AL, surface = 0xFF171511L, surfaceVariant = 0xFF241F18L,
            onSurface = 0xFFF3EEE6L, onSurfaceVariant = 0xFFBEB5A7L, outline = 0xFF3B3429L,
            primary = 0xFFFFC46BL, onPrimary = 0xFF2B1800L, secondary = 0xFF9FD4FFL, error = 0xFFFF8B80L
        ),
        DesignPreset(
            id = "light", name = "Light (blue)", dark = false,
            background = 0xFFF5F7FAL, surface = 0xFFFFFFFFL, surfaceVariant = 0xFFEEF2F7L,
            onSurface = 0xFF1B2430L, onSurfaceVariant = 0xFF5B6777L, outline = 0xFFD5DCE6L,
            primary = 0xFF1F6FEBL, onPrimary = 0xFFFFFFFFL, secondary = 0xFF4A5A70L, error = 0xFFB3261EL
        )
    )

    /** Themes from assets/themes.json. Edit that file to change or add designs. */
    var presets: List<DesignPreset> = builtIn
        private set

    var current by mutableStateOf(builtIn[0])
        private set

    /** Reads the saved choice. Call once at startup. */
    fun load(context: Context) {
        presets = readThemes(context)
        val id = context.getSharedPreferences("look", Context.MODE_PRIVATE).getString("design", null)
        current = presets.firstOrNull { it.id == id } ?: presets[0]
    }

    /** Parses theme JSON. Throws if it is malformed, so bad edits are never applied. */
    fun parseThemes(text: String): List<DesignPreset> {
        val list = (Json.read(text) as List<*>).map { item ->
            val m = item as Map<*, *>
            fun c(key: String): Long {
                val v = (m[key] as String).removePrefix("#").toLong(16)
                return if (v > 0xFFFFFFL) v else v or 0xFF000000L
            }
            DesignPreset(
                id = m["id"] as String, name = m["name"] as String, dark = m["dark"] as Boolean,
                background = c("background"), surface = c("surface"), surfaceVariant = c("surfaceVariant"),
                onSurface = c("onSurface"), onSurfaceVariant = c("onSurfaceVariant"), outline = c("outline"),
                primary = c("primary"), onPrimary = c("onPrimary"), secondary = c("secondary"), error = c("error")
            )
        }
        require(list.isNotEmpty()) { "The file has no themes" }
        return list
    }

    /** The user's saved edit wins over the bundled file. */
    fun currentJson(context: Context): String {
        val override = File(context.filesDir, "themes.json")
        return if (override.isFile) override.readText()
        else context.assets.open("themes.json").bufferedReader().use { it.readText() }
    }

    private fun readThemes(context: Context): List<DesignPreset> = try {
        parseThemes(currentJson(context))
    } catch (e: Exception) {
        builtIn
    }

    /** Validates, saves and applies an edit at once. Nothing is saved if the JSON is broken. */
    fun saveOverride(context: Context, text: String) {
        parseThemes(text)
        File(context.filesDir, "themes.json").writeText(text, Charsets.UTF_8)
        load(context)
    }

    fun resetOverride(context: Context) {
        File(context.filesDir, "themes.json").delete()
        load(context)
    }

    fun select(context: Context, id: String) {
        context.getSharedPreferences("look", Context.MODE_PRIVATE).edit().putString("design", id).apply()
        current = presets.firstOrNull { it.id == id } ?: presets[0]
    }

    fun scheme(p: DesignPreset): ColorScheme = if (p.dark) darkColorScheme(
        primary = Color(p.primary), onPrimary = Color(p.onPrimary),
        secondary = Color(p.secondary), background = Color(p.background),
        onBackground = Color(p.onSurface), surface = Color(p.surface), onSurface = Color(p.onSurface),
        surfaceVariant = Color(p.surfaceVariant), onSurfaceVariant = Color(p.onSurfaceVariant),
        surfaceContainer = Color(p.surface), error = Color(p.error),
        outline = Color(p.outline), outlineVariant = Color(p.outline)
    ) else lightColorScheme(
        primary = Color(p.primary), onPrimary = Color(p.onPrimary),
        secondary = Color(p.secondary), background = Color(p.background),
        onBackground = Color(p.onSurface), surface = Color(p.surface), onSurface = Color(p.onSurface),
        surfaceVariant = Color(p.surfaceVariant), onSurfaceVariant = Color(p.onSurfaceVariant),
        surfaceContainer = Color(p.surface), error = Color(p.error),
        outline = Color(p.outline), outlineVariant = Color(p.outline)
    )

    // Shapes and density are shared by every design.
    val cornerSmall = 10.dp
    val cornerMedium = 14.dp
    val cornerLarge = 22.dp
    val cardPadding = 14.dp
    val rowSpacing = 8.dp
}
