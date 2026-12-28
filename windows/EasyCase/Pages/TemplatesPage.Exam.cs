using EasyCase.Core;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;

namespace EasyCase.Pages;

/// <summary>
/// User-editable 体格检查 template: per-department local override of the built-in PE section
/// (section title, field names/order/required, one-click normal descriptions and quick phrases).
/// </summary>
public sealed partial class TemplatesPage
{
    private void OpenExamManager(string templateId)
    {
        var tpl = Store.Catalog.Templates.FirstOrDefault(t => t.Id == templateId);
        if (tpl is null) return;
        var pe = tpl.Sections.FirstOrDefault(s => s.Id == CustomModules.PeSectionId);
        _examTemplateId = templateId;
        _examTitle = pe?.Title is { Length: > 0 } ? pe.Title : "体格检查";
        _examSubtitle = pe?.Subtitle ?? "";
        _examError = "";
        _examFields = pe is null || pe.Fields.Count == 0
            ? new List<DraftField> { new() }
            : pe.Fields.Select(ToExamDraft).ToList();
        RebuildPreservingScroll();
    }

    private void CloseExamManager()
    {
        _examTemplateId = "";
        _examError = "";
        RebuildPreservingScroll();
    }

    private static DraftField ToExamDraft(FieldDef f) => new()
    {
        Id = f.Id,
        Label = f.Label,
        Type = f.Type is "text" or "textarea" or "number" or "decimal" ? f.Type : "textarea",
        Required = f.Required,
        Hint = f.Hint,
        Placeholder = f.Placeholder,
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
        if (_examTemplateId.Length == 0) return;
        var valid = _examFields.Where(f => f.Label.Trim().Length > 0).ToList();
        if (valid.Count == 0)
        {
            _examError = "请至少保留一个带名称的体格检查字段";
            RebuildPreservingScroll();
            return;
        }
        var fields = new List<FieldDef>();
        foreach (var df in valid)
        {
            var type = df.Type is "text" or "textarea" or "number" or "decimal" ? df.Type : "textarea";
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
                Normal = normal.Length > 0 ? normal : null,
                Suggestions = SplitLines(df.Suggestions),
                Rows = type == "textarea" ? 1 : null,
            });
        }
        var ok = Store.SavePeTemplate(_examTemplateId, new SectionDef
        {
            Id = CustomModules.PeOverrideId,
            Title = _examTitle.Trim().Length > 0 ? _examTitle.Trim() : "体格检查",
            Subtitle = (_examSubtitle ?? "").Trim(),
            NormalPreset = true,
            Fields = fields,
        });
        if (!ok)
        {
            _examError = "保存失败：请检查字段名称";
            RebuildPreservingScroll();
            return;
        }
        _examTemplateId = "";
        _examError = "";
        Build();
    }

    private async Task ResetExamTemplateAsync()
    {
        if (_examTemplateId.Length == 0) return;
        if (!await Ui.ConfirmAsync("恢复默认体格检查模板？",
                "将删除当前模板的本机自定义体格检查字段、顺序与默认值，恢复为内置全面查体模板。已有病历数据不会被删除。",
                "恢复默认"))
            return;
        Store.ResetPeTemplate(_examTemplateId);
        _examTemplateId = "";
        _examError = "";
        Build();
    }

    private void BuildExamManager(Template tpl)
    {
        var top = new StackPanel { Spacing = 10 };
        var back = Ui.SecondaryButton("← 返回模板列表", (_, _) => CloseExamManager());
        back.HorizontalAlignment = HorizontalAlignment.Left;
        top.Children.Add(back);
        top.Children.Add(Ui.Txt($"体格检查模板 · {tpl.Name}", "M3PageTitle"));
        top.Children.Add(Ui.Caption("不同医院对体格检查的格式与条目要求不同：可修改章节标题，增删、排序字段，调整字段名称、必填项、一键正常默认值与快捷异常短语。保存后仅本机生效，可在本页恢复默认；已有病历中同字段 ID 的内容会保留。"));
        Root.Children.Add(top);

        var editor = new StackPanel { Spacing = 10 };
        var titleBox = Ui.Input(_examTitle, "体格检查").WithHeader("章节标题");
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

            var labelBox = Ui.Input(df.Label, "如：皮肤、黏膜 / 头部（头颅、眼、耳、鼻、口腔）").WithHeader("字段名称 *");
            labelBox.TextChanged += (_, _) => { df.Label = labelBox.Text; _examError = ""; };
            card.Children.Add(labelBox);

            card.Children.Add(Ui.Caption("填写方式"));
            var types = new WrapPanel();
            foreach (var (code, label) in FieldTypes.Where(t => t.Code is "textarea" or "text" or "number" or "decimal"))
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

            var normalBox = Ui.Input(df.Normal, "正常查体描述；留空则「一键正常」不填写该项", multiline: true, minHeight: 70)
                .WithHeader("一键正常默认值（正常查体描述）");
            normalBox.TextChanged += (_, _) => df.Normal = normalBox.Text;
            card.Children.Add(normalBox);

            var sugBox = Ui.Input(df.Suggestions, "每行一条，如：双肺呼吸音粗\\n可闻及湿性啰音", multiline: true, minHeight: 70)
                .WithHeader("快捷异常短语（每行一条）");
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

        var addField = Ui.SecondaryButton("添加查体字段", (_, _) =>
        {
            _examFields.Add(new DraftField());
            RebuildPreservingScroll();
        }, Ico.Add);
        addField.HorizontalAlignment = HorizontalAlignment.Left;
        editor.Children.Add(addField);

        if (_examError.Length > 0)
            editor.Children.Add(new TextBlock { Text = _examError, FontSize = 12.5, Foreground = Ui.Brush("M3ErrorBrush"), TextWrapping = TextWrapping.Wrap });

        editor.Children.Add(Ui.Caption("标准病历按字段顺序输出为「**字段名称：**内容」；生命体征固定按 4 栏无框显示为「**体温（T）：**36.5℃」形式。"));

        var actions = new WrapPanel();
        var saveBtn = Ui.PrimaryButton("保存模板", (_, _) => SaveExamTemplate());
        saveBtn.Margin = new Thickness(0, 0, 8, 6);
        actions.Children.Add(saveBtn);
        if (Store.PeTemplateFor(_examTemplateId) is not null)
        {
            var resetBtn = Ui.SecondaryButton("恢复默认", async (_, _) => await ResetExamTemplateAsync());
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
