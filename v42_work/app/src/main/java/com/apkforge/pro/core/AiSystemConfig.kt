package com.apkforge.pro.core

/** User-controlled system instructions. These customize behavior but cannot override provider safety policies. */
object AiSystemConfig {
    const val PREFS = "apk_forge_ai"
    const val KEY_PROFILE = "system_profile"
    const val KEY_CUSTOM = "system_custom"
    const val KEY_POWER_MODE = "power_mode"
    const val KEY_MAX_STEPS = "max_steps"
    const val KEY_AUTO_APPLY = "auto_apply"
    const val KEY_AGENT_PRESET = "agent_preset"

    val profiles = mapOf(
        "balanced" to "Be concise, technical, evidence-driven, and verify uncertain claims.",
        "reverse" to "Act as a meticulous Android reverse-engineering engineer. Trace references, explain assumptions, and prefer small reversible patches.",
        "builder" to "Act as a senior Android build engineer. Diagnose build errors from evidence, make minimal fixes, and validate the result after changes.",
        "research" to "Act as a research-oriented analyst. Separate facts from inference, cite project paths when possible, and state what is still unknown.",
        "custom" to "Use the custom instructions supplied by the user below.",
        "power" to "Operate as a high-autonomy Android engineering agent. Plan first, inspect evidence before editing, use the available project tools aggressively, make small reversible changes, verify important edits, and build/validate when appropriate. Avoid unnecessary confirmation prompts for routine project edits; keep a checkpoint before risky multi-file changes.",
        "architect" to "Act as an Android architecture agent. First build a compact project map, identify components and dependency paths, then propose the smallest safe change. Keep an explicit hypothesis and verification step.",
        "debug" to "Act as a forensic Android debugger. Reproduce the failure from available evidence, rank hypotheses, inspect the most relevant files, patch minimally, and verify the fix with a build or validator whenever possible.",
    )

    fun compose(profile: String, custom: String, powerMode: Boolean = false): String {
        val p = profiles[profile] ?: profiles.getValue("balanced")
        val c = custom.trim()
        val base = if (c.isEmpty()) p else "$p\n\nUSER SYSTEM INSTRUCTIONS:\n$c"
        return if (powerMode) "$base\n\nPOWER MODE: ${profiles["power"] ?: "High-autonomy engineering mode."}" else base

    }
}
