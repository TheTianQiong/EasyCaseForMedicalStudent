using EasyCase.Core;
using Microsoft.UI.Xaml.Controls;
using Windows.Media.SpeechRecognition;

namespace EasyCase.Pages;

/// <summary>Voice input for text fields: Windows system dictation or recorded audio → OpenAI-compatible /audio/transcriptions.</summary>
public sealed partial class EditorPage
{
    private WaveRecorder? _voiceRecorder;
    private Button? _voiceOwner;
    private bool _voiceBusy;
    private string _voiceTempFile = "";

    /// <summary>Builds a "语音输入" chip; state is appended to the field via dictation-friendly punctuation.</summary>
    private Button BuildVoiceButton(Func<string?> getCurrent, Action<string> apply)
    {
        Button? button = null;
        button = Ui.ActionChip("语音输入", async (_, _) =>
        {
            if (button is not null) await ToggleVoiceAsync(button, getCurrent, apply);
        }, Ico.Mic);
        button.Margin = new Microsoft.UI.Xaml.Thickness(0, 2, 0, 0);
        return button;
    }

    private static void SetVoiceButtonText(Button button, string text)
    {
        if (button.Content is StackPanel panel && panel.Children.Count >= 2 && panel.Children[1] is TextBlock tb)
            tb.Text = text;
        else
            button.Content = text;
    }

    private async Task ToggleVoiceAsync(Button button, Func<string?> getCurrent, Action<string> apply)
    {
        if (_voiceBusy) return;
        var preset = Store.Settings.VoicePresetId;
        var systemMode = string.IsNullOrWhiteSpace(preset) || preset == "system";

        // Second click on the recording button: stop, transcribe, append.
        if (_voiceRecorder is { IsRecording: true })
        {
            if (_voiceOwner != button)
            {
                ShowToast("请先点击正在录音的「停止并识别」按钮", InfoBarSeverity.Informational);
                return;
            }
            await StopVoiceAndTranscribeAsync(button, getCurrent, apply);
            return;
        }

        if (systemMode)
        {
            _voiceBusy = true;
            SetVoiceButtonText(button, "听写中…");
            AppLog.Action("voice_system_speech_open");
            try
            {
                var text = await RecognizeWithSystemSpeechAsync();
                AppLog.Info("Voice", $"system speech chars={text.Length}");
                if (!string.IsNullOrWhiteSpace(text)) apply(Dictation.Append(getCurrent(), text));
            }
            catch (Exception e)
            {
                AppLog.Error("Voice", "system speech failed", e);
                await Ui.AlertAsync("语音识别失败", e.Message);
            }
            finally
            {
                _voiceBusy = false;
                SetVoiceButtonText(button, "语音输入");
            }
            return;
        }

        try
        {
            var dir = Path.Combine(Path.GetTempPath(), "easycase-voice");
            Directory.CreateDirectory(dir);
            _voiceTempFile = Path.Combine(dir, $"voice-{DateTime.Now:yyyyMMddHHmmssfff}.wav");
            _voiceRecorder = new WaveRecorder();
            _voiceRecorder.Start(_voiceTempFile);
            _voiceOwner = button;
            AppLog.Action("voice_record_start", $"preset={preset}");
            SetVoiceButtonText(button, "停止并识别");
        }
        catch (Exception e)
        {
            AppLog.Error("Voice", "record start failed", e);
            _voiceRecorder = null;
            _voiceOwner = null;
            await Ui.AlertAsync("无法开始录音", e.Message);
        }
    }

    private async Task StopVoiceAndTranscribeAsync(Button button, Func<string?> getCurrent, Action<string> apply)
    {
        var recorder = _voiceRecorder;
        _voiceRecorder = null;
        _voiceOwner = null;
        _voiceBusy = true;
        SetVoiceButtonText(button, "识别中…");
        try
        {
            var path = recorder is null ? null : await recorder.StopAsync();
            if (path is null || !File.Exists(path))
            {
                ShowToast("没有录到声音，请靠近麦克风后重试", InfoBarSeverity.Warning);
                return;
            }
            var bytes = await File.ReadAllBytesAsync(path);
            AppLog.Action("voice_record_stop", $"bytes={bytes.Length} preset={Store.Settings.VoicePresetId}");
            var started = Environment.TickCount64;
            string text;
            try
            {
                text = await VoiceClient.TranscribeAsync(Store.Settings.VoiceBaseUrl, Store.Settings.VoiceModel, Store.VoiceApiKey, bytes, "voice.wav", "audio/wav");
            }
            catch
            {
                Store.RecordAiUsage(AiUsage.ModeVoiceOnline, "", 0, 0, false, Environment.TickCount64 - started);
                throw;
            }
            var elapsed = Environment.TickCount64 - started;
            Store.RecordAiUsage(AiUsage.ModeVoiceOnline, "", 0, text.Length, true, elapsed);
            AppLog.Info("Voice", $"transcribe success chars={text.Length} costMs={elapsed}");
            if (string.IsNullOrWhiteSpace(text)) ShowToast("未识别到语音内容，请重试", InfoBarSeverity.Warning);
            else apply(Dictation.Append(getCurrent(), text));
        }
        catch (Exception e)
        {
            AppLog.Error("Voice", "transcribe failed", e);
            await Ui.AlertAsync("语音识别失败", e.Message);
        }
        finally
        {
            _voiceBusy = false;
            try { if (_voiceTempFile.Length > 0 && File.Exists(_voiceTempFile)) File.Delete(_voiceTempFile); } catch { }
            SetVoiceButtonText(button, "语音输入");
        }
    }

    private static async Task<string> RecognizeWithSystemSpeechAsync()
    {
        Windows.Globalization.Language? language = null;
        try
        {
            language = SpeechRecognizer.SupportedTopicLanguages.FirstOrDefault(l => l.LanguageTag.StartsWith("zh", StringComparison.OrdinalIgnoreCase));
        }
        catch { }
        if (language is null)
            throw new InvalidOperationException("Windows 未安装中文语音识别语言包。请到「设置 → 时间和语言 → 语音」添加“中文(简体)”并安装语音识别组件，或到易病历「设置 → OCR 与语音输入」改用在线语音转写（如硅基流动 SenseVoice）。");
        var recognizer = new SpeechRecognizer(language);
        try
        {
            var result = await recognizer.RecognizeAsync();
            if (result.Status == SpeechRecognitionResultStatus.Success && !string.IsNullOrWhiteSpace(result.Text))
                return result.Text.Trim();
            throw new InvalidOperationException(result.Status switch
            {
                SpeechRecognitionResultStatus.MicrophoneUnavailable => "未检测到可用的麦克风，请检查麦克风连接与系统隐私设置。",
                SpeechRecognitionResultStatus.TopicLanguageNotSupported => "系统语音识别不支持中文，请改用在线语音转写。",
                SpeechRecognitionResultStatus.UserCanceled => "已取消语音识别。",
                _ => $"系统语音识别未成功（{result.Status}），请重试或改用在线语音转写。",
            });
        }
        finally
        {
            try { recognizer.Dispose(); } catch { }
        }
    }
}
