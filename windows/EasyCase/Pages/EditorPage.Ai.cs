using EasyCase.Core;
using Microsoft.UI.Dispatching;
using Microsoft.UI.Input;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Windows.System;
using Windows.UI;
using Windows.UI.Core;
using DispatcherQueueTimer = Microsoft.UI.Dispatching.DispatcherQueueTimer;

namespace EasyCase.Pages;

public sealed partial class EditorPage
{
    private AiReport? _aiReport;
    private bool _aiStale;
    private string _aiBusy = "";
    private string _aiError = "";
    private readonly List<ChatTurn> _chat = new();
    private int _aiTab;
    private bool _aiShowLocal;
    private DispatcherQueueTimer? _aiRefreshTimer;
    private ScrollViewer? _chatScroll;

    private void MarkAiStale()
    {
        if (_aiReport is not null) _aiStale = true;
    }

    private void ScheduleAiRefresh()
    {
        if (_aiHost is null || _aiTab != 0 || _aiBusy.Length > 0) return;
        if (_aiRefreshTimer is null)
        {
            _aiRefreshTimer = Microsoft.UI.Dispatching.DispatcherQueue.GetForCurrentThread().CreateTimer();
            _aiRefreshTimer.Interval = TimeSpan.FromMilliseconds(550);
            _aiRefreshTimer.IsRepeating = false;
            _aiRefreshTimer.Tick += (_, _) =>
            {
                _aiRefreshTimer?.Stop();
                if (_aiTab == 0 && _aiBusy.Length == 0) RefreshAiPanel();
            };
        }
        _aiRefreshTimer.Stop();
        _aiRefreshTimer.Start();
    }

    // =====================================================================
    // AI panel shell
    // =====================================================================

    private void RefreshAiPanel()
    {
        if (_aiHost is null || _record is null || _template is null) return;
        _aiHost.Children.Clear();
        _aiHost.RowDefinitions.Clear();
        _aiHost.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        _aiHost.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });

        var header = BuildAiHeader();
        _aiHost.Children.Add(header);

        FrameworkElement content = _aiTab == 0 ? BuildAiReportTab() : BuildAiChatTab();
        Grid.SetRow(content, 1);
        _aiHost.Children.Add(content);
    }

    private UIElement BuildAiHeader()
    {
        var stack = new StackPanel { Spacing = 8, Margin = new Thickness(22, 20, 22, 0) };
        var titleRow = Ui.Columns((0, GridUnitType.Auto), (0, GridUnitType.Auto), (1, GridUnitType.Star), (0, GridUnitType.Auto), (0, GridUnitType.Auto));
        titleRow.ColumnSpacing = 8;
        var iconBadge = new Border
        {
            Width = 36, Height = 36, CornerRadius = new CornerRadius(12),
            Background = Ui.Brush("M3PrimaryContainerBrush"),
            VerticalAlignment = VerticalAlignment.Center,
            Child = new FontIcon { Glyph = Ico.Sparkle, FontSize = 17, Foreground = Ui.Brush("M3PrimaryBrush"), HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center },
        };
        titleRow.Children.Add(iconBadge);
        var title = new TextBlock { Text = "AI 助手", FontSize = 20, FontWeight = FontWeights.Bold, Foreground = Ui.Brush("M3OnSurfaceBrush"), VerticalAlignment = VerticalAlignment.Center, Margin = new Thickness(4, 0, 0, 0) };
        Grid.SetColumn(title, 1);
        titleRow.Children.Add(title);
        if (_aiReport is not null && _aiBusy.Length == 0)
        {
            var clear = Ui.GhostButton("清除 AI 结果", (_, _) =>
            {
                _aiReport = null;
                _aiStale = false;
                _aiError = "";
                _aiShowLocal = false;
                RefreshAiPanel();
                RefreshQuickActions();
            });
            clear.FontSize = 12;
            clear.Padding = new Thickness(8, 4, 8, 4);
            clear.VerticalAlignment = VerticalAlignment.Center;
            Grid.SetColumn(clear, 3);
            titleRow.Children.Add(clear);
        }
        var close = Ui.IconButton(Ico.Close, "关闭 AI 面板（Esc）", (_, _) =>
        {
            _aiVisible = false;
            ApplyAiVisibility();
        });
        close.VerticalAlignment = VerticalAlignment.Center;
        Grid.SetColumn(close, 4);
        titleRow.Children.Add(close);
        stack.Children.Add(titleRow);
        stack.Children.Add(new TextBlock
        {
            Text = "AI 会读取当前病历与模板质控要点，并自动隐去患者姓名、住址、科室病区、床号与记录者。生成内容需核对后使用。",
            FontSize = 12, LineHeight = 18, Foreground = Ui.Brush("M3TextSecondaryBrush"), TextWrapping = TextWrapping.Wrap,
        });
        var tabs = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, Margin = new Thickness(0, 6, 0, 10) };
        tabs.Children.Add(Ui.ChipButton("审核 · 补全 · 润色", _aiTab == 0, (_, _) => SwitchAiTab(0)));
        tabs.Children.Add(Ui.ChipButton("病历问答", _aiTab == 1, (_, _) => SwitchAiTab(1)));
        stack.Children.Add(tabs);
        stack.Children.Add(Ui.Divider());
        return stack;
    }

    private void SwitchAiTab(int tab)
    {
        _aiTab = tab;
        if (tab == 0) _aiError = "";
        RefreshAiPanel();
    }

    // =====================================================================
    // Review / complete / polish tab
    // =====================================================================

    private FrameworkElement BuildAiReportTab()
    {
        var hasKey = !string.IsNullOrWhiteSpace(Store.ApiKey);
        var busy = _aiBusy.Length > 0;
        var grid = new Grid { Margin = new Thickness(0, 6, 0, 0) };
        grid.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        grid.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });

        var top = new StackPanel { Spacing = 10, Margin = new Thickness(22, 10, 22, 10) };
        var modes = new WrapPanel { HorizontalSpacing = 8, VerticalSpacing = 6 };

        var reviewBtn = Ui.PrimaryButton(_aiBusy == AiPrompts.ModeReview ? "审核中…" : "审核病历", (_, _) => _ = RunAiAsync(AiPrompts.ModeReview));
        reviewBtn.IsEnabled = !busy && hasKey;
        modes.Children.Add(reviewBtn);
        var completeBtn = Ui.SecondaryButton(_aiBusy == AiPrompts.ModeComplete ? "补全中…" : "补全空白", (_, _) => _ = RunAiAsync(AiPrompts.ModeComplete));
        completeBtn.IsEnabled = !busy && hasKey;
        modes.Children.Add(completeBtn);
        var polishBtn = Ui.SecondaryButton(_aiBusy == AiPrompts.ModePolish ? "润色中…" : "润色文字", (_, _) => _ = RunAiAsync(AiPrompts.ModePolish));
        polishBtn.IsEnabled = !busy && hasKey;
        modes.Children.Add(polishBtn);
        if (_aiReport is not null && !busy)
        {
            modes.Children.Add(Ui.ActionChip(_aiShowLocal ? "查看 AI 结果" : "查看自动检查", (_, _) =>
            {
                _aiShowLocal = !_aiShowLocal;
                RefreshAiPanel();
            }));
        }
        top.Children.Add(modes);

        if (!hasKey)
        {
            var row = Ui.Columns((1, GridUnitType.Star), (0, GridUnitType.Auto));
            var msg = Ui.Body("尚未配置 AI 服务，仍可使用下方「自动检查」。", "M3Caption");
            msg.VerticalAlignment = VerticalAlignment.Center;
            msg.Foreground = Ui.Brush("M3OnTertiaryContainerBrush");
            row.Children.Add(msg);
            var go = Ui.GhostButton("去设置 AI", (_, _) =>
            {
                Store.CloseEditor();
                App.MainWindow?.Navigate("settings");
            });
            Grid.SetColumn(go, 1);
            row.Children.Add(go);
            top.Children.Add(Ui.SoftPanel(row, Ui.Brush("M3TertiaryContainerBrush"), 8, 12));
        }
        if (_aiError.Length > 0)
        {
            var err = Ui.Body(_aiError, "M3Caption");
            err.Foreground = Ui.Brush("M3ErrorBrush");
            top.Children.Add(Ui.SoftPanel(err, Ui.Brush("M3ErrorContainerBrush"), 10, 12));
        }
        if (busy)
        {
            var busyStack = new StackPanel { Spacing = 4 };
            var busyText = _aiBusy switch
            {
                AiPrompts.ModeReview => "AI 正在审核病历，请稍候…",
                AiPrompts.ModeComplete => "AI 正在补全空白项，请稍候…",
                AiPrompts.ModePolish => "AI 正在润色已填写内容，请稍候…",
                AiPrompts.ModeOcr => "AI 正在整理识别文字并完善病历，请稍候…",
                _ => "处理中…",
            };
            busyStack.Children.Add(new ProgressBar { IsIndeterminate = true, Height = 3 });
            busyStack.Children.Add(Ui.Caption(busyText));
            top.Children.Add(busyStack);
        }
        grid.Children.Add(top);

        var showingAi = !_aiShowLocal && _aiReport is not null;
        var report = showingAi ? _aiReport! : RecordEngine.LocalReport(_record!, _template!, Store.Catalog);
        var scroller = new ScrollViewer
        {
            Content = BuildReportView(report, showingAi),
            VerticalScrollBarVisibility = ScrollBarVisibility.Auto,
            HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled,
        };
        Grid.SetRow(scroller, 1);
        grid.Children.Add(scroller);
        return grid;
    }

    private UIElement BuildReportView(AiReport report, bool isAi)
    {
        var stack = new StackPanel { Spacing = 12, Margin = new Thickness(22, 10, 22, 28) };
        stack.Children.Add(BuildReportHeader(report));

        if (isAi && _aiStale)
        {
            var row = Ui.Columns((1, GridUnitType.Star), (0, GridUnitType.Auto));
            var msg = Ui.Body("病历在 AI 分析后有修改，当前结果可能已过期。", "M3Caption");
            msg.VerticalAlignment = VerticalAlignment.Center;
            msg.Foreground = Ui.Brush("M3OnTertiaryContainerBrush");
            row.Children.Add(msg);
            var redo = Ui.GhostButton("重新审核", (_, _) => _ = RunAiAsync(AiPrompts.ModeReview));
            redo.Foreground = Ui.Brush("M3OnTertiaryContainerBrush");
            Grid.SetColumn(redo, 1);
            row.Children.Add(redo);
            stack.Children.Add(Ui.SoftPanel(row, Ui.Brush("M3TertiaryContainerBrush"), 8, 12));
        }

        if (report.RedFlags.Count > 0) stack.Children.Add(BuildRedFlagsCard(report.RedFlags));

        if (report.Patches.Count > 0)
        {
            var head = Ui.Columns((1, GridUnitType.Star), (0, GridUnitType.Auto));
            var texts = new StackPanel { Spacing = 0 };
            texts.Children.Add(new TextBlock { Text = $"AI 修改建议（{report.Patches.Count}）", FontSize = 15, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnSurfaceBrush") });
            texts.Children.Add(Ui.Caption("应用只会修改对应字段，随后请逐项核对"));
            head.Children.Add(texts);
            var applyAll = Ui.GhostButton("全部应用", async (_, _) => await ApplyAllPatchesAsync());
            applyAll.VerticalAlignment = VerticalAlignment.Center;
            Grid.SetColumn(applyAll, 1);
            head.Children.Add(applyAll);
            stack.Children.Add(head);
            foreach (var patch in report.Patches) stack.Children.Add(BuildPatchCard(patch));
        }

        var otherIssues = report.Issues.Where(i => i.Severity != "critical" || !report.RedFlags.Contains(i.Message)).ToList();
        if (otherIssues.Count > 0)
        {
            stack.Children.Add(new TextBlock { Text = $"问题与建议（{otherIssues.Count}）", FontSize = 15, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnSurfaceBrush"), Margin = new Thickness(0, 2, 0, 0) });
            foreach (var issue in otherIssues) stack.Children.Add(BuildIssueCard(issue));
        }

        if (isAi && report.Mode == AiPrompts.ModeReview && otherIssues.Count == 0 && report.RedFlags.Count == 0 && report.Patches.Count == 0)
        {
            stack.Children.Add(Ui.SoftPanel(
                Ui.Body("AI 未提出额外问题。" + (report.Score <= 0 ? "模型未返回结构化结果，可查看上方说明或重试。" : ""), "M3Caption"),
                Ui.Brush("M3SuccessContainerBrush"), 10, 12));
        }
        if ((report.Mode == AiPrompts.ModeComplete || report.Mode == AiPrompts.ModePolish || report.Mode == AiPrompts.ModeOcr) && report.Patches.Count == 0)
        {
            stack.Children.Add(Ui.Caption("本次没有生成可应用的字段修改建议。"));
        }

        if (report.Differentials.Count > 0)
            stack.Children.Add(BuildBulletCard(isAi ? "鉴别诊断思路（AI）" : "鉴别诊断思路（模板）", report.Differentials, Ui.Brush("M3PrimaryBrush")));
        if (report.Questions.Count > 0)
            stack.Children.Add(BuildBulletCard(isAi ? "建议追问 / 核实" : "建议追问（问诊清单未确认项）", report.Questions, Ui.Brush("M3WarningBrush")));

        stack.Children.Add(Ui.Caption(isAi
            ? "以上内容由 AI 生成，仅供教学参考，必须由你核实后使用，不替代上级医师决策。"
            : "本地自动检查基于内置规则，不联网、不含生成式 AI 分析；配置 API Key 后可获得更深入的 AI 审核。"));
        return stack;
    }

    private static UIElement BuildReportHeader(AiReport report)
    {
        var isLocal = report.Source == "local";
        var title = isLocal ? "自动检查 · 本地规则"
            : report.Mode == AiPrompts.ModeReview ? "AI 审核结果"
            : report.Mode == AiPrompts.ModeComplete ? "AI 补全建议"
            : report.Mode == AiPrompts.ModePolish ? "AI 润色建议"
            : report.Mode == AiPrompts.ModeOcr ? "AI 拍照整理建议"
            : "AI 结果";
        var showScore = (isLocal || report.Mode == AiPrompts.ModeReview) &&
                        !(report.Source == "ai" && report.Score <= 0 && report.Issues.Count == 0);
        var grid = Ui.Columns((1, GridUnitType.Star), (0, GridUnitType.Auto));
        grid.ColumnSpacing = 12;
        var texts = new StackPanel { Spacing = 3, VerticalAlignment = VerticalAlignment.Center };
        texts.Children.Add(new TextBlock { Text = title, FontSize = 14.5, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnPrimaryContainerBrush") });
        var summary = new TextBlock { Text = report.Summary, FontSize = 12.5, LineHeight = 19, TextWrapping = TextWrapping.Wrap, Foreground = Ui.Brush("M3OnSurfaceBrush") };
        texts.Children.Add(summary);
        grid.Children.Add(texts);
        if (showScore)
        {
            var scoreBrush = Ui.ScoreBrush(report.Score);
            var color = scoreBrush is SolidColorBrush sb ? sb.Color : Ui.ParseColor("#0F766E");
            var circle = new Border
            {
                Width = 62, Height = 62, CornerRadius = new CornerRadius(31),
                Background = new SolidColorBrush(Color.FromArgb(40, color.R, color.G, color.B)),
                VerticalAlignment = VerticalAlignment.Center,
                Child = new StackPanel
                {
                    HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center, Spacing = -2,
                    Children =
                    {
                        new TextBlock { Text = report.Score.ToString(), FontSize = 21, FontWeight = FontWeights.Bold, Foreground = scoreBrush, HorizontalAlignment = HorizontalAlignment.Center },
                        new TextBlock { Text = "评分", FontSize = 10.5, Foreground = scoreBrush, HorizontalAlignment = HorizontalAlignment.Center },
                    },
                },
            };
            Grid.SetColumn(circle, 1);
            grid.Children.Add(circle);
        }
        return Ui.SoftPanel(grid, Ui.Brush("M3PrimaryContainerBrush"), 16, 18);
    }

    private static UIElement BuildRedFlagsCard(List<string> redFlags)
    {
        var stack = new StackPanel { Spacing = 7 };
        var head = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6 };
        head.Children.Add(Ui.Glyph(Ico.Warning, 15, Ui.Brush("M3ErrorBrush")));
        head.Children.Add(new TextBlock { Text = $"临床警示（{redFlags.Count}）", FontSize = 13.5, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3ErrorBrush") });
        stack.Children.Add(head);
        foreach (var flag in redFlags) stack.Children.Add(BulletLine(flag, Ui.Brush("M3ErrorBrush")));
        var border = new Border
        {
            Background = Ui.Brush("M3ErrorContainerBrush"), CornerRadius = new CornerRadius(16), Padding = new Thickness(15),
            BorderThickness = new Thickness(1), Child = stack,
        };
        if (Ui.Brush("M3ErrorBrush") is SolidColorBrush eb) border.BorderBrush = new SolidColorBrush(Color.FromArgb(70, eb.Color.R, eb.Color.G, eb.Color.B));
        return border;
    }

    private static StackPanel BulletLine(string text, Brush accent)
    {
        var row = new Grid { ColumnSpacing = 8 };
        row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        row.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        var dot = new Microsoft.UI.Xaml.Shapes.Ellipse { Width = 5, Height = 5, Margin = new Thickness(2, 7, 0, 0), VerticalAlignment = VerticalAlignment.Top, Fill = accent };
        row.Children.Add(dot);
        var block = new TextBlock { Text = text, FontSize = 12.5, LineHeight = 19, TextWrapping = TextWrapping.Wrap, Foreground = Ui.Brush("M3OnSurfaceBrush") };
        Grid.SetColumn(block, 1);
        row.Children.Add(block);
        return new StackPanel { Children = { row } };
    }

    private UIElement BuildPatchCard(AiPatch patch)
    {
        var stack = new StackPanel { Spacing = 7 };
        var head = Ui.Columns((1, GridUnitType.Star), (0, GridUnitType.Auto));
        head.ColumnSpacing = 8;
        var title = new TextBlock { Text = $"{patch.SectionTitle} · {patch.Label}", FontSize = 13.5, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnSurfaceBrush"), TextWrapping = TextWrapping.Wrap };
        head.Children.Add(title);
        var tone = Ui.ConfidenceBrush(patch.Confidence);
        var chip = new Border
        {
            Background = tone is SolidColorBrush tb ? new SolidColorBrush(Color.FromArgb(34, tb.Color.R, tb.Color.G, tb.Color.B)) : Ui.Brush("M3SecondaryContainerBrush"),
            CornerRadius = new CornerRadius(10), Padding = new Thickness(8, 3, 8, 3), VerticalAlignment = VerticalAlignment.Top,
            Child = new TextBlock { Text = Ui.ConfidenceLabel(patch.Confidence), FontSize = 11, FontWeight = FontWeights.SemiBold, Foreground = tone },
        };
        Grid.SetColumn(chip, 1);
        head.Children.Add(chip);
        stack.Children.Add(head);
        if (patch.Reason.Length > 0) stack.Children.Add(Ui.Caption("说明：" + patch.Reason));
        stack.Children.Add(Ui.SoftPanel(new TextBlock { Text = patch.Value, FontSize = 12.5, LineHeight = 19, TextWrapping = TextWrapping.Wrap, Foreground = Ui.Brush("M3OnSurfaceBrush") }, Ui.Brush("M3SurfaceVariantBrush"), 12, 12));
        var apply = Ui.SecondaryButton("应用此建议", (_, _) => ApplyPatch(patch));
        apply.HorizontalAlignment = HorizontalAlignment.Right;
        apply.Padding = new Thickness(12, 6, 12, 6);
        stack.Children.Add(apply);
        return new Border
        {
            Background = Ui.Brush("M3CardAltBrush"), BorderBrush = Ui.Brush("M3OutlineSoftBrush"), BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(16), Padding = new Thickness(14), Child = stack,
        };
    }

    private UIElement BuildIssueCard(ReviewIssue issue)
    {
        var content = new StackPanel { Spacing = 6, Margin = new Thickness(14, 12, 14, 12) };
        var head = Ui.Columns((0, GridUnitType.Auto), (1, GridUnitType.Star), (0, GridUnitType.Auto));
        head.Children.Add(Ui.SeverityChip(issue.Severity));
        if (issue.FieldId.Length > 0)
        {
            var loc = Ui.CaptionOn("定位到字段 ›", Ui.Brush("M3PrimaryBrush"));
            loc.VerticalAlignment = VerticalAlignment.Center;
            Grid.SetColumn(loc, 2);
            head.Children.Add(loc);
        }
        content.Children.Add(head);
        content.Children.Add(new TextBlock { Text = issue.Title, FontSize = 13.5, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnSurfaceBrush"), TextWrapping = TextWrapping.Wrap });
        if (issue.Message.Length > 0)
            content.Children.Add(new TextBlock { Text = issue.Message, FontSize = 12.5, LineHeight = 19, TextWrapping = TextWrapping.Wrap, Foreground = Ui.Brush("M3OnSurfaceBrush") });
        if (issue.Suggestion.Length > 0)
        {
            var sug = new TextBlock { Text = "建议：" + issue.Suggestion, FontSize = 12, LineHeight = 18, TextWrapping = TextWrapping.Wrap, Foreground = Ui.Brush("M3OnSecondaryContainerBrush") };
            content.Children.Add(Ui.SoftPanel(sug, Ui.Brush("M3SecondaryContainerBrush"), 8, 10));
        }
        if (issue.FieldId.Length > 0)
        {
            var captured = issue.FieldId;
            var button = new Button
            {
                Content = content,
                Background = Ui.Brush("M3CardAltBrush"),
                BorderBrush = Ui.Brush("M3OutlineSoftBrush"),
                BorderThickness = new Thickness(1),
                CornerRadius = new CornerRadius(14),
                Padding = new Thickness(0),
                HorizontalAlignment = HorizontalAlignment.Stretch,
                HorizontalContentAlignment = HorizontalAlignment.Stretch,
            };
            button.Click += (_, _) => ScrollToIssue(captured);
            return button;
        }
        return new Border
        {
            Background = Ui.Brush("M3CardAltBrush"), BorderBrush = Ui.Brush("M3OutlineSoftBrush"), BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(14), Child = content,
        };
    }

    private static UIElement BuildBulletCard(string title, IEnumerable<string> items, Brush tint)
    {
        var stack = new StackPanel { Spacing = 7 };
        stack.Children.Add(new TextBlock { Text = title, FontSize = 13.5, FontWeight = FontWeights.SemiBold, Foreground = tint });
        foreach (var item in items) stack.Children.Add(BulletLine(item, tint));
        return new Border
        {
            Background = Ui.Brush("M3CardAltBrush"), BorderBrush = Ui.Brush("M3OutlineSoftBrush"), BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(16), Padding = new Thickness(14), Child = stack,
        };
    }

    // =====================================================================
    // AI actions
    // =====================================================================

    private async Task RunAiAsync(string mode, string ocrText = "")
    {
        if (_record is null || _template is null || _aiBusy.Length > 0) return;
        if (string.IsNullOrWhiteSpace(Store.ApiKey))
        {
            _aiError = "尚未配置 AI 服务 API Key。请到「设置 → AI 助手」选择服务商并填写 API Key；未配置时仍可使用自动检查。";
            _aiTab = 0;
            _aiShowLocal = true;
            RefreshAiPanel();
            return;
        }
        _aiBusy = mode;
        _aiError = "";
        _aiTab = 0;
        _aiShowLocal = false;
        RefreshAiPanel();

        var messages = mode switch
        {
            AiPrompts.ModeReview => AiPrompts.ReviewMessages(_template, _record, Store.Catalog),
            AiPrompts.ModeComplete => AiPrompts.CompleteMessages(_template, _record, Store.Catalog),
            AiPrompts.ModePolish => AiPrompts.PolishMessages(_template, _record, Store.Catalog),
            AiPrompts.ModeOcr => AiPrompts.OcrMessages(_template, _record, Store.Catalog, ocrText),
            _ => null,
        };
        if (messages is null)
        {
            _aiBusy = "";
            return;
        }
        var templateName = _template?.Name ?? "";
        var inputChars = messages.Sum(m => (m.Content ?? "").Length);
        AppLog.Action("ai_run", $"mode={mode} model={Store.Settings.Model} record={LogRedactor.ShortId(_record.Id)} extraLen={ocrText.Length} messages={messages.Count}");
        var started = Environment.TickCount64;
        try
        {
            var content = await AiClient.ChatAsync(Store.Settings, Store.ApiKey, messages);
            var elapsed = Environment.TickCount64 - started;
            var parsed = AiParser.Parse(content, mode, _template!);
            Store.RecordAiUsage(mode, templateName, inputChars, content.Length, true, elapsed, parsed.Patches.Count);
            if (!IsLoaded || _aiBusy != mode) return;
            _aiReport = parsed;
            AppLog.Info("AI", $"run success mode={mode} chars={content.Length} patches={_aiReport.Patches.Count} costMs={elapsed}");
            _aiStale = false;
            _aiBusy = "";
            _aiError = "";
            RefreshAiPanel();
            RefreshQuickActions();
        }
        catch (Exception e)
        {
            var elapsed = Environment.TickCount64 - started;
            Store.RecordAiUsage(mode, templateName, inputChars, 0, false, elapsed);
            AppLog.Error("AI", $"run failed mode={mode} costMs={elapsed}", e);
            if (!IsLoaded) return;
            _aiBusy = "";
            _aiError = e.Message;
            RefreshAiPanel();
        }
    }

    private void ApplyPatch(AiPatch patch)
    {
        if (_bindings.ContainsKey(patch.FieldId))
        {
            ApplyExternalValue(patch.FieldId, patch.Value, refresh: false);
        }
        else if (_record is not null)
        {
            Store.Mutate(rec => rec.Values[patch.FieldId] = patch.Value);
        }
        _aiReport?.Patches.RemoveAll(p => p.FieldId == patch.FieldId);
        AppLog.Action("ai_apply_patch", $"field={patch.FieldId} valueLen={patch.Value.Length}");
        Store.RecordAiApplied(1);
        _aiStale = true;
        RefreshProgress();
        RefreshQuickActions();
        RefreshToc();
        RefreshCenterTabs();
        RefreshComputed();
        RefreshAiPanel();
        ShowToast($"已应用「{patch.Label}」的 AI 建议，请核对内容");
    }

    private async Task ApplyAllPatchesAsync()
    {
        if (_aiReport is null || _aiReport.Patches.Count == 0 || _record is null) return;
        var patches = _aiReport.Patches.ToList();
        var ok = await Ui.ConfirmAsync("应用全部修改建议？", $"将用 AI 建议覆盖 {patches.Count} 个字段，应用后必须逐项核对并修改为真实内容。是否继续？", "全部应用");
        if (!ok) return;
        _suppressEdits = true;
        Store.Mutate(rec =>
        {
            foreach (var patch in patches) rec.Values[patch.FieldId] = patch.Value;
        });
        foreach (var patch in patches)
        {
            if (_bindings.TryGetValue(patch.FieldId, out var binding)) binding.SetExternal?.Invoke(patch.Value);
        }
        _suppressEdits = false;
        AppLog.Action("ai_apply_all_patches", $"count={patches.Count}");
        Store.RecordAiApplied(patches.Count);
        _aiReport.Patches.Clear();
        _aiStale = true;
        RefreshAllUi();
        RefreshAiPanel();
        ShowToast($"已应用 {patches.Count} 条 AI 建议，请逐项核对并修改为真实内容");
    }

    private void ScrollToIssue(string fieldId)
    {
        if (string.IsNullOrWhiteSpace(fieldId)) return;
        if (fieldId.StartsWith("patient.", StringComparison.Ordinal))
        {
            _patientExpanded = true;
            if (_patientBody is not null) _patientBody.Visibility = Visibility.Visible;
            if (_patientChevron is not null) _patientChevron.Glyph = Ico.Up;
            ScrollToElement(_fieldAnchors.GetValueOrDefault(fieldId) ?? _patientCard);
            return;
        }
        ScrollToElement(_fieldAnchors.GetValueOrDefault(fieldId));
    }

    // =====================================================================
    // Chat tab
    // =====================================================================

    private FrameworkElement BuildAiChatTab()
    {
        var hasKey = !string.IsNullOrWhiteSpace(Store.ApiKey);
        var busy = _aiBusy == "chat";
        var root = new Grid { Margin = new Thickness(0, 6, 0, 0) };
        root.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });
        root.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });

        var chatStack = new StackPanel { Spacing = 10, Margin = new Thickness(22, 12, 22, 14) };
        if (_chat.Count == 0)
        {
            chatStack.Children.Add(new TextBlock { Text = "问问 AI 带教助手", FontSize = 15, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnSurfaceBrush") });
            chatStack.Children.Add(Ui.Caption(hasKey
                ? "AI 能看到当前病历（已隐去身份）和模板质控要点，不会直接修改病历。"
                : "配置 AI 服务后即可提问。"));
            if (!hasKey)
            {
                var row = Ui.Columns((1, GridUnitType.Star), (0, GridUnitType.Auto));
                var msg = Ui.Body("尚未配置 AI 服务 API Key。", "M3Caption");
                msg.VerticalAlignment = VerticalAlignment.Center;
                msg.Foreground = Ui.Brush("M3OnTertiaryContainerBrush");
                row.Children.Add(msg);
                var go = Ui.GhostButton("去设置 AI", (_, _) =>
                {
                    Store.CloseEditor();
                    App.MainWindow?.Navigate("settings");
                });
                Grid.SetColumn(go, 1);
                row.Children.Add(go);
                chatStack.Children.Add(Ui.SoftPanel(row, Ui.Brush("M3TertiaryContainerBrush"), 8, 12));
            }
            else
            {
                foreach (var suggestion in new[]
                {
                    "这份病历目前最需要补充什么？",
                    "现病史的书写还有哪些问题？",
                    "诊断依据是否充分？应如何鉴别？",
                    "下一步还应该追问患者哪些问题？",
                })
                {
                    var captured = suggestion;
                    var text = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
                    text.Children.Add(Ui.Glyph(Ico.Sparkle, 13, Ui.Brush("M3PrimaryBrush")));
                    text.Children.Add(new TextBlock { Text = suggestion, FontSize = 13, Foreground = Ui.Brush("M3OnSurfaceBrush"), TextWrapping = TextWrapping.Wrap });
                    var btn = new Button
                    {
                        Content = text,
                        Background = Ui.Brush("M3CardAltBrush"),
                        BorderBrush = Ui.Brush("M3OutlineSoftBrush"),
                        BorderThickness = new Thickness(1),
                        CornerRadius = new CornerRadius(14),
                        Padding = new Thickness(12, 10, 12, 10),
                        HorizontalAlignment = HorizontalAlignment.Stretch,
                        HorizontalContentAlignment = HorizontalAlignment.Left,
                    };
                    btn.Click += (_, _) => _ = SendChatAsync(captured);
                    chatStack.Children.Add(btn);
                }
            }
        }
        else
        {
            foreach (var turn in _chat) chatStack.Children.Add(BuildChatBubble(turn.Content, turn.Role == "user", loading: false));
            if (busy) chatStack.Children.Add(BuildChatBubble("", isUser: false, loading: true));
        }
        _chatScroll = new ScrollViewer { Content = chatStack, VerticalScrollBarVisibility = ScrollBarVisibility.Auto, HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled };
        root.Children.Add(_chatScroll);

        var bottom = new StackPanel { Spacing = 8, Margin = new Thickness(22, 8, 22, 20) };
        if (_chat.Count > 0 && !busy)
        {
            var clear = Ui.GhostButton("清空对话", (_, _) =>
            {
                _chat.Clear();
                _aiError = "";
                RefreshAiPanel();
            });
            clear.HorizontalAlignment = HorizontalAlignment.Right;
            clear.FontSize = 12;
            clear.Padding = new Thickness(8, 4, 8, 4);
            bottom.Children.Add(clear);
        }
        if (busy)
        {
            bottom.Children.Add(new ProgressBar { IsIndeterminate = true, Height = 3 });
        }
        var inputRow = Ui.Columns((1, GridUnitType.Star), (0, GridUnitType.Auto));
        inputRow.ColumnSpacing = 8;
        var input = new TextBox
        {
            PlaceholderText = "输入追问，例如：还需要补充哪些阴性症状？",
            AcceptsReturn = false,
            TextWrapping = TextWrapping.Wrap,
            MaxHeight = 96,
            MinHeight = 40,
            CornerRadius = new CornerRadius(12),
            FontSize = 13.5,
            Padding = new Thickness(10, 8, 10, 8),
            IsEnabled = !busy && hasKey,
            IsSpellCheckEnabled = false,
        };
        input.KeyDown += async (_, e) =>
        {
            if (e.Key != VirtualKey.Enter) return;
            var shift = InputKeyboardSource.GetKeyStateForCurrentThread(VirtualKey.Shift).HasFlag(CoreVirtualKeyStates.Down);
            if (shift) return;
            e.Handled = true;
            var q = input.Text.Trim();
            if (q.Length > 0 && _aiBusy.Length == 0) await SendChatAsync(q);
        };
        inputRow.Children.Add(input);
        var send = Ui.PrimaryButton("发送", null, Ico.Send);
        send.IsEnabled = !busy && hasKey;
        send.VerticalAlignment = VerticalAlignment.Bottom;
        send.Margin = new Thickness(0, 0, 0, 1);
        send.Click += async (_, _) =>
        {
            var q = input.Text.Trim();
            if (q.Length > 0 && _aiBusy.Length == 0) await SendChatAsync(q);
        };
        Grid.SetColumn(send, 1);
        inputRow.Children.Add(send);
        bottom.Children.Add(inputRow);
        Grid.SetRow(bottom, 1);
        root.Children.Add(bottom);

        DispatcherQueue.TryEnqueue(() =>
        {
            if (_chatScroll is not null) _chatScroll.ChangeView(null, _chatScroll.ScrollableHeight, null, true);
        });
        return root;
    }

    private static UIElement BuildChatBubble(string content, bool isUser, bool loading)
    {
        var border = new Border
        {
            CornerRadius = new CornerRadius(14),
            Padding = new Thickness(11, 8, 11, 8),
            MaxWidth = 390,
            HorizontalAlignment = isUser ? HorizontalAlignment.Right : HorizontalAlignment.Left,
            Background = isUser ? Ui.Brush("M3PrimaryBrush") : Ui.Brush("M3SurfaceVariantBrush"),
        };
        if (loading)
        {
            var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
            row.Children.Add(new ProgressBar { IsIndeterminate = true, Width = 44, Height = 3, VerticalAlignment = VerticalAlignment.Center });
            row.Children.Add(new TextBlock { Text = "正在思考…", FontSize = 12, Foreground = Ui.Brush("M3OnSurfaceBrush") });
            border.Child = row;
        }
        else
        {
            border.Child = new TextBlock
            {
                Text = content,
                FontSize = 13,
                LineHeight = 20,
                TextWrapping = TextWrapping.Wrap,
                Foreground = isUser ? Ui.Brush("M3OnPrimaryBrush") : Ui.Brush("M3OnSurfaceBrush"),
            };
        }
        return border;
    }

    private async Task SendChatAsync(string question)
    {
        question = question.Trim();
        if (question.Length == 0 || _aiBusy.Length > 0 || _record is null || _template is null) return;
        if (string.IsNullOrWhiteSpace(Store.ApiKey))
        {
            _aiError = "尚未配置 AI 服务 API Key。请到「设置 → AI 助手」中配置后再提问。";
            RefreshAiPanel();
            return;
        }
        _chat.Add(new ChatTurn("user", question));
        _aiBusy = "chat";
        _aiError = "";
        RefreshAiPanel();
        AppLog.Action("ai_chat_send", $"model={Store.Settings.Model} questionLen={question.Length} turns={_chat.Count}");
        var templateName = _template.Name;
        var started = Environment.TickCount64;
        var inputChars = 0;
        try
        {
            var messages = AiPrompts.ChatMessages(_template, _record, Store.Catalog, _chat);
            inputChars = messages.Sum(m => (m.Content ?? "").Length);
            var reply = await AiClient.ChatAsync(Store.Settings, Store.ApiKey, messages);
            var elapsed = Environment.TickCount64 - started;
            Store.RecordAiUsage(AiUsage.ModeChat, templateName, inputChars, reply.Trim().Length, true, elapsed);
            AppLog.Info("AI", $"chat success chars={reply.Length} costMs={elapsed}");
            if (!IsLoaded) return;
            _chat.Add(new ChatTurn("assistant", reply.Trim()));
            _aiBusy = "";
            RefreshAiPanel();
        }
        catch (Exception e)
        {
            var elapsed = Environment.TickCount64 - started;
            Store.RecordAiUsage(AiUsage.ModeChat, templateName, inputChars, 0, false, elapsed);
            AppLog.Error("AI", $"chat failed costMs={elapsed}", e);
            if (!IsLoaded) return;
            _chat.Add(new ChatTurn("assistant", "请求失败：" + e.Message));
            _aiBusy = "";
            RefreshAiPanel();
        }
    }
}
