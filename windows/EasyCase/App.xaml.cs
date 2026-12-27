using EasyCase.Core;
using Microsoft.UI.Xaml;

namespace EasyCase;

public partial class App : Application
{
    public static AppStore Store { get; private set; } = null!;
    public static MainWindow? MainWindow { get; private set; }

    public App()
    {
        InitializeComponent();
        UnhandledException += (_, e) =>
        {
            Log("crash.log", $"[{DateTime.Now:O}] {e.Exception}\n");
        };
        try
        {
            Store = new AppStore();
        }
        catch (Exception ex)
        {
            Log("crash.log", $"[{DateTime.Now:O}] startup: {ex}\n");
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
            Log("crash.log", $"[{DateTime.Now:O}] terms gate: {e}\n");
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
            if (!sync.AutoSync || sync.Provider == "none" || (!sync.SyncRecords && !sync.SyncSettings)) return;
            var localSettings = SyncService.CurrentSettings(Store.Settings, sync.SyncApiKeys, Store.ApiKey, Store.OcrApiKey, Store.VoiceApiKey);
            var result = await SyncService.SyncAsync(sync, Store.SyncCreds, Store.Records, localSettings, Store.Settings.SyncSettingsUpdatedAt);
            if (result.MergedRecords is not null) Store.ReplaceRecords(result.MergedRecords);
            if (result.AppliedSettings is not null)
            {
                Store.ApplySyncedSettings(result.AppliedSettings, result.AppliedSettingsUpdatedAt);
                ApplySyncedKeys(result.AppliedSettings);
                MainWindow?.ApplyTheme(Store.Settings.Theme, Store.Settings.ThemeColor);
                MainWindow?.RefreshCurrentPage();
            }
            Store.SaveLastSync(RecordEngine.NowIso());
        }
        catch
        {
            // silent startup sync: failures are reported when the user syncs manually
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
        catch
        {
            // silent startup check: network errors are ignored; user can check manually in Settings
        }
    }

    public static void Log(string fileName, string text)
    {
        try
        {
            var dir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "EasyCase");
            Directory.CreateDirectory(dir);
            File.AppendAllText(Path.Combine(dir, fileName), text);
        }
        catch
        {
            // logging must never crash the app
        }
    }
}
