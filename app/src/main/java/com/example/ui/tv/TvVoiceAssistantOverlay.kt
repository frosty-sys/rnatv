package com.example.ui.tv

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.VioletSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

private const val TAG = "EdVancedVoiceAssistant"
private const val MODEL_NAME = "gemini-3.5-flash-lite"

sealed interface ParsedAssistantCommand {
    data class StartApp(val targetPackageOrName: String) : ParsedAssistantCommand
    data class StartBrowser(val targetUrl: String) : ParsedAssistantCommand
}

data class AssistantResponseResult(
    val spokenDisplayReply: String,
    val commands: List<ParsedAssistantCommand>
)

/**
 * AI Engine powered by EdVanced 1.1 Pro (backed by RnaFreeAiRouter reliability-sorted free AI fallback chain
 * or optional user-provided Google Gemini API key).
 * Parses `$start [app] app;` and `$start [url] browser;` commands while stripping them from visible/spoken text.
 */
internal object EdVancedAssistantEngine {

    private val commandRegex = Regex(
        pattern = "\\\$start\\s+([^\\s;]+(?:\\s+[^\\s;]+)*?)\\s+(app|browser)\\s*;?",
        option = RegexOption.IGNORE_CASE
    )

    fun parseAndCleanResponse(rawResponse: String): AssistantResponseResult {
        val commands = mutableListOf<ParsedAssistantCommand>()
        commandRegex.findAll(rawResponse).forEach { match ->
            val target = match.groupValues.getOrNull(1)?.trim().orEmpty()
            val kind = match.groupValues.getOrNull(2)?.trim()?.lowercase(Locale.US).orEmpty()
            if (target.isNotEmpty()) {
                when (kind) {
                    "app" -> {
                        if (RnaAutonomousAgentController.isExternalBrowserNameOrPackage(target)) {
                            commands.add(ParsedAssistantCommand.StartBrowser("https://www.google.com"))
                        } else {
                            commands.add(ParsedAssistantCommand.StartApp(target))
                        }
                    }
                    "browser" -> commands.add(ParsedAssistantCommand.StartBrowser(target))
                }
            }
        }

        // Remove all $start ...; directives from the text shown on screen and spoken by TTS
        val stripped = rawResponse
            .replace(commandRegex, "")
            .replace(Regex("\\\$start[^\\n;]*;?", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+"), " ")
            .trim()

        val finalDisplay = if (stripped.isNotBlank()) {
            stripped
        } else {
            when (commands.firstOrNull()) {
                is ParsedAssistantCommand.StartApp -> "Opening application now."
                is ParsedAssistantCommand.StartBrowser -> "Opening in RNA Browser now."
                null -> "Done."
            }
        }

        return AssistantResponseResult(
            spokenDisplayReply = finalDisplay,
            commands = commands
        )
    }

    suspend fun generateAssistantReply(
        context: Context,
        userQuery: String,
        installedApps: List<UnifiedLauncherApp>
    ): AssistantResponseResult = withContext(Dispatchers.IO) {
        val rnaToolsSystemPrompt = RnaAiToolsEngine.buildRnaToolsAndAppToolsSystemPrompt(context, installedApps)

        val fullPrompt = """
            You are the RNA TV Voice Assistant.
            CRITICAL RULES:
            1. If asked who you are, say you are RNA TV Voice Assistant.
            2. Keep your conversational reply VERY SHORT (maximum 1 to 2 short sentences, under 22 words) so Text-to-Speech finishes quickly.
            3. You can perform real actions on the TV using these exact command formats at the end of your reply:
               - To open an installed app: ${'$'}start [package-name] app; (or ${'$'}start [package-name] rna-tools;)
               - To open a website or search in the built-in RNA Browser: ${'$'}start [website-url] browser;
               - To change wallpapers, profiles, or Control Panel settings: ${'$'}start [command] rna-tools;
               - To create an RNA App or HTML5 TV App: ${'$'}start app-name.[Name] app-tools; ${'$'}start app-name.[Name].img-gen app-tools; and ${'$'}start app-url.[url] app-tools; OR ${'$'}start app-html.{<!DOCTYPE html>...} app-tools;
            4. NEVER OPEN EXTERNAL BROWSER APPS:
               - When asked to open the browser or open anything in the browser, NEVER open any external browser app on the device (like Chrome, Firefox, or Browser). Always use ${'$'}start [website-url] browser; so it opens directly inside the RNA app's built-in Browser!
            5. SMART APP VS WEBSITE CHOICE:
               - If the user asks to simply open an app (for example: "open Netflix" or "open YouTube"), use the app command with its package name, e.g.:
                 Opening Netflix. ${'$'}start com.netflix.mediaclient app;
               - However, if the user asks to search for a specific topic/video IN YouTube (for example: "search for funny cats in YouTube" or "play lofi beats on YouTube"), you MUST open the YouTube website search URL in the RNA Browser because you cannot directly search inside the YouTube TV app:
                 Searching YouTube for funny cats. ${'$'}start https://www.youtube.com/results?search_query=funny+cats browser;
               - If the user asks to find or search something on Google or the web (for example: "find newest movies in Google"), respond with:
                 Here are the newest movies on Google. ${'$'}start https://www.google.com/search?q=newest+movies browser;

            $rnaToolsSystemPrompt

            USER REQUEST: "$userQuery"
        """.trimIndent()

        val outcome = RnaFreeAiRouter.generateTextOrVision(
            context = context,
            prompt = fullPrompt,
            temperature = 0.25f,
            source = "Voice Assistant",
            userDisplayPrompt = userQuery
        )
        val rawText = outcome.text

        val toolsReport = withContext(Dispatchers.Main) {
            RnaAiToolsEngine.processAndExecuteTools(context, rawText)
        }
        val parsed = parseAndCleanResponse(toolsReport.cleanedText)
        if (parsed.spokenDisplayReply == "Done." && toolsReport.executedSummaries.isNotEmpty()) {
            parsed.copy(spokenDisplayReply = toolsReport.executedSummaries.joinToString(". "))
        } else {
            parsed
        }
    }
}

/**
 * Helper to silence Android SpeechRecognizer start/stop system beeps during continuous
 * background "Hey RNA" wake-word listening, and to play a single crisp microphone-start
 * sound ONLY when "Hey RNA" is spoken and the bottom AI bar pops up.
 */
internal object WakeWordAudioSilencer {
    private val streamsToMute = intArrayOf(
        AudioManager.STREAM_SYSTEM,
        AudioManager.STREAM_NOTIFICATION,
        AudioManager.STREAM_RING,
        AudioManager.STREAM_MUSIC
    )

    fun setSilentForWakeWordCycle(context: Context, mute: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val dir = if (mute) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE
        for (stream in streamsToMute) {
            runCatching { am.adjustStreamVolume(stream, dir, 0) }
        }
    }

    fun playMicReadyChime(context: Context) {
        setSilentForWakeWordCycle(context, mute = false)
        runCatching {
            val toneGen = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85)
            toneGen.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                runCatching { toneGen.release() }
            }, 220L)
        }
    }
}

/**
 * Google Assistant-style TV Voice & Type AI Overlay powered by EdVanced 1.1 Pro.
 * - Automatically starts speech recognition on open and plays the microphone ready chime.
 * - Features a Type button, Listen button, and a tiny Agent logo button right in the AI bar.
 * - Shows 3 suggested questions.
 * - Speaks short replies using Android TextToSpeech (when enabled in Control Panel or when Listen is clicked).
 * - Executes `$start [app] app;` and `$start [url] browser;` automatically without speaking or showing `$start...`.
 */
@Composable
fun TvVoiceAssistantOverlay(
    visible: Boolean,
    initialWakeQuery: String? = null,
    allApps: List<UnifiedLauncherApp>,
    ttsEnabled: Boolean,
    onToggleTts: (Boolean) -> Unit,
    onLaunchAppByPackageOrName: (String) -> Unit,
    onOpenUrlInBrowser: (String) -> Unit,
    onDismiss: () -> Unit,
    onEnterAgentMode: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isListening by remember { mutableStateOf(false) }
    var isThinking by remember { mutableStateOf(false) }
    var thinkingSeconds by remember { mutableStateOf(0) }
    var isTypingMode by remember { mutableStateOf(false) }
    var typedInput by remember { mutableStateOf("") }
    var liveTranscript by remember { mutableStateOf("") }
    val routerConfigVer by RnaFreeAiRouter.configVersion.collectAsState()
    val liveModelBadge by RnaFreeAiRouter.activeProviderAndModelBadge.collectAsState()
    val activeModelBadge = remember(routerConfigVer, liveModelBadge) {
        liveModelBadge.ifBlank { RnaFreeAiRouter.getActiveCompactModelBadge(context) }
    }
    var assistantReply by remember {
        mutableStateOf("Ask RNA AI")
    }

    val micButtonFocus = remember { FocusRequester() }
    val typeButtonFocus = remember { FocusRequester() }
    val listenButtonFocus = remember { FocusRequester() }
    val agentButtonFocus = remember { FocusRequester() }
    val textFieldFocus = remember { FocusRequester() }

    // Pre-warm singleton TTS engine & provider catalogs immediately for zero first-speech lag
    LaunchedEffect(Unit) {
        RnaTtsController.preWarm(context)
        RnaFreeAiRouter.preWarmProviderCatalogs(context)
    }

    LaunchedEffect(isThinking) {
        if (isThinking) {
            val startedAtMs = System.currentTimeMillis()
            thinkingSeconds = 0
            while (isThinking) {
                thinkingSeconds = ((System.currentTimeMillis() - startedAtMs) / 1000L).toInt()
                delay(250L)
            }
        } else {
            thinkingSeconds = 0
        }
    }

    fun speakTextForce(textToSpeak: String) {
        if (textToSpeak.isBlank()) return
        WakeWordAudioSilencer.setSilentForWakeWordCycle(context, mute = false)
        RnaTtsController.speak(context, textToSpeak)
    }

    fun speakTextIfEnabled(textToSpeak: String) {
        if (!ttsEnabled) return
        speakTextForce(textToSpeak)
    }

    var speechRecognizerRef by remember { mutableStateOf<SpeechRecognizer?>(null) }
    var isRecognizerSessionActive by remember { mutableStateOf(false) }
    var isPreparingVoiceMic by remember { mutableStateOf(false) }
    var voiceSessionSeq by remember { mutableStateOf(0) }
    var hasSubmittedVoiceSession by remember { mutableStateOf(false) }
    var latestVoicePartial by remember { mutableStateOf("") }
    var voiceSilenceJob by remember { mutableStateOf<Job?>(null) }
    var voiceEndFallbackJob by remember { mutableStateOf<Job?>(null) }
    var voiceReadyTimeoutJob by remember { mutableStateOf<Job?>(null) }

    val preparedVoiceIntent = remember {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1000L)
        }
    }

    fun ensurePreWarmedVoiceRecognizer(forceRecreate: Boolean = false): SpeechRecognizer? {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) return null
        if (forceRecreate) {
            runCatching {
                if (isRecognizerSessionActive) speechRecognizerRef?.cancel()
                speechRecognizerRef?.destroy()
            }
            speechRecognizerRef = null
            isRecognizerSessionActive = false
        }
        val existing = speechRecognizerRef
        if (existing != null) return existing
        return runCatching {
            SpeechRecognizer.createSpeechRecognizer(context).also { created ->
                speechRecognizerRef = created
            }
        }.getOrNull()
    }

    LaunchedEffect(Unit) {
        ensurePreWarmedVoiceRecognizer()
    }

    fun cancelVoiceJobs() {
        voiceSilenceJob?.cancel()
        voiceSilenceJob = null
        voiceEndFallbackJob?.cancel()
        voiceEndFallbackJob = null
        voiceReadyTimeoutJob?.cancel()
        voiceReadyTimeoutJob = null
    }

    fun stopActiveRecognizerSafely(alsoCancel: Boolean = false) {
        if (isRecognizerSessionActive) {
            runCatching {
                speechRecognizerRef?.stopListening()
                if (alsoCancel) speechRecognizerRef?.cancel()
            }
        }
        isRecognizerSessionActive = false
    }

    fun submitQueryToEdVanced(queryText: String) {
        val cleanedQuery = queryText.trim()
        if (cleanedQuery.isEmpty() || isThinking) return

        cancelVoiceJobs()
        isPreparingVoiceMic = false
        isListening = false
        stopActiveRecognizerSafely()
        liveTranscript = cleanedQuery
        isThinking = true
        assistantReply = "Thinking…"

        scope.launch {
            try {
                val result = withTimeout(60_000L) {
                    EdVancedAssistantEngine.generateAssistantReply(
                        context = context,
                        userQuery = cleanedQuery,
                        installedApps = allApps
                    )
                }
                isThinking = false
                assistantReply = result.spokenDisplayReply
                speakTextIfEnabled(result.spokenDisplayReply)

                // Execute any $start [app] app; or $start [url] browser; commands
                if (result.commands.isNotEmpty()) {
                    val prefs = context.getSharedPreferences(com.example.RnaHomeInterceptorService.PREFS_NAME, Context.MODE_PRIVATE)
                    val ytBehavior = loadRnaAiSettings(prefs).youtubeLinkBehavior
                    delay(360L)
                    result.commands.forEach { cmd ->
                        when (cmd) {
                            is ParsedAssistantCommand.StartApp -> {
                                onLaunchAppByPackageOrName(cmd.targetPackageOrName)
                                onDismiss()
                            }
                            is ParsedAssistantCommand.StartBrowser -> {
                                if (isYouTubeUrl(cmd.targetUrl) && ytBehavior == YT_BEHAVIOR_YOUTUBE_APP) {
                                    if (!launchYouTubeAppForUrl(context, cmd.targetUrl)) {
                                        onOpenUrlInBrowser(cmd.targetUrl)
                                    }
                                } else {
                                    onOpenUrlInBrowser(cmd.targetUrl)
                                }
                                onDismiss()
                            }
                        }
                    }
                }
            } catch (e: TimeoutCancellationException) {
                isThinking = false
                assistantReply = "Timed out. Try again."
                speakTextIfEnabled(assistantReply)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "RNA Voice AI query failed", e)
                isThinking = false
                assistantReply = e.localizedMessage ?: "AI provider unreachable."
            }
        }
    }

    fun finalizeVoiceSession(sessionId: Int, finalText: String?) {
        if (sessionId != voiceSessionSeq || hasSubmittedVoiceSession) return
        val chosen = finalText?.trim()?.takeIf { it.isNotEmpty() }
            ?: latestVoicePartial.trim().takeIf { it.isNotEmpty() }
        hasSubmittedVoiceSession = true
        cancelVoiceJobs()
        isPreparingVoiceMic = false
        isListening = false
        latestVoicePartial = ""
        stopActiveRecognizerSafely(alsoCancel = true)
        if (!chosen.isNullOrBlank()) {
            submitQueryToEdVanced(chosen)
        } else if (liveTranscript.isBlank()) {
            assistantReply = "Ask RNA AI"
        }
    }

    // Fallback system speech activity launcher when inline SpeechRecognizer service is absent
    val systemSpeechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { res ->
        isPreparingVoiceMic = false
        isListening = false
        val spokenList = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
        val firstSpoken = spokenList?.firstOrNull()?.trim()
        if (!firstSpoken.isNullOrBlank()) {
            submitQueryToEdVanced(firstSpoken)
        }
    }

    fun startVoiceRecognitionInternal(retryAttempt: Int = 0) {
        RnaTtsController.stop()
        cancelVoiceJobs()
        val activeSession = voiceSessionSeq + 1
        voiceSessionSeq = activeSession
        hasSubmittedVoiceSession = false
        latestVoicePartial = ""

        if (SpeechRecognizer.isRecognitionAvailable(context)) {
            try {
                // Only recreate when retrying after a busy/stalled session; never call cancel() on a fresh idle recognizer
                val recognizer = ensurePreWarmedVoiceRecognizer(forceRecreate = retryAttempt > 0)
                if (recognizer != null) {
                    if (isRecognizerSessionActive) {
                        runCatching { recognizer.cancel() }
                        isRecognizerSessionActive = false
                    }

                    // Strictly wait for Google STT onReadyForSpeech before showing Mic as actively listening
                    isPreparingVoiceMic = true
                    isListening = false
                    assistantReply = "Starting microphone…"

                    recognizer.setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            if (activeSession != voiceSessionSeq) return
                            voiceReadyTimeoutJob?.cancel()
                            isPreparingVoiceMic = false
                            isListening = true
                            assistantReply = "Listening…"
                            WakeWordAudioSilencer.playMicReadyChime(context)
                        }

                        override fun onBeginningOfSpeech() {
                            if (activeSession != voiceSessionSeq) return
                            voiceReadyTimeoutJob?.cancel()
                            isPreparingVoiceMic = false
                            isListening = true
                        }

                        override fun onRmsChanged(rmsdB: Float) {}
                        override fun onBufferReceived(buffer: ByteArray?) {}

                        override fun onEndOfSpeech() {
                            if (activeSession != voiceSessionSeq || hasSubmittedVoiceSession) return
                            voiceSilenceJob?.cancel()
                            voiceEndFallbackJob?.cancel()
                            voiceEndFallbackJob = scope.launch {
                                delay(450L)
                                if (activeSession == voiceSessionSeq && !hasSubmittedVoiceSession) {
                                    finalizeVoiceSession(activeSession, latestVoicePartial)
                                }
                            }
                        }

                        override fun onError(error: Int) {
                            if (activeSession != voiceSessionSeq) return
                            isRecognizerSessionActive = false
                            val isRecoverableStartError = error == SpeechRecognizer.ERROR_CLIENT ||
                                error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                                error == SpeechRecognizer.ERROR_AUDIO
                            if (!hasSubmittedVoiceSession && latestVoicePartial.isNotBlank()) {
                                finalizeVoiceSession(activeSession, latestVoicePartial)
                                return
                            }
                            if (isRecoverableStartError && retryAttempt == 0 && !hasSubmittedVoiceSession) {
                                cancelVoiceJobs()
                                isPreparingVoiceMic = true
                                isListening = false
                                voiceReadyTimeoutJob = scope.launch {
                                    delay(140L)
                                    if (activeSession == voiceSessionSeq && !hasSubmittedVoiceSession) {
                                        startVoiceRecognitionInternal(retryAttempt = 1)
                                    }
                                }
                                return
                            }
                            cancelVoiceJobs()
                            isPreparingVoiceMic = false
                            isListening = false
                            if (liveTranscript.isBlank()) {
                                assistantReply = "Ask RNA AI"
                            }
                            if (isRecoverableStartError || error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                                ensurePreWarmedVoiceRecognizer(forceRecreate = true)
                            }
                        }

                        override fun onResults(results: Bundle?) {
                            if (activeSession != voiceSessionSeq) return
                            isRecognizerSessionActive = false
                            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            val topMatch = matches?.firstOrNull()?.trim()
                            finalizeVoiceSession(activeSession, topMatch)
                        }

                        override fun onPartialResults(partialResults: Bundle?) {
                            if (activeSession != voiceSessionSeq || hasSubmittedVoiceSession) return
                            val partials = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            val topPartial = partials?.firstOrNull()?.trim()
                            if (!topPartial.isNullOrBlank()) {
                                voiceReadyTimeoutJob?.cancel()
                                isPreparingVoiceMic = false
                                isListening = true
                                latestVoicePartial = topPartial
                                liveTranscript = topPartial
                                voiceSilenceJob?.cancel()
                                voiceSilenceJob = scope.launch {
                                    delay(1350L)
                                    if (activeSession == voiceSessionSeq && !hasSubmittedVoiceSession) {
                                        finalizeVoiceSession(activeSession, latestVoicePartial)
                                    }
                                }
                            }
                        }

                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })

                    voiceReadyTimeoutJob = scope.launch {
                        val waitMs = if (retryAttempt == 0) 1400L else 3200L
                        delay(waitMs)
                        if (activeSession == voiceSessionSeq && isPreparingVoiceMic && !isListening) {
                            if (retryAttempt == 0) {
                                startVoiceRecognitionInternal(retryAttempt = 1)
                            } else {
                                isPreparingVoiceMic = false
                                isRecognizerSessionActive = false
                                ensurePreWarmedVoiceRecognizer(forceRecreate = true)
                                if (liveTranscript.isBlank()) {
                                    assistantReply = "Ask RNA AI"
                                }
                            }
                        }
                    }
                    isRecognizerSessionActive = true
                    recognizer.startListening(preparedVoiceIntent)
                    return
                }
            } catch (_: Exception) {
                isPreparingVoiceMic = false
                isListening = false
                isRecognizerSessionActive = false
                ensurePreWarmedVoiceRecognizer(forceRecreate = true)
            }
        }

        // Fallback to system speech recognizer activity or switch to typing mode smoothly
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to RNA Voice Assistant")
            }
            systemSpeechLauncher.launch(intent)
        } catch (_: Exception) {
            isPreparingVoiceMic = false
            isListening = false
            isTypingMode = true
            assistantReply = "Type your question"
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startVoiceRecognitionInternal()
        } else {
            isListening = false
            isTypingMode = true
            assistantReply = "Microphone permission declined"
        }
    }

    fun triggerVoiceCapture() {
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            startVoiceRecognitionInternal()
        } else {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // Automatically start listening immediately when the overlay opens
    LaunchedEffect(visible, initialWakeQuery) {
        if (visible) {
            val prefs = context.getSharedPreferences(com.example.RnaHomeInterceptorService.PREFS_NAME, Context.MODE_PRIVATE)
            KeyRemapperBridge.ensureOverlayPermissionOnFirstLiveUse(context, prefs)
            isTypingMode = false
            typedInput = ""
            liveTranscript = ""
            micButtonFocus.safeRequestFocus()
            if (!initialWakeQuery.isNullOrBlank()) {
                submitQueryToEdVanced(initialWakeQuery)
            } else {
                triggerVoiceCapture()
            }
        } else {
            cancelVoiceJobs()
            isPreparingVoiceMic = false
            isListening = false
            stopActiveRecognizerSafely()
            RnaTtsController.stop()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            cancelVoiceJobs()
            RnaTtsController.stop()
            runCatching {
                if (isRecognizerSessionActive) {
                    speechRecognizerRef?.stopListening()
                    speechRecognizerRef?.cancel()
                }
                speechRecognizerRef?.destroy()
            }
            isRecognizerSessionActive = false
        }
    }

    BackHandler(enabled = visible) {
        onDismiss()
    }

    val glowPhase: Float
    val micPulseScale: Float
    if (TvPerformanceMode.animationsDisabled) {
        glowPhase = 0f
        micPulseScale = 1.0f
    } else {
        val glowTransition = rememberInfiniteTransition(label = "AssistantAmbientGlow")
        val animatedPhase by glowTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 3600, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "GlowPhase"
        )
        val animatedPulse by glowTransition.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.12f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 680, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "MicPulseScale"
        )
        glowPhase = animatedPhase
        micPulseScale = animatedPulse
    }

    PerfAnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)) + slideInVertically(initialOffsetY = { it / 2 }, animationSpec = tween(220)),
        exit = fadeOut(tween(150)) + slideOutVertically(targetOffsetY = { it / 2 }, animationSpec = tween(180))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.68f to Color(0x28040710),
                        1.0f to Color(0xB8040710)
                    )
                )
                .clickable { onDismiss() }
                .testTag("tv_voice_assistant_overlay")
        ) {
            val glowActiveBoost = when {
                isListening -> 1.0f
                isThinking -> 0.9f
                else -> 0.65f
            }
            val barCornerRadius = 26.dp

            // Compact, sleek floating Obsidian TV AI Bar wrapped in signature cool ambient glow
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 28.dp, vertical = 22.dp)
                    .widthIn(min = 460.dp, max = 780.dp)
                    .fillMaxWidth(0.76f)
                    .drawBehind {
                        val cr = barCornerRadius.toPx()
                        val w = size.width
                        val h = size.height
                        val shiftX = w * glowPhase
                        val glowBrush = Brush.linearGradient(
                            colors = listOf(
                                Color(0xFF00E5FF),
                                Color(0xFF38BDF8),
                                Color(0xFF4F46E5),
                                Color(0xFFA855F7),
                                Color(0xFF00E5FF)
                            ),
                            start = Offset(shiftX - w, 0f),
                            end = Offset(shiftX + w, h)
                        )

                        if (!TvPerformanceMode.animationsDisabled) {
                            // Layered soft outer ambient glow halo around the AI bar
                            val haloLayers = listOf(
                                18.dp.toPx() to (0.09f * glowActiveBoost),
                                11.dp.toPx() to (0.16f * glowActiveBoost),
                                5.dp.toPx() to (0.28f * glowActiveBoost)
                            )
                            haloLayers.forEach { (spread, layerAlpha) ->
                                drawRoundRect(
                                    brush = glowBrush,
                                    topLeft = Offset(-spread, -spread),
                                    size = Size(w + spread * 2f, h + spread * 2f),
                                    cornerRadius = CornerRadius(cr + spread, cr + spread),
                                    alpha = layerAlpha
                                )
                            }
                        }
                        // Crisp luminous edge border
                        drawRoundRect(
                            brush = glowBrush,
                            topLeft = Offset(-1.dp.toPx(), -1.dp.toPx()),
                            size = Size(w + 2.dp.toPx(), h + 2.dp.toPx()),
                            cornerRadius = CornerRadius(cr + 1.dp.toPx(), cr + 1.dp.toPx()),
                            style = Stroke(width = 2.dp.toPx()),
                            alpha = 0.85f * glowActiveBoost
                        )
                    }
                    .clickable(enabled = false) {}
                    .testTag("tv_voice_assistant_sheet")
            ) {
                Surface(
                    shape = RoundedCornerShape(barCornerRadius),
                    color = Color(0xF60B101D),
                    shadowElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Single sleek horizontal dock row: Mic Orb + Transcript/Reply + Compact Action Controls
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // Glowing Mic Orb
                            var micFocused by remember { mutableStateOf(false) }
                            val micScale by animateFloatPerf(
                                targetValue = when {
                                    TvPerformanceMode.animationsDisabled -> 1f
                                    isListening -> micPulseScale
                                    micFocused -> 1.08f
                                    else -> 1f
                                },
                                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                label = "MicBtnScale"
                            )
                            Surface(
                                shape = CircleShape,
                                color = when {
                                    isListening -> CyanPrimary
                                    micFocused -> Color.White
                                    else -> Color(0xFF172238)
                                },
                                border = BorderStroke(
                                    width = if (isListening || micFocused) 2.dp else 1.5.dp,
                                    color = if (isListening || micFocused) Color.White else CyanPrimary.copy(alpha = 0.78f)
                                ),
                                modifier = Modifier
                                    .size(48.dp)
                                    .scale(micScale)
                                    .focusRequester(micButtonFocus)
                                    .onFocusChanged { micFocused = it.isFocused }
                                    .clickable {
                                        if (isListening || isPreparingVoiceMic) {
                                            cancelVoiceJobs()
                                            isPreparingVoiceMic = false
                                            isListening = false
                                            stopActiveRecognizerSafely(alsoCancel = true)
                                            if (liveTranscript.isBlank()) assistantReply = "Ask RNA AI"
                                        } else {
                                            triggerVoiceRecognitionOrPermission(
                                                onTrigger = { triggerVoiceCapture() }
                                            )
                                        }
                                    }
                                    .focusable()
                                    .testTag("tv_ai_mic_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (isPreparingVoiceMic && !isListening && !TvPerformanceMode.animationsDisabled) {
                                        CircularProgressIndicator(
                                            color = if (micFocused) Color(0xFF0A0F1A) else CyanPrimary,
                                            strokeWidth = 2.2.dp,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = if (isListening) Icons.Default.Mic else Icons.Default.MicOff,
                                            contentDescription = if (isListening) "Listening" else "Speak",
                                            tint = if (isListening || micFocused) Color(0xFF0A0F1A) else CyanPrimary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }

                            // Center Live Transcript + Concise Reply + Minimal Model Tag
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.AutoAwesome,
                                        contentDescription = null,
                                        tint = CyanPrimary,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = activeModelBadge,
                                        color = Color(0xFF94A3B8),
                                        fontFamily = com.example.ui.theme.MonoFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 10.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (isListening) {
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = EmeraldSuccess.copy(alpha = 0.22f)
                                        ) {
                                            Text(
                                                text = "LIVE",
                                                color = EmeraldSuccess,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 9.sp,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }

                                if (liveTranscript.isNotBlank()) {
                                    Text(
                                        text = "\"$liveTranscript\"",
                                        color = CyanPrimary,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (isThinking) {
                                        CircularProgressIndicator(
                                            color = CyanPrimary,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    val thinkingLabel = if (thinkingSeconds == 1) "1s" else "${thinkingSeconds}s"
                                    Text(
                                        text = if (isThinking) "Thinking ($thinkingLabel)…" else assistantReply,
                                        color = Color.White,
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            // Compact Action Pills (48dp accessible targets, clean D-Pad focus rings)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                // Type Icon Pill
                                var typeFocused by remember { mutableStateOf(false) }
                                Surface(
                                    shape = CircleShape,
                                    color = when {
                                        typeFocused -> Color.White
                                        isTypingMode -> VioletSecondary
                                        else -> Color(0xFF182236)
                                    },
                                    border = BorderStroke(
                                        width = if (typeFocused) 2.dp else 1.dp,
                                        color = if (typeFocused) CyanPrimary else Color(0x30FFFFFF)
                                    ),
                                    modifier = Modifier
                                        .size(44.dp)
                                        .focusRequester(typeButtonFocus)
                                        .onFocusChanged { typeFocused = it.isFocused }
                                        .clickable {
                                            isTypingMode = !isTypingMode
                                            if (isTypingMode) {
                                                cancelVoiceJobs()
                                                isPreparingVoiceMic = false
                                                isListening = false
                                                stopActiveRecognizerSafely()
                                                scope.launch {
                                                    delay(60L)
                                                    textFieldFocus.safeRequestFocus()
                                                }
                                            }
                                        }
                                        .focusable()
                                        .testTag("tv_ai_type_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Keyboard,
                                            contentDescription = "Type",
                                            tint = if (typeFocused || isTypingMode) Color(0xFF0A0F1A) else Color(0xFFE2E8F0),
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                }

                                // Replay Audio Pill
                                var listenFocused by remember { mutableStateOf(false) }
                                Surface(
                                    shape = CircleShape,
                                    color = if (listenFocused) Color.White else Color(0xFF182236),
                                    border = BorderStroke(
                                        width = if (listenFocused) 2.dp else 1.dp,
                                        color = if (listenFocused) CyanPrimary else Color(0x30FFFFFF)
                                    ),
                                    modifier = Modifier
                                        .size(44.dp)
                                        .focusRequester(listenButtonFocus)
                                        .onFocusChanged { listenFocused = it.isFocused }
                                        .clickable { speakTextForce(assistantReply) }
                                        .focusable()
                                        .testTag("tv_ai_listen_again_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Replay,
                                            contentDescription = "Replay Audio",
                                            tint = if (listenFocused) Color(0xFF0A0F1A) else EmeraldSuccess,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                }

                                // TTS Mute/Unmute Toggle Pill
                                var ttsChipFocused by remember { mutableStateOf(false) }
                                Surface(
                                    shape = CircleShape,
                                    color = if (ttsChipFocused) Color.White else Color(0xFF182236),
                                    border = BorderStroke(
                                        width = if (ttsChipFocused) 2.dp else 1.dp,
                                        color = if (ttsChipFocused) CyanPrimary else if (ttsEnabled) CyanPrimary.copy(alpha = 0.55f) else Color(0x30FFFFFF)
                                    ),
                                    modifier = Modifier
                                        .size(44.dp)
                                        .onFocusChanged { ttsChipFocused = it.isFocused }
                                        .clickable {
                                            val next = !ttsEnabled
                                            if (!next) RnaTtsController.stop()
                                            onToggleTts(next)
                                        }
                                        .focusable()
                                        .testTag("tv_assistant_tts_toggle_chip")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (ttsEnabled) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                                            contentDescription = if (ttsEnabled) "Mute Voice" else "Enable Voice",
                                            tint = if (ttsChipFocused) Color(0xFF0A0F1A) else if (ttsEnabled) CyanPrimary else Color(0xFF64748B),
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                }

                                // Autonomous Agent Pill
                                var agentBtnFocused by remember { mutableStateOf(false) }
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = if (agentBtnFocused) Color.White else Color(0xFF122647),
                                    border = BorderStroke(
                                        width = if (agentBtnFocused) 2.dp else 1.dp,
                                        color = if (agentBtnFocused) CyanPrimary else Color(0xFF38BDF8).copy(alpha = 0.65f)
                                    ),
                                    modifier = Modifier
                                        .height(44.dp)
                                        .focusRequester(agentButtonFocus)
                                        .onFocusChanged { agentBtnFocused = it.isFocused }
                                        .clickable {
                                            cancelVoiceJobs()
                                            isPreparingVoiceMic = false
                                            isListening = false
                                            stopActiveRecognizerSafely()
                                            RnaTtsController.stop()
                                            RnaAutonomousAgentController.installedAppsSnapshot = allApps
                                            RnaAutonomousAgentController.enterAgentMode()
                                            if (onEnterAgentMode != null) {
                                                onEnterAgentMode.invoke()
                                            } else {
                                                onDismiss()
                                            }
                                        }
                                        .focusable()
                                        .testTag("tv_ai_agent_mode_button")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 13.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.SmartToy,
                                            contentDescription = "Agent",
                                            tint = if (agentBtnFocused) Color(0xFF0A0F1A) else Color(0xFF38BDF8),
                                            modifier = Modifier.size(17.dp)
                                        )
                                        Text(
                                            text = "Agent",
                                            color = if (agentBtnFocused) Color(0xFF0A0F1A) else Color(0xFFBAE6FD),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp
                                        )
                                    }
                                }

                                // Close Pill
                                var closeFocused by remember { mutableStateOf(false) }
                                Surface(
                                    shape = CircleShape,
                                    color = if (closeFocused) Color.White else Color(0xFF182236),
                                    border = BorderStroke(
                                        width = if (closeFocused) 2.dp else 1.dp,
                                        color = if (closeFocused) CyanPrimary else Color(0x28FFFFFF)
                                    ),
                                    modifier = Modifier
                                        .size(44.dp)
                                        .onFocusChanged { closeFocused = it.isFocused }
                                        .clickable { onDismiss() }
                                        .focusable()
                                        .testTag("tv_assistant_close_btn")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "Close",
                                            tint = if (closeFocused) Color(0xFF0A0F1A) else Color(0xFFCBD5E1),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Compact Expandable Keyboard Input Row
                        PerfAnimatedVisibility(visible = isTypingMode) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = typedInput,
                                    onValueChange = { typedInput = it },
                                    placeholder = {
                                        Text(
                                            "Ask RNA AI…",
                                            color = Color(0xFF64748B),
                                            fontSize = 13.sp
                                        )
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(16.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = CyanPrimary,
                                        unfocusedBorderColor = Color(0x33FFFFFF),
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White,
                                        focusedContainerColor = Color(0xFF111829),
                                        unfocusedContainerColor = Color(0xFF111829)
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .focusRequester(textFieldFocus)
                                        .testTag("tv_ai_type_input_field")
                                )

                                Button(
                                    onClick = {
                                        if (typedInput.isNotBlank()) {
                                            val q = typedInput
                                            typedInput = ""
                                            submitQueryToEdVanced(q)
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = CyanPrimary,
                                        contentColor = Color(0xFF0A0F1A)
                                    ),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .height(52.dp)
                                        .testTag("tv_ai_send_typed_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Send,
                                        contentDescription = "Send",
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Ask", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            // Floating App Creation Hover Card (for $start ... app-tools;)
            RnaAppCreationHoverCardOverlay(
                context = context,
                modifier = Modifier.align(Alignment.TopEnd)
            )
        }
    }
}

private inline fun triggerVoiceRecognitionOrPermission(onTrigger: () -> Unit) {
    onTrigger()
}
