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
        _ = CheckUpdatesOnStartupAsync();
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
