using EasyCase.Core;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace EasyCase;

/// <summary>Checks release.878624.xyz for updates and drives download / verification / self-replace restart.</summary>
public static class UpdateDialog
{
    private static bool _checking;

    public static async Task CheckAsync(bool silent, string? channel = null)
    {
        if (_checking) return;
        _checking = true;
        try
        {
            var ch = channel is null ? App.Store.Settings.UpdateChannel : (channel == "beta" ? "beta" : "stable");
            AppLog.Action("update_check", $"channel={ch} silent={silent} current={UpdateService.DisplayVersion}");
            var info = await UpdateService.CheckAsync(ch);
            AppLog.Info("Update", $"check result available={info.UpdateAvailable} latest={info.LatestVersion} build={info.LatestBuild}");
            if (!info.UpdateAvailable || info.Download is null)
            {
                if (!silent)
                {
                    await Ui.AlertAsync("检查更新",
                        $"当前已是最新版本 {UpdateService.DisplayVersion}（{(ch == "beta" ? "测试版" : "正式版")}）。\n\n更新渠道可在「设置 → 版本与更新」中切换。");
                }
                return;
            }
            await ShowAsync(info);
        }
        catch (Exception ex)
        {
            AppLog.Error("Update", "check failed", ex);
            if (!silent) await Ui.AlertAsync("检查更新失败", ex.Message);
        }
        finally
        {
            _checking = false;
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
