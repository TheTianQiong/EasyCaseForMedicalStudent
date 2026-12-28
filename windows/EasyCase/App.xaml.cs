using EasyCase.Core;
using Microsoft.UI.Xaml;

namespace EasyCase;

public partial class App : Application
{
    public static AppStore Store { get; private set; } = null!;
    public static MainWindow? MainWindow { get; private set; }

    public App()
    {
        AppLog.Init();
        InitializeComponent();
        UnhandledException += (_, e) =>
        {
            AppLog.Error("Crash", "WinUI unhandled exception", e.Exception);
        };
        try
        {
            Store = new AppStore();
        }
        catch (Exception ex)
        {
            AppLog.Error("App", "startup failed", ex);
            throw;
        }
    }

    protected override void OnLaunched(LaunchActivatedEventArgs args)
    {
        MainWindow = new MainWindow();
        MainWindow.Activate();
        _ = StartupAsync();
    }

    private static async Task StartupAsync()
    {
        try
        {
            // Wait until the window content has a XamlRoot; a ContentDialog cannot be shown before that.
            for (var i = 0; i < 50; i++)
            {
                if (MainWindow?.Content is FrameworkElement fe && fe.XamlRoot is not null) break;
                await Task.Delay(100);
            }
            await Task.Delay(250);
            if (!await TermsUi.EnsureAcceptedAsync())
            {
                Application.Current.Exit();
                return;
            }
        }
        catch (Exception e)
        {
            AppLog.Error("Terms", "terms gate failed", e);
            // terms gate failure should not crash the app; treat as accepted only if already accepted
            if (Store.Settings.TermsAcceptedVersion != Store.Terms.Version)
            {
                Application.Current.Exit();
                return;
            }
        }
        _ = CheckUpdatesOnStartupAsync();
        _ = AutoSyncOnStartupAsync();
    }

    /// <summary>Applies API keys carried in a synced settings document (only when the sender enabled API Key sync).</summary>
    public static void ApplySyncedKeys(SyncableSettings applied)
    {
        if (!applied.ApiKeysIncluded) return;
        if (!string.IsNullOrWhiteSpace(applied.AiApiKey)) Store.SaveAiApiKey(applied.AiApiKey);
        if (!string.IsNullOrWhiteSpace(applied.OcrApiKey)) Store.SaveOcrApiKey(applied.OcrApiKey);
        if (!string.IsNullOrWhiteSpace(applied.VoiceApiKey)) Store.SaveVoiceApiKey(applied.VoiceApiKey);
    }

    private static async Task AutoSyncOnStartupAsync()
    {
        try
        {
            await Task.Delay(3000);
            var sync = Store.Sync;
            if (!sync.AutoSync || sync.Provider == "none" || (!sync.SyncRecords && !sync.SyncSettings && !sync.SyncAiUsage)) return;
            var localSettings = SyncService.CurrentSettings(Store.Settings, sync.SyncApiKeys, Store.ApiKey, Store.OcrApiKey, Store.VoiceApiKey);
            AppLog.Action("sync_start", $"provider={sync.Provider} manual=false records={Store.Records.Count} syncRecords={sync.SyncRecords} syncSettings={sync.SyncSettings} syncAiUsage={sync.SyncAiUsage} aiDevices={Store.AiStatistics.Devices.Count}");
            var result = await SyncService.SyncAsync(sync, Store.SyncCreds, Store.Records, localSettings, Store.Settings.SyncSettingsUpdatedAt, Store.DeletedRecords, Store.AiStatistics);
            if (result.MergedRecords is not null) Store.ReplaceRecords(result.MergedRecords);
            if (result.MergedDeleted is not null) Store.ReplaceDeleted(result.MergedDeleted);
            if (result.MergedAiUsage is not null) Store.ReplaceAiUsage(result.MergedAiUsage);
            if (result.AppliedSettings is not null)
            {
                Store.ApplySyncedSettings(result.AppliedSettings, result.AppliedSettingsUpdatedAt);
                ApplySyncedKeys(result.AppliedSettings);
                MainWindow?.ApplyTheme(Store.Settings.Theme, Store.Settings.ThemeColor);
                MainWindow?.RefreshCurrentPage();
            }
            Store.SaveLastSync(RecordEngine.NowIso());
            AppLog.Info("Sync", $"startup sync success mergedRecords={result.MergedRecords?.Count} tombstones={result.MergedDeleted?.Count} deletedApplied={result.DeletedApplied} remoteDeletedRemoved={result.RemoteDeletedRemoved} appliedSettings={result.AppliedSettings is not null} aiDevices={result.MergedAiUsage?.Devices.Count ?? 0}");
        }
        catch (Exception e)
        {
            AppLog.Error("Sync", "startup sync failed", e);
        }
    }

    private static async Task CheckUpdatesOnStartupAsync()
    {
        try
        {
            await Task.Delay(2500);
            if (Store.Settings.AutoCheckUpdate)
                await UpdateDialog.CheckAsync(silent: true);
        }
        catch (Exception e)
        {
            AppLog.Error("Update", "startup update check failed", e);
        }
    }

    /// <summary>Legacy helper retained for existing call sites; all output now goes to the standard AppLog.</summary>
    public static void Log(string fileName, string text)
    {
        AppLog.Info("Legacy/" + Path.GetFileNameWithoutExtension(fileName), text.Trim());
    }
}
