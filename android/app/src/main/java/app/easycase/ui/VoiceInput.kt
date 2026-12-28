package app.easycase.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.easycase.core.AppLog
import app.easycase.core.VoiceRecorder
import kotlinx.coroutines.launch
import java.io.File

/**
 * Reusable voice-input chip for any text field.
 * - `system` mode: launches the device's speech recognition UI (no API key needed).
 * - online modes (SiliconFlow SenseVoice / custom OpenAI-compatible /audio/transcriptions):
 *   records an AAC/M4A clip, toggles to "stop", uploads it and returns the transcript.
 */
@Composable
fun VoiceInputChip(
    vm: AppViewModel,
    onText: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: String = "语音输入",
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val systemMode = state.voiceSettings.presetId.ifBlank { "system" } == "system"
    var recording by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var outputFile by remember { mutableStateOf<File?>(null) }

    fun startRecording() {
        AppLog.action("voice_record_start")
        try {
            val dir = File(context.cacheDir, "voice").apply { mkdirs() }
            val file = File(dir, "voice_${System.currentTimeMillis()}.m4a")
            recorder = VoiceRecorder.start(file)
            outputFile = file
            recording = true
        } catch (e: Exception) {
            AppLog.error("Voice", "record start failed", e)
            recording = false
            recorder = null
            vm.showMessage("无法开始录音：${e.message ?: "请检查麦克风是否被占用或权限是否开启"}")
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecording() else vm.showMessage("需要麦克风权限才能使用语音输入")
    }

    fun stopAndTranscribe() {
        val file = outputFile
        val rec = recorder
        recorder = null
        outputFile = null
        recording = false
        val saved = if (file != null) VoiceRecorder.stop(rec, file) else null
        if (saved == null) {
            vm.showMessage("没有录到声音，请靠近麦克风后重试")
            return
        }
        busy = true
        AppLog.action("voice_record_stop", "bytes=${saved.length()}")
        scope.launch {
            runCatching { vm.transcribeVoice(saved) }
                .onSuccess { text ->
                    AppLog.info("Voice", "apply transcript chars=${text.length}")
                    if (text.isBlank()) vm.showMessage("未识别到语音内容，请重试")
                    else onText(text)
                }
                .onFailure { vm.showMessage(it.message ?: "语音识别失败，请稍后重试") }
            runCatching { saved.delete() }
            busy = false
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        AppLog.info("Voice", "system speech result code=${result.resultCode}")
        if (result.resultCode == Activity.RESULT_OK) {
            val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            AppLog.info("Voice", "system speech chars=${text.length}")
            if (text.isNotBlank()) onText(text) else vm.showMessage("未识别到语音内容，请重试")
        } else if (result.resultCode == RecognizerIntent.RESULT_AUDIO_ERROR || result.resultCode == RecognizerIntent.RESULT_NETWORK_ERROR || result.resultCode == RecognizerIntent.RESULT_SERVER_ERROR) {
            vm.showMessage("系统语音识别失败，可在「设置 → OCR 与语音输入」改用在线语音转写")
        }
    }

    fun launchSystemSpeech() {
        AppLog.action("voice_system_speech_open")
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "请说话，识别结果将填入当前字段")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        try {
            speechLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            vm.showMessage("当前设备没有可用的系统语音识别服务，请在「设置 → OCR 与语音输入」配置在线语音转写")
        } catch (e: Exception) {
            vm.showMessage("无法启动系统语音识别：${e.message ?: "未知错误"}")
        }
    }

    val active = enabled && !busy
    val text = when {
        busy -> "识别中…"
        recording -> "停止并识别"
        else -> label
    }
    Surface(
        onClick = {
            if (busy) return@Surface
            if (systemMode) {
                launchSystemSpeech()
            } else if (recording) {
                stopAndTranscribe()
            } else {
                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                if (granted) startRecording() else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        },
        enabled = active,
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = if (recording) CriticalContainer() else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
        contentColor = if (recording) CriticalColor() else MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (busy) {
                CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 1.8.dp, color = MaterialTheme.colorScheme.onSecondaryContainer)
            } else {
                Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(14.dp))
            }
            Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}
