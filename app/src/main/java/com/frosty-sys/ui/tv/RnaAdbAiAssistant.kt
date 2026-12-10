package com.frostysys.ui.tv

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

data class AdbAiShellSuggestion(
    val explanation: String,
    val commands: List<String>,
    val modelUsed: String,
    val error: String? = null
)

data class AdbQuickCommandPreset(
    val title: String,
    val command: String,
    val category: String
)

enum class AdbAgentRole {
    USER,
    ASSISTANT,
    TOOL_EXEC
}

data class AdbAgentMessage(
    val id: Long = nextMsgId(),
    val role: AdbAgentRole,
    val text: String,
    val command: String = "",
    val commandOutput: String = "",
    val isError: Boolean = false,
    val modelUsed: String = ""
) {
    companion object {
        private val idGen = AtomicLong(100L)
        fun nextMsgId(): Long = idGen.getAndIncrement()
    }
}

/**
 * Conversational Agentic ADB AI Assistant.
 *
 * Uses `RnaFreeAiRouter.generateTextOrVision(...)` with a dedicated, compact ADB-only agent prompt.
 * Supports multi-turn conversation, autonomous script authoring/editing (`/data/local/tmp/...`),
 * command execution, inspecting live stdout/stderr, self-correction, and iterative user refinements.
 */
object RnaAdbAiAssistant {

    private val ADB_AGENT_SYSTEM_PROMPT = """
You are RNA ADB Agent for Android TV and Android devices.
You can converse with the user, inspect the device, write or modify shell scripts in /data/local/tmp/, execute ADB shell commands, read the real output, fix issues, and verify changes.

STRICT OUTPUT PROTOCOL (no markdown fences):
When you need to inspect, write a script, modify a previous script, or run a command, output:
THOUGHT: <short 1-line plan>
RUN: <exact single-line sh/adb command without "adb shell " prefix>

After you run a command, the system will return the real command output to you so you can inspect it, edit/fix scripts if needed, or run the next step.

When you have finished the user's request (or if you just need to answer/clarify without running anything), output:
REPLY: <clear, concise conversational response explaining what you did or found>

RULES:
- You may write/update scripts with: cat <<'EOF' > /data/local/tmp/myscript.sh ... EOF && chmod +x /data/local/tmp/myscript.sh
- Never run catastrophic destructive commands (rm -rf /, mkfs, dd to /dev/block, wipe data, reboot bootloader).
- Keep replies concise, helpful, and direct. Remember scripts/changes from earlier turns in the conversation so you can modify or undo them when asked.
""".trimIndent()

    private val ADB_SINGLE_SHOT_PROMPT = """
You are RNA ADB Shell AI for Android TV.
Convert the user's request into safe, exact Android ADB shell commands.
Output format (strict, no markdown fences):
EXPLAIN: <one short sentence>
CMD: <exact single-line android adb shell command without "adb shell " prefix>
""".trimIndent()

    val quickPresets: List<AdbQuickCommandPreset> = listOf(
        AdbQuickCommandPreset("Device Info", "getprop ro.product.model && getprop ro.build.version.release && uname -a", "System"),
        AdbQuickCommandPreset("Storage Free", "df -h /data /sdcard", "System"),
        AdbQuickCommandPreset("Memory Usage", "cat /proc/meminfo | head -n 6", "System"),
        AdbQuickCommandPreset("User Apps", "pm list packages -3 | sort", "Apps"),
        AdbQuickCommandPreset("Disabled Apps", "pm list packages -d", "Apps"),
        AdbQuickCommandPreset("Display & DPI", "wm size && wm density", "Display"),
        AdbQuickCommandPreset("Fast Animations", "settings put global window_animation_scale 0.5 && settings put global transition_animation_scale 0.5 && settings put global animator_duration_scale 0.5 && echo Done", "Display"),
        AdbQuickCommandPreset("Network IP", "ip addr show wlan0 || ip addr show eth0", "Network"),
        AdbQuickCommandPreset("Top Processes", "top -n 1 -b | head -n 15", "System"),
        AdbQuickCommandPreset("Recent Logs", "logcat -d -t 25", "Debug")
    )

    val agentStarterPrompts: List<String> = listOf(
        "Check RAM & storage and clean caches",
        "Write a script to speed up TV animations & run it",
        "List heavy background user apps",
        "Show my TV display resolution, DPI & IP"
    )

    private val BLOCKED_DESTRUCTIVE_PATTERNS = listOf(
        "rm -rf / ",
        "rm -rf /*",
        "rm -rf /system",
        "rm -rf /data/data",
        "mkfs",
        "dd if=",
        "reboot bootloader",
        "fastboot",
        "wipe data",
        "--wipe_data"
    )

    private fun isBlockedDestructive(cmd: String): Boolean {
        val lower = cmd.lowercase().trim()
        if (lower == "rm -rf /" || lower == "rm -rf /*") return true
        return BLOCKED_DESTRUCTIVE_PATTERNS.any { lower.contains(it) }
    }

    /**
     * Runs a multi-step conversational ADB Agent turn:
     * 1. Appends the user's message to the thread.
     * 2. Loops up to [maxSteps] allowing the AI to RUN commands/scripts, observe stdout/stderr,
     *    edit scripts or retry if something fails, and finally REPLY conversationally.
     */
    suspend fun runAgentTurn(
        context: Context,
        existingHistory: List<AdbAgentMessage>,
        userPrompt: String,
        shellExecutor: suspend (String) -> AdbCommandResult,
        onMessageAppended: (AdbAgentMessage) -> Unit,
        onStatusChanged: (String) -> Unit,
        maxSteps: Int = 6
    ): List<AdbAgentMessage> = withContext(Dispatchers.IO) {
        val cleanPrompt = userPrompt.trim()
        if (cleanPrompt.isEmpty()) return@withContext existingHistory

        val thread = existingHistory.toMutableList()
        val userMsg = AdbAgentMessage(role = AdbAgentRole.USER, text = cleanPrompt)
        thread.add(userMsg)
        withContext(Dispatchers.Main) { onMessageAppended(userMsg) }

        var lastModelUsed = ""
        for (step in 1..maxSteps) {
            withContext(Dispatchers.Main) {
                onStatusChanged(if (step == 1) "Thinking..." else "Analyzing output (step $step/$maxSteps)...")
            }

            val conversationText = buildConversationPrompt(thread, step == maxSteps)
            val outcome = try {
                RnaFreeAiRouter.generateTextOrVision(
                    context = context,
                    prompt = conversationText,
                    systemInstruction = ADB_AGENT_SYSTEM_PROMPT,
                    temperature = 0.2f,
                    source = "ADB_AGENT_AI",
                    userDisplayPrompt = cleanPrompt
                )
            } catch (e: Exception) {
                val errMsg = AdbAgentMessage(
                    role = AdbAgentRole.ASSISTANT,
                    text = e.message?.takeIf { it.isNotBlank() } ?: "ADB Agent could not reach AI right now.",
                    isError = true
                )
                thread.add(errMsg)
                withContext(Dispatchers.Main) { onMessageAppended(errMsg) }
                return@withContext thread
            }

            lastModelUsed = outcome.modelUsedName
            val raw = outcome.text.trim()
            if (raw.isBlank()) {
                val errMsg = AdbAgentMessage(
                    role = AdbAgentRole.ASSISTANT,
                    text = "AI returned an empty response.",
                    isError = true,
                    modelUsed = lastModelUsed
                )
                thread.add(errMsg)
                withContext(Dispatchers.Main) { onMessageAppended(errMsg) }
                return@withContext thread
            }

            val parsed = parseAgentStep(raw)

            if (parsed.command != null && step < maxSteps) {
                val cmdToRun = parsed.command
                withContext(Dispatchers.Main) {
                    onStatusChanged(parsed.thought.ifBlank { "Running: ${cmdToRun.take(48)}" })
                }

                val execResult = if (isBlockedDestructive(cmdToRun)) {
                    AdbCommandResult(false, "", "Safety guard blocked destructive command.")
                } else {
                    shellExecutor(cmdToRun)
                }

                val outText = buildString {
                    if (execResult.output.isNotBlank()) append(execResult.output.trim())
                    if (execResult.error.isNotBlank()) {
                        if (isNotEmpty()) append('\n')
                        append(execResult.error.trim())
                    }
                    if (isEmpty()) append(if (execResult.success) "(OK)" else "(Failed)")
                }.take(2400)

                val toolMsg = AdbAgentMessage(
                    role = AdbAgentRole.TOOL_EXEC,
                    text = parsed.thought,
                    command = cmdToRun,
                    commandOutput = outText,
                    isError = !execResult.success,
                    modelUsed = lastModelUsed
                )
                thread.add(toolMsg)
                withContext(Dispatchers.Main) { onMessageAppended(toolMsg) }

                // If the model ALSO emitted a final REPLY in the same response, finish cleanly
                if (parsed.reply != null) {
                    val replyMsg = AdbAgentMessage(
                        role = AdbAgentRole.ASSISTANT,
                        text = parsed.reply,
                        modelUsed = lastModelUsed
                    )
                    thread.add(replyMsg)
                    withContext(Dispatchers.Main) { onMessageAppended(replyMsg) }
                    return@withContext thread
                }
            } else {
                val finalReply = parsed.reply
                    ?: parsed.thought.takeIf { it.isNotBlank() }
                    ?: raw.replace("```", "").trim()
                val replyMsg = AdbAgentMessage(
                    role = AdbAgentRole.ASSISTANT,
                    text = finalReply,
                    modelUsed = lastModelUsed
                )
                thread.add(replyMsg)
                withContext(Dispatchers.Main) { onMessageAppended(replyMsg) }
                return@withContext thread
            }
        }

        val fallbackDone = AdbAgentMessage(
            role = AdbAgentRole.ASSISTANT,
            text = "Finished executing steps. Tell me if you want to adjust anything.",
            modelUsed = lastModelUsed
        )
        thread.add(fallbackDone)
        withContext(Dispatchers.Main) { onMessageAppended(fallbackDone) }
        thread
    }

    private data class ParsedAgentStep(
        val thought: String,
        val command: String?,
        val reply: String?
    )

    private fun parseAgentStep(raw: String): ParsedAgentStep {
        val cleaned = raw
            .replace("```bash", "")
            .replace("```sh", "")
            .replace("```", "")
            .trim()

        var thought = ""
        var runCmd: String? = null
        val replyLines = mutableListOf<String>()
        var inReply = false

        for (line in cleaned.lines()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) {
                if (inReply && replyLines.isNotEmpty()) replyLines.add("")
                continue
            }
            when {
                trimmed.startsWith("THOUGHT:", ignoreCase = true) -> {
                    inReply = false
                    thought = trimmed.substringAfter(":").trim()
                }
                trimmed.startsWith("RUN:", ignoreCase = true) || trimmed.startsWith("CMD:", ignoreCase = true) -> {
                    inReply = false
                    if (runCmd == null) {
                        val c = trimmed.substringAfter(":").trim()
                            .removePrefix("adb shell ")
                            .removePrefix("adb shell")
                            .trim()
                            .removeSurrounding("`")
                        if (c.isNotBlank()) runCmd = c
                    }
                }
                trimmed.startsWith("REPLY:", ignoreCase = true) || trimmed.startsWith("DONE:", ignoreCase = true) -> {
                    inReply = true
                    val r = trimmed.substringAfter(":").trim()
                    if (r.isNotBlank()) replyLines.add(r)
                }
                inReply -> replyLines.add(trimmed)
            }
        }

        val reply = replyLines.joinToString("\n").trim().takeIf { it.isNotBlank() }
        return ParsedAgentStep(thought = thought, command = runCmd, reply = reply)
    }

    private fun buildConversationPrompt(thread: List<AdbAgentMessage>, forceFinalReply: Boolean): String {
        val recent = thread.takeLast(14)
        return buildString {
            appendLine("Conversation so far:")
            for (msg in recent) {
                when (msg.role) {
                    AdbAgentRole.USER -> appendLine("USER: ${msg.text}")
                    AdbAgentRole.ASSISTANT -> appendLine("ASSISTANT: ${msg.text}")
                    AdbAgentRole.TOOL_EXEC -> {
                        if (msg.text.isNotBlank()) appendLine("AGENT_PLAN: ${msg.text}")
                        appendLine("EXECUTED_CMD: ${msg.command}")
                        appendLine("CMD_OUTPUT (${if (msg.isError) "ERR" else "OK"}): ${msg.commandOutput.take(1200)}")
                    }
                }
            }
            if (forceFinalReply) {
                appendLine("SYSTEM: Final step reached. Summarize what you did using REPLY: now.")
            } else {
                appendLine("Respond with THOUGHT: + RUN: to execute the next step, or REPLY: to answer the user.")
            }
        }
    }

    suspend fun generateAdbCommands(
        context: Context,
        userRequest: String
    ): AdbAiShellSuggestion = withContext(Dispatchers.IO) {
        val cleanReq = userRequest.trim()
        if (cleanReq.isEmpty()) {
            return@withContext AdbAiShellSuggestion(
                explanation = "",
                commands = emptyList(),
                modelUsed = "",
                error = "Enter a request for ADB AI."
            )
        }

        val outcome = try {
            RnaFreeAiRouter.generateTextOrVision(
                context = context,
                prompt = "User request: $cleanReq",
                systemInstruction = ADB_SINGLE_SHOT_PROMPT,
                temperature = 0.15f,
                source = "ADB_SHELL_AI",
                userDisplayPrompt = cleanReq
            )
        } catch (e: Exception) {
            return@withContext AdbAiShellSuggestion(
                explanation = "",
                commands = emptyList(),
                modelUsed = "",
                error = e.message?.takeIf { it.isNotBlank() }
                    ?: "ADB AI could not generate a command right now."
            )
        }

        if (outcome.text.isBlank()) {
            return@withContext AdbAiShellSuggestion(
                explanation = "",
                commands = emptyList(),
                modelUsed = outcome.modelUsedName,
                error = "ADB AI returned an empty response."
            )
        }

        parseSingleShotOutput(outcome.text, outcome.modelUsedName)
    }

    private fun parseSingleShotOutput(raw: String, modelName: String): AdbAiShellSuggestion {
        val explanationLines = mutableListOf<String>()
        val commands = mutableListOf<String>()

        raw.replace("```bash", "")
            .replace("```sh", "")
            .replace("```", "")
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { line ->
                when {
                    line.startsWith("EXPLAIN:", ignoreCase = true) -> {
                        val txt = line.substringAfter(":").trim()
                        if (txt.isNotEmpty()) explanationLines.add(txt)
                    }
                    line.startsWith("CMD:", ignoreCase = true) || line.startsWith("RUN:", ignoreCase = true) -> {
                        val cmd = line.substringAfter(":")
                            .trim()
                            .removePrefix("adb shell ")
                            .removePrefix("adb shell")
                            .trim()
                            .removeSurrounding("`")
                        if (cmd.isNotEmpty()) commands.add(cmd)
                    }
                    line.startsWith("$ ") -> {
                        val cmd = line.removePrefix("$ ").trim()
                        if (cmd.isNotEmpty()) commands.add(cmd)
                    }
                }
            }

        if (commands.isEmpty() && explanationLines.isEmpty()) {
            explanationLines.add(raw.trim())
        }

        return AdbAiShellSuggestion(
            explanation = explanationLines.joinToString(" ").ifBlank { "Generated ADB command:" },
            commands = commands,
            modelUsed = modelName
        )
    }
}
