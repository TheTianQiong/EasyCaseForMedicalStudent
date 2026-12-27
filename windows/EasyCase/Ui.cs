using System.Text;
using EasyCase.Core;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Windows.ApplicationModel.DataTransfer;
using Windows.Foundation;
using Windows.Storage.Pickers;
using Windows.UI;
using WinRT.Interop;

namespace EasyCase;

public interface IRefreshable
{
    void Refresh();
}

/// <summary>Simple wrapping panel (WinUI has no built-in WrapPanel) used for chips and quick phrases.</summary>
public sealed class WrapPanel : Panel
{
    public double HorizontalSpacing { get; set; } = 8;
    public double VerticalSpacing { get; set; } = 6;

    protected override Size MeasureOverride(Size availableSize)
    {
        var maxWidth = double.IsInfinity(availableSize.Width) ? 800 : availableSize.Width;
        double x = 0, y = 0, rowHeight = 0, maxUsed = 0;
        foreach (var child in Children)
        {
            if (child.Visibility == Visibility.Collapsed) continue;
            child.Measure(new Size(maxWidth, double.PositiveInfinity));
            var d = child.DesiredSize;
            if (x > 0 && x + d.Width > maxWidth + 0.5)
            {
                x = 0;
                y += rowHeight + VerticalSpacing;
                rowHeight = 0;
            }
            x += d.Width + HorizontalSpacing;
            rowHeight = Math.Max(rowHeight, d.Height);
            maxUsed = Math.Max(maxUsed, Math.Min(x - HorizontalSpacing, maxWidth));
        }
        var totalHeight = Children.Count == 0 ? 0 : y + rowHeight;
        return new Size(maxUsed, totalHeight);
    }

    protected override Size ArrangeOverride(Size finalSize)
    {
        double x = 0, y = 0, rowHeight = 0;
        foreach (var child in Children)
        {
            if (child.Visibility == Visibility.Collapsed) continue;
            var d = child.DesiredSize;
            if (x > 0 && x + d.Width > finalSize.Width + 0.5)
            {
                x = 0;
                y += rowHeight + VerticalSpacing;
                rowHeight = 0;
            }
            child.Arrange(new Rect(x, y, d.Width, d.Height));
            x += d.Width + HorizontalSpacing;
            rowHeight = Math.Max(rowHeight, d.Height);
        }
        return finalSize;
    }
}

public static class Ico
{
    public const string Back = "";
    public const string Add = "";
    public const string Delete = "";
    public const string Edit = "";
    public const string Search = "";
    public const string Refresh = "";
    public const string Check = "";
    public const string Close = "";
    public const string Warning = "";
    public const string Info = "";
    public const string Copy = "";
    public const string Share = "";
    public const string Export = "";
    public const string Import = "";
    public const string Sparkle = "";
    public const string Person = "";
    public const string Down = "";
    public const string Up = "";
    public const string Send = "";
    public const string Folder = "";
    public const string Save = "";
    public const string More = "";
    public const string Document = "";
    public const string ChevronRight = "";
    public const string Clock = "";
    public const string Mic = "";
}

public static class Ui
{
    public static Brush Brush(string key) => ThemeManager.ResolveBrush(key);

    public static Color ParseColor(string hex)
    {
        var value = hex.TrimStart('#');
        if (value.Length == 8)
            return Color.FromArgb(Convert.ToByte(value[..2], 16), Convert.ToByte(value.Substring(2, 2), 16),
                Convert.ToByte(value.Substring(4, 2), 16), Convert.ToByte(value.Substring(6, 2), 16));
        if (value.Length == 6)
            return Color.FromArgb(255, Convert.ToByte(value.Substring(0, 2), 16),
                Convert.ToByte(value.Substring(2, 2), 16), Convert.ToByte(value.Substring(4, 2), 16));
        return Color.FromArgb(255, 15, 118, 110);
    }

    public static SolidColorBrush Solid(string hex) => new(ParseColor(hex));

    public static SolidColorBrush WithAlpha(Color color, byte alpha) => new(Color.FromArgb(alpha, color.R, color.G, color.B));

    public static SolidColorBrush WithAlpha(string hex, byte alpha) => WithAlpha(ParseColor(hex), alpha);

    /// <summary>Main brand colour used for accents (template-specific).</summary>
    public static Color AccentColor(string? hex)
    {
        try { return ParseColor(string.IsNullOrWhiteSpace(hex) ? "#0F766E" : hex); }
        catch { return ParseColor("#0F766E"); }
    }

    public static FontIcon Glyph(string glyph, double size = 16, Brush? foreground = null) => new()
    {
        Glyph = glyph,
        FontSize = size,
        Foreground = foreground ?? Brush("M3OnSurfaceBrush"),
    };

    public static TextBlock Txt(string text, string style = "M3Body", Brush? foreground = null)
    {
        var block = new TextBlock { Text = text, TextWrapping = TextWrapping.Wrap };
        if (Application.Current.Resources[style] is Style s) block.Style = s;
        if (foreground is not null) block.Foreground = foreground;
        return block;
    }

    public static TextBlock Title(string text, string style = "M3Title") => Txt(text, style);
    public static TextBlock Body(string text, string style = "M3Body") => Txt(text, style);
    public static TextBlock Caption(string text) => Txt(text, "M3Caption");
    public static TextBlock Label(string text) => Txt(text, "M3Label");

    public static TextBlock CaptionOn(string text, Brush foreground)
    {
        var b = Txt(text, "M3Caption");
        b.Foreground = foreground;
        return b;
    }

    public static Border Card(UIElement? child = null, double padding = 18)
    {
        var border = new Border { Style = (Style)Application.Current.Resources["M3Card"], Padding = new Thickness(padding) };
        if (child is not null) border.Child = child;
        return border;
    }

    public static Border CardAlt(UIElement? child = null, double padding = 16)
    {
        var border = new Border { Style = (Style)Application.Current.Resources["M3CardAlt"], Padding = new Thickness(padding) };
        if (child is not null) border.Child = child;
        return border;
    }

    public static Border SoftPanel(UIElement child, Brush background, double padding = 12, double radius = 14, Brush? border = null)
    {
        var panel = new Border
        {
            Background = background,
            CornerRadius = new CornerRadius(radius),
            Padding = new Thickness(padding),
            Child = child,
        };
        if (border is not null) panel.BorderBrush = border;
        return panel;
    }

    public static Border Chip(string text, Brush? background = null, Brush? foreground = null, double fontSize = 11.5)
    {
        var block = new TextBlock
        {
            Text = text,
            FontSize = fontSize,
            TextWrapping = TextWrapping.NoWrap,
            Foreground = foreground ?? Brush("M3OnSecondaryContainerBrush"),
            FontWeight = FontWeights.SemiBold,
        };
        return new Border
        {
            Style = (Style)Application.Current.Resources["M3Chip"],
            Background = background ?? Brush("M3SecondaryContainerBrush"),
            Child = block,
            VerticalAlignment = VerticalAlignment.Center,
            HorizontalAlignment = HorizontalAlignment.Left,
        };
    }

    public static Border Avatar(string accentHex, string shortName, double size = 44)
    {
        var accent = AccentColor(accentHex);
        var letter = string.IsNullOrWhiteSpace(shortName) ? "医" : shortName.Trim()[..1];
        return new Border
        {
            Width = size,
            Height = size,
            CornerRadius = new CornerRadius(size / 2),
            Background = WithAlpha(accent, 38),
            VerticalAlignment = VerticalAlignment.Center,
            Child = new TextBlock
            {
                Text = letter,
                FontSize = size * 0.42,
                FontWeight = FontWeights.Bold,
                Foreground = new SolidColorBrush(accent),
                HorizontalAlignment = HorizontalAlignment.Center,
                VerticalAlignment = VerticalAlignment.Center,
            },
        };
    }

    public static Button PrimaryButton(string text, RoutedEventHandler? click = null, string? glyph = null)
    {
        var button = new Button { Style = (Style)Application.Current.Resources["M3PrimaryButton"] };
        if (glyph is not null)
        {
            var panel = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6 };
            panel.Children.Add(Glyph(glyph, 14, Brush("M3OnPrimaryBrush")));
            panel.Children.Add(new TextBlock { Text = text });
            button.Content = panel;
        }
        else button.Content = text;
        if (click is not null) button.Click += click;
        return button;
    }

    public static Button SecondaryButton(string text, RoutedEventHandler? click = null, string? glyph = null)
    {
        var button = new Button { Style = (Style)Application.Current.Resources["M3SecondaryButton"] };
        if (glyph is not null)
        {
            var panel = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6 };
            panel.Children.Add(Glyph(glyph, 14, Brush("M3OnSurfaceBrush")));
            panel.Children.Add(new TextBlock { Text = text });
            button.Content = panel;
        }
        else button.Content = text;
        if (click is not null) button.Click += click;
        return button;
    }

    public static Button GhostButton(string text, RoutedEventHandler? click = null)
    {
        var button = new Button { Content = text, Style = (Style)Application.Current.Resources["M3GhostButton"] };
        if (click is not null) button.Click += click;
        return button;
    }

    public static Button IconButton(string glyph, string tooltip, RoutedEventHandler? click = null, Brush? foreground = null)
    {
        var button = new Button
        {
            Content = new FontIcon { Glyph = glyph, FontSize = 15, Foreground = foreground ?? Brush("M3OnSurfaceBrush") },
            Background = new SolidColorBrush(Microsoft.UI.Colors.Transparent),
            BorderThickness = new Thickness(0),
            Padding = new Thickness(8),
            CornerRadius = new CornerRadius(10),
            MinWidth = 36,
            MinHeight = 34,
            VerticalAlignment = VerticalAlignment.Center,
        };
        ToolTipService.SetToolTip(button, tooltip);
        if (click is not null) button.Click += click;
        return button;
    }

    /// <summary>Small rounded chip-style button; selected chips use the filled primary style.</summary>
    public static Button ChipButton(string text, bool selected = false, RoutedEventHandler? click = null, bool enabled = true)
    {
        var button = new Button
        {
            Content = new TextBlock
            {
                Text = text,
                FontSize = 12.5,
                TextWrapping = TextWrapping.Wrap,
                FontWeight = selected ? FontWeights.SemiBold : FontWeights.Normal,
            },
            CornerRadius = new CornerRadius(10),
            Padding = new Thickness(10, 6, 10, 6),
            MinHeight = 0,
            MinWidth = 0,
            IsEnabled = enabled,
            Background = selected ? Brush("M3PrimaryBrush") : Brush("M3CardBrush"),
            Foreground = selected ? Brush("M3OnPrimaryBrush") : Brush("M3OnSurfaceBrush"),
            BorderBrush = selected ? Brush("M3PrimaryBrush") : Brush("M3OutlineSoftBrush"),
            BorderThickness = new Thickness(1),
        };
        if (click is not null) button.Click += click;
        return button;
    }

    public static Button ActionChip(string text, RoutedEventHandler? click = null, string? glyph = null)
    {
        var panel = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 5 };
        if (glyph is not null) panel.Children.Add(Glyph(glyph, 12, Brush("M3OnSecondaryContainerBrush")));
        panel.Children.Add(new TextBlock { Text = text, FontSize = 12.5, TextWrapping = TextWrapping.Wrap });
        var button = new Button
        {
            Content = panel,
            CornerRadius = new CornerRadius(10),
            Padding = new Thickness(10, 6, 10, 6),
            MinHeight = 0,
            MinWidth = 0,
            Background = Brush("M3SecondaryContainerBrush"),
            Foreground = Brush("M3OnSecondaryContainerBrush"),
            BorderThickness = new Thickness(0),
        };
        if (click is not null) button.Click += click;
        return button;
    }

    public static TextBox Input(string value, string placeholder, bool multiline = false, double minHeight = 0, string? label = null, string? hint = null)
    {
        var box = new TextBox
        {
            Text = value ?? "",
            PlaceholderText = placeholder,
            CornerRadius = new CornerRadius(10),
            FontSize = 14,
            AcceptsReturn = multiline,
            TextWrapping = multiline ? TextWrapping.Wrap : TextWrapping.NoWrap,
            IsSpellCheckEnabled = false,
            MinHeight = multiline ? Math.Max(64, minHeight) : 36,
            Padding = new Thickness(10, 7, 10, 7),
            HorizontalAlignment = HorizontalAlignment.Stretch,
        };
        if (label is not null) box.Header = label;
        if (hint is not null) ToolTipService.SetToolTip(box, hint);
        return box;
    }

    public static TextBox WithHeader(this TextBox box, string header)
    {
        box.Header = header;
        return box;
    }

    public static StackPanel Stack(double spacing = 10, Orientation orientation = Orientation.Vertical) =>
        new() { Spacing = spacing, Orientation = orientation };

    public static Grid Columns(params (double width, GridUnitType type)[] columns)
    {
        var grid = new Grid { ColumnSpacing = 12 };
        foreach (var (width, type) in columns)
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(width, type) });
        return grid;
    }

    public static void SetColumn(FrameworkElement element, int column)
    {
        Grid.SetColumn(element, column);
    }

    public static Border Divider() => new() { Style = (Style)Application.Current.Resources["M3Divider"] };

    public static ProgressBar Progress(double value, double height = 6, Brush? foreground = null)
    {
        return new ProgressBar
        {
            Minimum = 0,
            Maximum = 1,
            Value = Math.Clamp(value, 0, 1),
            Height = height,
            CornerRadius = new CornerRadius(height),
            Foreground = foreground ?? Brush("M3PrimaryBrush"),
            Background = WithAlpha(ThemeManager.CurrentSeed, 36),
            HorizontalAlignment = HorizontalAlignment.Stretch,
        };
    }

    // ---------------------------------------------------------- semantic colors

    public static Brush SeverityBrush(string severity) => severity switch
    {
        "critical" => Brush("M3ErrorBrush"),
        "warning" => Brush("M3WarningBrush"),
        _ => Brush("M3PrimaryBrush"),
    };

    public static Brush SeverityBackground(string severity) => severity switch
    {
        "critical" => Brush("M3ErrorContainerBrush"),
        "warning" => Brush("M3TertiaryContainerBrush"),
        _ => Brush("M3PrimaryContainerBrush"),
    };

    public static Brush SeverityForeground(string severity) => severity switch
    {
        "critical" => Brush("M3ErrorBrush"),
        "warning" => Brush("M3OnTertiaryContainerBrush"),
        _ => Brush("M3OnPrimaryContainerBrush"),
    };

    public static Border SeverityChip(string severity)
    {
        var label = severity switch { "critical" => "临床警示", "warning" => "待完善", _ => "提示" };
        return Chip(label, SeverityBackground(severity), SeverityForeground(severity));
    }

    public static Brush ScoreBrush(int score) => score >= 85 ? Brush("M3SuccessBrush")
        : score >= 70 ? Brush("M3PrimaryBrush")
        : score >= 60 ? Brush("M3WarningBrush")
        : Brush("M3ErrorBrush");

    public static Brush ConfidenceBrush(string confidence) => confidence switch
    {
        "high" => Brush("M3SuccessBrush"),
        "low" => Brush("M3WarningBrush"),
        _ => Brush("M3PrimaryBrush"),
    };

    public static string ConfidenceLabel(string confidence) => confidence switch
    {
        "high" => "把握较高",
        "low" => "把握较低 · 需重点核实",
        _ => "把握中等 · 需核实",
    };

    // -------------------------------------------------------------- dialogs/files

    public static async Task<bool> ConfirmAsync(string title, string message, string primaryText = "确定", bool danger = false)
    {
        var root = App.MainWindow?.Content?.XamlRoot;
        if (root is null) return false;
        var dialog = new ContentDialog
        {
            XamlRoot = root,
            Title = title,
            Content = new TextBlock { Text = message, TextWrapping = TextWrapping.Wrap },
            PrimaryButtonText = primaryText,
            CloseButtonText = "取消",
            DefaultButton = danger ? ContentDialogButton.Close : ContentDialogButton.Primary,
        };
        return await dialog.ShowAsync() == ContentDialogResult.Primary;
    }

    public static async Task AlertAsync(string title, string message)
    {
        var root = App.MainWindow?.Content?.XamlRoot;
        if (root is null) return;
        var dialog = new ContentDialog
        {
            XamlRoot = root,
            Title = title,
            Content = new TextBlock { Text = message, TextWrapping = TextWrapping.Wrap, MaxWidth = 520 },
            CloseButtonText = "知道了",
        };
        await dialog.ShowAsync();
    }

    public static async Task<string?> PickOpenTextAsync()
    {
        try
        {
            var picker = new FileOpenPicker { SuggestedStartLocation = PickerLocationId.DocumentsLibrary };
            picker.FileTypeFilter.Add(".json");
            picker.FileTypeFilter.Add("*");
            var hwnd = WindowNative.GetWindowHandle(App.MainWindow);
            InitializeWithWindow.Initialize(picker, hwnd);
            var file = await picker.PickSingleFileAsync();
            if (file is null) return null;
            var props = await file.GetBasicPropertiesAsync();
            if (props.Size > 8 * 1024 * 1024) throw new InvalidDataException("文件过大（超过 8 MB），请确认是否为备份文件");
            using var stream = await file.OpenStreamForReadAsync();
            using var reader = new StreamReader(stream, Encoding.UTF8, detectEncodingFromByteOrderMarks: true);
            return await reader.ReadToEndAsync();
        }
        catch (Exception e)
        {
            App.Log("import.log", $"[{DateTime.Now:O}] {e.Message}\n");
            throw;
        }
    }

    public static Task<string?> PickSaveTextAsync(string suggestedName, string content) =>
        PickSaveBytesAsync(suggestedName, "JSON 文件", ".json", new UTF8Encoding(false).GetBytes(content));

    public static async Task<string?> PickSaveBytesAsync(string suggestedName, string typeLabel, string extension, byte[] bytes)
    {
        try
        {
            var picker = new FileSavePicker { SuggestedStartLocation = PickerLocationId.DocumentsLibrary, SuggestedFileName = suggestedName };
            picker.FileTypeChoices.Add(typeLabel, new List<string> { extension });
            var hwnd = WindowNative.GetWindowHandle(App.MainWindow);
            InitializeWithWindow.Initialize(picker, hwnd);
            var file = await picker.PickSaveFileAsync();
            if (file is null) return null;
            using var stream = await file.OpenStreamForWriteAsync();
            stream.SetLength(0);
            await stream.WriteAsync(bytes, 0, bytes.Length);
            await stream.FlushAsync();
            return file.Name;
        }
        catch (Exception e)
        {
            App.Log("export.log", $"[{DateTime.Now:O}] {e.Message}\n");
            throw;
        }
    }

    public static async Task<Windows.Storage.StorageFile?> PickImageFileAsync()
    {
        try
        {
            var picker = new FileOpenPicker { SuggestedStartLocation = PickerLocationId.PicturesLibrary };
            foreach (var ext in new[] { ".jpg", ".jpeg", ".png", ".bmp", ".tif", ".tiff" }) picker.FileTypeFilter.Add(ext);
            var hwnd = WindowNative.GetWindowHandle(App.MainWindow);
            InitializeWithWindow.Initialize(picker, hwnd);
            return await picker.PickSingleFileAsync();
        }
        catch (Exception e)
        {
            App.Log("import.log", $"[{DateTime.Now:O}] PickImage: {e.Message}\n");
            return null;
        }
    }

    public static void CopyText(string text)
    {
        var package = new DataPackage();
        package.SetText(text);
        Clipboard.SetContent(package);
    }

    public static string SafeFileName(string text)
    {
        var invalid = Path.GetInvalidFileNameChars();
        var cleaned = new string(text.Select(c => invalid.Contains(c) ? '_' : c).ToArray()).Trim();
        return cleaned.Length == 0 ? "未命名" : cleaned;
    }
}
