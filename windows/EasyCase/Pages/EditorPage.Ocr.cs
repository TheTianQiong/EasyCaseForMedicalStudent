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
        var choice = new ContentDialog
        {
            XamlRoot = RootGrid.XamlRoot,
            Title = "拍照识别文字",
            Content = new TextBlock
            {
                Text = "使用电脑摄像头拍摄病历纸张/问诊笔记，或选择一张照片（例如手机拍好后传入电脑）。识别在本机离线完成，随后可交给 AI 整理并补全到当前病历。",
                TextWrapping = TextWrapping.Wrap, MaxWidth = 480,
            },
            PrimaryButtonText = "摄像头拍照",
            SecondaryButtonText = "选择图片文件",
            CloseButtonText = "取消",
            DefaultButton = ContentDialogButton.Primary,
        };
        var choiceResult = await choice.ShowAsync();
        if (choiceResult == ContentDialogResult.Primary) file = await CapturePhotoAsync();
        else if (choiceResult == ContentDialogResult.Secondary) file = await Ui.PickImageFileAsync();
        if (file is null) return;

        string text;
        try
        {
            text = await RecognizeTextAsync(file);
        }
        catch (Exception e)
        {
            await Ui.AlertAsync("文字识别失败", e.Message + "\n\n" + OcrEngineHelpText());
            return;
        }
        if (string.IsNullOrWhiteSpace(text))
        {
            await Ui.AlertAsync("未识别到文字", "请确保照片清晰、文字尽量水平、光线充足、纸面没有严重反光或遮挡，然后重试。");
            return;
        }
        await ShowOcrResultDialogAsync(text);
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
