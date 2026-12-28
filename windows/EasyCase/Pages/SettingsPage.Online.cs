using EasyCase.Core;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Shapes;
using Windows.Foundation;
using Windows.UI;

namespace EasyCase.Pages;

/// <summary>
/// 同步与备份 → 在线病历管理: compares local records with cloud records.json/deleted.json,
/// shows a distribution pie chart and last-modified times (both local and cloud when differing),
/// and supports explicit upload / pull / delete.
/// </summary>
public sealed partial class SettingsPage
{
    private static readonly Color OnlineLocalColor = Color.FromArgb(255, 0x25, 0x63, 0xEB);
    private static readonly Color OnlineCloudColor = Color.FromArgb(255, 0xD9, 0x77, 0x06);
    private static readonly Color OnlineSameColor = Color.FromArgb(255, 0x15, 0x80, 0x3D);
    private static readonly Color OnlineDiffColor = Color.FromArgb(255, 0xBE, 0x12, 0x3C);

    private bool _onlineLoaded;
    private bool _onlineBusy;
    private OnlineDiff _onlineDiff = new();
    private string _onlineMessage = "";
    private string _onlineError = "";
    private StackPanel? _onlineBodyHost;
    private TextBlock? _onlineCountText;
    private Button? _onlineRefreshButton;
    private List<CaseRecord> _onlineRemoteRecords = new();
    private List<DeletedRecord> _onlineRemoteDeleted = new();

    private static SolidColorBrush OnlineBrush(Color c) => new(c);

    private static Color OnlineStatusColor(string status) => status switch
    {
        OnlineRecordsLogic.LocalOnly => OnlineLocalColor,
        OnlineRecordsLogic.CloudOnly => OnlineCloudColor,
        OnlineRecordsLogic.Same => OnlineSameColor,
        _ => OnlineDiffColor,
    };

    private static string FormatOnlineTime(string? iso)
    {
        var raw = (iso ?? "").Trim();
        if (raw.Length == 0) return "（时间未知）";
        var text = raw.Length > 19 ? raw[..19] : raw;
        text = text.Replace('T', ' ');
        return text + (raw.EndsWith("Z", StringComparison.OrdinalIgnoreCase) || raw.Contains('+') ? " UTC" : "");
    }

    private UIElement BuildOnlineRecordsCard()
    {
        var stack = new StackPanel { Spacing = 10 };
        stack.Children.Add(Ui.Txt("在线病历管理", "M3Title"));
        stack.Children.Add(Ui.Caption("查看本机与云端的病历存档差异，按需上传、拉取或删除。"));
        stack.Children.Add(Ui.Caption(
            "读取云端 records.json 与 deleted.json，与本机病历逐份对比：区分仅本地、仅云端、本地云端一致与本地云端不一致；每份病历显示最近一次修改时间，两端不一致时同时显示本地与云端修改时间。上传会用本机版本覆盖云端副本；拉取会用云端版本覆盖本机副本；删除会同时清理本机与云端并写入删除记录（其他设备同步后也不会恢复）。"));

        var top = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 10 };
        _onlineRefreshButton = Ui.PrimaryButton("刷新在线病历", async (_, _) => await LoadOnlineAsync(manual: true), Ico.Refresh);
        top.Children.Add(_onlineRefreshButton);
        _onlineCountText = new TextBlock
        {
            FontSize = 12,
            Foreground = Ui.Brush("M3TextSecondaryBrush"),
            VerticalAlignment = VerticalAlignment.Center,
        };
        top.Children.Add(_onlineCountText);
        stack.Children.Add(top);

        _onlineBodyHost = new StackPanel { Spacing = 10 };
        stack.Children.Add(_onlineBodyHost);
        RefreshOnlineUi();

        var provider = Store.Sync.Provider;
        if ((provider == "webdav" || provider == "s3") && !_onlineBusy)
            _ = LoadOnlineAsync(manual: false);
        else
            RefreshOnlineUi();

        return Ui.Card(stack, 22);
    }

    private void RefreshOnlineUi()
    {
        if (_onlineCountText is not null)
            _onlineCountText.Text = _onlineLoaded ? $"共 {_onlineDiff.Total} 份病历" : "尚未加载";
        if (_onlineRefreshButton is not null) _onlineRefreshButton.IsEnabled = !_onlineBusy;
        if (_onlineBodyHost is null) return;
        _onlineBodyHost.Children.Clear();

        var provider = Store.Sync.Provider;
        if (provider != "webdav" && provider != "s3")
        {
            _onlineBodyHost.Children.Add(Ui.SoftPanel(
                Ui.Body("请先在上面选择并保存同步方式（WebDAV 或 S3 兼容存储），保存后即可加载在线病历列表。", "M3Caption"),
                Ui.Brush("M3SurfaceVariantBrush"), 12, 12));
            return;
        }
        if (_onlineBusy)
        {
            var busy = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
            busy.Children.Add(new ProgressRing { IsActive = true, Width = 18, Height = 18 });
            busy.Children.Add(Ui.Caption("正在读取云端病历存档…"));
            _onlineBodyHost.Children.Add(busy);
        }
        if (_onlineMessage.Length > 0)
            _onlineBodyHost.Children.Add(Ui.SoftPanel(Ui.Txt(_onlineMessage, "M3Caption", Ui.Brush("M3SuccessBrush")), Ui.Brush("M3PrimaryContainerBrush"), 10, 12));
        if (_onlineError.Length > 0)
            _onlineBodyHost.Children.Add(Ui.SoftPanel(Ui.Txt(_onlineError, "M3Caption", Ui.Brush("M3ErrorBrush")), Ui.Brush("M3ErrorContainerBrush"), 10, 12));
        if (!_onlineLoaded) return;

        _onlineBodyHost.Children.Add(BuildOnlineChart(_onlineDiff));
        if (_onlineDiff.Items.Count == 0)
        {
            _onlineBodyHost.Children.Add(Ui.SoftPanel(Ui.Body("本机与云端均没有病历。", "M3Caption"), Ui.Brush("M3SurfaceVariantBrush"), 12, 12));
            return;
        }
        foreach (var item in _onlineDiff.Items) _onlineBodyHost.Children.Add(BuildOnlineRecordRow(item));
    }

    private static UIElement BuildOnlineChart(OnlineDiff diff)
    {
        var total = Math.Max(1, diff.Total);
        var buckets = new List<(string Label, int Count, Color Color)>
        {
            ("仅本地", diff.LocalOnly, OnlineLocalColor),
            ("仅云端", diff.CloudOnly, OnlineCloudColor),
            ("两端一致", diff.Same, OnlineSameColor),
            ("两端不一致", diff.Different, OnlineDiffColor),
        };
        var canvas = new Canvas { Width = 150, Height = 150 };
        var center = new Point(75, 75);
        const double radius = 70;
        if (diff.Total == 0)
        {
            canvas.Children.Add(new Ellipse
            {
                Width = radius * 2, Height = radius * 2,
                Stroke = new SolidColorBrush(Color.FromArgb(90, 0x94, 0xA3, 0xB8)), StrokeThickness = 22,
            });
        }
        else
        {
            var startAngle = -90.0;
            foreach (var (_, count, color) in buckets)
            {
                if (count <= 0) continue;
                var sweep = count * 360.0 / total;
                if (sweep >= 359.999)
                {
                    var full = new Ellipse { Width = radius * 2, Height = radius * 2, Fill = OnlineBrush(color) };
                    Canvas.SetLeft(full, center.X - radius);
                    Canvas.SetTop(full, center.Y - radius);
                    canvas.Children.Add(full);
                }
                else if (sweep > 0.02)
                {
                    canvas.Children.Add(BuildPieSlice(center, radius, startAngle, sweep, OnlineBrush(color)));
                }
                startAngle += sweep;
            }
        }

        var chart = new Grid { ColumnSpacing = 16 };
        chart.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        chart.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        chart.Children.Add(new Viewbox { Width = 140, Height = 140, Child = canvas });
        var legend = new StackPanel { Spacing = 6, VerticalAlignment = VerticalAlignment.Center };
        legend.Children.Add(new TextBlock
        {
            Text = $"病历分布图 · 共 {diff.Total} 份", FontSize = 14, FontWeight = FontWeights.SemiBold,
            Foreground = Ui.Brush("M3OnSurfaceBrush"),
        });
        foreach (var (label, count, color) in buckets)
        {
            var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6 };
            row.Children.Add(new Border
            {
                Width = 11, Height = 11, CornerRadius = new CornerRadius(6),
                Background = OnlineBrush(color), VerticalAlignment = VerticalAlignment.Center,
            });
            row.Children.Add(new TextBlock
            {
                Text = $"{label}：{count} 份" + (diff.Total > 0 ? $"（{count * 100.0 / Math.Max(1, diff.Total):0}%）" : ""),
                FontSize = 12.5, Foreground = Ui.Brush("M3OnSurfaceBrush"), VerticalAlignment = VerticalAlignment.Center,
            });
            legend.Children.Add(row);
        }
        legend.Children.Add(Ui.Caption("“仅本地”未上传云端；“仅云端”本机没有存档；“一致”两端修改时间相同；“不一致”两端修改时间不同（下方同时显示本地与云端时间）。"));
        Grid.SetColumn(legend, 1);
        chart.Children.Add(legend);
        return chart;
    }

    private UIElement BuildOnlineRecordRow(OnlineRecordItem item)
    {
        var color = OnlineStatusColor(item.Status);
        var stack = new StackPanel { Spacing = 6 };
        var head = new Grid { ColumnSpacing = 8 };
        head.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        head.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        head.Children.Add(new TextBlock
        {
            Text = item.DisplayName, FontSize = 14, FontWeight = FontWeights.SemiBold,
            Foreground = Ui.Brush("M3OnSurfaceBrush"), TextWrapping = TextWrapping.Wrap,
            VerticalAlignment = VerticalAlignment.Center,
        });
        var badge = Ui.Chip(item.StatusLabel, OnlineBrush(Color.FromArgb(36, color.R, color.G, color.B)), OnlineBrush(color));
        badge.VerticalAlignment = VerticalAlignment.Center;
        Grid.SetColumn(badge, 1);
        head.Children.Add(badge);
        stack.Children.Add(head);

        if (item.Status == OnlineRecordsLogic.Different)
        {
            stack.Children.Add(Ui.Caption($"最近修改（本地）：{FormatOnlineTime(item.LocalUpdatedAt)}"));
            stack.Children.Add(Ui.Caption($"最近修改（云端）：{FormatOnlineTime(item.CloudUpdatedAt)}"));
        }
        else if (item.Status == OnlineRecordsLogic.LocalOnly)
        {
            stack.Children.Add(Ui.Caption($"最近修改（本地）：{FormatOnlineTime(item.LocalUpdatedAt)} · 云端无存档"));
        }
        else if (item.Status == OnlineRecordsLogic.CloudOnly)
        {
            stack.Children.Add(Ui.Caption($"最近修改（云端）：{FormatOnlineTime(item.CloudUpdatedAt)} · 本机无存档"));
        }
        else
        {
            stack.Children.Add(Ui.Caption($"最近修改：{FormatOnlineTime(item.LocalUpdatedAt)}（本地与云端一致）"));
        }

        var actions = new WrapPanel { HorizontalSpacing = 8, VerticalSpacing = 6 };
        if (item.HasLocal && item.Status != OnlineRecordsLogic.Same)
        {
            var upload = Ui.SecondaryButton("上传", async (_, _) => await UploadOnlineAsync(item));
            upload.IsEnabled = !_onlineBusy;
            actions.Children.Add(upload);
        }
        if (item.HasCloud && item.Status != OnlineRecordsLogic.Same)
        {
            var pull = Ui.SecondaryButton("拉取", async (_, _) => await PullOnlineAsync(item));
            pull.IsEnabled = !_onlineBusy;
            actions.Children.Add(pull);
        }
        var delete = Ui.SecondaryButton("删除", async (_, _) => await DeleteOnlineAsync(item));
        delete.Foreground = Ui.Brush("M3ErrorBrush");
        delete.IsEnabled = !_onlineBusy;
        actions.Children.Add(delete);
        stack.Children.Add(actions);
        return Ui.SoftPanel(stack, Ui.Brush("M3SurfaceVariantBrush"), 12, 12, Ui.Brush("M3OutlineSoftBrush"));
    }

    private bool OnlineProviderReady(out SyncConfig config)
    {
        config = Store.Sync;
        if (config.Provider == "webdav" || config.Provider == "s3") return true;
        _onlineError = "请先选择并保存同步方式（WebDAV 或 S3 兼容存储）";
        _onlineMessage = "";
        RefreshOnlineUi();
        return false;
    }

    private async Task LoadOnlineAsync(bool manual)
    {
        if (_onlineBusy) return;
        if (!OnlineProviderReady(out var config)) return;
        _onlineBusy = true;
        _onlineError = "";
        if (manual) _onlineMessage = "";
        RefreshOnlineUi();
        AppLog.Action("online_refresh", $"provider={config.Provider} manual={manual} local={Store.Records.Count}");
        try
        {
            var result = await SyncService.LoadOnlineAsync(config, Store.SyncCreds, Store.Records, Store.DeletedRecords);
            _onlineRemoteRecords = result.RemoteRecords;
            _onlineRemoteDeleted = result.RemoteDeleted;
            _onlineDiff = result.Diff;
            _onlineLoaded = true;
            _onlineMessage = $"已加载在线病历：共 {result.Diff.Total} 份（仅本地 {result.Diff.LocalOnly} · 仅云端 {result.Diff.CloudOnly} · 一致 {result.Diff.Same} · 不一致 {result.Diff.Different}）";
            AppLog.Info("Online", $"refresh success local={Store.Records.Count} localOnly={result.Diff.LocalOnly} cloudOnly={result.Diff.CloudOnly} same={result.Diff.Same} different={result.Diff.Different}");
            if (manual) ShowToast(_onlineMessage, InfoBarSeverity.Success);
        }
        catch (Exception e)
        {
            AppLog.Error("Online", $"refresh failed provider={config.Provider}", e);
            _onlineError = "加载在线病历失败：" + e.Message;
            if (manual) ShowToast(_onlineError, InfoBarSeverity.Error);
        }
        finally
        {
            _onlineBusy = false;
            RefreshOnlineUi();
        }
    }

    private async Task UploadOnlineAsync(OnlineRecordItem item)
    {
        if (item.HasCloud)
        {
            if (!await Ui.ConfirmAsync("上传并覆盖云端副本？",
                    $"云端已存在这份病历且与本机不一致（云端修改：{FormatOnlineTime(item.CloudUpdatedAt)}）。上传后云端将更新为本机版本（本地修改：{FormatOnlineTime(item.LocalUpdatedAt)}）。",
                    "覆盖云端")) return;
        }
        await RunOnlineOperationAsync("online_upload", item.Id,
            (c, s) => SyncService.UploadOnlineRecordAsync(c, s, Store.Records, Store.DeletedRecords, item.Id));
    }

    private async Task PullOnlineAsync(OnlineRecordItem item)
    {
        if (item.HasLocal)
        {
            if (!await Ui.ConfirmAsync("拉取并覆盖本机副本？",
                    $"本机已存在这份病历且与云端不一致（本地修改：{FormatOnlineTime(item.LocalUpdatedAt)}）。拉取后本机将更新为云端版本（云端修改：{FormatOnlineTime(item.CloudUpdatedAt)}）。",
                    "覆盖本机")) return;
        }
        await RunOnlineOperationAsync("online_pull", item.Id,
            (c, s) => SyncService.PullOnlineRecordAsync(c, s, Store.Records, Store.DeletedRecords, item.Id));
    }

    private async Task DeleteOnlineAsync(OnlineRecordItem item)
    {
        var detail = item.HasLocal && item.HasCloud
            ? "将从本机与云端同时删除该病历，并写入相同的删除记录；其他设备同步后也会清理，不会再次下载。"
            : item.HasCloud
                ? "将从云端删除该病历存档，并写入删除记录；本机当前没有这份病历。"
                : "将删除本机病历，并写入删除记录；云端当前没有这份病历。";
        if (!await Ui.ConfirmAsync("删除这份病历？", detail, "删除", danger: true)) return;
        await RunOnlineOperationAsync("online_delete", item.Id,
            (c, s) => SyncService.DeleteOnlineRecordAsync(c, s, Store.Records, Store.DeletedRecords, item.Id));
    }

    private async Task RunOnlineOperationAsync(string action, string recordId, Func<SyncConfig, SyncSecrets, Task<OnlineOperationResult>> operation)
    {
        if (_onlineBusy) return;
        if (!OnlineProviderReady(out var config)) return;
        _onlineBusy = true;
        _onlineError = "";
        _onlineMessage = "";
        RefreshOnlineUi();
        AppLog.Action(action, $"record={LogRedactor.ShortId(recordId)} provider={config.Provider}");
        try
        {
            var result = await operation(config, Store.SyncCreds);
            if (result.LocalRecords is not null) Store.ReplaceRecords(result.LocalRecords);
            if (result.LocalDeleted is not null) Store.ReplaceDeleted(result.LocalDeleted);
            _onlineRemoteRecords = result.RemoteRecords;
            _onlineRemoteDeleted = result.RemoteDeleted;
            _onlineDiff = result.Diff;
            _onlineLoaded = true;
            _onlineMessage = result.Message;
            AppLog.Info("Online", $"{action} success record={LogRedactor.ShortId(recordId)} local={Store.Records.Count} localOnly={result.Diff.LocalOnly} cloudOnly={result.Diff.CloudOnly} same={result.Diff.Same} different={result.Diff.Different}");
            ShowToast(result.Message, InfoBarSeverity.Success);
        }
        catch (Exception e)
        {
            AppLog.Error("Online", $"{action} failed record={LogRedactor.ShortId(recordId)} provider={config.Provider}", e);
            _onlineError = "操作失败：" + e.Message;
            ShowToast(_onlineError, InfoBarSeverity.Error);
        }
        finally
        {
            _onlineBusy = false;
            RefreshOnlineUi();
        }
    }
}
