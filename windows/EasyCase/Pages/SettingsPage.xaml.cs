using System.Diagnostics;
using System.Runtime.InteropServices.WindowsRuntime;
using System.Text;
using EasyCase.Core;
using Microsoft.UI;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using Windows.Foundation;
using Windows.Storage.Streams;

namespace EasyCase.Pages;

public sealed partial class SettingsPage : Page
{
    private enum SettingsCategory { Appearance, Ai, Tools, Qr, Sync, Data, Update, Logs, Terms, About }

    private InfoBar? _toast;
    private bool _building;
    private SettingsCategory? _category;
    private Image? _qrImage;
    private TextBlock? _qrCodeText;
    private string _qrCode = "";
    private bool _qrRevealed; // QR code is hidden by default until the user explicitly reveals it
    private bool _qrIncludeKeys = true; // one-scan phone setup includes API keys + sync credentials by default; can be unchecked

    // AI
    private ComboBox _presetBox = null!;
    private TextBox _baseUrlBox = null!;
    private TextBox _modelBox = null!;
    private PasswordBox _keyBox = null!;
    private Slider _temperature = null!;
    private TextBlock _temperatureText = null!;
    private TextBlock _presetNote = null!;
    private TextBlock _testResult = null!;
    private Button _testButton = null!;

    // Online OCR / voice
    private ComboBox _ocrPresetBox = null!;
    private TextBox _ocrBaseBox = null!;
    private TextBox _ocrModelBox = null!;
    private PasswordBox _ocrKeyBox = null!;
    private TextBlock _ocrPresetNote = null!;
    private ComboBox _voicePresetBox = null!;
    private TextBox _voiceBaseBox = null!;
    private TextBox _voiceModelBox = null!;
    private PasswordBox _voiceKeyBox = null!;
    private TextBlock _voicePresetNote = null!;
    private StackPanel _voiceFieldsPanel = null!;

    // Sync
    private ComboBox _syncProviderBox = null!;
    private StackPanel _webdavPanel = null!;
    private StackPanel _s3Panel = null!;
    private StackPanel _syncOptionsPanel = null!;
    private StackPanel _syncActionPanel = null!;
    private TextBox _wdUrl = null!, _wdUser = null!, _wdDir = null!;
    private PasswordBox _wdPwd = null!;
    private TextBox _s3Endpoint = null!, _s3Region = null!, _s3Bucket = null!, _s3Prefix = null!;
    private TextBox _s3Ak = null!;
    private PasswordBox _s3Sk = null!;
    private ToggleSwitch _s3PathStyleSwitch = null!, _syncRecordsSwitch = null!, _syncSettingsSwitch = null!, _syncApiKeysSwitch = null!, _syncAiUsageSwitch = null!, _autoSyncSwitch = null!;
    private TextBlock _syncStatus = null!;
    private Button _syncTestButton = null!, _syncNowButton = null!;

    private AppStore Store => App.Store;

    public SettingsPage()
    {
        InitializeComponent();
        Loaded += (_, _) => Build();
    }

    private void Build()
    {
        _building = true;
        Root.Children.Clear();
        _toast = new InfoBar { IsOpen = false, IsClosable = true };
        Root.Children.Add(_toast);

        if (_category != SettingsCategory.Qr)
        {
            _qrRevealed = false;
            _qrIncludeKeys = true;
        }
        if (_category is null) BuildHub();
        else BuildDetail(_category.Value);
        _building = false;
    }

    // =====================================================================
    // Hub: settings grouped into major items; clicking opens a detail page
    // =====================================================================

    private string HubSubtitle(SettingsCategory cat) => cat switch
    {
        SettingsCategory.Appearance => $"主题模式：{ModeLabel(Store.Settings.Theme)} · 主题色：{ThemeLabel(Store.Settings.ThemeColor)}",
        SettingsCategory.Ai => string.IsNullOrWhiteSpace(Store.ApiKey) ? $"未配置 API Key · 模型 {Store.Settings.Model}" : $"已配置 · {Store.Settings.Model}",
        SettingsCategory.Tools => $"手写 OCR：{OcrLabel()} · 语音输入：{VoiceLabel()}",
        SettingsCategory.Qr => "生成二维码，手机版扫码（或粘贴同步码）快速应用外观、AI、OCR/语音与同步配置",
        SettingsCategory.Sync => Store.Sync.Provider switch
        {
            "webdav" => "WebDAV" + (Store.Settings.LastSyncAt.Length > 0 ? $" · 上次同步 {Store.Settings.LastSyncAt.Replace('T', ' ')} UTC" : " · 尚未同步"),
            "s3" => "S3 兼容存储" + (Store.Settings.LastSyncAt.Length > 0 ? $" · 上次同步 {Store.Settings.LastSyncAt.Replace('T', ' ')} UTC" : " · 尚未同步"),
            _ => "未配置 · 支持 WebDAV 与 S3 兼容存储同步病历和设置",
        },
        SettingsCategory.Data => $"本机共保存 {Store.Records.Count} 份病历 · 导入 / 导出备份",
        SettingsCategory.Update => $"当前版本 {UpdateService.DisplayVersion} · {(Store.Settings.UpdateChannel == "beta" ? "测试版" : "正式版")}渠道",
        SettingsCategory.Logs => "查看、复制、导出脱敏后的运行日志，便于排查问题",
        SettingsCategory.Terms => $"用户使用条款与隐私说明 · 版本 {Store.Terms.Version}",
        SettingsCategory.About => $"易病历 EasyCase · Windows v{UpdateService.DisplayVersion}",
        _ => "",
    };

    private static string ModeLabel(string mode) => mode switch { "light" => "白天", "dark" => "黑夜", _ => "跟随系统" };

    private static string ThemeLabel(string id) => ThemeManager.Presets.FirstOrDefault(p => p.Id == id)?.Label ?? "青黛";

    private string OcrLabel()
    {
        var preset = OcrPresets.All.FirstOrDefault(p => p.Id == Store.Settings.OcrPresetId);
        return preset?.Name ?? "在线 OCR";
    }

    private string VoiceLabel() => Store.Settings.VoicePresetId switch
    {
        "system" => "系统语音识别",
        "siliconflow" => "硅基流动 SenseVoice",
        "custom" => "自定义语音转写",
        _ => "系统语音识别",
    };

    private void BuildHub()
    {
        var header = new StackPanel { Spacing = 2 };
        header.Children.Add(Ui.Txt("设置", "M3PageTitle"));
        header.Children.Add(Ui.Caption("外观 · AI · OCR 与语音 · 同步 · 数据 · 日志与关于"));
        Root.Children.Add(header);

        foreach (var cat in Enum.GetValues<SettingsCategory>())
        {
            var captured = cat;
            var (title, glyph) = cat switch
            {
                SettingsCategory.Appearance => ("外观", ""),
                SettingsCategory.Ai => ("AI 助手", Ico.Sparkle),
                SettingsCategory.Tools => ("OCR 与语音输入", Ico.Mic),
                SettingsCategory.Qr => ("扫码同步设置", Ico.Share),
                SettingsCategory.Sync => ("同步与备份", ""),
                SettingsCategory.Data => ("数据管理", Ico.Folder),
                SettingsCategory.Update => ("版本与更新", Ico.Refresh),
                SettingsCategory.Logs => ("运行日志", Ico.Document),
                SettingsCategory.Terms => ("使用条款", Ico.Document),
                _ => ("关于", Ico.Info),
            };
            var row = new Grid { ColumnSpacing = 12 };
            row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            row.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });

            var iconCircle = new Border
            {
                Width = 42, Height = 42, CornerRadius = new CornerRadius(21),
                Background = Ui.Brush("M3PrimaryContainerBrush"), VerticalAlignment = VerticalAlignment.Center,
                Child = new FontIcon { Glyph = glyph, FontSize = 18, Foreground = Ui.Brush("M3OnPrimaryContainerBrush"), HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center },
            };
            row.Children.Add(iconCircle);

            var texts = new StackPanel { Spacing = 2, VerticalAlignment = VerticalAlignment.Center };
            texts.Children.Add(new TextBlock { Text = title, FontSize = 16, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnSurfaceBrush") });
            texts.Children.Add(new TextBlock { Text = HubSubtitle(cat), FontSize = 12, Foreground = Ui.Brush("M3TextSecondaryBrush"), TextWrapping = TextWrapping.Wrap });
            Grid.SetColumn(texts, 1);
            row.Children.Add(texts);

            var chevron = new FontIcon { Glyph = Ico.ChevronRight, FontSize = 12, Foreground = Ui.Brush("M3TextSecondaryBrush"), VerticalAlignment = VerticalAlignment.Center };
            Grid.SetColumn(chevron, 2);
            row.Children.Add(chevron);

            var card = Ui.Card(row, 14);
            card.Tag = cat;
            card.Tapped += (_, _) =>
            {
                _category = captured;
                Build();
            };
            Root.Children.Add(card);
        }
        Root.Children.Add(Ui.Caption("点击任意大项进入详细设置。修改会立即保存并在本机生效。"));
    }

    private void OpenCategory(SettingsCategory category)
    {
        _category = category;
        Build();
    }

    private void BuildDetail(SettingsCategory cat)
    {
        var header = new StackPanel { Spacing = 2 };
        var topRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
        var back = new Button
        {
            Content = new FontIcon { Glyph = Ico.Back, FontSize = 15 },
            Background = new SolidColorBrush(Colors.Transparent),
            BorderThickness = new Thickness(0),
            Padding = new Thickness(8),
            CornerRadius = new CornerRadius(10),
            VerticalAlignment = VerticalAlignment.Center,
        };
        ToolTipService.SetToolTip(back, "返回设置");
        back.Click += (_, _) =>
        {
            _category = null;
            Build();
        };
        topRow.Children.Add(back);
        var title = cat switch
        {
            SettingsCategory.Appearance => "外观",
            SettingsCategory.Ai => "AI 助手",
            SettingsCategory.Tools => "OCR 与语音输入",
            SettingsCategory.Qr => "扫码同步设置",
            SettingsCategory.Sync => "同步与备份",
            SettingsCategory.Data => "数据管理",
            SettingsCategory.Update => "版本与更新",
            SettingsCategory.Logs => "运行日志",
            SettingsCategory.Terms => "使用条款",
            _ => "关于",
        };
        topRow.Children.Add(new TextBlock { Text = title, FontSize = 28, FontWeight = FontWeights.Bold, Foreground = Ui.Brush("M3OnSurfaceBrush"), VerticalAlignment = VerticalAlignment.Center });
        header.Children.Add(topRow);
        Root.Children.Add(header);

        UIElement content = cat switch
        {
            SettingsCategory.Appearance => BuildAppearanceDetail(),
            SettingsCategory.Ai => BuildAiSection(),
            SettingsCategory.Tools => BuildToolsDetail(),
            SettingsCategory.Qr => BuildQrDetail(),
            SettingsCategory.Sync => BuildSyncDetail(),
            SettingsCategory.Data => BuildDataCard(),
            SettingsCategory.Update => BuildUpdateCard(),
            SettingsCategory.Logs => BuildLogsDetail(),
            SettingsCategory.Terms => BuildTermsDetail(),
            _ => BuildAboutCard(),
        };
        Root.Children.Add(content);
    }

    // =====================================================================
    // Appearance
    // =====================================================================

    private UIElement BuildAppearanceDetail()
    {
        var stack = new StackPanel { Spacing = 14 };

        var modeCard = new StackPanel { Spacing = 10 };
        modeCard.Children.Add(Ui.Txt("主题模式", "M3Headline"));
        modeCard.Children.Add(Ui.Caption("白天（浅色）/ 黑夜（深色）/ 跟随系统自动切换"));
        var chips = new WrapPanel { HorizontalSpacing = 8, VerticalSpacing = 8 };
        foreach (var (id, label) in new[] { ("system", "跟随系统"), ("light", "白天（浅色）"), ("dark", "黑夜（深色）") })
        {
            var captured = id;
            chips.Children.Add(Ui.ChipButton(label, Store.Settings.Theme == id, (_, _) =>
            {
                Store.SaveTheme(captured, Store.Settings.ThemeColor);
                App.MainWindow?.ApplyTheme(Store.Settings.Theme, Store.Settings.ThemeColor);
                Build();
            }));
        }
        modeCard.Children.Add(chips);
        modeCard.Children.Add(Ui.Caption("跟随系统会随 Windows 的浅色/深色模式自动切换；白天/黑夜模式只影响本应用，切换后立即生效并保存在本机。"));
        stack.Children.Add(Ui.Card(modeCard, 22));

        var colorCard = new StackPanel { Spacing = 10 };
        colorCard.Children.Add(Ui.Txt("主题外观颜色", "M3Headline"));
        colorCard.Children.Add(Ui.Caption("选择预设主题色，或跟随 Windows 系统强调色（系统设置 → 个性化 → 颜色）。"));
        var swatches = new WrapPanel { HorizontalSpacing = 10, VerticalSpacing = 12 };
        foreach (var preset in ThemeManager.Presets)
        {
            var captured = preset;
            var selected = Store.Settings.ThemeColor == preset.Id;
            var inner = new StackPanel { Spacing = 5, HorizontalAlignment = HorizontalAlignment.Center };
            var circle = new Border
            {
                Width = 44, Height = 44, CornerRadius = new CornerRadius(22),
                BorderThickness = new Thickness(selected ? 3 : 1),
                BorderBrush = selected ? Ui.Brush("M3OnSurfaceBrush") : Ui.Brush("M3OutlineBrush"),
                HorizontalAlignment = HorizontalAlignment.Center,
            };
            if (preset.Id == "system")
            {
                circle.Background = new LinearGradientBrush
                {
                    StartPoint = new Point(0, 0),
                    EndPoint = new Point(1, 1),
                    GradientStops = new GradientStopCollection
                    {
                        new() { Color = Ui.ParseColor("#0F766E"), Offset = 0 },
                        new() { Color = Ui.ParseColor("#2563EB"), Offset = 0.35 },
                        new() { Color = Ui.ParseColor("#E11D48"), Offset = 0.7 },
                        new() { Color = Ui.ParseColor("#D97706"), Offset = 1 },
                    },
                };
            }
            else circle.Background = new SolidColorBrush(Ui.ParseColor(preset.SeedHex));
            if (selected)
            {
                circle.Child = new FontIcon
                {
                    Glyph = Ico.Check, FontSize = 15, Foreground = new SolidColorBrush(Colors.White),
                    HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center,
                };
            }
            inner.Children.Add(circle);
            inner.Children.Add(new TextBlock
            {
                Text = preset.Label, FontSize = 12, HorizontalAlignment = HorizontalAlignment.Center,
                FontWeight = selected ? FontWeights.SemiBold : FontWeights.Normal,
                Foreground = selected ? Ui.Brush("M3PrimaryBrush") : Ui.Brush("M3TextSecondaryBrush"),
            });
            var btn = new Button
            {
                Content = inner,
                Background = new SolidColorBrush(Colors.Transparent),
                BorderThickness = new Thickness(0),
                Padding = new Thickness(6, 4, 6, 4),
                CornerRadius = new CornerRadius(12),
            };
            btn.Click += (_, _) =>
            {
                Store.SaveThemeColor(captured.Id);
                App.MainWindow?.ApplyTheme(Store.Settings.Theme, Store.Settings.ThemeColor);
                Build();
            };
            swatches.Children.Add(btn);
        }
        colorCard.Children.Add(swatches);
        colorCard.Children.Add(Ui.Caption(Store.Settings.ThemeColor == "system"
            ? "当前：跟随系统主题色。读取 Windows 系统强调色作为主色；可随系统个性化设置随时调整。"
            : $"当前：{ThemeLabel(Store.Settings.ThemeColor)}（{ThemeManager.Presets.FirstOrDefault(p => p.Id == Store.Settings.ThemeColor)?.SeedHex}）。主题色会应用到按钮、选中状态、进度条与强调文字。"));

        var preview = new StackPanel { Spacing = 8 };
        preview.Children.Add(Ui.Label("预览"));
        var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
        row.Children.Add(Ui.PrimaryButton("主要按钮"));
        row.Children.Add(Ui.Chip("标签容器", Ui.Brush("M3PrimaryContainerBrush"), Ui.Brush("M3OnPrimaryContainerBrush")));
        row.Children.Add(Ui.Chip("次要标签", Ui.Brush("M3SecondaryContainerBrush"), Ui.Brush("M3OnSecondaryContainerBrush")));
        preview.Children.Add(row);
        preview.Children.Add(Ui.Txt("这是一段正文示例，用于预览当前主题下的文字与背景对比度。", "M3Caption"));
        colorCard.Children.Add(Ui.SoftPanel(preview, Ui.Brush("M3SurfaceVariantBrush"), 12, 14));
        stack.Children.Add(Ui.Card(colorCard, 22));
        return stack;
    }

    // =====================================================================
    // AI assistant
    // =====================================================================

    private UIElement BuildAiCard(AppSettings settings, string key)
    {
        var stack = new StackPanel { Spacing = 10 };
        stack.Children.Add(Ui.Caption("支持任意 OpenAI 兼容的 /chat/completions 接口。配置后可在病历编辑页使用 AI 审核、补全、润色、问答与现病史智能问诊。"));

        stack.Children.Add(Ui.SoftPanel(
            Ui.Body("隐私提示：使用 AI 审核、补全、润色、问答或智能问诊时，会将去标识化后的病历文本发送给你选择的模型服务（不发送患者姓名、住址、科室病区、床号、记录者）。请遵守所在医院/学校的数据管理规定，勿记录不必要的敏感身份信息。", "M3Caption"),
            Ui.Brush("M3TertiaryContainerBrush"), 12, 14));

        stack.Children.Add(Ui.Label("服务商"));
        _presetBox = new ComboBox { Width = 340, HorizontalAlignment = HorizontalAlignment.Left, CornerRadius = new CornerRadius(10) };
        foreach (var preset in Store.Catalog.AiPresets)
            _presetBox.Items.Add(new ComboBoxItem { Content = preset.Name, Tag = preset.Id });
        var idx = Store.Catalog.AiPresets.FindIndex(p => p.Id == settings.PresetId);
        _presetBox.SelectedIndex = idx >= 0 ? idx : 0;
        _presetBox.SelectionChanged += (_, _) =>
        {
            if (_building) return;
            if (_presetBox.SelectedItem is not ComboBoxItem { Tag: string id }) return;
            var preset = Store.Catalog.AiPresets.FirstOrDefault(p => p.Id == id);
            if (preset is null) return;
            _presetNote.Text = preset.Note;
            if (id != "custom" && preset.BaseUrl.Length > 0)
            {
                _baseUrlBox.Text = preset.BaseUrl;
                _modelBox.Text = preset.Model;
            }
            _testResult.Text = "";
        };
        stack.Children.Add(_presetBox);
        var currentPreset = Store.Catalog.AiPresets.FirstOrDefault(p => p.Id == settings.PresetId) ?? Store.Catalog.AiPresets.FirstOrDefault();
        _presetNote = Ui.Caption(currentPreset?.Note ?? "");
        stack.Children.Add(_presetNote);

        stack.Children.Add(Ui.Label("接口地址 Base URL"));
        _baseUrlBox = Ui.Input(settings.BaseUrl, "https://api.deepseek.com/v1");
        _baseUrlBox.MaxWidth = 640;
        _baseUrlBox.HorizontalAlignment = HorizontalAlignment.Stretch;
        stack.Children.Add(_baseUrlBox);
        stack.Children.Add(Ui.Caption("填写到 /v1 等版本路径即可，程序会自动拼接 /chat/completions。"));

        stack.Children.Add(Ui.Label("模型名称"));
        _modelBox = Ui.Input(settings.Model, "deepseek-chat / qwen-plus / glm-4-flash");
        _modelBox.MaxWidth = 640;
        _modelBox.HorizontalAlignment = HorizontalAlignment.Stretch;
        stack.Children.Add(_modelBox);

        stack.Children.Add(Ui.Label("API Key"));
        _keyBox = new PasswordBox
        {
            Password = key,
            PlaceholderText = "sk-…",
            CornerRadius = new CornerRadius(10),
            MaxWidth = 640,
            HorizontalAlignment = HorizontalAlignment.Stretch,
            PasswordRevealMode = PasswordRevealMode.Peek,
        };
        stack.Children.Add(_keyBox);
        stack.Children.Add(Ui.Caption("Key 使用 Windows DPAPI（当前用户）加密后保存在 %LOCALAPPDATA%\\EasyCase\\secrets.dat，不会写入备份文件、不会随同步上传。"));

        var tempGrid = Ui.Columns((480, GridUnitType.Pixel), (0, GridUnitType.Auto));
        tempGrid.HorizontalAlignment = HorizontalAlignment.Left;
        var tempStack = new StackPanel { Spacing = 2 };
        var tempHead = Ui.Columns((1, GridUnitType.Star), (0, GridUnitType.Auto));
        tempHead.Children.Add(Ui.Label("创造性（temperature）"));
        _temperatureText = new TextBlock { Text = settings.Temperature.ToString("0.0"), FontSize = 12, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnSurfaceBrush") };
        Grid.SetColumn(_temperatureText, 1);
        tempHead.Children.Add(_temperatureText);
        tempStack.Children.Add(tempHead);
        _temperature = new Slider { Minimum = 0, Maximum = 1, StepFrequency = 0.1, Value = Math.Clamp(settings.Temperature, 0, 1), Width = 460, HorizontalAlignment = HorizontalAlignment.Left };
        _temperature.ValueChanged += (_, _) =>
        {
            if (_building) return;
            _temperatureText.Text = Math.Round(_temperature.Value, 1).ToString("0.0");
        };
        _temperature.SizeChanged += (_, _) => _temperatureText.Text = Math.Round(_temperature.Value, 1).ToString("0.0");
        tempStack.Children.Add(_temperature);
        tempStack.Children.Add(Ui.Caption("建议 0.1–0.3：输出更稳定；过高可能降低 JSON 结构化结果的可靠性。"));
        tempGrid.Children.Add(tempStack);
        stack.Children.Add(tempGrid);

        var buttons = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 10 };
        _testButton = Ui.SecondaryButton("测试连接", async (_, _) => await TestAsync(), Ico.Refresh);
        buttons.Children.Add(_testButton);
        buttons.Children.Add(Ui.PrimaryButton("保存设置", (_, _) => Save(), Ico.Save));
        stack.Children.Add(buttons);

        _testResult = new TextBlock { FontSize = 12.5, TextWrapping = TextWrapping.Wrap, Foreground = Ui.Brush("M3TextSecondaryBrush") };
        stack.Children.Add(_testResult);
        return Ui.Card(stack, 22);
    }

    private AppSettings ReadForm()
    {
        var presetId = (_presetBox.SelectedItem as ComboBoxItem)?.Tag as string ?? "custom";
        return new AppSettings
        {
            PresetId = presetId,
            BaseUrl = _baseUrlBox.Text.Trim(),
            Model = _modelBox.Text.Trim(),
            Temperature = Math.Round(_temperature.Value, 1),
            Theme = Store.Settings.Theme,
            ThemeColor = Store.Settings.ThemeColor,
        };
    }

    private void Save()
    {
        var settings = ReadForm();
        Store.SaveSettings(settings, _keyBox.Password);
        ShowToast("AI 设置已保存。" + (string.IsNullOrWhiteSpace(_keyBox.Password) ? "当前尚未填写 API Key，仅可使用本地自动检查。" : "可在病历编辑页使用 AI 审核、补全、润色、问答与智能问诊。"), InfoBarSeverity.Success);
    }

    private async Task TestAsync()
    {
        var settings = ReadForm();
        var key = _keyBox.Password.Trim();
        if (key.Length == 0)
        {
            _testResult.Text = "请先填写 API Key。";
            _testResult.Foreground = Ui.Brush("M3ErrorBrush");
            return;
        }
        _testButton.IsEnabled = false;
        _testResult.Text = "正在连接 AI 服务…";
        _testResult.Foreground = Ui.Brush("M3TextSecondaryBrush");
        AppLog.Action("ai_test", $"preset={settings.PresetId} model={settings.Model} keyProvided={key.Length > 0}");
        var started = Environment.TickCount64;
        try
        {
            var reply = await AiClient.TestAsync(settings, key);
            var elapsed = Environment.TickCount64 - started;
            Store.RecordAiUsage(AiUsage.ModeTest, "", 0, reply.Length, true, elapsed);
            AppLog.Info("AI", $"test success model={settings.Model} costMs={elapsed}");
            _testResult.Text = $"连接成功，模型回复：{reply.Trim()}";
            _testResult.Foreground = Ui.Brush("M3SuccessBrush");
        }
        catch (Exception e)
        {
            var elapsed = Environment.TickCount64 - started;
            Store.RecordAiUsage(AiUsage.ModeTest, "", 0, 0, false, elapsed);
            AppLog.Error("AI", $"test failed model={settings.Model} costMs={elapsed}", e);
            _testResult.Text = "连接失败：" + e.Message;
            _testResult.Foreground = Ui.Brush("M3ErrorBrush");
        }
        finally
        {
            _testButton.IsEnabled = true;
        }
    }

    // =====================================================================
    // Online OCR & voice input
    // =====================================================================

    private UIElement BuildToolsDetail()
    {
        var stack = new StackPanel { Spacing = 14 };

        // ---- OCR ----
        var ocr = new StackPanel { Spacing = 10 };
        ocr.Children.Add(Ui.Txt("在线 OCR · 手写识别", "M3Headline"));
        ocr.Children.Add(Ui.Caption("本地离线 OCR（Windows 系统 OCR）适合印刷体；手写、复杂版面可改用在线视觉 OCR 服务。"));
        ocr.Children.Add(Ui.SoftPanel(
            Ui.Txt("隐私提示：使用在线 OCR 时，识别图片（压缩后）会发送给你选择的视觉模型服务；离线 OCR 不上传图片。请确认图片不包含不必要的患者身份信息，并遵守所在医院/学校的数据管理规定。", "M3Caption", Ui.Brush("M3OnTertiaryContainerBrush")),
            Ui.Brush("M3TertiaryContainerBrush"), 12, 14));
        ocr.Children.Add(Ui.Label("服务商"));
        _ocrPresetBox = new ComboBox { Width = 360, HorizontalAlignment = HorizontalAlignment.Left, CornerRadius = new CornerRadius(10) };
        foreach (var preset in OcrPresets.All) _ocrPresetBox.Items.Add(new ComboBoxItem { Content = preset.Name, Tag = preset.Id });
        var ocrIdx = OcrPresets.All.ToList().FindIndex(p => p.Id == Store.Settings.OcrPresetId);
        _ocrPresetBox.SelectedIndex = ocrIdx >= 0 ? ocrIdx : 0;
        ocr.Children.Add(_ocrPresetBox);
        var currentOcr = OcrPresets.All.FirstOrDefault(p => p.Id == Store.Settings.OcrPresetId) ?? OcrPresets.All[0];
        _ocrPresetNote = Ui.Caption(currentOcr.Note);
        ocr.Children.Add(_ocrPresetNote);
        ocr.Children.Add(Ui.Label("接口地址 Base URL"));
        _ocrBaseBox = Ui.Input(Store.Settings.OcrBaseUrl, "https://dashscope.aliyuncs.com/compatible-mode/v1");
        _ocrBaseBox.MaxWidth = 640;
        _ocrBaseBox.HorizontalAlignment = HorizontalAlignment.Stretch;
        ocr.Children.Add(_ocrBaseBox);
        ocr.Children.Add(Ui.Label("视觉模型名称"));
        _ocrModelBox = Ui.Input(Store.Settings.OcrModel, "qwen-vl-ocr-latest / deepseek-ocr");
        _ocrModelBox.MaxWidth = 640;
        _ocrModelBox.HorizontalAlignment = HorizontalAlignment.Stretch;
        ocr.Children.Add(_ocrModelBox);
        ocr.Children.Add(Ui.Label("API Key"));
        _ocrKeyBox = new PasswordBox
        {
            Password = Store.OcrApiKey, PlaceholderText = "sk-…（百炼 DashScope Key 或所选服务 Key）",
            CornerRadius = new CornerRadius(10), MaxWidth = 640, HorizontalAlignment = HorizontalAlignment.Stretch, PasswordRevealMode = PasswordRevealMode.Peek,
        };
        ocr.Children.Add(_ocrKeyBox);
        ocr.Children.Add(Ui.Caption("使用 Windows DPAPI（当前用户）单独加密保存在 ocr-secret.dat，不写入备份、不随同步上传。"));
        _ocrPresetBox.SelectionChanged += (_, _) =>
        {
            if (_building) return;
            if (_ocrPresetBox.SelectedItem is not ComboBoxItem { Tag: string id }) return;
            var preset = OcrPresets.All.FirstOrDefault(p => p.Id == id);
            if (preset is null) return;
            _ocrPresetNote.Text = preset.Note;
            if (preset.BaseUrl.Length > 0) { _ocrBaseBox.Text = preset.BaseUrl; _ocrModelBox.Text = preset.Model; }
            else if (id == "deepseek-ocr") { _ocrBaseBox.Text = ""; _ocrModelBox.Text = preset.Model; }
            else _ocrModelBox.Text = "";
        };
        ocr.Children.Add(Ui.PrimaryButton("保存在线 OCR 设置", (_, _) =>
        {
            Store.SaveOcrSettings((_ocrPresetBox.SelectedItem as ComboBoxItem)?.Tag as string ?? "custom", _ocrBaseBox.Text, _ocrModelBox.Text, _ocrKeyBox.Password);
            ShowToast("在线 OCR 设置已保存。", InfoBarSeverity.Success);
        }, Ico.Save));
        ocr.Children.Add(Ui.Caption("拍照识病历：在病历编辑页点击「拍照识病历」→ 识别引擎选择「在线 AI OCR（手写）」→ 拍摄或选择图片 → 校对识别文字 → 交给 AI 整理到病历字段或填入现病史。"));
        stack.Children.Add(Ui.Card(ocr, 22));

        // ---- Voice ----
        var voice = new StackPanel { Spacing = 10 };
        voice.Children.Add(Ui.Txt("语音输入", "M3Headline"));
        voice.Children.Add(Ui.Caption("在病历文本字段、引导式采集和智能问诊回答处点击「语音输入」按钮，即可把语音转为文字并追加到字段中。"));
        voice.Children.Add(Ui.Label("语音识别方式"));
        _voicePresetBox = new ComboBox { Width = 360, HorizontalAlignment = HorizontalAlignment.Left, CornerRadius = new CornerRadius(10) };
        foreach (var preset in VoicePresets.All) _voicePresetBox.Items.Add(new ComboBoxItem { Content = preset.Name, Tag = preset.Id });
        var voiceIdx = VoicePresets.All.ToList().FindIndex(p => p.Id == Store.Settings.VoicePresetId);
        _voicePresetBox.SelectedIndex = voiceIdx >= 0 ? voiceIdx : 0;
        voice.Children.Add(_voicePresetBox);
        var currentVoice = VoicePresets.All.FirstOrDefault(p => p.Id == Store.Settings.VoicePresetId) ?? VoicePresets.All[0];
        _voicePresetNote = Ui.Caption(currentVoice.Note);
        voice.Children.Add(_voicePresetNote);

        _voiceFieldsPanel = new StackPanel { Spacing = 8 };
        _voiceFieldsPanel.Children.Add(Ui.Label("转写接口 Base URL"));
        _voiceBaseBox = Ui.Input(Store.Settings.VoiceBaseUrl, "https://api.siliconflow.cn/v1");
        _voiceBaseBox.MaxWidth = 640;
        _voiceFieldsPanel.Children.Add(_voiceBaseBox);
        _voiceFieldsPanel.Children.Add(Ui.Caption("程序会自动拼接 /audio/transcriptions（OpenAI 兼容）。"));
        _voiceFieldsPanel.Children.Add(Ui.Label("语音模型名称"));
        _voiceModelBox = Ui.Input(Store.Settings.VoiceModel, "FunAudioLLM/SenseVoiceSmall / whisper-1");
        _voiceModelBox.MaxWidth = 640;
        _voiceFieldsPanel.Children.Add(_voiceModelBox);
        _voiceFieldsPanel.Children.Add(Ui.Label("API Key"));
        _voiceKeyBox = new PasswordBox
        {
            Password = Store.VoiceApiKey, PlaceholderText = "sk-…",
            CornerRadius = new CornerRadius(10), MaxWidth = 640, HorizontalAlignment = HorizontalAlignment.Stretch, PasswordRevealMode = PasswordRevealMode.Peek,
        };
        _voiceFieldsPanel.Children.Add(_voiceKeyBox);
        _voiceFieldsPanel.Children.Add(Ui.Caption("使用 Windows DPAPI（当前用户）单独加密保存在 voice-secret.dat；录音会上传到所选语音服务进行转写。"));
        _voiceFieldsPanel.Visibility = Store.Settings.VoicePresetId == "system" ? Visibility.Collapsed : Visibility.Visible;
        voice.Children.Add(_voiceFieldsPanel);
        _voicePresetBox.SelectionChanged += (_, _) =>
        {
            if (_building) return;
            if (_voicePresetBox.SelectedItem is not ComboBoxItem { Tag: string id }) return;
            var preset = VoicePresets.All.FirstOrDefault(p => p.Id == id);
            if (preset is null) return;
            _voicePresetNote.Text = preset.Note;
            _voiceFieldsPanel.Visibility = id == "system" ? Visibility.Collapsed : Visibility.Visible;
            if (id != "system") { _voiceBaseBox.Text = preset.BaseUrl; _voiceModelBox.Text = preset.Model; }
        };
        voice.Children.Add(Ui.PrimaryButton("保存语音输入设置", (_, _) =>
        {
            var presetId = (_voicePresetBox.SelectedItem as ComboBoxItem)?.Tag as string ?? "system";
            Store.SaveVoiceSettings(presetId, _voiceBaseBox.Text, _voiceModelBox.Text, presetId == "system" ? "" : _voiceKeyBox.Password);
            ShowToast("语音输入设置已保存。", InfoBarSeverity.Success);
        }, Ico.Save));
        voice.Children.Add(Ui.Caption("语音输入结果会自动追加到当前字段末尾（自动补中文逗号）；请核对后使用，尤其是药名、剂量、数值和阴阳性描述。系统语音识别需要 Windows 已安装中文(简体)语音识别语言包，否则请改用在线转写。"));
        stack.Children.Add(Ui.Card(voice, 22));
        return stack;
    }

    // =====================================================================
    // Settings QR code → phone sync
    // =====================================================================

    private UIElement BuildQrDetail()
    {
        var stack = new StackPanel { Spacing = 14 };
        var card = new StackPanel { Spacing = 10 };
        card.Children.Add(Ui.Caption("在手机版易病历中打开「设置 → 扫码同步设置」→「拍摄二维码」或「选择二维码图片」扫描此二维码；也可以点击「复制同步码」后在手机端粘贴应用。扫码后手机即可直接使用 AI、OCR、语音与同步，无需再手动填写。"));
        card.Children.Add(Ui.SoftPanel(
            Ui.Txt("一次配好手机：同步码包含外观主题与主题色、AI 服务商/接口地址/模型/temperature、在线 OCR 与语音输入的服务商/地址/模型、更新渠道与自动检查、同步方式与配置（WebDAV/S3 地址、用户名、Bucket 等），以及 AI / 在线 OCR / 语音 API Key 与 WebDAV 密码、S3 Access Key/Secret Key（可在下方取消勾选，仅同步非密钥设置）。同步码不包含病历数据。二维码默认隐藏，只有你点击「显示二维码」后才生成；包含密钥时请勿让他人看到或截图分享。", "M3Caption", Ui.Brush("M3OnTertiaryContainerBrush")),
            Ui.Brush("M3TertiaryContainerBrush"), 12, 12));
        card.Children.Add(Ui.Caption($"当前将同步：外观 {ModeLabel(Store.Settings.Theme)} / {ThemeLabel(Store.Settings.ThemeColor)} · AI {Store.Settings.Model} · OCR {OcrLabel()} · 语音 {VoiceLabel()} · 更新 {Store.Settings.UpdateChannel} · 同步 {Store.Sync.Provider}"));

        var includeKeysBox = new CheckBox
        {
            Content = "同步码包含 API Key 与同步密码/密钥（推荐，便于手机扫码后直接可用；取消勾选则只同步非密钥设置）",
            IsChecked = _qrIncludeKeys,
            Foreground = Ui.Brush("M3OnSurfaceBrush"),
        };
        includeKeysBox.Checked += (_, _) => { _qrIncludeKeys = true; if (_qrRevealed) Build(); };
        includeKeysBox.Unchecked += (_, _) => { _qrIncludeKeys = false; if (_qrRevealed) Build(); };
        card.Children.Add(includeKeysBox);

        if (!_qrRevealed)
        {
            // Hidden by default so the configuration (URLs, usernames, bucket names) is not exposed to bystanders.
            var hiddenStack = new StackPanel { Spacing = 10, HorizontalAlignment = HorizontalAlignment.Left };
            var placeholderContent = new StackPanel { Spacing = 8, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center };
            placeholderContent.Children.Add(new FontIcon { Glyph = "", FontSize = 30, Foreground = Ui.Brush("M3TextSecondaryBrush"), HorizontalAlignment = HorizontalAlignment.Center });
            placeholderContent.Children.Add(Ui.Txt("二维码已隐藏", "M3Title"));
            placeholderContent.Children.Add(Ui.Caption("点击下方按钮后才会生成并显示二维码，离开本页会自动隐藏。"));
            hiddenStack.Children.Add(new Border
            {
                Width = 360,
                Height = 210,
                CornerRadius = new CornerRadius(18),
                Background = Ui.Brush("M3SurfaceVariantBrush"),
                BorderBrush = Ui.Brush("M3OutlineSoftBrush"),
                BorderThickness = new Thickness(1),
                Child = placeholderContent,
            });
            hiddenStack.Children.Add(Ui.PrimaryButton("显示二维码", (_, _) =>
            {
                _qrRevealed = true;
                AppLog.Action("qr_show", $"includeKeys={_qrIncludeKeys}");
                Build();
            }, Ico.Share));
            card.Children.Add(hiddenStack);
            stack.Children.Add(Ui.Card(card, 22));
            return stack;
        }

        var payload = QrSync.BuildFrom(
            Store.Settings, Store.Sync,
            Store.ApiKey, Store.OcrApiKey, Store.VoiceApiKey, Store.SyncCreds,
            includeSecrets: _qrIncludeKeys);
        _qrCode = QrSync.Encode(payload);
        var png = QrSync.RenderQrPng(_qrCode, 8);

        var qrBorder = new Border
        {
            Background = new SolidColorBrush(Colors.White),
            CornerRadius = new CornerRadius(18),
            Padding = new Thickness(14),
            HorizontalAlignment = HorizontalAlignment.Left,
            BorderBrush = Ui.Brush("M3OutlineSoftBrush"),
            BorderThickness = new Thickness(1),
        };
        _qrImage = new Image { Width = 360, Height = 360, Stretch = Stretch.Uniform };
        qrBorder.Child = _qrImage;
        card.Children.Add(qrBorder);

        card.Children.Add(Ui.Caption("同步码（文本形式，与二维码内容一致）："));
        _qrCodeText = new TextBlock
        {
            Text = _qrCode, FontSize = 11, TextWrapping = TextWrapping.Wrap,
            Foreground = Ui.Brush("M3TextSecondaryBrush"), MaxHeight = 52, TextTrimming = TextTrimming.CharacterEllipsis,
            IsTextSelectionEnabled = true,
        };
        card.Children.Add(_qrCodeText);

        var buttons = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 10 };
        buttons.Children.Add(Ui.PrimaryButton("复制同步码", (_, _) =>
        {
            Ui.CopyText(_qrCode);
            ShowToast("同步码已复制，可在手机端「设置 → 扫码同步设置」粘贴应用。", InfoBarSeverity.Success);
        }, Ico.Copy));
        buttons.Children.Add(Ui.SecondaryButton("刷新二维码", (_, _) => Build(), Ico.Refresh));
        buttons.Children.Add(Ui.SecondaryButton("隐藏二维码", (_, _) =>
        {
            _qrRevealed = false;
            Build();
        }, Ico.Close));
        card.Children.Add(buttons);
        card.Children.Add(Ui.Caption(_qrIncludeKeys
            ? "二维码包含你的 API Key、同步密码/密钥以及接口地址、用户名、存储桶等配置信息，请勿公开分享截图；用完后可点击「隐藏二维码」或直接离开本页。如修改了设置，点击「刷新二维码」重新生成。"
            : "当前同步码不包含 API Key、密码与密钥，手机端需要单独填写这些凭证。二维码包含接口地址、用户名、存储桶等配置信息，请勿公开分享截图；如修改了设置，点击「刷新二维码」重新生成。"));
        stack.Children.Add(Ui.Card(card, 22));
        _ = LoadQrImageAsync(png);
        return stack;
    }

    private async Task LoadQrImageAsync(byte[] png)
    {
        try
        {
            using var ras = new InMemoryRandomAccessStream();
            await ras.WriteAsync(png.AsBuffer());
            ras.Seek(0);
            var bmp = new BitmapImage();
            await bmp.SetSourceAsync(ras);
            if (_qrImage is not null) _qrImage.Source = bmp;
        }
        catch
        {
            // QR image preview is optional; the copyable sync code remains available.
        }
    }

    // =====================================================================
    // Sync (WebDAV / S3)
    // =====================================================================

    private UIElement BuildSyncDetail()
    {
        var sync = Store.Sync;
        var creds = Store.SyncCreds;
        var stack = new StackPanel { Spacing = 10 };

        stack.Children.Add(Ui.Label("同步方式"));
        _syncProviderBox = new ComboBox { Width = 260, HorizontalAlignment = HorizontalAlignment.Left, CornerRadius = new CornerRadius(10) };
        _syncProviderBox.Items.Add(new ComboBoxItem { Content = "不使用同步", Tag = "none" });
        _syncProviderBox.Items.Add(new ComboBoxItem { Content = "WebDAV", Tag = "webdav" });
        _syncProviderBox.Items.Add(new ComboBoxItem { Content = "S3 兼容存储", Tag = "s3" });
        var providerIndex = sync.Provider switch { "webdav" => 1, "s3" => 2, _ => 0 };
        _syncProviderBox.SelectedIndex = providerIndex;
        stack.Children.Add(_syncProviderBox);
        stack.Children.Add(Ui.Caption("同步在远端保存 records.json（全部病历）、settings.json（外观、AI 接口、OCR/语音、更新渠道、同步配置等）与 ai-usage.json（AI 使用统计，按设备分别记录并跨设备汇总），以及删除墓碑 deleted.json。采用「较新版本优先」合并：同一病历按更新时间保留较新版本，不会自动删除远端病历。同步密码/密钥只保存在本机；API Key 默认不同步，可在下方开启「同步设置时包含 API Key」后随设置一起同步。AI 使用统计仅含调用次数、字符量、耗时与设备名称/平台，不含提问/回复正文或 Key。"));

        // WebDAV
        _webdavPanel = new StackPanel { Spacing = 6 };
        _webdavPanel.Children.Add(Ui.Label("WebDAV 服务器地址 *"));
        _wdUrl = Ui.Input(sync.WebdavUrl, "https://dav.example.com/dav");
        _wdUrl.MaxWidth = 640;
        _webdavPanel.Children.Add(_wdUrl);
        _webdavPanel.Children.Add(Ui.Caption("坚果云：https://dav.jianguoyun.com/dav/ ；Nextcloud：…/remote.php/dav/files/用户名"));
        _webdavPanel.Children.Add(Ui.Label("用户名 *"));
        _wdUser = Ui.Input(sync.WebdavUsername, "");
        _wdUser.MaxWidth = 640;
        _webdavPanel.Children.Add(_wdUser);
        _webdavPanel.Children.Add(Ui.Label("密码 / 应用专用密码"));
        _wdPwd = new PasswordBox
        {
            PlaceholderText = string.IsNullOrEmpty(creds.WebdavPassword) ? "请输入密码" : "已保存，留空保持不变",
            CornerRadius = new CornerRadius(10), MaxWidth = 640, HorizontalAlignment = HorizontalAlignment.Stretch, PasswordRevealMode = PasswordRevealMode.Peek,
        };
        _webdavPanel.Children.Add(_wdPwd);
        _webdavPanel.Children.Add(Ui.Caption("密码使用 Windows DPAPI（当前用户）加密保存在本机。如需修改请重新输入。"));
        _webdavPanel.Children.Add(Ui.Label("远程目录"));
        _wdDir = Ui.Input(string.IsNullOrWhiteSpace(sync.RemoteDir) ? "easycase-sync" : sync.RemoteDir, "easycase-sync");
        _wdDir.MaxWidth = 640;
        _webdavPanel.Children.Add(_wdDir);
        stack.Children.Add(_webdavPanel);

        // S3
        _s3Panel = new StackPanel { Spacing = 6 };
        _s3Panel.Children.Add(Ui.Label("服务端点 Endpoint *"));
        _s3Endpoint = Ui.Input(string.IsNullOrWhiteSpace(sync.S3Endpoint) ? "s3.bitiful.net" : sync.S3Endpoint, "s3.bitiful.net");
        _s3Endpoint.MaxWidth = 640;
        _s3Panel.Children.Add(_s3Endpoint);
        _s3Panel.Children.Add(Ui.Caption("缤纷云填 s3.bitiful.net；也可填自建 MinIO 等 S3 兼容服务地址（支持 https:// 前缀）。"));
        _s3Panel.Children.Add(Ui.Label("区域 Region"));
        _s3Region = Ui.Input(string.IsNullOrWhiteSpace(sync.S3Region) ? "cn-east-1" : sync.S3Region, "cn-east-1");
        _s3Region.MaxWidth = 640;
        _s3Panel.Children.Add(_s3Region);
        _s3Panel.Children.Add(Ui.Label("存储桶 Bucket *"));
        _s3Bucket = Ui.Input(sync.S3Bucket, "");
        _s3Bucket.MaxWidth = 640;
        _s3Panel.Children.Add(_s3Bucket);
        _s3Panel.Children.Add(Ui.Label("前缀 Prefix"));
        _s3Prefix = Ui.Input(string.IsNullOrWhiteSpace(sync.S3Prefix) ? "easycase-sync" : sync.S3Prefix, "easycase-sync");
        _s3Prefix.MaxWidth = 640;
        _s3Panel.Children.Add(_s3Prefix);
        _s3Panel.Children.Add(Ui.Label("Access Key"));
        _s3Ak = Ui.Input("", string.IsNullOrEmpty(creds.S3AccessKey) ? "Access Key" : "已保存，留空保持不变");
        _s3Ak.MaxWidth = 640;
        _s3Panel.Children.Add(_s3Ak);
        _s3Panel.Children.Add(Ui.Label("Secret Key"));
        _s3Sk = new PasswordBox
        {
            PlaceholderText = string.IsNullOrEmpty(creds.S3SecretKey) ? "Secret Key" : "已保存，留空保持不变",
            CornerRadius = new CornerRadius(10), MaxWidth = 640, HorizontalAlignment = HorizontalAlignment.Stretch, PasswordRevealMode = PasswordRevealMode.Peek,
        };
        _s3Panel.Children.Add(_s3Sk);
        _s3Panel.Children.Add(Ui.Caption("Access Key / Secret Key 使用 Windows DPAPI（当前用户）加密保存在本机，不会上传到同步文件。"));
        var pathRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 12 };
        var pathTexts = new StackPanel { Spacing = 1, VerticalAlignment = VerticalAlignment.Center, Width = 520 };
        pathTexts.Children.Add(new TextBlock { Text = "兼容路径风格（Path-style）", FontSize = 14, Foreground = Ui.Brush("M3OnSurfaceBrush") });
        pathTexts.Children.Add(Ui.Caption("适用于自建 MinIO 或未配置虚拟主机域名的 S3 兼容服务；缤纷云 / AWS 保持关闭。"));
        pathRow.Children.Add(pathTexts);
        _s3PathStyleSwitch = new ToggleSwitch { IsOn = sync.S3PathStyle, OnContent = "", OffContent = "" };
        pathRow.Children.Add(_s3PathStyleSwitch);
        _s3Panel.Children.Add(pathRow);
        stack.Children.Add(_s3Panel);

        // Options
        _syncOptionsPanel = new StackPanel { Spacing = 6 };
        _syncRecordsSwitch = ToggleRow("同步病历", "上传并合并全部病历记录（records.json）", sync.SyncRecords, _syncOptionsPanel);
        _syncSettingsSwitch = ToggleRow("同步设置", "外观主题、AI 接口配置、OCR/语音、更新渠道等（settings.json）", sync.SyncSettings, _syncOptionsPanel);
        _syncAiUsageSwitch = ToggleRow("同步 AI 使用统计", "跨设备汇总 AI 调用次数、字符量、耗时与使用设备情况（ai-usage.json，按设备分别记录；不含提问/回复正文或 Key）", sync.SyncAiUsage, _syncOptionsPanel);
        _syncApiKeysSwitch = ToggleRow("同步设置时包含 API Key", "开启后 AI / 在线 OCR / 语音转写的 API Key 会以明文写入远端 settings.json，方便其他设备拉取后直接可用；请确保远端存储空间私密。关闭时仅同步非密钥设置。", sync.SyncApiKeys, _syncOptionsPanel);
        _autoSyncSwitch = ToggleRow("启动时自动同步", "打开应用后自动执行一次双向同步（静默进行，不打断使用）", sync.AutoSync, _syncOptionsPanel);
        stack.Children.Add(_syncOptionsPanel);

        _syncActionPanel = new StackPanel { Spacing = 10 };
        var buttons = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 10 };
        buttons.Children.Add(Ui.PrimaryButton("保存设置", (_, _) => { if (SaveSyncConfig() is not null) ShowToast("同步设置已保存。", InfoBarSeverity.Success); }, Ico.Save));
        _syncTestButton = Ui.SecondaryButton("测试连接", async (_, _) => await TestSyncAsync(), Ico.Refresh);
        buttons.Children.Add(_syncTestButton);
        _syncNowButton = Ui.PrimaryButton("立即同步", async (_, _) => await SyncNowAsync(), Ico.Refresh);
        buttons.Children.Add(_syncNowButton);
        _syncActionPanel.Children.Add(buttons);
        _syncStatus = new TextBlock { FontSize = 13, TextWrapping = TextWrapping.Wrap, Foreground = Ui.Brush("M3OnSurfaceBrush"), Text = Store.Settings.LastSyncAt.Length > 0 ? $"上次同步：{Store.Settings.LastSyncAt.Replace('T', ' ')} UTC" : "" };
        _syncActionPanel.Children.Add(_syncStatus);
        _syncActionPanel.Children.Add(Ui.SoftPanel(
            Ui.Txt("隐私与安全提示：同步文件包含患者姓名、住址、医院、床号等病历信息，请使用你信任的存储空间并优先选择 HTTPS；建议开启服务端加密并定期导出本地备份。同步密码/密钥不会写入同步文件；若开启「同步设置时包含 API Key」，API Key 将以明文存入远端 settings.json。", "M3Caption", Ui.Brush("M3OnTertiaryContainerBrush")),
            Ui.Brush("M3TertiaryContainerBrush"), 12, 14));
        stack.Children.Add(_syncActionPanel);
        stack.Children.Add(BuildOnlineRecordsCard());

        void UpdateVisibility()
        {
            var p = (_syncProviderBox.SelectedItem as ComboBoxItem)?.Tag as string ?? "none";
            _webdavPanel.Visibility = p == "webdav" ? Visibility.Visible : Visibility.Collapsed;
            _s3Panel.Visibility = p == "s3" ? Visibility.Visible : Visibility.Collapsed;
            _syncOptionsPanel.Visibility = p == "none" ? Visibility.Collapsed : Visibility.Visible;
            _syncActionPanel.Visibility = p == "none" ? Visibility.Collapsed : Visibility.Visible;
        }
        _syncProviderBox.SelectionChanged += (_, _) => { if (!_building) UpdateVisibility(); };
        UpdateVisibility();
        return Ui.Card(stack, 22);
    }

    private static ToggleSwitch ToggleRow(string title, string caption, bool isOn, StackPanel host)
    {
        var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 12 };
        var texts = new StackPanel { Spacing = 1, VerticalAlignment = VerticalAlignment.Center, Width = 560 };
        texts.Children.Add(new TextBlock { Text = title, FontSize = 14, Foreground = Ui.Brush("M3OnSurfaceBrush") });
        texts.Children.Add(Ui.Caption(caption));
        row.Children.Add(texts);
        var toggle = new ToggleSwitch { IsOn = isOn, OnContent = "", OffContent = "" };
        row.Children.Add(toggle);
        host.Children.Add(row);
        return toggle;
    }

    /// <summary>Validates and saves the sync form; returns the saved config or null when invalid.</summary>
    private SyncConfig? SaveSyncConfig()
    {
        var provider = (_syncProviderBox.SelectedItem as ComboBoxItem)?.Tag as string ?? "none";
        if (provider == "webdav")
        {
            if (string.IsNullOrWhiteSpace(_wdUrl.Text)) { ShowToast("请填写 WebDAV 服务器地址。", InfoBarSeverity.Error); return null; }
            if (string.IsNullOrWhiteSpace(_wdUser.Text)) { ShowToast("请填写 WebDAV 用户名。", InfoBarSeverity.Error); return null; }
            if (_wdPwd.Password.Length == 0 && string.IsNullOrEmpty(Store.SyncCreds.WebdavPassword)) { ShowToast("请填写 WebDAV 密码或应用专用密码。", InfoBarSeverity.Error); return null; }
        }
        else if (provider == "s3")
        {
            if (string.IsNullOrWhiteSpace(_s3Endpoint.Text)) { ShowToast("请填写 S3 服务端点（Endpoint）。", InfoBarSeverity.Error); return null; }
            if (string.IsNullOrWhiteSpace(_s3Bucket.Text)) { ShowToast("请填写 S3 存储桶（Bucket）。", InfoBarSeverity.Error); return null; }
            if (_s3Ak.Text.Trim().Length == 0 && string.IsNullOrEmpty(Store.SyncCreds.S3AccessKey)) { ShowToast("请填写 S3 Access Key。", InfoBarSeverity.Error); return null; }
            if (_s3Sk.Password.Length == 0 && string.IsNullOrEmpty(Store.SyncCreds.S3SecretKey)) { ShowToast("请填写 S3 Secret Key。", InfoBarSeverity.Error); return null; }
        }
        if (provider != "none" && _syncRecordsSwitch.IsOn == false && _syncSettingsSwitch.IsOn == false && _syncAiUsageSwitch.IsOn == false)
        {
            ShowToast("请至少勾选「同步病历」「同步设置」或「同步 AI 用量」。", InfoBarSeverity.Error);
            return null;
        }
        var config = new SyncConfig
        {
            Provider = provider,
            WebdavUrl = _wdUrl.Text.Trim(),
            WebdavUsername = _wdUser.Text.Trim(),
            RemoteDir = _wdDir.Text.Trim(),
            S3Endpoint = _s3Endpoint.Text.Trim(),
            S3Region = _s3Region.Text.Trim(),
            S3Bucket = _s3Bucket.Text.Trim(),
            S3Prefix = _s3Prefix.Text.Trim(),
            S3PathStyle = _s3PathStyleSwitch.IsOn,
            SyncRecords = _syncRecordsSwitch.IsOn,
            SyncSettings = _syncSettingsSwitch.IsOn,
            SyncApiKeys = _syncApiKeysSwitch.IsOn,
            SyncAiUsage = _syncAiUsageSwitch.IsOn,
            AutoSync = _autoSyncSwitch.IsOn,
        };
        var old = Store.SyncCreds;
        var creds = new SyncSecrets
        {
            WebdavPassword = _wdPwd.Password.Length > 0 ? _wdPwd.Password : old.WebdavPassword,
            S3AccessKey = _s3Ak.Text.Trim().Length > 0 ? _s3Ak.Text.Trim() : old.S3AccessKey,
            S3SecretKey = _s3Sk.Password.Length > 0 ? _s3Sk.Password : old.S3SecretKey,
        };
        Store.SaveSync(config, creds);
        _wdPwd.Password = "";
        _s3Ak.Text = "";
        _s3Sk.Password = "";
        _wdPwd.PlaceholderText = creds.WebdavPassword.Length > 0 ? "已保存，留空保持不变" : "请输入密码";
        _s3Ak.PlaceholderText = creds.S3AccessKey.Length > 0 ? "已保存，留空保持不变" : "Access Key";
        _s3Sk.PlaceholderText = creds.S3SecretKey.Length > 0 ? "已保存，留空保持不变" : "Secret Key";
        return config;
    }

    private void SetSyncBusy(bool busy, string text)
    {
        if (_syncTestButton is not null) _syncTestButton.IsEnabled = !busy;
        if (_syncNowButton is not null) _syncNowButton.IsEnabled = !busy;
        if (_syncStatus is not null)
        {
            _syncStatus.Text = text;
            _syncStatus.Foreground = Ui.Brush("M3TextSecondaryBrush");
        }
    }

    private async Task TestSyncAsync()
    {
        var config = SaveSyncConfig();
        if (config is null || config.Provider == "none") return;
        SetSyncBusy(true, "正在测试连接（上传/读取/删除探测文件）…");
        AppLog.Action("sync_test", $"provider={config.Provider}");
        var started = Environment.TickCount64;
        try
        {
            await new RemoteSyncClient(config, Store.SyncCreds).TestConnectionAsync();
            AppLog.Info("Sync", $"test success provider={config.Provider} costMs={Environment.TickCount64 - started}");
            _syncStatus.Text = "连接成功：已通过远端读写校验。";
            _syncStatus.Foreground = Ui.Brush("M3SuccessBrush");
        }
        catch (Exception e)
        {
            AppLog.Error("Sync", $"test failed provider={config.Provider} costMs={Environment.TickCount64 - started}", e);
            _syncStatus.Text = "连接失败：" + e.Message;
            _syncStatus.Foreground = Ui.Brush("M3ErrorBrush");
        }
        finally
        {
            if (_syncTestButton is not null) _syncTestButton.IsEnabled = true;
            if (_syncNowButton is not null) _syncNowButton.IsEnabled = true;
        }
    }

    private async Task SyncNowAsync()
    {
        var config = SaveSyncConfig();
        if (config is null || config.Provider == "none") return;
        SetSyncBusy(true, "正在同步…");
        AppLog.Action("sync_start", $"provider={config.Provider} manual=true records={Store.Records.Count} syncRecords={config.SyncRecords} syncSettings={config.SyncSettings} syncAiUsage={config.SyncAiUsage} aiDevices={Store.AiStatistics.Devices.Count}");
        var started = Environment.TickCount64;
        try
        {
            var localSettings = SyncService.CurrentSettings(Store.Settings, config.SyncApiKeys, Store.ApiKey, Store.OcrApiKey, Store.VoiceApiKey);
            var result = await SyncService.SyncAsync(config, Store.SyncCreds, Store.Records, localSettings, Store.Settings.SyncSettingsUpdatedAt, Store.DeletedRecords, Store.AiStatistics);
            if (result.MergedRecords is not null) Store.ReplaceRecords(result.MergedRecords);
            if (result.MergedDeleted is not null) Store.ReplaceDeleted(result.MergedDeleted);
            if (result.MergedAiUsage is not null) Store.ReplaceAiUsage(result.MergedAiUsage);
            if (result.AppliedSettings is not null)
            {
                Store.ApplySyncedSettings(result.AppliedSettings, result.AppliedSettingsUpdatedAt);
                App.ApplySyncedKeys(result.AppliedSettings);
                App.MainWindow?.ApplyTheme(Store.Settings.Theme, Store.Settings.ThemeColor);
            }
            Store.SaveLastSync(RecordEngine.NowIso());
            AppLog.Info("Sync", $"sync success provider={config.Provider} mergedRecords={result.MergedRecords?.Count} tombstones={result.MergedDeleted?.Count} deletedApplied={result.DeletedApplied} remoteDeletedRemoved={result.RemoteDeletedRemoved} appliedSettings={result.AppliedSettings is not null} aiDevices={result.MergedAiUsage?.Devices.Count ?? 0} costMs={Environment.TickCount64 - started}");
            ShowToast(result.Message, InfoBarSeverity.Success);
            Build();
        }
        catch (Exception e)
        {
            AppLog.Error("Sync", $"sync failed provider={config.Provider} costMs={Environment.TickCount64 - started}", e);
            _syncStatus.Text = "同步失败：" + e.Message;
            _syncStatus.Foreground = Ui.Brush("M3ErrorBrush");
            ShowToast("同步失败：" + e.Message, InfoBarSeverity.Error);
            if (_syncTestButton is not null) _syncTestButton.IsEnabled = true;
            if (_syncNowButton is not null) _syncNowButton.IsEnabled = true;
        }
    }

    // =====================================================================
    // Data / Update / Terms / About
    // =====================================================================

    private UIElement BuildDataCard()
    {
        var stack = new StackPanel { Spacing = 10 };
        stack.Children.Add(Ui.Caption($"本机共保存 {Store.Records.Count} 份病历 · 数据目录：{Store.DataDir}"));
        var dataButtons = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 10 };
        dataButtons.Children.Add(Ui.PrimaryButton("导出全部备份", async (_, _) => await ExportBackupAsync(), Ico.Export));
        dataButtons.Children.Add(Ui.SecondaryButton("导入病历 / 备份", async (_, _) => await ImportAsync(), Ico.Import));
        dataButtons.Children.Add(Ui.SecondaryButton("打开数据文件夹", (_, _) =>
        {
            try { Process.Start(new ProcessStartInfo("explorer.exe", Store.DataDir) { UseShellExecute = true }); }
            catch (Exception e) { ShowToast("无法打开数据文件夹：" + e.Message, InfoBarSeverity.Error); }
        }, Ico.Folder));
        stack.Children.Add(dataButtons);
        stack.Children.Add(Ui.Caption("备份文件包含全部病历及患者信息，请妥善保管。导出的「病历文件」可在 Android 与 Windows 端之间互相导入，同一病历按更新时间保留较新版本。病历默认保存在本机，卸载应用不会自动删除上述目录，请定期备份。"));
        return Ui.Card(stack, 22);
    }

    private UIElement BuildUpdateCard()
    {
        var stack = new StackPanel { Spacing = 10 };
        stack.Children.Add(Ui.Caption($"当前版本 {UpdateService.DisplayVersion} · 更新服务 release.878624.xyz · 应用 ID：easycase"));

        var channelRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 12 };
        channelRow.Children.Add(new TextBlock { Text = "更新渠道", FontSize = 14, Foreground = Ui.Brush("M3OnSurfaceBrush"), VerticalAlignment = VerticalAlignment.Center, Width = 96 });
        var channelBox = new ComboBox { Width = 220, CornerRadius = new CornerRadius(10) };
        channelBox.Items.Add(new ComboBoxItem { Content = "正式版（stable）", Tag = "stable" });
        channelBox.Items.Add(new ComboBoxItem { Content = "测试版（beta）", Tag = "beta" });
        channelBox.SelectedIndex = Store.Settings.UpdateChannel == "beta" ? 1 : 0;
        var channelHint = Ui.Caption(Store.Settings.UpdateChannel == "beta"
            ? "测试版会优先获得新功能，但稳定性可能不如正式版；可随时切回正式版。"
            : "正式版经过完整测试，适合日常使用；切换到测试版可提前体验新功能。");
        channelBox.SelectionChanged += (_, _) =>
        {
            if (_building) return;
            if (channelBox.SelectedItem is not ComboBoxItem { Tag: string ch }) return;
            Store.SaveUpdatePrefs(ch, Store.Settings.AutoCheckUpdate);
            channelHint.Text = ch == "beta"
                ? "测试版会优先获得新功能，但稳定性可能不如正式版；可随时切回正式版。"
                : "正式版经过完整测试，适合日常使用；切换到测试版可提前体验新功能。";
        };
        channelRow.Children.Add(channelBox);
        stack.Children.Add(channelRow);
        stack.Children.Add(channelHint);

        var autoRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 12 };
        var autoTexts = new StackPanel { Spacing = 1, VerticalAlignment = VerticalAlignment.Center, Width = 520 };
        autoTexts.Children.Add(new TextBlock { Text = "启动时自动检查更新", FontSize = 14, Foreground = Ui.Brush("M3OnSurfaceBrush") });
        autoTexts.Children.Add(Ui.Caption("发现新版本时弹窗提示；下载后自动校验 SHA-256 并覆盖安装后重启，病历数据保存在本机不受影响。"));
        autoRow.Children.Add(autoTexts);
        var autoSwitch = new ToggleSwitch { IsOn = Store.Settings.AutoCheckUpdate, OnContent = "", OffContent = "" };
        autoSwitch.Toggled += (_, _) =>
        {
            if (_building) return;
            Store.SaveUpdatePrefs(Store.Settings.UpdateChannel, autoSwitch.IsOn);
        };
        autoRow.Children.Add(autoSwitch);
        stack.Children.Add(autoRow);

        var buttons = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 10 };
        buttons.Children.Add(Ui.PrimaryButton("检查更新", async (_, _) => await UpdateDialog.CheckAsync(silent: false), Ico.Refresh));
        buttons.Children.Add(Ui.Caption("版本号格式：主版本.次版本.修订（YYYYMMDD当日序号），例如 0.3.8(20261228009)"));
        stack.Children.Add(buttons);
        return Ui.Card(stack, 22);
    }

    private UIElement BuildLogsDetail()
    {
        var stack = new StackPanel { Spacing = 10 };
        stack.Children.Add(Ui.Caption("记录设备信息、运行状态与用户操作；姓名、手机号、身份证号、API Key、密码、Token 与病历正文等敏感信息已自动脱敏。"));
        var box = new TextBox
        {
            IsReadOnly = true,
            AcceptsReturn = true,
            TextWrapping = TextWrapping.Wrap,
            FontFamily = new FontFamily("Consolas"),
            FontSize = 12,
            MinHeight = 240,
            MaxHeight = 440,
            Text = AppLog.ReadRecent(80_000),
        };
        ScrollViewer.SetHorizontalScrollBarVisibility(box, ScrollBarVisibility.Disabled);
        ScrollViewer.SetVerticalScrollBarVisibility(box, ScrollBarVisibility.Auto);
        stack.Children.Add(box);
        stack.Children.Add(Ui.Caption($"日志目录：{AppLog.LogDir} · 按天写入并自动轮转（单文件 2 MB，最多保留 7 个文件）。此处仅显示最近约 80 KB，完整日志可导出为 txt。"));
        var buttons = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 10 };
        buttons.Children.Add(Ui.PrimaryButton("刷新", (_, _) =>
        {
            box.Text = AppLog.ReadRecent(80_000);
            AppLog.Action("log_refresh");
        }, Ico.Refresh));
        buttons.Children.Add(Ui.SecondaryButton("复制日志", (_, _) =>
        {
            var text = AppLog.ExportText();
            Ui.CopyText(text);
            AppLog.Action("log_copy", $"chars={text.Length}");
            ShowToast("日志已复制到剪贴板。", InfoBarSeverity.Success);
        }, Ico.Copy));
        buttons.Children.Add(Ui.SecondaryButton("导出 txt", async (_, _) => await ExportLogsAsync(), Ico.Export));
        buttons.Children.Add(Ui.SecondaryButton("打开日志文件夹", (_, _) =>
        {
            try
            {
                Directory.CreateDirectory(AppLog.LogDir);
                Process.Start(new ProcessStartInfo("explorer.exe", AppLog.LogDir) { UseShellExecute = true });
                AppLog.Action("log_open_folder");
            }
            catch (Exception e)
            {
                AppLog.Error("AppLog", "open log folder failed", e);
                ShowToast("无法打开日志文件夹：" + e.Message, InfoBarSeverity.Error);
            }
        }, Ico.Folder));
        buttons.Children.Add(Ui.SecondaryButton("清空日志", async (_, _) => await ConfirmClearLogsAsync(box), Ico.Delete));
        stack.Children.Add(buttons);
        return Ui.Card(stack, 22);
    }

    private async Task ExportLogsAsync()
    {
        try
        {
            var text = AppLog.ExportText();
            AppLog.Action("log_export", $"chars={text.Length}");
            var saved = await Ui.PickSaveBytesAsync($"easycase-log-{RecordEngine.StampForFile()}.txt", "文本文件", ".txt", new UTF8Encoding(false).GetBytes(text));
            if (!string.IsNullOrEmpty(saved))
                ShowToast($"日志已导出：{saved}", InfoBarSeverity.Success);
        }
        catch (Exception e)
        {
            AppLog.Error("AppLog", "export failed", e);
            ShowToast("导出日志失败：" + e.Message, InfoBarSeverity.Error);
        }
    }

    private async Task ConfirmClearLogsAsync(TextBox box)
    {
        var root = App.MainWindow?.Content?.XamlRoot;
        if (root is null) return;
        var dialog = new ContentDialog
        {
            XamlRoot = root,
            Title = "清空运行日志？",
            Content = new TextBlock { Text = "将删除本机全部历史运行日志，清空后会重新记录一条操作日志。", TextWrapping = TextWrapping.Wrap },
            PrimaryButtonText = "清空",
            CloseButtonText = "取消",
            DefaultButton = ContentDialogButton.Close,
        };
        if (await dialog.ShowAsync() == ContentDialogResult.Primary)
        {
            AppLog.Clear();
            AppLog.Action("log_clear");
            box.Text = AppLog.ReadRecent(80_000);
            ShowToast("运行日志已清空。", InfoBarSeverity.Success);
        }
    }

    private UIElement BuildTermsDetail()
    {
        var stack = new StackPanel { Spacing = 10 };
        stack.Children.Add(Ui.Caption($"当前条款版本：{Store.Terms.Version} · 已同意版本：{(Store.Settings.TermsAcceptedVersion.Length > 0 ? Store.Settings.TermsAcceptedVersion : "未同意")}"));
        stack.Children.Add(TermsUi.BuildInline(Store.Terms, 0));
        return stack;
    }

    private static void OpenExternalUrl(string url)
    {
        try
        {
            System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo(url) { UseShellExecute = true });
        }
        catch (Exception e)
        {
            AppLog.Error("About", "open external url failed", e);
        }
    }

    private UIElement BuildAboutCard()
    {
        const string repoUrl = "https://github.com/TheTianQiong/EasyCaseForMedicalStudent";
        const string releaseUrl = "https://release.878624.xyz/easycase";
        const string issuesUrl = "https://github.com/TheTianQiong/EasyCaseForMedicalStudent/issues";
        const string authorUrl = "https://github.com/TheTianQiong";
        var stack = new StackPanel { Spacing = 8 };
        stack.Children.Add(Ui.Caption($"Windows 桌面版 v{UpdateService.DisplayVersion} · 模板库 {Store.Catalog.UpdatedAt} · {Store.Catalog.Templates.Count} 个科室模板"));
        stack.Children.Add(Ui.Body("面向医学生与规培医师的病历采集与质控训练工具：按科室模板采集病史、问诊清单与体格检查，内置规则自动检查，并可通过自备 API Key 使用 AI 审核、补全、润色、问答与现病史智能问诊。"));
        stack.Children.Add(Ui.Label("项目信息"));
        stack.Children.Add(new TextBlock
        {
            Text = $"项目名称：易病历 EasyCase（Android / Windows）\n项目仓库：{repoUrl}\n发布页面：{releaseUrl}\n问题反馈：{issuesUrl}",
            FontSize = 12.5, LineHeight = 20, Foreground = Ui.Brush("M3TextSecondaryBrush"), TextWrapping = TextWrapping.Wrap,
            IsTextSelectionEnabled = true,
        });
        var projectButtons = new WrapPanel { HorizontalSpacing = 8, VerticalSpacing = 6 };
        projectButtons.Children.Add(Ui.SecondaryButton("GitHub 仓库", (_, _) => OpenExternalUrl(repoUrl), Ico.Share));
        projectButtons.Children.Add(Ui.SecondaryButton("发布页", (_, _) => OpenExternalUrl(releaseUrl), Ico.Share));
        projectButtons.Children.Add(Ui.SecondaryButton("问题反馈", (_, _) => OpenExternalUrl(issuesUrl), Ico.Share));
        stack.Children.Add(projectButtons);
        stack.Children.Add(Ui.Label("作者信息"));
        stack.Children.Add(new TextBlock
        {
            Text = $"作者：TheTianQiong（天穹）\nGitHub 主页：{authorUrl}",
            FontSize = 12.5, LineHeight = 20, Foreground = Ui.Brush("M3TextSecondaryBrush"), TextWrapping = TextWrapping.Wrap,
            IsTextSelectionEnabled = true,
        });
        var authorButtons = new WrapPanel { HorizontalSpacing = 8, VerticalSpacing = 6 };
        authorButtons.Children.Add(Ui.SecondaryButton("作者 GitHub 主页", (_, _) => OpenExternalUrl(authorUrl), Ico.Person));
        stack.Children.Add(authorButtons);
        stack.Children.Add(Ui.SecondaryButton("查看用户使用条款", (_, _) => OpenCategory(SettingsCategory.Terms), Ico.Document));
        stack.Children.Add(Ui.Caption($"已同意条款版本：{(Store.Settings.TermsAcceptedVersion.Length > 0 ? Store.Settings.TermsAcceptedVersion : "未同意")}"));
        stack.Children.Add(Ui.SoftPanel(
            Ui.Body("免责声明：本工具用于医学教学与病历书写训练，不替代医院电子病历系统、上级医师诊疗决策及临床规范。AI 生成内容可能不准确，必须逐项核实后使用；临床警示仅作提醒，危急情况请立即按临床规范处置。", "M3Caption"),
            Ui.Brush("M3SurfaceVariantBrush"), 12, 14));
        return Ui.Card(stack, 22);
    }

    private async Task ExportBackupAsync()
    {
        try
        {
            var name = $"easycase-backup-{RecordEngine.StampForFile()}.json";
            var saved = await Ui.PickSaveTextAsync(name, Store.ExportBackupJson());
            if (saved is not null) ShowToast($"备份已导出：{saved}（{Store.Records.Count} 份病历）", InfoBarSeverity.Success);
        }
        catch (Exception e)
        {
            ShowToast("导出失败：" + e.Message, InfoBarSeverity.Error);
        }
    }

    private async Task ImportAsync()
    {
        try
        {
            var text = await Ui.PickOpenTextAsync();
            if (text is null) return;
            var result = Store.ImportJson(text);
            ShowToast(result.Message, result.Added + result.Updated > 0 ? InfoBarSeverity.Success : InfoBarSeverity.Warning);
        }
        catch (Exception e)
        {
            ShowToast("读取失败：" + e.Message, InfoBarSeverity.Error);
        }
    }

    private void ShowToast(string message, InfoBarSeverity severity)
    {
        if (_toast is null) return;
        _toast.Severity = severity;
        _toast.Title = severity switch { InfoBarSeverity.Error => "操作失败", InfoBarSeverity.Warning => "提示", _ => "完成" };
        _toast.Message = message;
        _toast.IsOpen = true;
    }
}
