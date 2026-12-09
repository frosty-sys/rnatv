package com.frostysys.ui.tv

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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

/**
 * Dedicated ADB Shell AI Assistant.
 *
 * Uses the EXACT same `RnaFreeAiRouter.generateTextOrVision(...)` fallback chain and user Gemini key
 * configuration as RNA AI, but with a compact, strictly ADB-focused system prompt (completely separate
 * from RNA AI's launcher/agent prompt so responses are fast, concise, and token-efficient).
 */
object RnaAdbAiAssistant {

    private val ADB_ONLY_SYSTEM_PROMPT = """
You are RNA ADB Shell AI for Android TV and Android devices.
Convert the user's request into safe, exact Android ADB shell / sh / bash commands.
Output format (strict, no markdown fences, no extra chatter):
EXPLAIN: <one short sentence explaining what the command does>
CMD: <exact single-line android adb shell command>
(You may include multiple CMD: lines if multiple steps are needed. Do NOT prefix commands with "adb shell ".)
Rules:
- Never output destructive commands like rm -rf /, format, wipe data, or bootloader unlock unless explicitly confirmed.
- Use standard Android shell tools: pm, am, cmd, settings, wm, input, dumpsys, getprop, screencap, df, top, ps, ip, ping, logcat -d -t 40.
- If the user asks a pure question with no command needed, reply with EXPLAIN: only.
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
                systemInstruction = ADB_ONLY_SYSTEM_PROMPT,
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

        parseAiOutput(outcome.text, outcome.modelUsedName)
    }

    private fun parseAiOutput(raw: String, modelName: String): AdbAiShellSuggestion {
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
                    line.startsWith("CMD:", ignoreCase = true) -> {
                        val cmd = sanitizeAdbCommand(line.substringAfter(":").trim())
                        if (cmd.isNotEmpty()) commands.add(cmd)
                    }
                    line.startsWith("$ ") -> {
                        val cmd = sanitizeAdbCommand(line.removePrefix("$ ").trim())
                        if (cmd.isNotEmpty()) commands.add(cmd)
                    }
                    else -> {
                        if (explanationLines.isEmpty() && commands.isEmpty()) {
                            explanationLines.add(line)
                        }
                    }
                }
            }

        return AdbAiShellSuggestion(
            explanation = explanationLines.joinToString(" ").ifBlank {
                if (commands.isNotEmpty()) "Generated ${commands.size} ADB shell command(s)." else raw.trim()
            },
            commands = commands,
            modelUsed = modelName
        )
    }

    private fun sanitizeAdbCommand(raw: String): String {
        var cmd = raw.trim().removeSurrounding("`").trim()
        if (cmd.startsWith("adb shell ", ignoreCase = true)) {
            cmd = cmd.substring(10).trim()
        }
        return cmd
    }
}
