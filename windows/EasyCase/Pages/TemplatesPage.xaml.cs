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
    private string _customTemplateId = "";
    private string _examTemplateId = "";
    private string _examSectionId = "pe";
    private string _examTitle = "体格检查";
    private string _examSubtitle = "";
    private string _examError = "";
    private List<DraftField> _examFields = new() { new() };
    private string _editorModuleId = "";
    private string _editorTitle = "";
    private string _editorSubtitle = "";
    private string _editorError = "";
    private List<DraftField> _draftFields = new() { new DraftField() };
    private AppStore Store => App.Store;

    private sealed class DraftField
    {
        public string Id = "";
        public string Label = "";
        public string Type = "textarea";
        public bool Required;
        public string Hint = "";
        public string Placeholder = "";
        public string Options = "";
        public string Unit = "";
        public string Normal = "";
        public string Suggestions = "";
    }

    private sealed record ModulePreset(string Name, string Title, string Subtitle, string Label, string Hint, string Placeholder);

    private static readonly List<ModulePreset> Presets = new()
    {
        new("案例摘要", "案例摘要", "供教学讨论使用的病例摘要", "案例摘要",
            "简要概括主诉、现病史、查体、辅助检查、诊断与诊治要点",
            "患者××，因……就诊，查体……，辅助检查……，初步诊断……，予……治疗。"),
        new("学习收获", "学习收获", "本次接诊与病历书写的学习体会", "学习收获",
            "总结问诊技巧、鉴别诊断思路、沟通方式与不足之处",
            "通过本例掌握了……问诊要点，认识到……"),
        new("带教点评", "带教点评", "带教老师或小组互评意见", "带教点评",
            "记录带教老师或同学的点评与改进建议",
            "问诊条理清晰，需进一步追问……"),
        new("空白模块", "", "", "内容", "", ""),
    };

    private static readonly (string Code, string Label)[] FieldTypes =
    {
        ("text", "单行文本"), ("textarea", "多行文本"), ("number", "数字"),
        ("decimal", "小数"), ("select", "单选"), ("multi", "多选"),
    };

    public TemplatesPage()
    {
        InitializeComponent();
        Loaded += (_, _) => Build();
    }

    private void Build()
    {
        Root.Children.Clear();
        if (_examTemplateId.Length > 0)
        {
            var examTpl = Store.Catalog.Templates.FirstOrDefault(t => t.Id == _examTemplateId);
            if (examTpl is not null)
            {
                BuildExamManager(examTpl);
                return;
            }
            _examTemplateId = "";
            _examSectionId = "";
        }
        if (_customTemplateId.Length > 0)
        {
            var customTpl = Store.Catalog.Templates.FirstOrDefault(t => t.Id == _customTemplateId);
            if (customTpl is not null)
            {
                BuildCustomManager(customTpl);
                return;
            }
            _customTemplateId = "";
        }
        var header = new StackPanel { Spacing = 2 };
        header.Children.Add(Ui.Txt("科室模板", "M3PageTitle"));
        header.Children.Add(Ui.Caption($"{Store.Catalog.Templates.Count} 个科室模板 · 按专科要求设计的病历结构 · 模板库更新于 {Store.Catalog.UpdatedAt}"));
        Root.Children.Add(header);

        Root.Children.Add(Ui.SoftPanel(
            Ui.Body("每个模板包含专属的问诊清单、专科问诊要点、体格检查与专科查体、辅助检查提示、红旗预警与鉴别诊断思路。点击「定制章节模板」可选择任意章节（主诉、现病史、专科问诊、既往史、个人史、婚育史、家族史、生命体征、体格检查、辅助检查、诊断、诊疗计划等）按本院格式修改章节标题、字段名称/类型/顺序/必填/单选多选选项/一键正常默认值与快捷短语（仅本机生效）；点击「自定义模块」可添加案例摘要、学习收获、带教点评等扩展模块。"),
            Ui.Brush("M3PrimaryContainerBrush"), 14, 16));

        foreach (var tpl in Store.Catalog.Templates) Root.Children.Add(BuildTemplateCard(tpl));
    }

    private void RebuildPreservingScroll()
    {
        var offset = RootScroll.VerticalOffset;
        Build();
        DispatcherQueue.TryEnqueue(() => RootScroll.ChangeView(null, offset, null, true));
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
        var customCount = Store.CustomModulesFor(tpl.Id).Count;
        if (customCount > 0) AddMeta($"{customCount} 个自定义模块");
        var customizedSections = tpl.Sections.Count(s => !s.Id.StartsWith(CustomModules.Prefix, StringComparison.Ordinal) && Store.SectionTemplateFor(tpl.Id, s.Id) is not null);
        if (customizedSections > 0) AddMeta($"已定制 {customizedSections} 个章节");
        content.Children.Add(meta);

        var buttons = new WrapPanel { Margin = new Thickness(0, 2, 0, 0) };
        buttons.Children.Add(WithGap(Ui.PrimaryButton("用此模板新建", (_, _) =>
        {
            Store.CreateRecord(tpl.Id);
            App.MainWindow?.OpenEditor();
        }, Ico.Add)));
        buttons.Children.Add(WithGap(Ui.SecondaryButton("定制章节模板", (_, _) => OpenExamManager(tpl.Id), Ico.Edit)));
        buttons.Children.Add(WithGap(Ui.SecondaryButton("自定义模块", (_, _) => OpenCustomManager(tpl.Id), Ico.Add)));
        buttons.Children.Add(WithGap(Ui.SecondaryButton(expanded ? "收起详情" : "模板详情", (_, _) => Toggle(tpl.Id))));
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
                var customTag = s.Id.StartsWith(CustomModules.Prefix, StringComparison.Ordinal) ? "【自定义】" : "";
                structure.Add(($"{i + 1}. {s.Title}{customTag}（{(req > 0 ? $"必填 {req} 项" : "选填")}）{sub}", false));
            }
            structure.Add(("自定义模块会出现在病历填写页，并在导出的标准病历中位于「诊疗计划」之后、签名之前；某模块留空时不会输出。", true));
            content.Children.Add(DetailBlock("病历结构", accent, structure));
            var detailActions = new WrapPanel();
            var examBtn = Ui.SecondaryButton("定制章节模板", (_, _) => OpenExamManager(tpl.Id), Ico.Edit);
            examBtn.Margin = new Thickness(0, 0, 8, 6);
            detailActions.Children.Add(examBtn);
            var manageBtn = Ui.SecondaryButton("管理自定义模块（案例摘要 / 学习收获 / 带教点评）", (_, _) => OpenCustomManager(tpl.Id), Ico.Add);
            manageBtn.Margin = new Thickness(0, 0, 8, 6);
            detailActions.Children.Add(manageBtn);
            content.Children.Add(detailActions);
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

    private static FrameworkElement WithGap(FrameworkElement element)
    {
        element.Margin = new Thickness(0, 0, 8, 6);
        return element;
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

    // ------------------------------------------------------ custom modules UI

    private void OpenCustomManager(string templateId)
    {
        _customTemplateId = templateId;
        ResetEditor();
        RebuildPreservingScroll();
    }

    private void CloseCustomManager()
    {
        _customTemplateId = "";
        ResetEditor();
        RebuildPreservingScroll();
    }

    private void ResetEditor()
    {
        _editorModuleId = "";
        _editorTitle = "";
        _editorSubtitle = "";
        _editorError = "";
        _draftFields = new List<DraftField> { new() };
    }

    private void ApplyPreset(ModulePreset p)
    {
        _editorModuleId = "";
        _editorTitle = p.Title;
        _editorSubtitle = p.Subtitle;
        _draftFields = new List<DraftField>
        {
            new() { Label = p.Label, Type = "textarea", Hint = p.Hint, Placeholder = p.Placeholder },
        };
        _editorError = "";
        RebuildPreservingScroll();
    }

    private void LoadModule(SectionDef m)
    {
        _editorModuleId = m.Id;
        _editorTitle = m.Title;
        _editorSubtitle = m.Subtitle;
        _editorError = "";
        _draftFields = m.Fields.Count == 0
            ? new List<DraftField> { new() }
            : m.Fields.Select(f => new DraftField
            {
                Id = f.Id, Label = f.Label, Type = f.Type, Required = f.Required,
                Hint = f.Hint, Placeholder = f.Placeholder,
                Options = string.Join("\n", f.Options), Unit = f.Unit,
            }).ToList();
        RebuildPreservingScroll();
    }

    private void DeleteModule(SectionDef m)
    {
        if (_editorModuleId == m.Id) ResetEditor();
        Store.DeleteCustomModule(_customTemplateId, m.Id);
        RebuildPreservingScroll();
    }

    private void SaveEditor()
    {
        var title = _editorTitle.Trim();
        if (title.Length == 0)
        {
            _editorError = "请填写模块名称";
            RebuildPreservingScroll();
            return;
        }
        var valid = _draftFields.Where(f => f.Label.Trim().Length > 0).ToList();
        if (valid.Count == 0)
        {
            _editorError = "请至少添加一个带名称的字段";
            RebuildPreservingScroll();
            return;
        }
        var moduleId = _editorModuleId.StartsWith(CustomModules.Prefix, StringComparison.Ordinal)
            ? _editorModuleId
            : CustomModules.Prefix + "m" + DateTimeOffset.UtcNow.ToUnixTimeMilliseconds().ToString("x");
        var fields = new List<FieldDef>();
        for (var i = 0; i < valid.Count; i++)
        {
            var df = valid[i];
            var fid = df.Id.StartsWith(moduleId + ".", StringComparison.Ordinal) ? df.Id : $"{moduleId}.f{i + 1}";
            var options = df.Options.Split(new[] { '\n', '，', ',', '；', ';' }, StringSplitOptions.RemoveEmptyEntries)
                .Select(o => o.Trim()).Where(o => o.Length > 0).Distinct().ToList();
            var type = (df.Type is "select" or "multi") && options.Count == 0 ? "text" : df.Type;
            fields.Add(new FieldDef
            {
                Id = fid,
                Label = df.Label.Trim(),
                Type = type,
                Required = df.Required,
                Placeholder = df.Placeholder.Trim(),
                Hint = df.Hint.Trim(),
                Options = options,
                Unit = df.Unit.Trim(),
                Rows = type == "textarea" ? 4 : null,
            });
        }
        Store.SaveCustomModule(_customTemplateId, new SectionDef
        {
            Id = moduleId,
            Title = title,
            Subtitle = _editorSubtitle.Trim(),
            NormalPreset = false,
            Fields = fields,
        });
        ResetEditor();
        RebuildPreservingScroll();
    }

    private void BuildCustomManager(Template tpl)
    {
        var top = new StackPanel { Spacing = 10 };
        var back = Ui.SecondaryButton("← 返回模板列表", (_, _) => CloseCustomManager());
        back.HorizontalAlignment = HorizontalAlignment.Left;
        top.Children.Add(back);
        top.Children.Add(Ui.Txt($"自定义模块 · {tpl.Name}", "M3PageTitle"));
        top.Children.Add(Ui.Caption("为当前科室模板添加扩展模块（如案例摘要、学习收获、带教点评等）。保存后立即出现在病历填写页、质控统计与标准病历导出中，两端数据格式一致。"));
        Root.Children.Add(top);

        var modules = Store.CustomModulesFor(tpl.Id);
        if (modules.Count > 0)
        {
            var list = new StackPanel { Spacing = 8 };
            list.Children.Add(Ui.Label($"已有自定义模块（{modules.Count}）"));
            foreach (var m in modules)
            {
                var captured = m;
                var row = Ui.Columns((1, GridUnitType.Star), (0, GridUnitType.Auto), (0, GridUnitType.Auto));
                var info = new StackPanel { Spacing = 2 };
                info.Children.Add(new TextBlock { Text = m.Title, FontSize = 15, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnSurfaceBrush") });
                info.Children.Add(Ui.Caption(string.Join("、", m.Fields.Select(f => f.Label))));
                row.Children.Add(info);
                var editBtn = Ui.SecondaryButton("编辑", (_, _) => LoadModule(captured), Ico.Edit);
                editBtn.Margin = new Thickness(0, 0, 8, 0);
                Grid.SetColumn(editBtn, 1);
                row.Children.Add(editBtn);
                var delBtn = Ui.SecondaryButton("删除", (_, _) => DeleteModule(captured));
                Grid.SetColumn(delBtn, 2);
                row.Children.Add(delBtn);
                list.Children.Add(Ui.SoftPanel(row, Ui.Brush("M3CardBrush"), 10, 12, Ui.Brush("M3OutlineSoftBrush")));
            }
            Root.Children.Add(list);
        }

        Root.Children.Add(Ui.Divider());
        var presetPanel = new StackPanel { Spacing = 6 };
        presetPanel.Children.Add(Ui.Label("快速新建"));
        var presetWrap = new WrapPanel();
        foreach (var p in Presets)
        {
            var captured = p;
            var chip = Ui.ActionChip(p.Name, (_, _) => ApplyPreset(captured));
            chip.Margin = new Thickness(0, 0, 8, 8);
            presetWrap.Children.Add(chip);
        }
        presetPanel.Children.Add(presetWrap);
        Root.Children.Add(presetPanel);

        var editing = _editorModuleId.StartsWith(CustomModules.Prefix, StringComparison.Ordinal);
        var editor = new StackPanel { Spacing = 10 };
        var editorTitleRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
        editorTitleRow.Children.Add(Ui.Txt(editing ? "编辑模块" : "新建模块", "M3Title"));
        if (editing)
        {
            var cancelEdit = Ui.ActionChip("取消编辑", (_, _) => { ResetEditor(); RebuildPreservingScroll(); });
            editorTitleRow.Children.Add(cancelEdit);
        }
        editor.Children.Add(editorTitleRow);

        var titleBox = Ui.Input(_editorTitle, "如：案例摘要").WithHeader("模块名称 *");
        titleBox.TextChanged += (_, _) => { _editorTitle = titleBox.Text; _editorError = ""; };
        editor.Children.Add(titleBox);
        var subBox = Ui.Input(_editorSubtitle, "显示在病历填写页顶部，例如：供教学讨论使用的病例摘要").WithHeader("模块说明（可选）");
        subBox.TextChanged += (_, _) => _editorSubtitle = subBox.Text;
        editor.Children.Add(subBox);

        for (var i = 0; i < _draftFields.Count; i++)
        {
            var index = i;
            var df = _draftFields[i];
            var card = new StackPanel { Spacing = 8 };
            var head = Ui.Columns((1, GridUnitType.Star), (0, GridUnitType.Auto), (0, GridUnitType.Auto));
            head.Children.Add(new TextBlock { Text = $"字段 {i + 1}", FontSize = 13.5, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnSurfaceBrush"), VerticalAlignment = VerticalAlignment.Center });
            var reqBox = new CheckBox { Content = "必填", IsChecked = df.Required };
            reqBox.Checked += (_, _) => df.Required = true;
            reqBox.Unchecked += (_, _) => df.Required = false;
            Grid.SetColumn(reqBox, 1);
            head.Children.Add(reqBox);
            var delField = Ui.ActionChip("删除", (_, _) =>
            {
                if (_draftFields.Count <= 1) return;
                _draftFields.RemoveAt(index);
                RebuildPreservingScroll();
            });
            delField.IsEnabled = _draftFields.Count > 1;
            Grid.SetColumn(delField, 2);
            head.Children.Add(delField);
            card.Children.Add(head);

            var labelBox = Ui.Input(df.Label, "如：案例摘要").WithHeader("字段名称 *");
            labelBox.TextChanged += (_, _) => { df.Label = labelBox.Text; _editorError = ""; };
            card.Children.Add(labelBox);

            card.Children.Add(Ui.Caption("填写方式"));
            var types = new WrapPanel();
            foreach (var (code, label) in FieldTypes)
            {
                var capturedCode = code;
                var chip = Ui.ChipButton(label, df.Type == code, (_, _) =>
                {
                    df.Type = capturedCode;
                    RebuildPreservingScroll();
                });
                chip.Margin = new Thickness(0, 0, 6, 6);
                types.Children.Add(chip);
            }
            card.Children.Add(types);

            if (df.Type is "select" or "multi")
            {
                var optionsBox = Ui.Input(df.Options, "选项一\n选项二\n选项三", multiline: true, minHeight: 76).WithHeader("选项（每行一个，或用逗号分隔）");
                optionsBox.TextChanged += (_, _) => df.Options = optionsBox.Text;
                card.Children.Add(optionsBox);
            }

            var hintBox = Ui.Input(df.Hint, "填写时显示的提示说明").WithHeader("填写提示（可选）");
            hintBox.TextChanged += (_, _) => df.Hint = hintBox.Text;
            card.Children.Add(hintBox);

            var numeric = df.Type is "number" or "decimal";
            var row = numeric ? Ui.Columns((1.7, GridUnitType.Star), (0.7, GridUnitType.Star)) : Ui.Columns((1, GridUnitType.Star));
            var phBox = Ui.Input(df.Placeholder, "示例内容").WithHeader("示例内容（可选）");
            phBox.TextChanged += (_, _) => df.Placeholder = phBox.Text;
            row.Children.Add(phBox);
            if (numeric)
            {
                var unitBox = Ui.Input(df.Unit, "如：天").WithHeader("单位");
                unitBox.TextChanged += (_, _) => df.Unit = unitBox.Text;
                Grid.SetColumn(unitBox, 1);
                row.Children.Add(unitBox);
            }
            card.Children.Add(row);

            card.Children.Add(Ui.Caption(df.Type is "text" or "textarea"
                ? "需要数字输入时请选择「数字」或「小数」；模板示例中的数字可用 {{num}} 占位并弹出数字键盘"
                : "填写时自动使用数字/选择输入方式"));

            editor.Children.Add(Ui.SoftPanel(card, Ui.Brush("M3SurfaceVariantBrush"), 12, 12, Ui.Brush("M3OutlineSoftBrush")));
        }

        var addField = Ui.SecondaryButton("添加字段", (_, _) =>
        {
            _draftFields.Add(new DraftField());
            RebuildPreservingScroll();
        }, Ico.Add);
        addField.HorizontalAlignment = HorizontalAlignment.Left;
        editor.Children.Add(addField);

        if (_editorError.Length > 0)
            editor.Children.Add(new TextBlock { Text = _editorError, FontSize = 12.5, Foreground = Ui.Brush("M3ErrorBrush"), TextWrapping = TextWrapping.Wrap });

        editor.Children.Add(Ui.Caption("保存后点击「用此模板新建」即可填写自定义模块；导出的标准病历会在「诊疗计划」之后、签名之前输出对应章节；若某模块值留空则不会出现在导出文档中。"));

        var actions = new WrapPanel();
        var saveBtn = Ui.PrimaryButton(editing ? "保存修改" : "保存模块", (_, _) => SaveEditor());
        saveBtn.Margin = new Thickness(0, 0, 8, 6);
        actions.Children.Add(saveBtn);
        var closeBtn = Ui.SecondaryButton("返回模板列表", (_, _) => CloseCustomManager());
        closeBtn.Margin = new Thickness(0, 0, 8, 6);
        actions.Children.Add(closeBtn);
        editor.Children.Add(actions);

        Root.Children.Add(Ui.SoftPanel(editor, Ui.Brush("M3CardBrush"), 16, 18, Ui.Brush("M3OutlineSoftBrush")));
    }
}
