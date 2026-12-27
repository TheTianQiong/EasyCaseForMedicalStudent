using EasyCase.Core;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;

namespace EasyCase;

/// <summary>First-launch terms gate and the in-app terms reader.</summary>
public static class TermsUi
{
    /// <summary>Full terms text as cards; reused by the first-launch dialog, the reader dialog and the Settings detail page.</summary>
    public static StackPanel BuildInline(TermsDoc terms, double width = 0)
    {
        // No fixed width: the stack stretches to its host and every paragraph wraps, so nothing is clipped.
        var stack = new StackPanel { Spacing = 12, HorizontalAlignment = HorizontalAlignment.Stretch };
        if (width > 0) stack.Width = width;
        var header = new StackPanel { Spacing = 4 };
        header.Children.Add(new TextBlock { Text = terms.Title, FontSize = 20, FontWeight = FontWeights.Bold, Foreground = Ui.Brush("M3OnSurfaceBrush"), TextWrapping = TextWrapping.Wrap });
        header.Children.Add(Ui.Caption($"条款版本：{terms.Version} · 生效日期：{(terms.EffectiveDate.Length > 0 ? terms.EffectiveDate : terms.Version)} · 更新日期：{terms.UpdatedAt}"));
        stack.Children.Add(header);
        stack.Children.Add(Ui.Body(terms.Intro, "M3Body"));
        stack.Children.Add(Ui.SoftPanel(Ui.Txt(terms.Notice, "M3Caption", Ui.Brush("M3OnTertiaryContainerBrush")), Ui.Brush("M3TertiaryContainerBrush"), 12, 12));
        foreach (var section in terms.Sections)
        {
            var card = new StackPanel { Spacing = 6 };
            card.Children.Add(new TextBlock { Text = section.Heading, FontSize = 14.5, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3PrimaryBrush"), TextWrapping = TextWrapping.Wrap });
            foreach (var paragraph in section.Paragraphs)
            {
                card.Children.Add(new TextBlock { Text = paragraph, FontSize = 12.5, LineHeight = 20, TextWrapping = TextWrapping.Wrap, Foreground = Ui.Brush("M3OnSurfaceBrush") });
            }
            stack.Children.Add(Ui.Card(card, 14));
        }
        stack.Children.Add(Ui.SoftPanel(Ui.Txt(terms.Footer, "M3Caption", Ui.Brush("M3OnPrimaryContainerBrush")), Ui.Brush("M3PrimaryContainerBrush"), 12, 12));
        stack.Children.Add(new Border { Height = 8 });
        return stack;
    }

    /// <summary>Blocks the app on first launch (or a new terms version) until the user accepts.</summary>
    public static async Task<bool> EnsureAcceptedAsync()
    {
        var terms = App.Store.Terms;
        if (string.IsNullOrWhiteSpace(terms.Version)) return true;
        if (App.Store.Settings.TermsAcceptedVersion == terms.Version) return true;

        var root = App.MainWindow?.Content?.XamlRoot;
        if (root is null) return false;

        var check = new CheckBox { Content = "我已阅读并理解上述全部条款，同意遵守并承担相应责任", IsChecked = false, Margin = new Thickness(0, 8, 0, 0) };
        var body = new StackPanel { Spacing = 8, HorizontalAlignment = HorizontalAlignment.Stretch };
        body.Children.Add(new TextBlock { Text = "首次使用前，请阅读并同意以下用户使用条款与隐私说明", FontSize = 13, Foreground = Ui.Brush("M3TextSecondaryBrush"), TextWrapping = TextWrapping.Wrap });
        body.Children.Add(new ScrollViewer
        {
            Content = BuildInline(terms, 0),
            Height = 470,
            VerticalScrollBarVisibility = ScrollBarVisibility.Auto,
            HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled,
            HorizontalAlignment = HorizontalAlignment.Stretch,
        });
        body.Children.Add(check);

        var dialog = new ContentDialog
        {
            XamlRoot = root,
            Title = "欢迎使用易病历 EasyCase",
            Content = body,
            PrimaryButtonText = "同意并继续",
            CloseButtonText = "不同意",
            DefaultButton = ContentDialogButton.Primary,
            IsPrimaryButtonEnabled = false,
            FullSizeDesired = false,
        };
        // Widen the dialog (WinUI default content max width is ~548) and let the text wrap inside it.
        dialog.Resources["ContentDialogMaxWidth"] = 780.0;
        dialog.MinWidth = 560;
        dialog.MaxWidth = 780;
        check.Checked += (_, _) => dialog.IsPrimaryButtonEnabled = true;
        check.Unchecked += (_, _) => dialog.IsPrimaryButtonEnabled = false;

        var result = await dialog.ShowAsync();
        if (result == ContentDialogResult.Primary && check.IsChecked == true)
        {
            App.Store.AcceptTerms(terms.Version);
            return true;
        }

        await Ui.AlertAsync("需要同意条款才能使用", "易病历 EasyCase 是本地运行的病历采集与学习工具，需要你阅读并同意用户使用条款与隐私说明（特别是医疗免责、隐私保护与 AI/同步相关条款）后方可使用。如不同意，应用将退出。");
        return false;
    }

    public static async Task ShowAsync()
    {
        var terms = App.Store.Terms;
        var root = App.MainWindow?.Content?.XamlRoot;
        if (root is null) return;
        if (string.IsNullOrWhiteSpace(terms.Version))
        {
            await Ui.AlertAsync("使用条款", "未找到内置的用户使用条款文件，请重新安装应用。");
            return;
        }
        var dialog = new ContentDialog
        {
            XamlRoot = root,
            Title = "用户使用条款",
            Content = new ScrollViewer
            {
                Content = BuildInline(terms, 0),
                Height = 520,
                VerticalScrollBarVisibility = ScrollBarVisibility.Auto,
                HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled,
                HorizontalAlignment = HorizontalAlignment.Stretch,
            },
            CloseButtonText = "关闭",
        };
        dialog.Resources["ContentDialogMaxWidth"] = 780.0;
        dialog.MinWidth = 560;
        dialog.MaxWidth = 780;
        await dialog.ShowAsync();
    }
}
