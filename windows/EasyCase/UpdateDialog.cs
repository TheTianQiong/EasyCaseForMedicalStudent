using EasyCase.Core;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace EasyCase;

/// <summary>Checks release.878624.xyz for updates and drives download / verification / self-replace restart.</summary>
public static class UpdateDialog
{
    private static bool _dialogOpen;
    private static CancellationTokenSource? _activeCts;

    /// <summary>
    /// Checks for updates. Manual checks always give visible feedback: a progress dialog is shown
    /// (and cancels any in-flight startup silent check), then the result or a readable error is shown.
    /// </summary>
    public static async Task CheckAsync(bool silent, string? channel = null)
    {
        var ch = channel is null ? App.Store.Settings.UpdateChannel : (channel == "beta" ? "beta" : "stable");
        AppLog.Action("update_check", $"channel={ch} manual={!silent} silent={silent} current={UpdateService.DisplayVersion}");
        if (_dialogOpen)
        {
            if (!silent)
            {
                var busyRoot = App.MainWindow?.Content?.XamlRoot;
                if (busyRoot is not null)
                {
                    try { await Ui.AlertAsync("检查更新", "已有更新窗口正在显示，请先完成或关闭当前窗口后再试。"); }
                    catch { /* another dialog may be closing */ }
                }
            }
            return;
        }

        try { _activeCts?.Cancel(); } catch { /* previous check already finished */ }
        var cts = new CancellationTokenSource();
        _activeCts = cts;
        var root = App.MainWindow?.Content?.XamlRoot;
        UpdateInfo? info = null;
        Exception? error = null;
        var cancelled = false;
        var started = Environment.TickCount64;

        if (!silent && root is not null)
        {
            var progressText = new TextBlock
            {
                Text = $"正在检查更新（当前版本 {UpdateService.DisplayVersion}）…",
                FontSize = 13,
                TextWrapping = TextWrapping.Wrap,
                Foreground = Ui.Brush("M3OnSurfaceBrush"),
                Margin = new Thickness(0, 4, 0, 4),
            };
            var panel = new StackPanel { Spacing = 10, Width = 360 };
            panel.Children.Add(new ProgressRing { IsActive = true, Width = 32, Height = 32, HorizontalAlignment = HorizontalAlignment.Left });
            panel.Children.Add(progressText);
            panel.Children.Add(Ui.Caption("主更新源连接较慢时会自动切换 GitHub Releases 备用源，通常数秒内完成。"));
            var progressDialog = new ContentDialog
            {
                XamlRoot = root,
                Title = "检查更新",
                Content = panel,
                CloseButtonText = "取消",
                DefaultButton = ContentDialogButton.Close,
            };
            progressDialog.CloseButtonClick += (_, _) => cts.Cancel();
            _dialogOpen = true;
            var showTask = progressDialog.ShowAsync().AsTask();
            try
            {
                info = await UpdateService.CheckAsync(ch, cts.Token);
            }
            catch (OperationCanceledException)
            {
                cancelled = true;
            }
            catch (Exception ex)
            {
                error = ex;
            }
            progressDialog.Hide();
            try { await showTask; } catch { /* dialog already closed */ }
            _dialogOpen = false;
        }
        else
        {
            try
            {
                info = await UpdateService.CheckAsync(ch, cts.Token);
            }
            catch (OperationCanceledException)
            {
                cancelled = true;
            }
            catch (Exception ex)
            {
                error = ex;
            }
        }

        if (cancelled)
        {
            AppLog.Action("update_check_cancel", $"channel={ch} silent={silent} costMs={Environment.TickCount64 - started}");
            return;
        }
        if (error is not null)
        {
            AppLog.Error("Update", "check failed", error);
            if (!silent)
            {
                try { await Ui.AlertAsync("检查更新失败", error.Message); }
                catch { /* ignore dialog failures */ }
            }
            return;
        }
        if (info is null) return;
        AppLog.Info("Update", $"check result available={info.UpdateAvailable} latest={info.LatestVersion} build={info.LatestBuild} costMs={Environment.TickCount64 - started}");
        if (!info.UpdateAvailable || info.Download is null)
        {
            if (!silent)
            {
                try
                {
                    await Ui.AlertAsync("检查更新",
                        $"当前已是最新版本 {UpdateService.DisplayVersion}（{(ch == "beta" ? "测试版" : "正式版")}）。\n\n更新渠道可在「设置 → 版本与更新」中切换。");
                }
                catch { /* ignore dialog failures */ }
            }
            return;
        }
        if (_dialogOpen)
        {
            if (!silent)
            {
                try { await Ui.AlertAsync("检查更新", $"发现新版本 {info.LatestDisplay}，但已有其他更新窗口正在显示，请稍后重试。"); }
                catch { /* ignore */ }
            }
            return;
        }
        _dialogOpen = true;
        try
        {
            await ShowAsync(info);
        }
        catch (Exception ex)
        {
            AppLog.Error("Update", "show update dialog failed", ex);
            if (!silent)
            {
                try { await Ui.AlertAsync("检查更新失败", ex.Message); }
                catch { /* ignore */ }
            }
        }
        finally
        {
            _dialogOpen = false;
        }
    }

    private static async Task ShowAsync(UpdateInfo info)
    {
        var root = App.MainWindow?.Content?.XamlRoot;
        if (root is null) return;

        var status = new TextBlock
        {
            Text = $"当前版本 {UpdateService.DisplayVersion} → 最新版本 {info.LatestDisplay}" +
                   (info.ReleaseDate.Length > 0 ? $" · {info.ReleaseDate}" : "") +
                   (info.Channel == "beta" ? " · 测试版" : " · 正式版"),
            FontSize = 12.5,
            Foreground = Ui.Brush("M3TextSecondaryBrush"),
            TextWrapping = TextWrapping.Wrap,
        };
        var notes = new TextBlock
        {
            Text = string.IsNullOrWhiteSpace(info.Notes) ? "包含问题修复与体验改进。" : info.Notes,
            FontSize = 13,
            LineHeight = 21,
            TextWrapping = TextWrapping.Wrap,
            IsTextSelectionEnabled = true,
        };
        var bar = new ProgressBar { Minimum = 0, Maximum = 1, Visibility = Visibility.Collapsed, Height = 6 };
        var error = new TextBlock
        {
            FontSize = 12.5,
            Foreground = Ui.Brush("M3ErrorBrush"),
            TextWrapping = TextWrapping.Wrap,
            Visibility = Visibility.Collapsed,
        };
        var panel = new StackPanel { Spacing = 12, Width = 480 };
        panel.Children.Add(status);
        if (info.ForceUpdate)
        {
            panel.Children.Add(new TextBlock
            {
                Text = "此版本为强制更新，请完成更新后继续使用。",
                FontSize = 12.5,
                Foreground = Ui.Brush("M3ErrorBrush"),
                TextWrapping = TextWrapping.Wrap,
            });
        }
        panel.Children.Add(new ScrollViewer { MaxHeight = 240, Content = notes, VerticalScrollBarVisibility = ScrollBarVisibility.Auto });
        var size = info.Download?.Size ?? 0;
        panel.Children.Add(Ui.Caption(
            (size > 0 ? $"安装包约 {size / 1024.0 / 1024.0:0.0} MB。" : "") +
            "下载后会自动校验 SHA-256，再解压并由更新脚本覆盖当前程序目录、自动重启；病历与本机设置保存在 %LOCALAPPDATA%\\EasyCase，不会受影响。"));
        panel.Children.Add(bar);
        panel.Children.Add(error);

        var dialog = new ContentDialog
        {
            XamlRoot = root,
            Title = $"发现新版本 {info.LatestDisplay}",
            PrimaryButtonText = "下载并安装",
            CloseButtonText = info.ForceUpdate ? string.Empty : "稍后",
            DefaultButton = ContentDialogButton.Primary,
            Content = panel,
        };

        dialog.PrimaryButtonClick += async (_, args) =>
        {
            var deferral = args.GetDeferral();
            args.Cancel = true;
            try
            {
                dialog.IsPrimaryButtonEnabled = false;
                bar.Visibility = Visibility.Visible;
                error.Visibility = Visibility.Collapsed;
                var progress = new Progress<(long Done, long Total)>(value =>
                {
                    if (value.Total > 0)
                    {
                        bar.IsIndeterminate = false;
                        bar.Value = Math.Clamp((double)value.Done / value.Total, 0, 1);
                    }
                    else
                    {
                        bar.IsIndeterminate = true;
                    }
                    status.Text = value.Total > 0
                        ? $"正在下载… {value.Done * 100 / value.Total}%（{value.Done / 1024 / 1024} / {value.Total / 1024 / 1024} MB）"
                        : $"正在下载… {value.Done / 1024 / 1024} MB";
                });
                var downloads = info.Downloads.Count > 0 ? info.Downloads : (info.Download is null ? new List<UpdateDownload>() : new List<UpdateDownload> { info.Download });
                var started = Environment.TickCount64;
                AppLog.Action("update_download_start", $"version={info.LatestVersion} build={info.LatestBuild} size={size} sources={downloads.Count}");
                var package = await UpdateService.DownloadAsync(downloads, info.LatestVersion, progress);
                AppLog.Info("Update", $"download verified version={info.LatestVersion} costMs={Environment.TickCount64 - started}");
                status.Text = "校验通过，正在解压更新包…";
                bar.IsIndeterminate = true;
                var folder = UpdateService.Extract(package, info.LatestVersion);
                if (!File.Exists(Path.Combine(folder, "EasyCase.exe")))
                    throw new InvalidOperationException("更新包中缺少 EasyCase.exe，已取消安装。");
                AppLog.Info("Update", $"extract success version={info.LatestVersion}");
                status.Text = "正在启动更新程序，应用将自动关闭并重启…";
                UpdateService.LaunchUpdater(folder, info.LatestVersion);
                AppLog.Action("update_install_launch", $"version={info.LatestVersion} build={info.LatestBuild}");
                await Task.Delay(700);
                Application.Current.Exit();
            }
            catch (Exception ex)
            {
                AppLog.Error("Update", "download or install failed", ex);
                error.Text = ex.Message;
                error.Visibility = Visibility.Visible;
                bar.Visibility = Visibility.Collapsed;
                dialog.IsPrimaryButtonEnabled = true;
            }
            finally
            {
                deferral.Complete();
            }
        };

        await dialog.ShowAsync();
    }
}
