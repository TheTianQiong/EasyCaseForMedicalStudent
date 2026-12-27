using EasyCase.Core;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Windows.UI;

namespace EasyCase.Pages;

public sealed partial class TemplatesPage : Page
{
    private string _expandedId = "";
    private AppStore Store => App.Store;

    public TemplatesPage()
    {
        InitializeComponent();
        Loaded += (_, _) => Build();
    }

    private void Build()
    {
        Root.Children.Clear();
        var header = new StackPanel { Spacing = 2 };
        header.Children.Add(Ui.Txt("科室模板", "M3PageTitle"));
        header.Children.Add(Ui.Caption($"{Store.Catalog.Templates.Count} 个科室模板 · 按专科要求设计的病历结构 · 模板库更新于 {Store.Catalog.UpdatedAt}"));
        Root.Children.Add(header);

        Root.Children.Add(Ui.SoftPanel(
            Ui.Body("每个模板包含专属的问诊清单、专科问诊要点、体格检查与专科查体、辅助检查提示、红旗预警与鉴别诊断思路。模板在 Android 与 Windows 端保持一致，两端导出的病历文件可互相导入。"),
            Ui.Brush("M3PrimaryContainerBrush"), 14, 16));

        foreach (var tpl in Store.Catalog.Templates) Root.Children.Add(BuildTemplateCard(tpl));
    }

    private UIElement BuildTemplateCard(Template tpl)
    {
        var expanded = _expandedId == tpl.Id;
        var accent = Ui.AccentColor(tpl.Accent);
        var fields = RecordEngine.AllFields(tpl);
        var required = fields.Count(f => f.Required);

        var card = new Border
        {
            Background = Ui.Brush("M3CardBrush"),
            BorderBrush = Ui.Brush("M3OutlineSoftBrush"),
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(20),
            Padding = new Thickness(20, 16, 20, 16),
        };
        var grid = Ui.Columns((0, GridUnitType.Auto), (1, GridUnitType.Star));
        grid.ColumnSpacing = 16;
        var avatar = Ui.Avatar(tpl.Accent, tpl.ShortName, 52);
        avatar.VerticalAlignment = VerticalAlignment.Top;
        grid.Children.Add(avatar);

        var content = new StackPanel { Spacing = 9 };
        var titleRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 10 };
        titleRow.Children.Add(new TextBlock { Text = tpl.Name, FontSize = 19, FontWeight = FontWeights.Bold, Foreground = Ui.Brush("M3OnSurfaceBrush") });
        titleRow.Children.Add(Ui.Chip(tpl.Department, new SolidColorBrush(Color.FromArgb(30, accent.R, accent.G, accent.B)), new SolidColorBrush(accent)));
        content.Children.Add(titleRow);
        content.Children.Add(Ui.CaptionOn($"适用：{tpl.SuitableFor}", Ui.Brush("M3TextSecondaryBrush")));
        content.Children.Add(Ui.Body(tpl.Description));

        var meta = new WrapPanel { HorizontalSpacing = 6, VerticalSpacing = 6 };
        void AddMeta(string text) => meta.Children.Add(Ui.Chip(text, Ui.Brush("M3SurfaceVariantBrush") is SolidColorBrush sb ? new SolidColorBrush(Color.FromArgb(150, sb.Color.R, sb.Color.G, sb.Color.B)) : Ui.Brush("M3SurfaceVariantBrush"), Ui.Brush("M3TextSecondaryBrush")));
        AddMeta($"{tpl.Sections.Count} 个模块");
        AddMeta($"{fields.Count} 个字段（必填 {required} 项）");
        AddMeta($"{tpl.Checklist.Count} 项问诊清单");
        AddMeta($"{tpl.Checklist.Count(i => i.Priority == "high")} 项重点");
        if (tpl.RedFlags.Count > 0) AddMeta($"{tpl.RedFlags.Count} 条红旗预警");
        content.Children.Add(meta);

        var buttons = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, Margin = new Thickness(0, 2, 0, 0) };
        buttons.Children.Add(Ui.PrimaryButton("用此模板新建", (_, _) =>
        {
            Store.CreateRecord(tpl.Id);
            App.MainWindow?.OpenEditor();
        }, Ico.Add));
        buttons.Children.Add(Ui.SecondaryButton(expanded ? "收起详情" : "模板详情", (_, _) => Toggle(tpl.Id)));
        content.Children.Add(buttons);

        if (expanded)
        {
            content.Children.Add(Ui.Divider());
            content.Children.Add(DetailBlock("质控要点", accent, new[] { (tpl.AiFocus, false) }));
            var structure = new List<(string, bool)>();
            for (var i = 0; i < tpl.Sections.Count; i++)
            {
                var s = tpl.Sections[i];
                var req = s.Fields.Count(f => f.Required && f.Type != "computed");
                var sub = s.Subtitle.Length > 0 ? "  —  " + s.Subtitle : "";
                structure.Add(($"{i + 1}. {s.Title}（{(req > 0 ? $"必填 {req} 项" : "选填")}）{sub}", false));
            }
            content.Children.Add(DetailBlock("病历结构", accent, structure));
            if (tpl.Checklist.Count > 0)
            {
                var items = tpl.Checklist.Where(i => i.Priority == "high").Select(i => ("[" + i.Group + "] " + i.Text, false)).ToList();
                var normalCount = tpl.Checklist.Count(i => i.Priority != "high");
                if (normalCount > 0) items.Add(($"另有 {normalCount} 项常规核对条目，可在病历编辑页右侧「问诊清单」中查看。", true));
                content.Children.Add(DetailBlock("重点问诊清单", accent, items));
            }
            if (tpl.RedFlags.Count > 0)
            {
                var rules = tpl.RedFlags.Select(r =>
                {
                    var idx = r.Message.IndexOf('：');
                    var title = idx >= 1 && idx <= 24 ? r.Message[..idx] : (r.Message.Length > 24 ? r.Message[..24] : r.Message);
                    return (title, false);
                }).ToList();
                rules.Add(($"命中规则时自动检查立即给出处置提醒；规则仅作教学提示，不替代临床判断。", true));
                content.Children.Add(DetailBlock("红旗预警规则", accent, rules));
            }
            content.Children.Add(DetailBlock("鉴别诊断思路", accent, tpl.Differentials.Select(d => (d, false)).ToList()));
        }

        Grid.SetColumn(content, 1);
        grid.Children.Add(content);
        card.Child = grid;
        return card;
    }

    private static UIElement DetailBlock(string title, Windows.UI.Color accent, IEnumerable<(string Text, bool Muted)> lines)
    {
        var stack = new StackPanel { Spacing = 5 };
        stack.Children.Add(new TextBlock { Text = title, FontSize = 13.5, FontWeight = FontWeights.SemiBold, Foreground = new SolidColorBrush(accent), Margin = new Thickness(0, 2, 0, 2) });
        foreach (var (text, muted) in lines)
        {
            var row = new Grid { ColumnSpacing = 8 };
            row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            row.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            var dot = new Microsoft.UI.Xaml.Shapes.Ellipse
            {
                Width = 5, Height = 5, Margin = new Thickness(2, 7, 0, 0), VerticalAlignment = VerticalAlignment.Top,
                Fill = muted ? Ui.Brush("M3OutlineBrush") : new SolidColorBrush(accent),
            };
            row.Children.Add(dot);
            var block = new TextBlock { Text = text, FontSize = 12.5, LineHeight = 19, TextWrapping = TextWrapping.Wrap, Foreground = muted ? Ui.Brush("M3TextSecondaryBrush") : Ui.Brush("M3OnSurfaceBrush") };
            Grid.SetColumn(block, 1);
            row.Children.Add(block);
            stack.Children.Add(row);
        }
        return stack;
    }

    private void Toggle(string id)
    {
        _expandedId = _expandedId == id ? "" : id;
        var offset = RootScroll.VerticalOffset;
        Build();
        DispatcherQueue.TryEnqueue(() => RootScroll.ChangeView(null, offset, null, true));
    }
}
