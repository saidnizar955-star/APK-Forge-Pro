package com.apkforge.pro.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Collaborative multi-agent execution layer.
 *
 * Unlike a simple "advisor list", members actually participate in several shared rounds:
 * 1) parallel discovery, 2) peer review of each other's findings, 3) lead execution,
 * 4) parallel QA/review of the resulting state, and 5) lead repair when reviewers find issues.
 * Only the lead mutates files; reviewers see the shared dossier and execution result.
 */
object AiTeamAgent {
    data class Member(val id: String, val label: String, val model: String, val key: String)

    private suspend fun askMember(
        member: Member,
        project: File,
        backup: File,
        prompt: String,
        log: (String) -> Unit,
        stopped: () -> Boolean
    ): String {
        if (stopped()) return "Stopped."
        return runCatching {
            when (member.id) {
                "local" -> LocalAgent.runReadOnly(project, prompt, backup, log, stopped)
                "claude" -> AiClient.ask(member.key, member.model, prompt, "Project path: ${project.absolutePath}")
                "deepseek" -> AiClient.askOpenAiCompatible(member.key, member.model, prompt, "Project path: ${project.absolutePath}", AiClient.DEEPSEEK_ENDPOINT)
                "openai" -> AiClient.askOpenAiCompatible(member.key, member.model, prompt, "Project path: ${project.absolutePath}", AiClient.OPENAI_ENDPOINT)
                "xai" -> AiClient.askOpenAiCompatible(member.key, member.model, prompt, "Project path: ${project.absolutePath}", AiClient.XAI_ENDPOINT)
                else -> "Unsupported team member: ${member.id}"
            }
        }.getOrElse { "${member.label} failed: ${it.message ?: "unknown error"}" }
    }

    suspend fun run(
        context: Context,
        project: File,
        backup: File,
        task: String,
        leadId: String,
        members: List<Member>,
        systemInstructions: String,
        maxSteps: Int,
        deepSeekThinking: Boolean,
        deepSeekEffort: String,
        approve: suspend (String, String, String) -> Boolean,
        log: (String) -> Unit,
        stopped: () -> Boolean,
        buildApk: ((String) -> File?)? = null,
        validateApk: ((File) -> String)? = null,
        webApiKey: String = ""
    ): String = withContext(Dispatchers.IO) {
        val selected = members.filter { it.id == "local" || it.key.isNotBlank() }
        if (selected.isEmpty()) return@withContext "No AI team member is configured. Add at least one cloud key or use Local AI."

        val missionSpec = AiMission.parseMission(task)
        val missionChecklist = AiMission.missionChecklist(missionSpec)
        log("MISSION ENGINE: ${missionSpec.requirements.size} auditable requirements created")
        log("PROJECT INTELLIGENCE: deterministic preflight")
        val intelligence = ProjectIntelligence.inspect(project, task)
        val dossier = StringBuilder()
        dossier.appendLine("AI TEAM SHARED WORKSPACE")
        dossier.appendLine("VERIFICATION POLICY: a mission is VERIFIED only when artifact validation passes and QA explicitly returns PASS.")
        dossier.appendLine("MISSION: $task")
        dossier.appendLine("=== MISSION ENGINE CHECKLIST ===")
        dossier.appendLine(missionChecklist)
        dossier.appendLine("=== PROJECT INTELLIGENCE / PRE-FLIGHT ===")
        dossier.appendLine(intelligence)
        dossier.appendLine()

        // ROUND 1 — all agents independently inspect the mission in parallel.
        log("TEAM ROUND 1: parallel discovery")
        val discovery = coroutineScope {
            selected.map { member ->
                async(Dispatchers.IO) {
                    val prompt = """
You are ${member.label}, a specialist in a collaborative APK Forge team.
This is ROUND 1 (DISCOVERY). Work independently so the team gets diverse hypotheses.
Do not modify files. Analyze the mission and return:
- concrete findings you can support
- likely files/classes/methods to inspect
- risks and unknowns
- exact verification steps
- confidence 0-100
Do not invent project facts. For each mission requirement, state what evidence would prove it.
MISSION:
$task
MISSION CHECKLIST:
$missionChecklist
PROJECT INTELLIGENCE:
$intelligence
""".trimIndent()
                    member to askMember(member, project, backup, prompt, log, stopped)
                }
            }.awaitAll()
        }
        discovery.forEach { (member, answer) ->
            dossier.appendLine("=== DISCOVERY / ${member.label} ===")
            dossier.appendLine(answer.take(9000))
            dossier.appendLine()
        }

        if (stopped()) return@withContext "Stopped after discovery."

        // ROUND 2 — agents critique the shared findings instead of merely being coordinated.
        log("TEAM ROUND 2: peer review + disagreement resolution")
        val sharedDiscovery = dossier.toString().take(32_000)
        val reviews = coroutineScope {
            selected.map { member ->
                async(Dispatchers.IO) {
                    val prompt = """
You are ${member.label}, now acting as a PEER REVIEWER.
Review the other agents' discovery below. Do not blindly agree with it.
Identify contradictions, missing evidence, risky assumptions, and the best next verification.
Return a short verdict: ACCEPT / CHALLENGE / NEEDS-EVIDENCE, followed by concrete corrections.
Map your review to REQ-* IDs where possible. Do not edit files.
MISSION:
$task
MISSION CHECKLIST:
$missionChecklist
PROJECT INTELLIGENCE:
$intelligence
SHARED DISCOVERY:
$sharedDiscovery
""".trimIndent()
                    member to askMember(member, project, backup, prompt, log, stopped)
                }
            }.awaitAll()
        }
        reviews.forEach { (member, answer) ->
            dossier.appendLine("=== PEER REVIEW / ${member.label} ===")
            dossier.appendLine(answer.take(7000))
            dossier.appendLine()
        }

        if (stopped()) return@withContext "Stopped before execution."
        val lead = selected.firstOrNull { it.id == leadId } ?: selected.first()
        log("TEAM ROUND 3: ${lead.label} becomes execution lead")

        val teamTask = """
$task

You are the EXECUTION LEAD of a collaborative AI team.
Use the shared discovery and peer reviews as hypotheses, not truth.
You own the actual edits, build, validation and rollback decisions.
Before each important edit, verify the relevant file with tools.
After edits, verify the result and build/validate when applicable.
If evidence conflicts, inspect the project yourself and choose the evidence-backed path.
Do not report mission success until every REQ-* item has a concrete supporting observation.

MISSION CHECKLIST:
$missionChecklist

SHARED TEAM WORKSPACE:
$dossier
""".trimIndent()

        val agent = AiAgent(
            root = project,
            backupDir = backup,
            send = when (lead.id) {
                "claude" -> { body -> AiClient.post(lead.key, body, AiClient.ENDPOINT) }
                "deepseek" -> { body -> AiClient.postOpenAi(lead.key, body, AiClient.DEEPSEEK_ENDPOINT) }
                "openai" -> { body -> AiClient.postOpenAi(lead.key, body, AiClient.OPENAI_ENDPOINT) }
                "xai" -> { body -> AiClient.postOpenAi(lead.key, body, AiClient.XAI_ENDPOINT) }
                else -> { _ -> error("Local AI does not expose a cloud function-calling endpoint") }
            },
            androidContext = context,
            outputDir = File(project.parentFile ?: project, "output"),
            approve = approve,
            log = log,
            stopped = stopped,
            readOnly = false,
            focus = "\n\nSHARED TEAM WORKSPACE:\n$dossier",
            systemInstructions = systemInstructions + "\nYou are the execution lead. The other agents are active collaborators; verify their claims with tools.",
            maxSteps = maxSteps,
            deepSeekThinking = lead.id == "deepseek" && deepSeekThinking,
            deepSeekReasoningEffort = deepSeekEffort,
            webApiKey = webApiKey
        )

        val executionResult = when (lead.id) {
            "claude" -> agent.run(lead.model, teamTask)
            "deepseek", "openai", "xai" -> agent.runOpenAi(lead.model, teamTask)
            else -> LocalAgent.run(project, teamTask, backup, log, stopped)
        }
        dossier.appendLine("=== EXECUTION RESULT / ${lead.label} ===")
        dossier.appendLine(executionResult.take(12000))

        if (stopped()) return@withContext executionResult

        // V40: stabilize the project with a bounded autonomous build -> validate -> repair loop.
        // The loop is deliberately bounded; AI text never counts as build evidence.
        log("AUTONOMOUS LOOP: build → validate → repair (max 3 attempts)")
        val autonomous = AutonomousBuildLoop.run(
            maxAttempts = 3,
            build = { name -> buildApk?.invoke(name) },
            validate = { apk -> validateApk?.invoke(apk) ?: "FAIL APK validator unavailable" },
            repair = { attempt, diagnostics ->
                if (stopped()) {
                    dossier.appendLine("AUTONOMOUS REPAIR $attempt skipped: stopped")
                } else {
                val repairTask = """
The autonomous build/validation loop failed on attempt $attempt.
Inspect the current project and the diagnostics below. Make the smallest evidence-backed repair.
Do not claim success until the next build and validation pass.

DIAGNOSTICS:
$diagnostics

MISSION:
$task
MISSION CHECKLIST:
$missionChecklist
""".trimIndent()
                val result = when (lead.id) {
                    "claude" -> agent.run(lead.model, repairTask)
                    "deepseek", "openai", "xai" -> agent.runOpenAi(lead.model, repairTask)
                    "local" -> LocalAgent.run(project, repairTask, backup, log, stopped)
                    else -> "Unsupported repair lead: ${lead.id}"
                }
                dossier.appendLine("=== AUTONOMOUS REPAIR $attempt ===")
                dossier.appendLine(result.take(10000))
                }
            },
            stopped = stopped,
            log = log
        )
        dossier.appendLine("=== AUTONOMOUS BUILD LOOP ===")
        dossier.appendLine(autonomous.summary)
        autonomous.attempts.forEach { a ->
            dossier.appendLine("ATTEMPT ${a.number}: build=${a.buildOk} artifact=${a.artifact?.name ?: "none"}")
            dossier.appendLine(a.validation.take(5000))
        }

        // Evidence gate #1: never trust the model's success message. Build and validate the actual project.
        log("TEAM VERIFICATION 1: evidence gate after autonomous stabilization")
        var verification = VerificationGate.run(project, buildApk, validateApk, log, "post_execution")
        dossier.appendLine("=== EVIDENCE GATE / POST EXECUTION ===")
        dossier.appendLine(verification.toText().take(16000))

        // ROUND 4 — independent QA agents inspect the result and can disagree with the lead.
        log("TEAM ROUND 4: parallel QA review of execution")
        val executionContext = dossier.toString().take(42_000)
        val qa = coroutineScope {
            selected.map { member ->
                async(Dispatchers.IO) {
                    val prompt = """
You are ${member.label}, acting as an independent QA reviewer AFTER another agent executed the mission.
Review the shared workspace and execution result. Focus on correctness, regressions, incomplete edits,
build/validation evidence, and whether the requested outcome was actually achieved.
Do not modify files. Return:
VERDICT: PASS or REPAIR
CRITICAL ISSUES: ...
RECOMMENDED REPAIRS: ...
REQUIREMENTS: REQ-1=PASS/FAIL, REQ-2=PASS/FAIL, ...
CONFIDENCE: 0-100

MISSION:
$task
MISSION CHECKLIST:
$missionChecklist
PROJECT INTELLIGENCE:
$intelligence
SHARED WORKSPACE:
$executionContext
""".trimIndent()
                    member to askMember(member, project, backup, prompt, log, stopped)
                }
            }.awaitAll()
        }
        val repairNeeded = !verification.passed || qa.any { (_, answer) ->
            answer.contains("VERDICT: REPAIR", ignoreCase = true)
        }
        qa.forEach { (member, answer) ->
            dossier.appendLine("=== QA / ${member.label} ===")
            dossier.appendLine(answer.take(7000))
            dossier.appendLine()
        }

        // ROUND 5 — the lead gets the reviewers' concrete feedback and may repair the project.
        if (repairNeeded && !stopped()) {
            log("TEAM ROUND 5: QA/evidence gate found issues; lead enters repair pass")
            val repairTask = """
Continue the same mission. A QA round reviewed your previous execution and found possible issues.
Use tools to verify every reported issue. Repair only evidence-backed problems, then verify again.
Do not undo correct work merely because a reviewer speculated.

QA REPORT:
${qa.joinToString("\n\n") { (member, answer) -> "[${member.label}]\n$answer" }.take(28_000)}
""".trimIndent()
            val repairResult = when (lead.id) {
                "claude" -> agent.run(lead.model, repairTask)
                "deepseek", "openai", "xai" -> agent.runOpenAi(lead.model, repairTask)
                "local" -> LocalAgent.run(project, repairTask, backup, log, stopped)
                else -> executionResult
            }
            dossier.appendLine("=== REPAIR RESULT / ${lead.label} ===")
            dossier.appendLine(repairResult.take(12000))

            // Evidence gate #2: a repair only counts if the real artifact passes again.
            log("TEAM VERIFICATION 2: re-test after repair")
            verification = VerificationGate.run(project, buildApk, validateApk, log, "post_repair")
            dossier.appendLine("=== EVIDENCE GATE / POST REPAIR ===")
            dossier.appendLine(verification.toText().take(16000))

            if (!verification.passed && !stopped()) {
                // One bounded second repair pass prevents an agent from looping forever.
                log("TEAM ROUND 6: verification failed; bounded second repair pass")
                val retryTask = """
The project STILL fails the evidence gate after your first repair.
Do not assume success. Inspect the exact evidence below, reproduce the failure with tools,
make the smallest evidence-backed correction, then stop and report what was verified.

EVIDENCE:
${verification.toText().take(18000)}
""".trimIndent()
                when (lead.id) {
                    "claude" -> agent.run(lead.model, retryTask)
                    "deepseek", "openai", "xai" -> agent.runOpenAi(lead.model, retryTask)
                    "local" -> LocalAgent.run(project, retryTask, backup, log, stopped)
                }.also { dossier.appendLine("=== SECOND REPAIR RESULT ===\n${it.take(10000)}") }
                verification = VerificationGate.run(project, buildApk, validateApk, log, "post_second_repair")
                dossier.appendLine("=== EVIDENCE GATE / SECOND REPAIR ===")
                dossier.appendLine(verification.toText().take(16000))
            }
            // Re-run QA after the final repair. Pre-repair PASS is not evidence about the repaired state.
            val finalContext = (dossier.toString() + "\nFINAL EVIDENCE:\n" + verification.toText()).take(42_000)
            log("TEAM ROUND 7: final independent QA after repair")
            val finalQa = coroutineScope {
                selected.map { member ->
                    async(Dispatchers.IO) {
                        val prompt = """
You are ${member.label}, performing FINAL QA after all repairs.
Judge only the current project state and evidence below. Do not modify files.
Return exactly:
VERDICT: PASS or REPAIR
CRITICAL ISSUES: ...
CONFIDENCE: 0-100
A PASS requires that every mission requirement is supported by current evidence, not merely that an APK exists.
Return REQUIREMENTS: REQ-1=PASS/FAIL, REQ-2=PASS/FAIL, ...

MISSION:
$task
MISSION CHECKLIST:
$missionChecklist
PROJECT INTELLIGENCE:
$intelligence
FINAL SHARED EVIDENCE:
$finalContext
""".trimIndent()
                        member to askMember(member, project, backup, prompt, log, stopped)
                    }
                }.awaitAll()
            }
            val qaPass = finalQa.all { (_, answer) ->
                Regex("(?m)^\\s*VERDICT:\\s*PASS\\s*$", RegexOption.IGNORE_CASE).containsMatchIn(answer) &&
                    !Regex("(?m)^\\s*VERDICT:\\s*REPAIR\\s*$", RegexOption.IGNORE_CASE).containsMatchIn(answer) &&
                    missionSpec.requirements.all { req -> Regex("(?i)${Regex.escape(req.id)}\\s*=\\s*PASS").containsMatchIn(answer) }
            }
            val verified = verification.passed && qaPass
            if (!verification.passed) log("TEAM: verification still failing; mission is NOT marked successful")
            else if (!qaPass) log("TEAM: final QA did not unanimously return PASS; mission is NOT marked successful")
            else log("TEAM: repair passed evidence gate and final QA")

            return@withContext buildString {
                appendLine(repairResult)
                appendLine()
                appendLine("FINAL STATUS: ${if (verified) "VERIFIED" else "FAILED_VERIFICATION"}")
                appendLine("FINAL VERIFICATION: ${if (verification.passed) "PASS" else "FAIL"}")
                appendLine(verification.toText())
                appendLine()
                appendLine("FINAL TEAM QA")
                finalQa.forEach { (member, answer) -> appendLine("[${member.label}] ${answer.take(2500)}") }
            }.take(60_000)
        }

        log("TEAM: final evidence gate")
        val qaPass = qa.all { (_, answer) ->
            Regex("(?m)^\\s*VERDICT:\\s*PASS\\s*$", RegexOption.IGNORE_CASE).containsMatchIn(answer) &&
                !Regex("(?m)^\\s*VERDICT:\\s*REPAIR\\s*$", RegexOption.IGNORE_CASE).containsMatchIn(answer) &&
                missionSpec.requirements.all { req -> Regex("(?i)${Regex.escape(req.id)}\\s*=\\s*PASS").containsMatchIn(answer) }
        }
        val verified = verification.passed && qaPass
        log(if (verified) "TEAM: mission verified successfully" else "TEAM: mission NOT verified")
        return@withContext buildString {
            appendLine(executionResult)
            appendLine()
            appendLine("FINAL STATUS: ${if (verified) "VERIFIED" else "FAILED_VERIFICATION"}")
            appendLine("FINAL VERIFICATION: ${if (verification.passed) "PASS" else "FAIL"}")
            appendLine("FINAL QA UNANIMOUS PASS: $qaPass")
            appendLine(verification.toText())
            appendLine()
            appendLine("TEAM QA")
            qa.forEach { (member, answer) ->
                appendLine("[${member.label}] ${answer.take(2500)}")
            }
        }.take(60_000)
    }
}
