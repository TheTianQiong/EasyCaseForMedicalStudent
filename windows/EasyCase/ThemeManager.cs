using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Media;
using Windows.UI;
using Windows.UI.ViewManagement;

namespace EasyCase;

public sealed record ThemeColorPreset(string Id, string Label, string SeedHex);

/// <summary>
/// Resolves the app palette (light/dark + accent colour) without depending on Application.RequestedTheme.
/// Code-built UI reads brushes through <see cref="Ui.Brush"/>, which delegates here.
/// </summary>
public static class ThemeManager
{
    public static readonly IReadOnlyList<ThemeColorPreset> Presets = new List<ThemeColorPreset>
    {
        new("teal", "青黛", "#0F766E"),
        new("blue", "晴蓝", "#2563EB"),
        new("indigo", "靛青", "#4F46E5"),
        new("green", "松绿", "#15803D"),
        new("orange", "琥珀", "#C2410C"),
        new("rose", "绯红", "#BE123C"),
        new("purple", "紫藤", "#6D28D9"),
        new("system", "跟随系统", ""),
    };

    public static bool IsDark { get; private set; }
    public static string CurrentColorId { get; private set; } = "teal";
    public static Color CurrentSeed { get; private set; } = Ui.ParseColor("#0F766E");

    private static readonly Dictionary<string, Color> Palette = new();
    private static readonly Dictionary<string, Brush> BrushCache = new();

    public static Color SeedFor(string? colorId)
    {
        if (string.IsNullOrWhiteSpace(colorId)) colorId = "teal";
        if (colorId == "system")
        {
            try
            {
                var settings = new UISettings();
                return settings.GetColorValue(UIColorType.Accent);
            }
            catch
            {
                return Ui.ParseColor("#0F766E");
            }
        }
        var preset = Presets.FirstOrDefault(p => p.Id == colorId);
        return Ui.ParseColor(string.IsNullOrEmpty(preset?.SeedHex) ? "#0F766E" : preset!.SeedHex);
    }

    public static bool ResolveDark(string themeMode)
    {
        if (themeMode == "light") return false;
        if (themeMode == "dark") return true;
        return Application.Current.RequestedTheme == ApplicationTheme.Dark;
    }

    public static void Apply(string themeMode, string? colorId)
    {
        Apply(ResolveDark(themeMode), colorId);
    }

    public static void Apply(bool dark, string? colorId)
    {
        CurrentColorId = string.IsNullOrWhiteSpace(colorId) ? CurrentColorId : colorId!;
        IsDark = dark;
        CurrentSeed = SeedFor(CurrentColorId);
        Palette.Clear();
        BrushCache.Clear();
        foreach (var (key, value) in BuildPalette(dark, CurrentSeed))
        {
            Palette[key] = value;
            BrushCache[key] = new SolidColorBrush(value);
        }
        UpdateThemeDictionaries(CurrentSeed);
    }

    public static Color ResolveColor(string key)
    {
        if (Palette.TryGetValue(key, out var c)) return c;
        if (Application.Current.Resources[key] is SolidColorBrush b) return b.Color;
        return Palette.TryGetValue("M3OnSurfaceBrush", out var fallback) ? fallback : Microsoft.UI.Colors.White;
    }

    public static Brush ResolveBrush(string key)
    {
        if (BrushCache.TryGetValue(key, out var brush)) return brush;
        return (Brush)Application.Current.Resources[key];
    }

    private static Color Blend(Color a, Color b, double t) => Color.FromArgb(
        255,
        (byte)Math.Round(a.R + (b.R - a.R) * t),
        (byte)Math.Round(a.G + (b.G - a.G) * t),
        (byte)Math.Round(a.B + (b.B - a.B) * t));

    /// <summary>Dialog/ContentDialog hosts live in the popup root and read Application resources, so keep theme dictionaries in sync too.</summary>
    private static void UpdateThemeDictionaries(Color seed)
    {
        try
        {
            foreach (var merged in Application.Current.Resources.MergedDictionaries)
            {
                if (merged.ThemeDictionaries is null || !merged.ThemeDictionaries.ContainsKey("Light") || !merged.ThemeDictionaries.ContainsKey("Dark"))
                    continue;
                if (merged.ThemeDictionaries["Light"] is ResourceDictionary light)
                {
                    foreach (var (key, value) in BuildPalette(false, seed)) light[key] = new SolidColorBrush(value);
                }
                if (merged.ThemeDictionaries["Dark"] is ResourceDictionary darkDict)
                {
                    foreach (var (key, value) in BuildPalette(true, seed)) darkDict[key] = new SolidColorBrush(value);
                }
            }
        }
        catch
        {
            // Resource dictionary updates are best-effort; code-built UI already uses the resolved palette.
        }
    }

    public static Dictionary<string, Color> BuildPalette(bool dark, Color seed)
    {
        var white = Color.FromArgb(255, 255, 255, 255);
        var black = Color.FromArgb(255, 0, 0, 0);
        if (!dark)
        {
            return new Dictionary<string, Color>
            {
                ["M3PrimaryBrush"] = Blend(seed, black, 0.06),
                ["M3OnPrimaryBrush"] = white,
                ["M3PrimaryContainerBrush"] = Blend(seed, white, 0.84),
                ["M3OnPrimaryContainerBrush"] = Blend(seed, black, 0.58),
                ["M3SecondaryBrush"] = Blend(seed, Color.FromArgb(255, 75, 85, 99), 0.35),
                ["M3OnSecondaryBrush"] = white,
                ["M3SecondaryContainerBrush"] = Blend(seed, white, 0.80),
                ["M3OnSecondaryContainerBrush"] = Blend(seed, black, 0.64),
                ["M3TertiaryBrush"] = Ui.ParseColor("#D97706"),
                ["M3OnTertiaryBrush"] = white,
                ["M3TertiaryContainerBrush"] = Ui.ParseColor("#FEF3C7"),
                ["M3OnTertiaryContainerBrush"] = Ui.ParseColor("#451A03"),
                ["M3BackgroundBrush"] = Ui.ParseColor("#F7FAF9"),
                ["M3SurfaceBrush"] = Ui.ParseColor("#F7FAF9"),
                ["M3CardBrush"] = Ui.ParseColor("#FFFFFF"),
                ["M3CardAltBrush"] = Ui.ParseColor("#F1F5F3"),
                ["M3SurfaceVariantBrush"] = Ui.ParseColor("#E7EFED"),
                ["M3OnSurfaceBrush"] = Ui.ParseColor("#191C1B"),
                ["M3TextSecondaryBrush"] = Ui.ParseColor("#6B7A76"),
                ["M3OutlineBrush"] = Ui.ParseColor("#BEC9C6"),
                ["M3OutlineSoftBrush"] = Ui.ParseColor("#E1E8E6"),
                ["M3ErrorBrush"] = Ui.ParseColor("#BA1A1A"),
                ["M3ErrorContainerBrush"] = Ui.ParseColor("#FFDAD6"),
                ["M3SuccessBrush"] = Ui.ParseColor("#16A34A"),
                ["M3SuccessContainerBrush"] = Ui.ParseColor("#ECFDF5"),
                ["M3WarningBrush"] = Ui.ParseColor("#F59E0B"),
            };
        }
        return new Dictionary<string, Color>
        {
            ["M3PrimaryBrush"] = Blend(seed, white, 0.55),
            ["M3OnPrimaryBrush"] = Blend(seed, black, 0.72),
            ["M3PrimaryContainerBrush"] = Blend(seed, black, 0.55),
            ["M3OnPrimaryContainerBrush"] = Blend(seed, white, 0.82),
            ["M3SecondaryBrush"] = Blend(seed, white, 0.66),
            ["M3OnSecondaryBrush"] = Blend(seed, black, 0.66),
            ["M3SecondaryContainerBrush"] = Blend(seed, black, 0.45),
            ["M3OnSecondaryContainerBrush"] = Blend(seed, white, 0.84),
            ["M3TertiaryBrush"] = Ui.ParseColor("#FFC85C"),
            ["M3OnTertiaryBrush"] = Ui.ParseColor("#422C00"),
            ["M3TertiaryContainerBrush"] = Ui.ParseColor("#604100"),
            ["M3OnTertiaryContainerBrush"] = Ui.ParseColor("#FFE0A3"),
            ["M3BackgroundBrush"] = Ui.ParseColor("#0F1413"),
            ["M3SurfaceBrush"] = Ui.ParseColor("#0F1413"),
            ["M3CardBrush"] = Ui.ParseColor("#171D1B"),
            ["M3CardAltBrush"] = Ui.ParseColor("#1B2220"),
            ["M3SurfaceVariantBrush"] = Ui.ParseColor("#3F4946"),
            ["M3OnSurfaceBrush"] = Ui.ParseColor("#E1E3E1"),
            ["M3TextSecondaryBrush"] = Ui.ParseColor("#A8B3AF"),
            ["M3OutlineBrush"] = Ui.ParseColor("#3F4946"),
            ["M3OutlineSoftBrush"] = Ui.ParseColor("#2A3330"),
            ["M3ErrorBrush"] = Ui.ParseColor("#FFB4AB"),
            ["M3ErrorContainerBrush"] = Ui.ParseColor("#93000A"),
            ["M3SuccessBrush"] = Ui.ParseColor("#4ADE80"),
            ["M3SuccessContainerBrush"] = Ui.ParseColor("#052E16"),
            ["M3WarningBrush"] = Ui.ParseColor("#FBBF24"),
        };
    }
}
