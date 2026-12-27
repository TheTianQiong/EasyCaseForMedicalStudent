using System.Diagnostics;
using EasyCase.Core;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;

namespace EasyCase.Pages;

public sealed partial class SettingsPage : Page
{
    private InfoBar? _toast;
    private ComboBox _presetBox = null!;
    private TextBox _baseUrlBox = null!;
    private TextBox _modelBox = null!;
    private PasswordBox _keyBox = null!;
    private Slider _temperature = null!;
    private TextBlock _temperatureText = null!;
    private TextBlock _presetNote = null!;
    private TextBlock _testResult = null!;
    private Button _testButton = null!;
    private ComboBox _themeBox = null!;
    private bool _building;
    private AppSettings? _overrideSettings;
    private string? _overrideKey;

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

        var header = new StackPanel { Spacing = 2 };
        header.Children.Add(Ui.Txt("设置", "M3PageTitle"));
        header.Children.Add(Ui.Caption("AI 助手 · 外观 · 数据备份 · 关于"));
        Root.Children.Add(header);

        var settings = _overrideSettings ?? Store.Settings;
        var key = _overrideKey ?? Store.ApiKey;
        _overrideSettings = null;
        _overrideKey = null;

        Root.Children.Add(BuildAiCard(settings, key));
        Root.Children.Add(BuildUpdateCard());
        Root.Children.Add(BuildDataCard());
        Root.Children.Add(BuildAboutCard());
        _building = false;
    }

    private UIElement BuildAiCard(AppSettings settings, string key)
    {
        var stack = new StackPanel { Spacing = 10 };
        stack.Children.Add(Ui.Txt("AI 助手", "M3Headline"));
        stack.Children.Add(Ui.Caption("支持任意 OpenAI 兼容的 /chat/completions 接口。配置后可在病历编辑页使用 AI 审核、补全、润色与问答。"));

        stack.Children.Add(Ui.SoftPanel(
            Ui.Body("隐私提示：使用 AI 审核、补全、润色或问答时，会将去标识化后的病历文本发送给你选择的模型服务（不发送患者姓名、住址、科室病区、床号、记录者）。请遵守所在医院/学校的数据管理规定，勿记录不必要的敏感身份信息。", "M3Caption"),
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
        stack.Children.Add(Ui.Caption("Key 使用 Windows DPAPI（当前用户）加密后保存在 %LOCALAPPDATA%\\EasyCase\\secrets.dat，不会写入备份文件或上传到其他位置。"));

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
            var value = Math.Round(_temperature.Value, 1);
            _temperatureText.Text = value.ToString("0.0");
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
        var theme = (_themeBox?.SelectedItem as ComboBoxItem)?.Tag as string ?? Store.Settings.Theme;
        return new AppSettings
        {
            PresetId = presetId,
            BaseUrl = _baseUrlBox.Text.Trim(),
            Model = _modelBox.Text.Trim(),
            Temperature = Math.Round(_temperature.Value, 1),
            Theme = theme,
            UpdateChannel = Store.Settings.UpdateChannel,
            AutoCheckUpdate = Store.Settings.AutoCheckUpdate,
        };
    }

    private void Save()
    {
        var settings = ReadForm();
        Store.SaveSettings(settings, _keyBox.Password);
        ShowToast("AI 设置已保存。" + (string.IsNullOrWhiteSpace(_keyBox.Password) ? "当前尚未填写 API Key，仅可使用本地自动检查。" : "可在病历编辑页右侧 AI 面板中测试使用。"), InfoBarSeverity.Success);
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
        try
        {
            var reply = await AiClient.TestAsync(settings, key);
            _testResult.Text = $"连接成功，模型回复：{reply.Trim()}";
            _testResult.Foreground = Ui.Brush("M3SuccessBrush");
        }
        catch (Exception e)
        {
            _testResult.Text = "连接失败：" + e.Message;
            _testResult.Foreground = Ui.Brush("M3ErrorBrush");
        }
        finally
        {
            _testButton.IsEnabled = true;
        }
    }

    private UIElement BuildUpdateCard()
    {
        var stack = new StackPanel { Spacing = 10 };
        stack.Children.Add(Ui.Txt("版本与更新", "M3Headline"));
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
        buttons.Children.Add(Ui.Caption("版本号格式：主版本.次版本.修订（YYYYMMDD当日序号），例如 0.1.0(20261227001)"));
        stack.Children.Add(buttons);
        return Ui.Card(stack, 22);
    }

    private UIElement BuildDataCard()
    {
        var stack = new StackPanel { Spacing = 10 };
        stack.Children.Add(Ui.Txt("外观与数据管理", "M3Headline"));
        stack.Children.Add(Ui.Caption($"本机共保存 {Store.Records.Count} 份病历 · 数据目录：{Store.DataDir}"));

        var themeRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 12 };
        themeRow.Children.Add(new TextBlock { Text = "界面主题", FontSize = 14, Foreground = Ui.Brush("M3OnSurfaceBrush"), VerticalAlignment = VerticalAlignment.Center, Width = 96 });
        _themeBox = new ComboBox { Width = 180, CornerRadius = new CornerRadius(10) };
        _themeBox.Items.Add(new ComboBoxItem { Content = "跟随系统", Tag = "system" });
        _themeBox.Items.Add(new ComboBoxItem { Content = "浅色", Tag = "light" });
        _themeBox.Items.Add(new ComboBoxItem { Content = "深色", Tag = "dark" });
        var themeIdx = Store.Settings.Theme switch { "light" => 1, "dark" => 2, _ => 0 };
        _themeBox.SelectedIndex = themeIdx;
        _themeBox.SelectionChanged += (_, _) =>
        {
            if (_building) return;
            if (_themeBox.SelectedItem is not ComboBoxItem { Tag: string theme }) return;
            var draft = ReadForm();
            draft.Theme = theme;
            _overrideSettings = draft;
            _overrideKey = _keyBox.Password;
            Store.SaveTheme(theme);
            App.MainWindow?.ApplyTheme(theme);
            Build();
        };
        themeRow.Children.Add(_themeBox);
        themeRow.Children.Add(Ui.Caption("切换后立即生效并重建界面。"));
        stack.Children.Add(themeRow);

        stack.Children.Add(Ui.Divider());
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

    private UIElement BuildAboutCard()
    {
        var stack = new StackPanel { Spacing = 8 };
        stack.Children.Add(Ui.Txt("关于易病历 EasyCase", "M3Headline"));
        stack.Children.Add(Ui.Caption($"Windows 桌面版 v{UpdateService.DisplayVersion} · 模板库 {Store.Catalog.UpdatedAt} · {Store.Catalog.Templates.Count} 个科室模板"));
        stack.Children.Add(Ui.Body("面向医学生与规培医师的病历采集与质控训练工具：按科室模板采集病史、问诊清单与体格检查，内置规则自动检查，并可通过自备 API Key 使用 AI 审核、补全、润色与问答。"));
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
            if (result.Added + result.Updated > 0)
            {
                _overrideSettings = ReadForm();
                _overrideKey = _keyBox.Password;
                Build();
            }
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
