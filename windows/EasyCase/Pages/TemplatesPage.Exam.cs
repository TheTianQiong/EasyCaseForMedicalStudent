using EasyCase.Core;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;

namespace EasyCase.Pages;

/// <summary>
/// User-editable template section manager: local per-section override of any built-in section
/// (section title, field names/order/required/type/options, one-click normal presets and quick phrases).
/// Saved as `override.&lt;sectionId&gt;` in custom-modules.json; `override.pe` remains compatible.
/// </summary>
public sealed partial class TemplatesPage
{
    private static readonly (string Code, string Label)[] SectionFieldTypes =
    {
        ("textarea", "多行文本"), ("text", "单行文本"), ("number", "数字"), ("decimal", "小数"),
        ("date", "日期"), ("select", "单选"), ("multi", "多选"), ("computed", "自动计算"),
    };

    private void OpenExamManager(string templateId) => OpenSectionManager(templateId, CustomModules.PeSectionId);

    private void OpenSectionManager(string templateId, string sectionId)
    {
        var tpl = Store.Catalog.Templates.FirstOrDefault(t => t.Id == templateId);
        if (tpl is null) return;
        var section = tpl.Sections.FirstOrDefault(s => s.Id == sectionId);
        _examTemplateId = templateId;
        _examSectionId = sectionId;
        _examTitle = section?.Title is { Length: > 0 } ? section.Title : sectionId;
        _examSubtitle = section?.Subtitle ?? "";
        _examError = "";
        _examFields = section is null || section.Fields.Count == 0
            ? new List<DraftField> { new() }
            : section.Fields.Select(ToExamDraft).ToList();
        RebuildPreservingScroll();
    }

    private void CloseExamManager()
    {
        _examTemplateId = "";
        _examSectionId = "";
        _examError = "";
        RebuildPreservingScroll();
    }

    private static DraftField ToExamDraft(FieldDef f) => new()
    {
        Id = f.Id,
        Label = f.Label,
        Type = f.Type is "text" or "textarea" or "number" or "decimal" or "date" or "select" or "multi" or "computed" ? f.Type : "textarea",
        Required = f.Required,
        Hint = f.Hint,
        Placeholder = f.Placeholder,
        Options = string.Join("\n", f.Options),
        Unit = f.Unit,
        Normal = f.Normal ?? "",
        Suggestions = string.Join("\n", f.Suggestions),
    };

    private static List<string> SplitLines(string text) =>
        (text ?? "").Replace("\r\n", "\n").Replace('\r', '\n')
            .Split('\n', StringSplitOptions.RemoveEmptyEntries)
            .Select(x => x.Trim()).Where(x => x.Length > 0).Distinct().ToList();

    private void MoveExamField(int index, int delta)
    {
        var target = index + delta;
        if (index < 0 || index >= _examFields.Count || target < 0 || target >= _examFields.Count) return;
        var item = _examFields[index];
        _examFields.RemoveAt(index);
        _examFields.Insert(target, item);
        RebuildPreservingScroll();
    }

    private void SaveExamTemplate()
    {
        if (_examTemplateId.Length == 0 || _examSectionId.Length == 0) return;
        var valid = _examFields.Where(f => f.Label.Trim().Length > 0).ToList();
        if (valid.Count == 0)
        {
            _examError = "请至少保留一个带名称的字段";
            RebuildPreservingScroll();
            return;
        }
        var fields = new List<FieldDef>();
        foreach (var df in valid)
        {
            var type = SectionFieldTypes.Any(t => t.Code == df.Type) ? df.Type : "textarea";
            var options = SplitLines(df.Options);
            if (type is "select" or "multi" && options.Count == 0)
            {
                _examError = $"「{df.Label.Trim()}」为{(type == "multi" ? "多选" : "单选")}字段，请至少填写一个选项（每行一个）";
                RebuildPreservingScroll();
                return;
            }
            var normal = (df.Normal ?? "").Trim();
            fields.Add(new FieldDef
            {
                Id = df.Id,
                Label = df.Label.Trim(),
                Type = type,
                Required = df.Required,
                Placeholder = (df.Placeholder ?? "").Trim(),
                Hint = (df.Hint ?? "").Trim(),
                Unit = type is "number" or "decimal" ? (df.Unit ?? "").Trim() : "",
                Options = options,
                Normal = normal.Length > 0 ? normal : null,
                Suggestions = SplitLines(df.Suggestions),
                Rows = type == "textarea" ? 1 : null,
            });
        }
        var tpl = Store.Catalog.Templates.FirstOrDefault(t => t.Id == _examTemplateId);
        var current = tpl?.Sections.FirstOrDefault(s => s.Id == _examSectionId);
        var ok = Store.SaveSectionTemplate(_examTemplateId, _examSectionId, new SectionDef
        {
            Id = _examSectionId,
            Title = _examTitle.Trim().Length > 0 ? _examTitle.Trim() : (current?.Title ?? _examSectionId),
            Subtitle = (_examSubtitle ?? "").Trim(),
            NormalPreset = current?.NormalPreset ?? false,
            Fields = fields,
        });
        if (!ok)
        {
            _examError = "保存失败：请检查字段名称与选项";
            RebuildPreservingScroll();
            return;
        }
        _examTemplateId = "";
        _examSectionId = "";
        _examError = "";
        Build();
    }

    private async Task ResetExamTemplateAsync()
    {
        if (_examTemplateId.Length == 0 || _examSectionId.Length == 0) return;
        var tpl = Store.Catalog.Templates.FirstOrDefault(t => t.Id == _examTemplateId);
        var section = tpl?.Sections.FirstOrDefault(s => s.Id == _examSectionId);
        var title = section?.Title ?? _examSectionId;
        if (!await Ui.ConfirmAsync($"恢复默认「{title}」章节模板？",
                "将删除当前模板该章节的本机自定义标题、字段、顺序、选项与默认值，恢复为内置模板。已有病历数据不会被删除。",
                "恢复默认"))
            return;
        Store.ResetSectionTemplate(_examTemplateId, _examSectionId);
        _examTemplateId = "";
        _examSectionId = "";
        _examError = "";
        Build();
    }

    private void BuildExamManager(Template tpl)
    {
        var builtInSections = tpl.Sections.Where(s => !s.Id.StartsWith(CustomModules.Prefix, StringComparison.Ordinal)).ToList();
        if (_examSectionId.Length == 0) _examSectionId = CustomModules.PeSectionId;
        var currentSection = builtInSections.FirstOrDefault(s => s.Id == _examSectionId);
        var hasOverride = Store.SectionTemplateFor(_examTemplateId, _examSectionId) is not null;

        var top = new StackPanel { Spacing = 10 };
        var back = Ui.SecondaryButton("← 返回模板列表", (_, _) => CloseExamManager());
        back.HorizontalAlignment = HorizontalAlignment.Left;
        top.Children.Add(back);
        top.Children.Add(Ui.Txt($"章节模板 · {tpl.Name}", "M3PageTitle"));
        top.Children.Add(Ui.Caption("不同医院对病历各章节的格式与条目要求不同：可选择任意章节，修改章节标题、字段名称/类型/顺序/必填项、单选/多选选项、一键正常默认值与快捷短语。保存后仅本机生效，可在本页按章节恢复默认；已有病历中同字段 ID 的内容会保留。"));
        Root.Children.Add(top);

        // Section selector
        var selector = new StackPanel { Spacing = 6 };
        selector.Children.Add(Ui.Label("选择要定制的章节"));
        var chips = new WrapPanel { HorizontalSpacing = 6, VerticalSpacing = 6 };
        foreach (var section in builtInSections)
        {
            var capturedId = section.Id;
            var customized = Store.SectionTemplateFor(_examTemplateId, section.Id) is not null;
            var chip = Ui.ChipButton(section.Title + (customized ? " · 已定制" : ""), section.Id == _examSectionId, (_, _) => OpenSectionManager(_examTemplateId, capturedId));
            chip.Margin = new Thickness(0, 0, 6, 6);
            chips.Children.Add(chip);
        }
        selector.Children.Add(chips);
        Root.Children.Add(Ui.SoftPanel(selector, Ui.Brush("M3CardBrush"), 14, 14, Ui.Brush("M3OutlineSoftBrush")));

        if (currentSection is null)
        {
            Root.Children.Add(Ui.Body("当前模板没有可定制的内置章节。"));
            return;
        }

        var editor = new StackPanel { Spacing = 10 };
        editor.Children.Add(Ui.SoftPanel(
            Ui.Caption($"当前章节：{currentSection.Title}（{_examSectionId}）· {_examFields.Count} 个字段" + (hasOverride ? " · 已本机定制" : " · 使用内置模板")),
            Ui.Brush("M3SecondaryContainerBrush"), 10, 12));

        var titleBox = Ui.Input(_examTitle, currentSection.Title).WithHeader("章节标题");
        titleBox.TextChanged += (_, _) => { _examTitle = titleBox.Text; _examError = ""; };
        editor.Children.Add(titleBox);
        var subBox = Ui.Input(_examSubtitle, "仅填写页显示的说明（可选）").WithHeader("章节说明（可选）");
        subBox.TextChanged += (_, _) => _examSubtitle = subBox.Text;
        editor.Children.Add(subBox);

        for (var i = 0; i < _examFields.Count; i++)
        {
            var index = i;
            var df = _examFields[i];
            var card = new StackPanel { Spacing = 8 };
            var head = Ui.Columns((1, GridUnitType.Star), (0, GridUnitType.Auto), (0, GridUnitType.Auto), (0, GridUnitType.Auto), (0, GridUnitType.Auto));
            head.Children.Add(new TextBlock { Text = $"字段 {i + 1}", FontSize = 13.5, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnSurfaceBrush"), VerticalAlignment = VerticalAlignment.Center });

            var up = Ui.GhostButton("上移", (_, _) => MoveExamField(index, -1));
            up.IsEnabled = index > 0;
            Grid.SetColumn(up, 1);
            head.Children.Add(up);
            var down = Ui.GhostButton("下移", (_, _) => MoveExamField(index, 1));
            down.IsEnabled = index < _examFields.Count - 1;
            Grid.SetColumn(down, 2);
            head.Children.Add(down);
            var reqBox = new CheckBox { Content = "必填", IsChecked = df.Required };
            reqBox.Checked += (_, _) => df.Required = true;
            reqBox.Unchecked += (_, _) => df.Required = false;
            Grid.SetColumn(reqBox, 3);
            head.Children.Add(reqBox);
            var del = Ui.ActionChip("删除", (_, _) =>
            {
                if (_examFields.Count <= 1) return;
                _examFields.RemoveAt(index);
                RebuildPreservingScroll();
            });
            del.IsEnabled = _examFields.Count > 1;
            Grid.SetColumn(del, 4);
            head.Children.Add(del);
            card.Children.Add(head);

            var labelBox = Ui.Input(df.Label, "字段名称").WithHeader("字段名称 *");
            labelBox.TextChanged += (_, _) => { df.Label = labelBox.Text; _examError = ""; };
            card.Children.Add(labelBox);

            card.Children.Add(Ui.Caption("填写方式"));
            var types = new WrapPanel();
            foreach (var (code, label) in SectionFieldTypes)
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
                var optionsBox = Ui.Input(df.Options, "每行一个选项，如：\n无发热\n低热\n高热", multiline: true, minHeight: 70)
                    .WithHeader("可选项（每行一个）*");
                optionsBox.TextChanged += (_, _) => { df.Options = optionsBox.Text; _examError = ""; };
                card.Children.Add(optionsBox);
            }
            if (df.Type is not "select" and not "multi" and not "computed")
            {
                var normalBox = Ui.Input(df.Normal, "一键正常/默认值；留空则「一键正常」不填写该项", multiline: true, minHeight: 70)
                    .WithHeader("一键正常默认值（可选）");
                normalBox.TextChanged += (_, _) => df.Normal = normalBox.Text;
                card.Children.Add(normalBox);
            }

            var sugBox = Ui.Input(df.Suggestions, "每行一条快捷短语", multiline: true, minHeight: 70)
                .WithHeader("快捷短语（每行一条）");
            sugBox.TextChanged += (_, _) => df.Suggestions = sugBox.Text;
            card.Children.Add(sugBox);

            var row = Ui.Columns((1, GridUnitType.Star), (1, GridUnitType.Star));
            var hintBox = Ui.Input(df.Hint, "填写时显示的提示说明").WithHeader("填写提示（可选）");
            hintBox.TextChanged += (_, _) => df.Hint = hintBox.Text;
            row.Children.Add(hintBox);
            var phBox = Ui.Input(df.Placeholder, "占位提示").WithHeader("占位提示（可选）");
            phBox.TextChanged += (_, _) => df.Placeholder = phBox.Text;
            Grid.SetColumn(phBox, 1);
            row.Children.Add(phBox);
            card.Children.Add(row);

            if (df.Type is "number" or "decimal")
            {
                var unitBox = Ui.Input(df.Unit, "如：cm").WithHeader("单位（可选）");
                unitBox.TextChanged += (_, _) => df.Unit = unitBox.Text;
                card.Children.Add(unitBox);
            }

            editor.Children.Add(Ui.SoftPanel(card, Ui.Brush("M3SurfaceVariantBrush"), 12, 12, Ui.Brush("M3OutlineSoftBrush")));
        }

        var addField = Ui.SecondaryButton("添加字段", (_, _) =>
        {
            _examFields.Add(new DraftField());
            RebuildPreservingScroll();
        }, Ico.Add);
        addField.HorizontalAlignment = HorizontalAlignment.Left;
        editor.Children.Add(addField);

        if (_examError.Length > 0)
            editor.Children.Add(new TextBlock { Text = _examError, FontSize = 12.5, Foreground = Ui.Brush("M3ErrorBrush"), TextWrapping = TextWrapping.Wrap });

        editor.Children.Add(Ui.Caption("标准病历按字段顺序输出为「**字段名称：**内容」；生命体征固定按 4 栏无框显示为「**体温（T）：**36.5℃」形式；自动计算字段（如 BMI）会保留内置公式。"));

        var actions = new WrapPanel();
        var saveBtn = Ui.PrimaryButton("保存当前章节", (_, _) => SaveExamTemplate());
        saveBtn.Margin = new Thickness(0, 0, 8, 6);
        actions.Children.Add(saveBtn);
        if (hasOverride)
        {
            var resetBtn = Ui.SecondaryButton("恢复当前章节默认", async (_, _) => await ResetExamTemplateAsync());
            resetBtn.Margin = new Thickness(0, 0, 8, 6);
            actions.Children.Add(resetBtn);
        }
        var closeBtn = Ui.SecondaryButton("返回模板列表", (_, _) => CloseExamManager());
        closeBtn.Margin = new Thickness(0, 0, 8, 6);
        actions.Children.Add(closeBtn);
        editor.Children.Add(actions);

        Root.Children.Add(Ui.SoftPanel(editor, Ui.Brush("M3CardBrush"), 16, 18, Ui.Brush("M3OutlineSoftBrush")));
    }
}
