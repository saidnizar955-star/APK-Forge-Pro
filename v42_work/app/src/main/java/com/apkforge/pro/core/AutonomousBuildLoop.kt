package com.apkforge.pro.core

import java.io.File

/**
 * Bounded build/validate/repair coordinator.
 * It never loops forever and never treats an AI message as build evidence.
 */
object AutonomousBuildLoop {
    data class Attempt(
        val number: Int,
        val buildOk: Boolean,
        val validation: String,
        val artifact: File?
    )

    data class Result(
        val passed: Boolean,
        val attempts: List<Attempt>,
        val artifact: File?,
        val summary: String
    )

    fun run(
        maxAttempts: Int = 3,
        build: (String) -> File?,
        validate: (File) -> String,
        repair: (attempt: Int, diagnostics: String) -> Unit,
        stopped: () -> Boolean,
        log: (String) -> Unit
    ): Result {
        val attempts = mutableListOf<Attempt>()
        var lastArtifact: File? = null

        repeat(maxAttempts.coerceIn(1, 5)) { index ->
            if (stopped()) return@repeat
            val number = index + 1
            log("AUTONOMOUS LOOP: attempt $number")
            val artifact = runCatching { build("autonomous_${number}") }.getOrNull()
            lastArtifact = artifact
            if (artifact == null || !artifact.exists() || artifact.length() == 0L) {
                val diagnostics = "BUILD_FAILED on attempt $number"
                attempts += Attempt(number, false, diagnostics, null)
                log("AUTONOMOUS LOOP: $diagnostics")
                if (number < maxAttempts) repair(number, diagnostics)
                return@repeat
            }

            val validation = runCatching { validate(artifact) }
                .getOrElse { "VALIDATION_EXCEPTION ${it.javaClass.simpleName}: ${it.message ?: "unknown"}" }
            val failed = validation.lineSequence().any { it.trim().startsWith("FAIL", ignoreCase = true) }
            attempts += Attempt(number, !failed, validation, artifact)
            lastArtifact = artifact

            if (!failed) {
                log("AUTONOMOUS LOOP: BUILD + VALIDATION PASS on attempt $number")
                return Result(true, attempts.toList(), artifact, "PASS after $number attempt(s)")
            }

            log("AUTONOMOUS LOOP: validation failed on attempt $number")
            if (number < maxAttempts && !stopped()) repair(number, validation.take(18000))
        }

        return Result(
            passed = false,
            attempts = attempts.toList(),
            artifact = lastArtifact,
            summary = if (attempts.isEmpty()) "STOPPED before build" else "FAILED after ${attempts.size} attempt(s)"
        )
    }
}
