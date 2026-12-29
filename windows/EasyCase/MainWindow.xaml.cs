using EasyCase.Core;
using System.Runtime.InteropServices;
using Microsoft.UI;
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Animation;
using Windows.Graphics;
using Windows.UI;
using WinRT.Interop;

namespace EasyCase;

public sealed partial class MainWindow : Window
{
    [DllImport("user32.dll")]
    private static extern uint GetDpiForWindow(IntPtr hwnd);

    public static MainWindow? Instance { get; private set; }
    private AppWindowTitleBar? _titleBar;

    public MainWindow()
    {
        InitializeComponent();
        Instance = this;
        ExtendsContentIntoTitleBar = true;
        SetTitleBar(AppTitleBar);
        Title = "易病历 EasyCase";
        ResizeAndCenter(1600, 960);
        SetWindowIcon();
        ApplyTheme(App.Store.Settings.Theme, App.Store.Settings.ThemeColor);
        Closed += (_, _) =>
        {
            AppLog.Info("Lifecycle", "MainWindow closed");
            App.Store.Flush();
        };
        Nav.SelectedItem = Nav.MenuItems[0];
        Navigate("home");
    }

    public void Navigate(string route)
    {
        var type = route switch
        {
            "home" => typeof(Pages.DashboardPage),
            "templates" => typeof(Pages.TemplatesPage),
            "settings" => typeof(Pages.SettingsPage),
            "editor" => typeof(Pages.EditorPage),
            _ => typeof(Pages.DashboardPage),
        };
        AppLog.Action("navigate", $"to={route}");
        if (route != "editor")
        {
            Nav.PaneDisplayMode = NavigationViewPaneDisplayMode.Left;
            Nav.IsPaneToggleButtonVisible = true;
        }
        if (ContentFrame.CurrentSourcePageType != type)
            ContentFrame.Navigate(type, null, new EntranceNavigationTransitionInfo());
        SyncSelection(route);
    }

    public void OpenEditor()
    {
        AppLog.Info("Lifecycle", "OpenEditor");
        // In the editor the NavigationView would place its pane toggle right next to the page's own
        // back button, so hide the pane toggle entirely and give the full width to the record form.
        Nav.PaneDisplayMode = NavigationViewPaneDisplayMode.LeftMinimal;
        Nav.IsPaneToggleButtonVisible = false;
        if (ContentFrame.CurrentSourcePageType != typeof(Pages.EditorPage))
            ContentFrame.Navigate(typeof(Pages.EditorPage), null, new EntranceNavigationTransitionInfo());
        Nav.SelectedItem = null;
    }

    public void BackToHome()
    {
        AppLog.Action("back_home");
        Navigate("home");
    }

    /// <summary>Opens the dedicated AI guided HPI consultation page (keeping the editor's current record open).</summary>
    public void OpenConsult()
    {
        AppLog.Action("consult_open", $"record={LogRedactor.ShortId(App.Store.Current?.Id)} template={App.Store.Current?.TemplateId}");
        Nav.PaneDisplayMode = NavigationViewPaneDisplayMode.LeftMinimal;
        Nav.IsPaneToggleButtonVisible = false;
        if (ContentFrame.CurrentSourcePageType != typeof(Pages.ConsultPage))
            ContentFrame.Navigate(typeof(Pages.ConsultPage), null, new EntranceNavigationTransitionInfo());
        Nav.SelectedItem = null;
    }

    public void BackToEditor()
    {
        if (App.Store.Current is null)
        {
            BackToHome();
            return;
        }
        OpenEditor();
    }

    public void RefreshCurrentPage()
    {
        if (ContentFrame.Content is IRefreshable refreshable)
            refreshable.Refresh();
    }

    private void SyncSelection(string route)
    {
        NavigationViewItem? target = null;
        foreach (var item in Nav.MenuItems.OfType<NavigationViewItem>())
        {
            if ((item.Tag as string) == route)
            {
                target = item;
                break;
            }
        }
        Nav.SelectedItem = target;
    }

    private void Nav_SelectionChanged(NavigationView sender, NavigationViewSelectionChangedEventArgs args)
    {
        if (args.SelectedItem is NavigationViewItem item && item.Tag is string tag)
        {
            if (ContentFrame.CurrentSourcePageType == typeof(Pages.EditorPage))
                App.Store.CloseEditor();
            Navigate(tag);
        }
    }

    public void ApplyTheme(string theme, string? colorId = null)
    {
        RootGrid.RequestedTheme = theme switch
        {
            "light" => ElementTheme.Light,
            "dark" => ElementTheme.Dark,
            _ => ElementTheme.Default,
        };
        var dark = theme switch
        {
            "light" => false,
            "dark" => true,
            _ => Application.Current.RequestedTheme == ApplicationTheme.Dark,
        };
        ThemeManager.Apply(dark, colorId ?? App.Store.Settings.ThemeColor);
        try { RootGrid.Background = Ui.Brush("M3BackgroundBrush"); } catch { }
        var effective = dark ? ElementTheme.Dark : ElementTheme.Light;
        if (_titleBar is not null)
        {
            var foreground = effective == ElementTheme.Dark ? Colors.White : Color.FromArgb(255, 32, 32, 32);
            var inactive = effective == ElementTheme.Dark
                ? Color.FromArgb(160, 255, 255, 255)
                : Color.FromArgb(160, 32, 32, 32);
            _titleBar.ButtonForegroundColor = foreground;
            _titleBar.ButtonHoverForegroundColor = foreground;
            _titleBar.ButtonPressedForegroundColor = foreground;
            _titleBar.ButtonInactiveForegroundColor = inactive;
            _titleBar.ButtonHoverBackgroundColor = Color.FromArgb(24, 128, 128, 128);
            _titleBar.ButtonPressedBackgroundColor = Color.FromArgb(40, 128, 128, 128);
        }
    }

    /// <summary>Re-evaluates a system-following theme (called when Windows switches light/dark mode).</summary>
    public void RefreshThemeFromSettings() => ApplyTheme(App.Store.Settings.Theme, App.Store.Settings.ThemeColor);

    private void SetWindowIcon()
    {
        try
        {
            var iconPath = Path.Combine(AppContext.BaseDirectory, "Assets", "app-icon.ico");
            if (File.Exists(iconPath))
            {
                var hwnd = WindowNative.GetWindowHandle(this);
                var id = Win32Interop.GetWindowIdFromWindow(hwnd);
                AppWindow.GetFromWindowId(id).SetIcon(iconPath);
            }
        }
        catch
        {
            // icon is optional
        }
    }

    private void ResizeAndCenter(int width, int height)
    {
        try
        {
            var hwnd = WindowNative.GetWindowHandle(this);
            var id = Win32Interop.GetWindowIdFromWindow(hwnd);
            var appWindow = AppWindow.GetFromWindowId(id);
            var display = DisplayArea.GetFromWindowId(id, DisplayAreaFallback.Primary);
            var work = display.WorkArea;
            // WinUI sizes are logical (DIPs) while AppWindow works in physical pixels; convert using the window DPI.
            var scale = Math.Max(1.0, GetDpiForWindow(hwnd) / 96.0);
            var targetW = (int)Math.Round(width * scale);
            var targetH = (int)Math.Round(height * scale);
            var w = Math.Min(targetW, Math.Max((int)(1000 * scale), work.Width - 32));
            var h = Math.Min(targetH, Math.Max((int)(680 * scale), work.Height - 32));
            var x = work.X + Math.Max(0, (work.Width - w) / 2);
            var y = work.Y + Math.Max(0, (work.Height - h) / 2);
            appWindow.MoveAndResize(new RectInt32(x, y, w, h));
            var titleBar = appWindow.TitleBar;
            _titleBar = titleBar;
            titleBar.ExtendsContentIntoTitleBar = true;
            titleBar.ButtonBackgroundColor = Colors.Transparent;
            titleBar.ButtonInactiveBackgroundColor = Colors.Transparent;
        }
        catch
        {
            // fall back to the system default window size
        }
    }
}
