using System.Globalization;
using EasyCase.Core;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Shapes;
using Windows.Foundation;
using Windows.UI;

namespace EasyCase.Pages;

/// <summary>AI usage statistics dashboard embedded in 设置 → AI 助手 (bar / line / pie charts).</summary>
public sealed partial class SettingsPage
{
    private static readonly Color[] AiChartColors =
    {
        Color.FromArgb(255, 0x0F, 0x76, 0x6E),
        Color.FromArgb(255, 0x25, 0x63, 0xEB),
        Color.FromArgb(255, 0xD9, 0x77, 0x06),
        Color.FromArgb(255, 0x7C, 0x3A, 0xED),
        Color.FromArgb(255, 0xBE, 0x12, 0x3C),
        Color.FromArgb(255, 0x15, 0x80, 0x3D),
        Color.FromArgb(255, 0x08, 0x91, 0xB2),
        Color.FromArgb(255, 0x64, 0x74, 0x8B),
        Color.FromArgb(255, 0xCA, 0x8A, 0x04),
    };

    private UIElement BuildAiSection()
    {
        var stack = new StackPanel { Spacing = 16 };
        stack.Children.Add(BuildAiCard(Store.Settings, Store.ApiKey));
        stack.Children.Add(BuildAiStatsCard());
        return stack;
    }

    private UIElement BuildAiStatsCard()
    {
        var summary = AiUsage.Summarize(Store.AiStatistics, DateTime.Now, 14);
        var stack = new StackPanel { Spacing = 10 };
        stack.Children.Add(Ui.Txt("AI 使用情况统计", "M3Title"));
        stack.Children.Add(Ui.Caption("仅统计调用次数、字符量与耗时，不保存提问/回复正文；开启「同步 AI 使用统计」后可跨设备汇总。"));

        if (summary.TotalCalls == 0)
        {
            stack.Children.Add(Ui.SoftPanel(
                Ui.Body("暂无 AI 使用记录。完成一次 AI 审核、补全、润色、病历问答、拍照整理、智能问诊、在线 OCR 或在线语音转写后，会自动统计调用总量、输入/输出字符、请求命中率与建议采纳率。", "M3Caption"),
                Ui.Brush("M3SurfaceVariantBrush"), 12, 14));
            var localDevice = summary.Devices.FirstOrDefault();
            if (localDevice is not null)
            {
                stack.Children.Add(StatsHeading("使用设备情况"));
                stack.Children.Add(BuildDeviceUsageCard(localDevice, 0, 0));
                stack.Children.Add(Ui.Caption($"当前设备：{localDevice.Name}（{localDevice.PlatformLabel}）。开启「设置 → 同步与备份 → 同步 AI 使用统计」后，其他设备的用量会汇总显示在这里。"));
            }
            return Ui.Card(stack, 22);
        }

        // ----- Key metrics (2 columns x 3 rows) -----
        var grid = new Grid { RowSpacing = 8, ColumnSpacing = 8 };
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        for (var r = 0; r < 3; r++) grid.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        void AddMetric(int row, int col, string title, string value, string caption)
        {
            var tile = BuildMetricTile(title, value, caption);
            Grid.SetRow(tile, row);
            Grid.SetColumn(tile, col);
            grid.Children.Add(tile);
        }
        AddMetric(0, 0, "AI 使用总量", $"{summary.TotalCalls} 次", $"成功 {summary.SuccessCalls} · 失败 {summary.FailedCalls}");
        AddMetric(0, 1, "请求命中率", FormatPercent(summary.HitRate), "成功请求 / 总调用");
        AddMetric(1, 0, "输入字符", FormatCompact(summary.TotalInputChars), "累计发送给 AI 的文本字符");
        AddMetric(1, 1, "输出字符", FormatCompact(summary.TotalOutputChars), $"输出/输入比 {summary.OutputInputRatio.ToString("0.00", CultureInfo.InvariantCulture)}");
        AddMetric(2, 0, "建议采纳率", summary.TotalSuggestions > 0 ? FormatPercent(summary.AdoptionRate) : "—", $"已应用 {summary.TotalApplied} / 生成 {summary.TotalSuggestions}");
        AddMetric(2, 1, "平均耗时", FormatDuration(summary.AvgDurationMs), $"累计 {FormatDuration(summary.TotalDurationMs)}");
        stack.Children.Add(grid);

        stack.Children.Add(StatsHeading("AI 使用项目统计（柱状图）"));
        stack.Children.Add(BuildModeBarChart(summary));

        stack.Children.Add(StatsHeading("最近 14 天使用趋势（折线图）"));
        stack.Children.Add(BuildDailyLineChart(summary));

        stack.Children.Add(StatsHeading("各 AI 功能占比（圆饼图）"));
        stack.Children.Add(BuildModePieChart(summary));

        if (summary.Templates.Count > 0)
        {
            stack.Children.Add(StatsHeading("按病历模板使用统计"));
            var maxTemplate = Math.Max(1, summary.Templates.Max(t => t.Calls));
            foreach (var item in summary.Templates.Take(8))
            {
                var row = new Grid { ColumnSpacing = 8 };
                row.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(120) });
                row.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
                row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
                row.Children.Add(new TextBlock
                {
                    Text = string.IsNullOrWhiteSpace(item.Name) ? "未指定模板" : item.Name,
                    FontSize = 12, Foreground = Ui.Brush("M3OnSurfaceBrush"), VerticalAlignment = VerticalAlignment.Center,
                    TextTrimming = TextTrimming.CharacterEllipsis,
                });
                var bar = new ProgressBar
                {
                    Minimum = 0, Maximum = maxTemplate, Value = item.Calls, Height = 8,
                    VerticalAlignment = VerticalAlignment.Center,
                    Foreground = Ui.Brush("M3PrimaryBrush"),
                };
                Grid.SetColumn(bar, 1);
                row.Children.Add(bar);
                var count = new TextBlock
                {
                    Text = $"{item.Calls} 次", FontSize = 11.5, Foreground = Ui.Brush("M3TextSecondaryBrush"),
                    VerticalAlignment = VerticalAlignment.Center,
                };
                Grid.SetColumn(count, 2);
                row.Children.Add(count);
                stack.Children.Add(row);
            }
        }

        // ----- Device breakdown -----
        stack.Children.Add(StatsHeading("使用设备情况（按调用次数，圆饼图）"));
        stack.Children.Add(BuildDevicePieChart(summary));
        for (var i = 0; i < summary.Devices.Count; i++)
            stack.Children.Add(BuildDeviceUsageCard(summary.Devices[i], summary.TotalCalls, i));
        stack.Children.Add(Ui.Caption($"设备说明：当前共汇总 {summary.Devices.Count} 台设备；设备名称、平台、调用次数、字符量与耗时随 ai-usage.json 在开启「同步 AI 使用统计」的设备间同步（不含提问/回复正文或 API Key）。"));
        stack.Children.Add(Ui.Caption("统计说明：请求命中率 = 成功调用 / 总调用次数；建议采纳率 = 已应用 AI 修改建议 / AI 生成建议总数；输入/输出字符为请求与回复文本长度（在线 OCR/语音转写以输出识别文字字数计）。"));
        return Ui.Card(stack, 22);
    }

    private static UIElement BuildDevicePieChart(AiUsageSummary summary)
    {
        var devices = summary.Devices;
        if (devices.Count == 0) return new StackPanel();
        var total = Math.Max(1, summary.TotalCalls);
        var canvas = new Canvas { Width = 160, Height = 160 };
        var center = new Point(80, 80);
        const double radius = 76;
        var startAngle = -90.0;
        for (var i = 0; i < devices.Count; i++)
        {
            var d = devices[i];
            var sweep = d.Calls * 360.0 / total;
            if (sweep <= 0.02) continue;
            var brush = ChartBrush(i);
            if (sweep >= 359.999)
            {
                var full = new Ellipse { Width = radius * 2, Height = radius * 2, Fill = brush };
                Canvas.SetLeft(full, center.X - radius);
                Canvas.SetTop(full, center.Y - radius);
                canvas.Children.Add(full);
            }
            else
            {
                canvas.Children.Add(BuildPieSlice(center, radius, startAngle, sweep, brush));
            }
            startAngle += sweep;
        }
        var row = new Grid { ColumnSpacing = 14 };
        row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        row.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        row.Children.Add(new Viewbox { Width = 150, Height = 150, Child = canvas });
        var legend = new StackPanel { Spacing = 5, VerticalAlignment = VerticalAlignment.Center };
        for (var i = 0; i < devices.Count; i++)
        {
            var d = devices[i];
            var item = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6 };
            item.Children.Add(new Border
            {
                Width = 10, Height = 10, CornerRadius = new CornerRadius(5),
                Background = ChartBrush(i), VerticalAlignment = VerticalAlignment.Center,
            });
            item.Children.Add(new TextBlock
            {
                Text = $"{d.Name}{(d.IsLocal ? "（本机）" : "")}  {d.Calls} 次 ({FormatPercent((double)d.Calls / total)})",
                FontSize = 11.5, Foreground = Ui.Brush("M3OnSurfaceBrush"), VerticalAlignment = VerticalAlignment.Center,
                TextWrapping = TextWrapping.Wrap,
            });
            legend.Children.Add(item);
        }
        Grid.SetColumn(legend, 1);
        row.Children.Add(legend);
        return row;
    }

    private static UIElement BuildDeviceUsageCard(AiDeviceSummary device, long totalCalls, int colorIndex)
    {
        var color = AiChartColors[((colorIndex % AiChartColors.Length) + AiChartColors.Length) % AiChartColors.Length];
        var stack = new StackPanel { Spacing = 4 };
        var head = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6 };
        head.Children.Add(new Border
        {
            Width = 10, Height = 10, CornerRadius = new CornerRadius(5),
            Background = OnlineBrush(color), VerticalAlignment = VerticalAlignment.Center,
        });
        head.Children.Add(new TextBlock
        {
            Text = device.Name, FontSize = 14, FontWeight = FontWeights.SemiBold,
            Foreground = Ui.Brush("M3OnSurfaceBrush"), VerticalAlignment = VerticalAlignment.Center,
            TextWrapping = TextWrapping.Wrap,
        });
        if (device.IsLocal)
        {
            var localChip = Ui.Chip("本机", Ui.Brush("M3PrimaryContainerBrush"), Ui.Brush("M3OnPrimaryContainerBrush"));
            localChip.VerticalAlignment = VerticalAlignment.Center;
            head.Children.Add(localChip);
        }
        var platformChip = Ui.Chip(device.PlatformLabel, Ui.Brush("M3SecondaryContainerBrush"), Ui.Brush("M3OnSecondaryContainerBrush"));
        platformChip.VerticalAlignment = VerticalAlignment.Center;
        head.Children.Add(platformChip);
        stack.Children.Add(head);
        var share = totalCalls > 0 ? FormatPercent((double)device.Calls / totalCalls) : "0.0%";
        stack.Children.Add(new TextBlock
        {
            Text = $"调用 {device.Calls} 次（占比 {share}）· 成功 {device.SuccessCalls} · 失败 {device.FailedCalls}",
            FontSize = 12.5, Foreground = Ui.Brush("M3OnSurfaceBrush"), TextWrapping = TextWrapping.Wrap,
        });
        stack.Children.Add(Ui.Caption($"输入 {FormatCompact(device.InputChars)} 字符 · 输出 {FormatCompact(device.OutputChars)} 字符 · 累计耗时 {FormatDuration(device.DurationMs)}"));
        if (device.Suggestions > 0)
        {
            stack.Children.Add(Ui.Caption($"AI 建议：生成 {device.Suggestions} 条 · 采纳 {device.Applied} 条（{FormatPercent((double)device.Applied / device.Suggestions)}）"));
        }
        stack.Children.Add(Ui.Caption($"最近使用：{(string.IsNullOrWhiteSpace(device.LastActiveDate) ? "—" : device.LastActiveDate)} · 最近同步：{FormatDeviceTimestamp(device.UpdatedAt)}"));
        return Ui.SoftPanel(stack, Ui.Brush("M3SurfaceVariantBrush"), 12, 12, Ui.Brush("M3OutlineSoftBrush"));
    }

    private static string FormatDeviceTimestamp(string? iso)
    {
        var raw = (iso ?? "").Trim();
        if (raw.Length == 0) return "尚未同步";
        var text = raw.Length > 19 ? raw[..19] : raw;
        text = text.Replace('T', ' ');
        return text + (raw.EndsWith("Z", StringComparison.OrdinalIgnoreCase) ? " UTC" : "");
    }

    private static Border BuildMetricTile(string title, string value, string caption)
    {
        var stack = new StackPanel { Spacing = 2 };
        stack.Children.Add(new TextBlock { Text = title, FontSize = 11.5, Foreground = Ui.Brush("M3TextSecondaryBrush") });
        stack.Children.Add(new TextBlock { Text = value, FontSize = 20, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3PrimaryBrush") });
        stack.Children.Add(new TextBlock { Text = caption, FontSize = 11, Foreground = Ui.Brush("M3TextSecondaryBrush"), TextWrapping = TextWrapping.Wrap });
        return new Border
        {
            Background = Ui.Brush("M3SurfaceVariantBrush"),
            CornerRadius = new CornerRadius(12),
            Padding = new Thickness(12, 10, 12, 10),
            Child = stack,
        };
    }

    private static TextBlock StatsHeading(string text) => new()
    {
        Text = text, FontSize = 14, FontWeight = FontWeights.SemiBold,
        Foreground = Ui.Brush("M3OnSurfaceBrush"), Margin = new Thickness(0, 4, 0, 0),
    };

    private static SolidColorBrush ChartBrush(int index) =>
        new(AiChartColors[((index % AiChartColors.Length) + AiChartColors.Length) % AiChartColors.Length]);

    private static UIElement BuildModeBarChart(AiUsageSummary summary)
    {
        var modes = summary.Modes;
        if (modes.Count == 0) return new StackPanel();
        var maxCalls = Math.Max(1, modes.Max(m => m.Calls));
        var grid = new Grid { Height = 165, ColumnSpacing = 4 };
        for (var i = 0; i < modes.Count; i++)
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        for (var i = 0; i < modes.Count; i++)
        {
            var m = modes[i];
            var cell = new StackPanel
            {
                Spacing = 3, VerticalAlignment = VerticalAlignment.Bottom, HorizontalAlignment = HorizontalAlignment.Stretch,
            };
            cell.Children.Add(new TextBlock
            {
                Text = m.Calls.ToString(), FontSize = 10.5, Foreground = Ui.Brush("M3TextSecondaryBrush"),
                HorizontalAlignment = HorizontalAlignment.Center,
            });
            var bar = new Border
            {
                Width = 22,
                Height = Math.Max(4, 96.0 * m.Calls / maxCalls),
                Background = ChartBrush(i),
                CornerRadius = new CornerRadius(5, 5, 0, 0),
                HorizontalAlignment = HorizontalAlignment.Center,
            };
            cell.Children.Add(bar);
            cell.Children.Add(new TextBlock
            {
                Text = m.Label, FontSize = 10, Foreground = Ui.Brush("M3TextSecondaryBrush"),
                TextAlignment = TextAlignment.Center, TextWrapping = TextWrapping.Wrap, MaxLines = 2,
            });
            Grid.SetColumn(cell, i);
            grid.Children.Add(cell);
        }
        return new Viewbox { Height = 170, Stretch = Stretch.Uniform, Child = grid };
    }

    private static UIElement BuildDailyLineChart(AiUsageSummary summary)
    {
        var primary = Ui.Brush("M3PrimaryBrush");
        var gridBrush = Ui.Brush("M3OutlineSoftBrush");
        var canvas = new Canvas { Width = 800, Height = 140 };
        for (var level = 0; level <= 2; level++)
        {
            var y = 10 + 120.0 * level / 2.0;
            canvas.Children.Add(new Line
            {
                X1 = 10, Y1 = y, X2 = 790, Y2 = y, Stroke = gridBrush, StrokeThickness = 1,
            });
        }
        var points = summary.Daily;
        var maxCount = Math.Max(1, points.Count == 0 ? 1 : points.Max(p => p.Count));
        if (points.Count > 0)
        {
            var stepX = points.Count > 1 ? 780.0 / (points.Count - 1) : 0;
            var offsets = new List<Point>();
            for (var i = 0; i < points.Count; i++)
            {
                var x = 10 + stepX * i;
                var y = 130 - 110.0 * points[i].Count / maxCount;
                offsets.Add(new Point(x, y));
            }
            var polyline = new Polyline
            {
                Stroke = primary, StrokeThickness = 2.4, StrokeLineJoin = PenLineJoin.Round,
            };
            foreach (var p in offsets) polyline.Points.Add(p);
            canvas.Children.Add(polyline);
            for (var i = 0; i < offsets.Count; i++)
            {
                var active = points[i].Count > 0;
                var dotSize = active ? 7.0 : 4.0;
                var dot = new Ellipse
                {
                    Width = dotSize, Height = dotSize,
                    Fill = active ? primary : gridBrush,
                };
                Canvas.SetLeft(dot, offsets[i].X - dotSize / 2);
                Canvas.SetTop(dot, offsets[i].Y - dotSize / 2);
                canvas.Children.Add(dot);
            }
        }
        var stack = new StackPanel { Spacing = 4 };
        stack.Children.Add(new Viewbox { Height = 145, Stretch = Stretch.Uniform, HorizontalAlignment = HorizontalAlignment.Stretch, Child = canvas });
        var labels = new Grid();
        labels.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        labels.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        labels.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        var left = Ui.Caption(points.FirstOrDefault()?.Label ?? "");
        labels.Children.Add(left);
        var mid = Ui.Caption($"最高 {points.Max(p => (long?)p.Count) ?? 0} 次/日");
        Grid.SetColumn(mid, 1);
        labels.Children.Add(mid);
        var right = Ui.Caption(points.LastOrDefault()?.Label ?? "");
        right.HorizontalAlignment = HorizontalAlignment.Right;
        Grid.SetColumn(right, 2);
        labels.Children.Add(right);
        stack.Children.Add(labels);
        return stack;
    }

    private static UIElement BuildModePieChart(AiUsageSummary summary)
    {
        var modes = summary.Modes;
        if (modes.Count == 0) return new StackPanel();
        var total = Math.Max(1, modes.Sum(m => m.Calls));
        var canvas = new Canvas { Width = 160, Height = 160 };
        var center = new Point(80, 80);
        const double radius = 76;
        var startAngle = -90.0;
        for (var i = 0; i < modes.Count; i++)
        {
            var m = modes[i];
            var sweep = m.Calls * 360.0 / total;
            var brush = ChartBrush(i);
            if (sweep >= 359.999)
            {
                var full = new Ellipse { Width = radius * 2, Height = radius * 2, Fill = brush };
                Canvas.SetLeft(full, center.X - radius);
                Canvas.SetTop(full, center.Y - radius);
                canvas.Children.Add(full);
            }
            else if (sweep > 0.02)
            {
                canvas.Children.Add(BuildPieSlice(center, radius, startAngle, sweep, brush));
            }
            startAngle += sweep;
        }

        var row = new Grid { ColumnSpacing = 14 };
        row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        row.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        row.Children.Add(new Viewbox { Width = 150, Height = 150, Child = canvas });
        var legend = new StackPanel { Spacing = 5, VerticalAlignment = VerticalAlignment.Center };
        for (var i = 0; i < modes.Count; i++)
        {
            var m = modes[i];
            var item = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6 };
            item.Children.Add(new Border
            {
                Width = 10, Height = 10, CornerRadius = new CornerRadius(5),
                Background = ChartBrush(i), VerticalAlignment = VerticalAlignment.Center,
            });
            item.Children.Add(new TextBlock
            {
                Text = $"{m.Label}  {m.Calls} 次 ({FormatPercent((double)m.Calls / total)})",
                FontSize = 11.5, Foreground = Ui.Brush("M3OnSurfaceBrush"), VerticalAlignment = VerticalAlignment.Center,
            });
            legend.Children.Add(item);
        }
        Grid.SetColumn(legend, 1);
        row.Children.Add(legend);
        return row;
    }

    private static Microsoft.UI.Xaml.Shapes.Path BuildPieSlice(Point center, double radius, double startAngle, double sweepAngle, Brush fill)
    {
        double Rad(double deg) => deg * Math.PI / 180.0;
        var startPoint = new Point(center.X + radius * Math.Cos(Rad(startAngle)), center.Y + radius * Math.Sin(Rad(startAngle)));
        var endAngle = startAngle + sweepAngle;
        var endPoint = new Point(center.X + radius * Math.Cos(Rad(endAngle)), center.Y + radius * Math.Sin(Rad(endAngle)));
        var figure = new PathFigure { StartPoint = center, IsClosed = true, IsFilled = true };
        figure.Segments.Add(new LineSegment { Point = startPoint });
        figure.Segments.Add(new ArcSegment
        {
            Point = endPoint,
            Size = new Size(radius, radius),
            RotationAngle = 0,
            IsLargeArc = Math.Abs(sweepAngle) > 180,
            SweepDirection = SweepDirection.Clockwise,
        });
        var geometry = new PathGeometry();
        geometry.Figures.Add(figure);
        return new Microsoft.UI.Xaml.Shapes.Path { Data = geometry, Fill = fill };
    }

    private static string FormatPercent(double rate) =>
        (Math.Clamp(rate, 0, 1) * 100).ToString("0.0", CultureInfo.InvariantCulture) + "%";

    private static string FormatCompact(long value) => value switch
    {
        >= 1_000_000 => (value / 1_000_000.0).ToString("0.00", CultureInfo.InvariantCulture) + "M",
        >= 10_000 => (value / 1_000.0).ToString("0.0", CultureInfo.InvariantCulture) + "K",
        _ => value.ToString(CultureInfo.InvariantCulture),
    };

    private static string FormatDuration(long ms) => ms switch
    {
        >= 60_000 => (ms / 60_000.0).ToString("0.0", CultureInfo.InvariantCulture) + " 分钟",
        >= 1000 => (ms / 1000.0).ToString("0.0", CultureInfo.InvariantCulture) + " 秒",
        _ => ms + " ms",
    };
}
