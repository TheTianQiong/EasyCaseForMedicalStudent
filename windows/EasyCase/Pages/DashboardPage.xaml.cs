using EasyCase.Core;
using Microsoft.UI.Dispatching;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Windows.UI;

namespace EasyCase.Pages;

public sealed partial class DashboardPage : Page
{
    private readonly StackPanel _recentHost = new() { Spacing = 10 };
    private TextBox? _searchBox;
    private string _query = "";
    private InfoBar? _toast;
    private DispatcherQueueTimer? _toastTimer;

    private AppStore Store => App.Store;

    public DashboardPage()
    {
        InitializeComponent();
        Loaded += (_, _) => Build();
    }

    private void Build()
    {
        Root.Children.Clear();
        Root.Children.Add(BuildToast());
        Root.Children.Add(BuildHeader());
        Root.Children.Add(BuildHero());
        Root.Children.Add(BuildQuickStart());
        Root.Children.Add(BuildRecentHeader());
        Root.Children.Add(_recentHost);
        Root.Children.Add(BuildPrivacyNote());
        BuildRecent();
    }

    private InfoBar BuildToast()
    {
        _toast = new InfoBar { IsOpen = false, IsClosable = true, Severity = InfoBarSeverity.Informational };
        return _toast;
    }

    private void ShowToast(string message, InfoBarSeverity severity = InfoBarSeverity.Success)
    {
        if (_toast is null) return;
        _toast.Severity = severity;
        _toast.Title = severity == InfoBarSeverity.Error ? "操作未完成" : "提示";
        _toast.Message = message;
        _toast.IsOpen = true;
        _toastTimer ??= Microsoft.UI.Dispatching.DispatcherQueue.GetForCurrentThread().CreateTimer();
        _toastTimer.Interval = TimeSpan.FromSeconds(6);
        _toastTimer.IsRepeating = false;
        _toastTimer.Tick -= ToastTimer_Tick;
        _toastTimer.Tick += ToastTimer_Tick;
        _toastTimer.Stop();
        _toastTimer.Start();
    }

    private void ToastTimer_Tick(DispatcherQueueTimer sender, object args)
    {
        sender.Stop();
        if (_toast is not null) _toast.IsOpen = false;
    }

    private UIElement BuildHeader()
    {
        var grid = Ui.Columns((1, GridUnitType.Star), (0, GridUnitType.Auto));
        var title = new StackPanel { Spacing = 2 };
        var hour = DateTime.Now.Hour;
        var greeting = hour < 6 ? "夜深了" : hour < 12 ? "上午好" : hour < 18 ? "下午好" : "晚上好";
        title.Children.Add(Ui.Caption($"{greeting} · {DateTime.Now:yyyy年M月d日 dddd}"));
        title.Children.Add(Ui.Txt("工作台", "M3PageTitle"));
        title.Children.Add(Ui.Caption("采集规范大病历、核对问诊清单，并用自动检查与 AI 助手审核、补全、润色病历。"));
        grid.Children.Add(title);

        var actions = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 10, VerticalAlignment = VerticalAlignment.Center };
        actions.Children.Add(Ui.SecondaryButton("导入病历 / 备份", async (_, _) => await ImportAsync(), Ico.Import));
        actions.Children.Add(Ui.PrimaryButton("新建病历", (_, _) => App.MainWindow?.Navigate("templates"), Ico.Add));
        Grid.SetColumn(actions, 1);
        grid.Children.Add(actions);
        return grid;
    }

    private UIElement BuildHero()
    {
        var gradient = new LinearGradientBrush { StartPoint = new Windows.Foundation.Point(0, 0), EndPoint = new Windows.Foundation.Point(1, 1) };
        gradient.GradientStops.Add(new GradientStop { Color = Ui.ParseColor("#0F766E"), Offset = 0 });
        gradient.GradientStops.Add(new GradientStop { Color = Ui.ParseColor("#0E7490"), Offset = 1 });
        var hero = new Border { CornerRadius = new CornerRadius(26), Background = gradient, Padding = new Thickness(28, 24, 28, 24) };
        var grid = Ui.Columns((1.35, GridUnitType.Star), (1, GridUnitType.Star));
        grid.ColumnSpacing = 24;

        var left = new StackPanel { Spacing = 10, VerticalAlignment = VerticalAlignment.Center };
        left.Children.Add(new TextBlock { Text = "EASY CASE · 临床病历采集", FontSize = 11, FontWeight = FontWeights.SemiBold, Foreground = new SolidColorBrush(Color.FromArgb(200, 255, 255, 255)) });
        left.Children.Add(new TextBlock { Text = "规范大病历，从第一份采集开始", FontSize = 28, FontWeight = FontWeights.Bold, Foreground = new SolidColorBrush(Microsoft.UI.Colors.White), TextWrapping = TextWrapping.Wrap });
        left.Children.Add(new TextBlock
        {
            Text = "按 12 个科室模板完成病史与查体采集，内置问诊清单、专科查体、红旗预警、离线自动检查，以及可自备 API Key 的 AI 审核、补全、润色与问答。",
            FontSize = 13.5, LineHeight = 21, TextWrapping = TextWrapping.Wrap,
            Foreground = new SolidColorBrush(Color.FromArgb(226, 255, 255, 255)),
        });
        var leftButtons = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 10, Margin = new Thickness(0, 4, 0, 0) };
        var newBtn = new Button
        {
            Content = new StackPanel
            {
                Orientation = Orientation.Horizontal, Spacing = 6,
                Children =
                {
                    new FontIcon { Glyph = Ico.Add, FontSize = 14, Foreground = Ui.Solid("#0F766E") },
                    new TextBlock { Text = "开始新病历", FontWeight = FontWeights.SemiBold, Foreground = Ui.Solid("#0F766E") },
                },
            },
            Background = new SolidColorBrush(Microsoft.UI.Colors.White),
            BorderThickness = new Thickness(0),
            CornerRadius = new CornerRadius(12),
            Padding = new Thickness(16, 9, 16, 9),
        };
        newBtn.Click += (_, _) => App.MainWindow?.Navigate("templates");
        leftButtons.Children.Add(newBtn);
        left.Children.Add(leftButtons);
        grid.Children.Add(left);

        var total = Store.Records.Count;
        var completed = Store.Records.Count(r => r.Status == "completed");
        var right = new Border
        {
            Background = new SolidColorBrush(Color.FromArgb(34, 255, 255, 255)),
            CornerRadius = new CornerRadius(20),
            Padding = new Thickness(20, 18, 20, 18),
            VerticalAlignment = VerticalAlignment.Stretch,
        };
        var stats = new StackPanel { Spacing = 14, VerticalAlignment = VerticalAlignment.Center };
        stats.Children.Add(MetricRow("总病历", total.ToString(), "已保存的规范化病历"));
        stats.Children.Add(Ui.Divider());
        stats.Children.Add(MetricRow("草稿", (total - completed).ToString(), "仍在采集或待完善"));
        stats.Children.Add(Ui.Divider());
        stats.Children.Add(MetricRow("已完成", completed.ToString(), "已标记完成的大病历"));
        right.Child = stats;
        Grid.SetColumn(right, 1);
        grid.Children.Add(right);
        hero.Child = grid;
        return hero;
    }

    private static UIElement MetricRow(string label, string value, string hint)
    {
        var grid = Ui.Columns((0, GridUnitType.Auto), (1, GridUnitType.Star));
        var number = new TextBlock { Text = value, FontSize = 30, FontWeight = FontWeights.Bold, Foreground = new SolidColorBrush(Microsoft.UI.Colors.White), MinWidth = 64, VerticalAlignment = VerticalAlignment.Center };
        grid.Children.Add(number);
        var stack = new StackPanel { Spacing = 0, VerticalAlignment = VerticalAlignment.Center };
        stack.Children.Add(new TextBlock { Text = label, FontSize = 14, FontWeight = FontWeights.SemiBold, Foreground = new SolidColorBrush(Microsoft.UI.Colors.White) });
        stack.Children.Add(new TextBlock { Text = hint, FontSize = 11.5, Foreground = new SolidColorBrush(Color.FromArgb(200, 255, 255, 255)) });
        Grid.SetColumn(stack, 1);
        grid.Children.Add(stack);
        return grid;
    }

    private UIElement BuildQuickStart()
    {
        var stack = new StackPanel { Spacing = 10 };
        var head = Ui.Columns((1, GridUnitType.Star), (0, GridUnitType.Auto));
        head.Children.Add(Ui.Txt("快速开始", "M3Headline"));
        var hint = Ui.Caption("点击科室直接新建病历");
        hint.VerticalAlignment = VerticalAlignment.Bottom;
        Grid.SetColumn(hint, 1);
        head.Children.Add(hint);
        stack.Children.Add(head);

        var wrap = new WrapPanel { HorizontalSpacing = 10, VerticalSpacing = 10 };
        foreach (var tpl in Store.Catalog.Templates)
        {
            var captured = tpl;
            var content = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 10 };
            content.Children.Add(Ui.Avatar(tpl.Accent, tpl.ShortName, 38));
            var texts = new StackPanel { Spacing = 0, VerticalAlignment = VerticalAlignment.Center };
            texts.Children.Add(new TextBlock { Text = tpl.ShortName, FontSize = 14, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnSurfaceBrush") });
            texts.Children.Add(new TextBlock { Text = tpl.Name, FontSize = 11.5, Foreground = Ui.Brush("M3TextSecondaryBrush") });
            content.Children.Add(texts);
            var button = new Button
            {
                Content = content,
                Background = Ui.Brush("M3CardBrush"),
                BorderBrush = Ui.Brush("M3OutlineSoftBrush"),
                BorderThickness = new Thickness(1),
                CornerRadius = new CornerRadius(16),
                Padding = new Thickness(12, 10, 16, 10),
                MinWidth = 150,
            };
            ToolTipService.SetToolTip(button, tpl.Description);
            button.Click += (_, _) =>
            {
                Store.CreateRecord(captured.Id);
                App.MainWindow?.OpenEditor();
            };
            wrap.Children.Add(button);
        }
        stack.Children.Add(wrap);
        return stack;
    }

    private UIElement BuildRecentHeader()
    {
        var grid = Ui.Columns((1, GridUnitType.Star), (0, GridUnitType.Auto));
        var title = Ui.Txt("最近病历", "M3Headline");
        title.VerticalAlignment = VerticalAlignment.Center;
        grid.Children.Add(title);
        _searchBox = new TextBox
        {
            Text = _query,
            PlaceholderText = "搜索姓名、模板、主诉或诊断",
            Width = 300,
            CornerRadius = new CornerRadius(12),
            FontSize = 13,
        };
        _searchBox.TextChanged += (_, _) =>
        {
            _query = _searchBox.Text;
            BuildRecent();
        };
        Grid.SetColumn(_searchBox, 1);
        grid.Children.Add(_searchBox);
        return grid;
    }

    private void BuildRecent()
    {
        _recentHost.Children.Clear();
        var sorted = Store.Records.OrderByDescending(r => r.UpdatedAt, StringComparer.Ordinal).ToList();
        var q = _query.Trim().ToLowerInvariant();
        var filtered = q.Length == 0
            ? sorted
            : sorted.Where(r =>
                r.Patient.Name.ToLowerInvariant().Contains(q) ||
                r.TemplateName.ToLowerInvariant().Contains(q) ||
                RecordEngine.ValueOf(r.Values, "chief.complaint").ToLowerInvariant().Contains(q) ||
                RecordEngine.ValueOf(r.Values, "diag.primary").ToLowerInvariant().Contains(q)).ToList();

        if (filtered.Count == 0)
        {
            var empty = new StackPanel { Spacing = 8, HorizontalAlignment = HorizontalAlignment.Center, Padding = new Thickness(24) };
            empty.Children.Add(new FontIcon { Glyph = Ico.Document, FontSize = 34, Foreground = Ui.Brush("M3PrimaryBrush"), HorizontalAlignment = HorizontalAlignment.Center });
            empty.Children.Add(new TextBlock { Text = sorted.Count > 0 ? "没有匹配的病历" : "还没有病历", FontSize = 17, FontWeight = FontWeights.SemiBold, HorizontalAlignment = HorizontalAlignment.Center, Foreground = Ui.Brush("M3OnSurfaceBrush") });
            empty.Children.Add(new TextBlock
            {
                Text = sorted.Count > 0 ? "换个关键词试试，或清空搜索框。" : "从上方「快速开始」选择科室，或点击「新建病历」浏览各科室模板与问诊清单。",
                FontSize = 13, Foreground = Ui.Brush("M3TextSecondaryBrush"), TextWrapping = TextWrapping.Wrap,
                TextAlignment = TextAlignment.Center, MaxWidth = 520,
            });
            if (sorted.Count == 0)
            {
                var browse = Ui.PrimaryButton("浏览科室模板", (_, _) => App.MainWindow?.Navigate("templates"), Ico.Document);
                browse.HorizontalAlignment = HorizontalAlignment.Center;
                browse.Margin = new Thickness(0, 6, 0, 0);
                empty.Children.Add(browse);
            }
            _recentHost.Children.Add(Ui.Card(empty, 26));
            return;
        }
        foreach (var rec in filtered) _recentHost.Children.Add(BuildRecordCard(rec));
    }

    private UIElement BuildRecordCard(CaseRecord record)
    {
        var template = Store.TemplateFor(record.TemplateId);
        var progress = template is null ? new TemplateProgress() : RecordEngine.Progress(record, template);
        var accent = template?.Accent ?? "#0F766E";
        var name = string.IsNullOrWhiteSpace(record.Patient.Name) ? "未命名患者" : record.Patient.Name;
        var gender = record.Patient.Gender switch { "male" => "男", "female" => "女", "other" => "其他", _ => "性别未填" };
        var unit = record.Patient.AgeUnit switch { "month" => "月", "day" => "天", _ => "岁" };
        var age = string.IsNullOrWhiteSpace(record.Patient.Age) ? "年龄未填" : record.Patient.Age + unit;
        var chief = RecordEngine.ValueOf(record.Values, "chief.complaint").Trim();
        var diag = RecordEngine.ValueOf(record.Values, "diag.primary").Trim();
        var preview = chief.Length > 0 ? chief : diag.Length > 0 ? diag.Split('\n')[0] : "尚未填写主诉";
        var completed = record.Status == "completed";

        var card = new Border
        {
            Background = Ui.Brush("M3CardBrush"),
            BorderBrush = Ui.Brush("M3OutlineSoftBrush"),
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(18),
            Padding = new Thickness(16, 14, 12, 14),
        };
        var grid = Ui.Columns((0, GridUnitType.Auto), (1, GridUnitType.Star), (210, GridUnitType.Pixel), (0, GridUnitType.Auto));
        grid.ColumnSpacing = 14;
        var avatar = Ui.Avatar(accent, template?.ShortName ?? "医", 44);
        avatar.VerticalAlignment = VerticalAlignment.Top;
        grid.Children.Add(avatar);

        var middle = new StackPanel { Spacing = 3 };
        var nameRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
        nameRow.Children.Add(new TextBlock { Text = name, FontSize = 16, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnSurfaceBrush"), MaxLines = 1, TextTrimming = TextTrimming.CharacterEllipsis });
        nameRow.Children.Add(completed
            ? Ui.Chip("已完成", Ui.Brush("M3SuccessContainerBrush"), Ui.Brush("M3SuccessBrush"))
            : Ui.Chip("草稿", Ui.Brush("M3SecondaryContainerBrush"), Ui.Brush("M3OnSecondaryContainerBrush")));
        middle.Children.Add(nameRow);
        middle.Children.Add(Ui.CaptionOn($"{record.TemplateName} · {gender} · {age}", Ui.Brush("M3TextSecondaryBrush")));
        middle.Children.Add(new TextBlock { Text = preview, FontSize = 12.5, Foreground = Ui.Brush("M3TextSecondaryBrush"), TextTrimming = TextTrimming.CharacterEllipsis, MaxLines = 1, Margin = new Thickness(0, 3, 0, 0) });
        middle.Children.Add(Ui.CaptionOn($"最近修改：{FormatUpdated(record.UpdatedAt)} · 问诊重点 {progress.HighDone}/{progress.HighTotal} · 问诊清单 {progress.ChecklistDone}/{progress.ChecklistTotal}", Ui.Brush("M3TextSecondaryBrush")));
        Grid.SetColumn(middle, 1);
        grid.Children.Add(middle);

        var progStack = new StackPanel { Spacing = 5, VerticalAlignment = VerticalAlignment.Center };
        var progTop = Ui.Columns((1, GridUnitType.Star), (0, GridUnitType.Auto));
        progTop.Children.Add(Ui.CaptionOn($"必填 {progress.RequiredDone}/{progress.RequiredTotal}", Ui.Brush("M3TextSecondaryBrush")));
        var pct = new TextBlock { Text = $"{progress.Percent}%", FontSize = 12.5, FontWeight = FontWeights.SemiBold, Foreground = completed ? Ui.Brush("M3SuccessBrush") : Ui.Brush("M3OnSurfaceBrush") };
        Grid.SetColumn(pct, 1);
        progTop.Children.Add(pct);
        progStack.Children.Add(progTop);
        progStack.Children.Add(Ui.Progress(progress.RequiredRatio, 6, completed ? Ui.Brush("M3SuccessBrush") : Ui.Brush("M3PrimaryBrush")));
        Grid.SetColumn(progStack, 2);
        grid.Children.Add(progStack);

        var actions = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 2, VerticalAlignment = VerticalAlignment.Center };
        actions.Children.Add(Ui.SecondaryButton("打开", (_, _) =>
        {
            Store.OpenRecord(record.Id);
            App.MainWindow?.OpenEditor();
        }));
        actions.Children.Add(Ui.IconButton(Ico.Copy, "复制这份病历（勾选状态重置）", (_, _) =>
        {
            Store.DuplicateRecord(record.Id);
            Build();
            ShowToast($"已复制「{name}」的病历，新病历已置顶");
        }));
        actions.Children.Add(Ui.IconButton(Ico.Delete, "删除病历", async (_, _) =>
        {
            var ok = await Ui.ConfirmAsync("删除病历？", $"将永久删除「{name}」这份病历且无法恢复。建议先导出备份。", "删除", danger: true);
            if (!ok) return;
            Store.DeleteRecord(record.Id);
            Build();
            ShowToast($"已删除「{name}」的病历", InfoBarSeverity.Informational);
        }));
        Grid.SetColumn(actions, 3);
        grid.Children.Add(actions);
        card.Child = grid;
        return card;
    }

    private static string FormatUpdated(string iso)
    {
        if (string.IsNullOrWhiteSpace(iso)) return "—";
        if (DateTime.TryParse(iso, null, System.Globalization.DateTimeStyles.AdjustToUniversal | System.Globalization.DateTimeStyles.AssumeUniversal, out var dt))
            return dt.ToLocalTime().ToString("MM-dd HH:mm");
        return iso.Length >= 16 ? iso[..16].Replace('T', ' ') : iso;
    }

    private static UIElement BuildPrivacyNote()
    {
        var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, Margin = new Thickness(2, 4, 0, 0) };
        row.Children.Add(Ui.Glyph(Ico.Info, 13, Ui.Brush("M3TextSecondaryBrush")));
        row.Children.Add(new TextBlock
        {
            Text = "病历仅保存在本机 %LOCALAPPDATA%\\EasyCase，支持导出 .json 备份与 Android 端互导。使用 AI 功能时会隐去患者姓名、住址、科室病区、床号与记录者。",
            FontSize = 11.5, Foreground = Ui.Brush("M3TextSecondaryBrush"), TextWrapping = TextWrapping.Wrap, MaxWidth = 980,
        });
        return row;
    }

    private async Task ImportAsync()
    {
        try
        {
            var text = await Ui.PickOpenTextAsync();
            if (text is null) return;
            var result = Store.ImportJson(text);
            Build();
            ShowToast(result.Message, result.Added + result.Updated > 0 ? InfoBarSeverity.Success : InfoBarSeverity.Warning);
        }
        catch (Exception e)
        {
            AppLog.Error("Data", "import read failed", e);
            ShowToast("读取失败：" + e.Message, InfoBarSeverity.Error);
        }
    }
}
