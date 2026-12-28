using EasyCase.Core;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Windows.Globalization;
using Windows.Graphics.Imaging;
using Windows.Media.Capture;
using Windows.Media.Ocr;
using Windows.Storage;
using Windows.Storage.Pickers;
using WinRT.Interop;

namespace EasyCase.Pages;

/// <summary>
/// Photo OCR workflow: camera / image file → Windows built-in OCR (Windows.Media.Ocr) → editable text
/// → AI organizes the text into structured record fields (mode "ocr") or appends it to 现病史 as a fallback.
/// </summary>
public sealed partial class EditorPage
{
    private async Task StartOcrFlowAsync()
    {
        if (!IsLoaded) return;
        StorageFile? file = null;
        var onlineConfigured = !string.IsNullOrWhiteSpace(Store.OcrApiKey) && !string.IsNullOrWhiteSpace(Store.Settings.OcrBaseUrl) && !string.IsNullOrWhiteSpace(Store.Settings.OcrModel);
        var ocrPresetName = OcrPresets.All.FirstOrDefault(p => p.Id == Store.Settings.OcrPresetId)?.Name ?? Store.Settings.OcrPresetId;
        var engineBox = new ComboBox { Width = 360, HorizontalAlignment = HorizontalAlignment.Left, CornerRadius = new CornerRadius(10) };
        engineBox.Items.Add(new ComboBoxItem { Content = "离线 OCR（印刷体，本机识别，不上传图片）", Tag = "offline" });
        engineBox.Items.Add(new ComboBoxItem { Content = "在线 AI OCR（手写 / 复杂版面）", Tag = "online" });
        engineBox.SelectedIndex = 0;
        var engineNote = Ui.Caption(onlineConfigured
            ? $"在线服务：{ocrPresetName} · {Store.Settings.OcrModel}。识别图片（压缩后）会发送给所选视觉 OCR 服务，请勿包含无关的患者身份信息。"
            : "尚未配置在线 OCR：请先在「设置 → OCR 与语音输入」选择服务商并填写 API Key；离线 OCR 仅适合印刷体。");
        engineBox.SelectionChanged += (_, _) =>
        {
            var online = (engineBox.SelectedItem as ComboBoxItem)?.Tag as string == "online";
            engineNote.Text = online
                ? (onlineConfigured
                    ? $"在线服务：{ocrPresetName} · {Store.Settings.OcrModel}。识别图片（压缩后）会发送给所选视觉 OCR 服务，请勿包含无关的患者身份信息。"
                    : "尚未配置在线 OCR：请先在「设置 → OCR 与语音输入」选择服务商并填写 API Key；也可以先改用离线 OCR。")
                : "离线 OCR 使用 Windows 内置文字识别（需中文简体 OCR 语言包），图片不离开本机，适合印刷体。";
        };
        var dlgContent = new StackPanel { Spacing = 8, MaxWidth = 480 };
        dlgContent.Children.Add(new TextBlock
        {
            Text = "拍摄纸质病历、问诊笔记或检查单，或选择一张图片。先选择识别引擎，再选择图片来源；识别结果校对后可交给 AI 整理并补全到当前病历。",
            TextWrapping = TextWrapping.Wrap,
        });
        dlgContent.Children.Add(Ui.Label("识别引擎"));
        dlgContent.Children.Add(engineBox);
        dlgContent.Children.Add(engineNote);
        dlgContent.Children.Add(Ui.Caption("离线 OCR 仅适合印刷体；手写体、复杂版面建议选择在线 AI OCR（阿里云百炼 Qwen-VL-OCR、DeepSeek-OCR 等）。"));
        var choice = new ContentDialog
        {
            XamlRoot = RootGrid.XamlRoot,
            Title = "拍照识别文字",
            Content = dlgContent,
            PrimaryButtonText = "摄像头拍照",
            SecondaryButtonText = "选择图片文件",
            CloseButtonText = "取消",
            DefaultButton = ContentDialogButton.Primary,
        };
        var choiceResult = await choice.ShowAsync();
        if (choiceResult == ContentDialogResult.Primary) file = await CapturePhotoAsync();
        else if (choiceResult == ContentDialogResult.Secondary) file = await Ui.PickImageFileAsync();
        if (file is null) return;

        var engine = (engineBox.SelectedItem as ComboBoxItem)?.Tag as string ?? "offline";
        AppLog.Action("ocr_start", $"engine={engine} record={LogRedactor.ShortId(_record?.Id)}");
        string text;
        if (engine == "online")
        {
            try
            {
                text = await RecognizeOnlineAsync(file, log: true);
            }
            catch (Exception e)
            {
                var retryOffline = await Ui.ConfirmAsync("在线 OCR 失败", e.Message + "\n\n是否改用本机离线 OCR 重试？", "离线重试");
                if (!retryOffline) return;
                try
                {
                    text = await RecognizeTextAsync(file);
                }
                catch (Exception e2)
                {
                    await Ui.AlertAsync("离线 OCR 失败", e2.Message + "\n\n" + OcrEngineHelpText());
                    return;
                }
            }
        }
        else
        {
            try
            {
                text = await RecognizeTextAsync(file);
            }
            catch (Exception e)
            {
                await Ui.AlertAsync("文字识别失败", e.Message + "\n\n" + OcrEngineHelpText());
                return;
            }
        }
        if (string.IsNullOrWhiteSpace(text))
        {
            AppLog.Warn("OCR", $"empty result engine={engine}");
            await Ui.AlertAsync("未识别到文字", "请确保照片清晰、文字尽量水平、光线充足、纸面没有严重反光或遮挡，然后重试。");
            return;
        }
        AppLog.Info("OCR", $"finish engine={engine} chars={text.Length}");
        await ShowOcrResultDialogAsync(text);
    }

    /// <summary>Online handwriting OCR (Qwen-VL-OCR / DeepSeek-OCR / custom OpenAI-compatible vision endpoint).</summary>
    private async Task<string> RecognizeOnlineAsync(StorageFile file, bool log)
    {
        byte[] original;
        using (var stream = await file.OpenStreamForReadAsync())
        using (var ms = new MemoryStream())
        {
            await stream.CopyToAsync(ms);
            original = ms.ToArray();
        }
        byte[] jpeg;
        var started = Environment.TickCount64;
        try { jpeg = OnlineOcrClient.PrepareJpeg(original); }
        catch (Exception e)
        {
            AppLog.Warn("OCR", "online prepare jpeg fallback to original", e);
            jpeg = original;
        }
        try
        {
            var text = await OnlineOcrClient.RecognizeAsync(Store.Settings.OcrBaseUrl, Store.Settings.OcrModel, Store.OcrApiKey, jpeg);
            var elapsed = Environment.TickCount64 - started;
            Store.RecordAiUsage(AiUsage.ModeOcrOnline, "", 0, text.Length, true, elapsed);
            AppLog.Info("OCR", $"online success originalBytes={original.Length} jpegBytes={jpeg.Length} chars={text.Length} costMs={elapsed}");
            return text;
        }
        catch (Exception e)
        {
            Store.RecordAiUsage(AiUsage.ModeOcrOnline, "", 0, 0, false, Environment.TickCount64 - started);
            AppLog.Error("OCR", $"online failed jpegBytes={jpeg.Length} costMs={Environment.TickCount64 - started}", e);
            throw;
        }
    }

    private async Task<StorageFile?> CapturePhotoAsync()
    {
        try
        {
            var capture = new CameraCaptureUI();
            capture.PhotoSettings.Format = CameraCaptureUIPhotoFormat.Jpeg;
            capture.PhotoSettings.MaxResolution = CameraCaptureUIMaxPhotoResolution.HighestAvailable;
            InitializeWithWindow.Initialize(capture, WindowNative.GetWindowHandle(App.MainWindow));
            var file = await capture.CaptureFileAsync(CameraCaptureUIMode.Photo);
            if (file is null)
            {
                // Some desktop environments cannot host CameraCaptureUI; fall back to a photo file picker.
                return await Ui.PickImageFileAsync();
            }
            return file;
        }
        catch (Exception e)
        {
            App.Log("ocr.log", $"[{DateTime.Now:O}] camera: {e.Message}\n");
            ShowToast("无法调用摄像头：" + e.Message + "。已改为选择图片文件。", InfoBarSeverity.Warning);
            return await Ui.PickImageFileAsync();
        }
    }

    private static string OcrEngineHelpText() =>
        "若提示缺少 OCR 语言，请到 Windows「设置 → 时间和语言 → 语言和区域」为“中文(简体，中国)”安装“可选功能 → 光学字符识别”，或直接改用 AI 整理（需先在设置中配置支持文本的模型）。";

    private static OcrEngine CreateOcrEngine()
    {
        foreach (var tag in new[] { "zh-Hans-CN", "zh-Hans", "zh-CN" })
        {
            try
            {
                var lang = new Language(tag);
                if (OcrEngine.IsLanguageSupported(lang))
                {
                    var engine = OcrEngine.TryCreateFromLanguage(lang);
                    if (engine is not null) return engine;
                }
            }
            catch { }
        }
        return OcrEngine.TryCreateFromUserProfileLanguages()
               ?? throw new InvalidOperationException("本机未安装可用的 OCR 语言包（建议安装中文简体 OCR）。");
    }

    private static async Task<string> RecognizeTextAsync(StorageFile file)
    {
        using var stream = await file.OpenAsync(FileAccessMode.Read);
        var decoder = await BitmapDecoder.CreateAsync(stream);
        var scale = Math.Min(1.0, 3000.0 / Math.Max(1, decoder.PixelWidth));
        var transform = new BitmapTransform
        {
            ScaledWidth = (uint)Math.Max(1, Math.Round(decoder.PixelWidth * scale)),
            ScaledHeight = (uint)Math.Max(1, Math.Round(decoder.PixelHeight * scale)),
            InterpolationMode = BitmapInterpolationMode.Fant,
        };
        using var bitmap = await decoder.GetSoftwareBitmapAsync(
            BitmapPixelFormat.Bgra8, BitmapAlphaMode.Premultiplied, transform,
            ExifOrientationMode.RespectExifOrientation, ColorManagementMode.DoNotColorManage);
        var engine = CreateOcrEngine();
        var result = await engine.RecognizeAsync(bitmap);
        var raw = string.Join("\n", result.Lines.Select(l => l.Text.Trim()).Where(t => t.Length > 0));
        return CleanOcrText(raw);
    }

    /// <summary>Windows OCR inserts a space between every Chinese character; remove those while keeping Latin word spacing.</summary>
    private static string CleanOcrText(string text)
    {
        var lines = text.Replace("\r\n", "\n").Split('\n');
        for (var i = 0; i < lines.Length; i++)
        {
            var line = lines[i];
            line = System.Text.RegularExpressions.Regex.Replace(line, @"(?<=[一-鿿])\s+(?=[一-鿿])", "");
            line = System.Text.RegularExpressions.Regex.Replace(line, @"(?<=[一-鿿])\s+(?=[0-9A-Za-z])", "");
            line = System.Text.RegularExpressions.Regex.Replace(line, @"(?<=[0-9A-Za-z%])\s+(?=[一-鿿])", "");
            line = System.Text.RegularExpressions.Regex.Replace(line, @"(?<=[一-鿿0-9A-Za-z℃%])\s+(?=[，。；：、？！．,.;:?!])", "");
            line = System.Text.RegularExpressions.Regex.Replace(line, @"(?<=[，。；：、？！．,.;:?!])\s+(?=[一-鿿0-9A-Za-z])", "");
            line = line.Replace('．', '.').Replace('，', '，').Replace('：', '：').Trim();
            lines[i] = line;
        }
        return string.Join("\n", lines.Where(l => l.Length > 0));
    }

    private async Task ShowOcrResultDialogAsync(string recognizedText)
    {
        var textBox = new TextBox
        {
            Text = recognizedText,
            AcceptsReturn = true,
            TextWrapping = TextWrapping.Wrap,
            Height = 270,
            CornerRadius = new CornerRadius(10),
            FontSize = 13.5,
            PlaceholderText = "识别结果将显示在这里，可直接修改错别字后再交给 AI。",
        };
        var stack = new StackPanel { Spacing = 8, MinWidth = 560 };
        stack.Children.Add(Ui.Caption("请先快速校对识别结果（可修正错字、补充遗漏）。识别文字不会自动写入病历，只有点击下方按钮后才会应用。"));
        stack.Children.Add(textBox);
        stack.Children.Add(Ui.Caption("「AI 整理并完善病历」会把校对后的文字按当前科室模板映射到主诉、现病史、既往史、查体等字段，并给出可逐项核对应用的修改建议。"));
        var dialog = new ContentDialog
        {
            XamlRoot = RootGrid.XamlRoot,
            Title = "识别到的文字",
            Content = stack,
            PrimaryButtonText = "AI 整理并完善病历",
            SecondaryButtonText = "填入现病史",
            CloseButtonText = "取消",
            DefaultButton = ContentDialogButton.Primary,
        };
        var result = await dialog.ShowAsync();
        var finalText = textBox.Text.Trim();
        if (finalText.Length == 0) return;
        if (result == ContentDialogResult.Primary)
        {
            _aiVisible = true;
            ApplyAiVisibility();
            _aiTab = 0;
            _aiShowLocal = false;
            _ = RunAiAsync(AiPrompts.ModeOcr, finalText);
        }
        else if (result == ContentDialogResult.Secondary)
        {
            AppendOcrToHpi(finalText);
        }
    }

    private void AppendOcrToHpi(string text)
    {
        if (_record is null) return;
        var existing = RecordEngine.ValueOf(_record.Values, "hpi.story").Trim();
        var block = "【拍照识别文字 · 待整理】\n" + text.Trim();
        var next = existing.Length == 0 ? block : existing + "\n\n" + block;
        ApplyExternalValue("hpi.story", next);
        ShowToast("识别文字已填入现病史，请整理为规范病历；也可用「AI 审核 / 润色」继续完善");
    }
}
