namespace EasyCase.Core;

/// <summary>Structured blocks for the printable / PDF standard medical record (入院记录) layout.</summary>
public abstract class DocBlock { }

public sealed class DocTitle : DocBlock
{
    public string Title { get; init; } = "";
    public string Subtitle { get; init; } = "";
}

/// <summary>顶部基本信息两栏：每行 (左栏, 右栏)。</summary>
public sealed class DocInfoGrid : DocBlock
{
    public List<(string Left, string Right)> Rows { get; init; } = new();
}

/// <summary>居中章节标题（体格检查 / 专科情况 / 辅助检查）。</summary>
public sealed class DocSection : DocBlock
{
    public string Title { get; init; } = "";
}

/// <summary>左对齐行内加粗标题，如「主诉：」+ 内容。</summary>
public sealed class DocInline : DocBlock
{
    public string Title { get; init; } = "";
    public string Text { get; init; } = "";
}

/// <summary>首行缩进 2 字符的正文段落，可带加粗前缀「标签：」。</summary>
public sealed class DocPara : DocBlock
{
    public string Prefix { get; init; } = "";
    public string Text { get; init; } = "";
}

/// <summary>整体位于页面右侧的块（初步诊断等），块内左对齐。</summary>
public sealed class DocRight : DocBlock
{
    public string Prefix { get; init; } = "";
    public string Text { get; init; } = "";
}

/// <summary>体格检查生命体征 4 栏无框分栏；每个单元格 (标签, 数值)，行内以加粗「标签：」+ 数值输出。</summary>
public sealed class DocVitals : DocBlock
{
    public List<List<(string Label, string Value)>> Rows { get; init; } = new();
}

public sealed class DocSpacer : DocBlock
{
    public float Height { get; init; }
}

public sealed class DocSign : DocBlock
{
    public string Text { get; init; } = "";
}

public sealed class MedicalDocument
{
    public string PatientName { get; set; } = "";
    public string TemplateName { get; set; } = "";
    public string AccentHex { get; set; } = "#0F766E";
    public List<DocBlock> Blocks { get; set; } = new();

    public static MedicalDocument Build(CaseRecord record, Template template, Catalog catalog) =>
        MedicalDocumentBuilder.Build(record, template, catalog);
}

public static class MedicalDocumentBuilder
{
    public const int VitalsColumns = 4;

    private static string OrDash(string? s) => string.IsNullOrWhiteSpace(s) ? "—" : s.Trim();

    private static string FormatDate(string? raw)
    {
        var s = (raw ?? "").Trim();
        if (s.Length == 0) return "____年__月__日";
        var m = System.Text.RegularExpressions.Regex.Match(s, @"^(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})(.*)$");
        if (!m.Success) return s;
        return $"{m.Groups[1].Value}年{m.Groups[2].Value}月{m.Groups[3].Value}日{m.Groups[4].Value}";
    }

    private static List<FieldDef> Applicable(SectionDef section, PatientInfo p) =>
        section.Fields.Where(f => RecordEngine.IsApplicable(f, p) && f.Type != "computed").ToList();

    private static string ValueOf(CaseRecord record, string id) => RecordEngine.ValueOf(record.Values, id).Trim();

    private static string JoinValues(IEnumerable<string> values) =>
        string.Join("；", values.Select(v => (v ?? "").Trim()).Where(v => v.Length > 0));

    private static string JoinProse(IEnumerable<string> values)
    {
        var parts = values.Select(v => (v ?? "").Trim().TrimEnd('。', '；', ';')).Where(v => v.Length > 0).ToList();
        if (parts.Count == 0) return "";
        var joined = string.Join("；", parts);
        var last = joined[^1];
        return "。！？.!?".Contains(last) ? joined : joined + "。";
    }

    /// <summary>生命体征分栏单元格：(标签, 数值含单位)。保留模板中存在的全部生命体征项，未填写显示 —。</summary>
    public static List<(string Label, string Value)> VitalsCells(SectionDef section, CaseRecord record)
    {
        var fields = section.Fields.ToDictionary(f => f.Id);
        var v = record.Values;
        string Raw(string id) => RecordEngine.ValueOf(v, id).Trim();
        string ValUnit(string id)
        {
            var value = Raw(id);
            if (value.Length == 0) return "—";
            var unit = fields.TryGetValue(id, out var f) && f.Unit.Length > 0 ? f.Unit : "";
            return value + unit;
        }
        var cells = new List<(string Label, string Value)>();
        if (fields.TryGetValue("vitals.temp", out var tempField)) cells.Add((tempField.Label is { Length: > 0 } ? tempField.Label : "体温（T）", ValUnit("vitals.temp")));
        if (fields.TryGetValue("vitals.pulse", out var pulseField)) cells.Add((pulseField.Label is { Length: > 0 } ? pulseField.Label : "脉搏（P）", ValUnit("vitals.pulse")));
        if (fields.TryGetValue("vitals.resp", out var respField)) cells.Add((respField.Label is { Length: > 0 } ? respField.Label : "呼吸（R）", ValUnit("vitals.resp")));
        if (fields.ContainsKey("vitals.sbp") || fields.ContainsKey("vitals.dbp"))
        {
            var unit = fields.TryGetValue("vitals.sbp", out var sbpField) && sbpField.Unit.Length > 0
                ? sbpField.Unit
                : fields.TryGetValue("vitals.dbp", out var dbpField) && dbpField.Unit.Length > 0 ? dbpField.Unit : "mmHg";
            var sbp = Raw("vitals.sbp");
            var dbp = Raw("vitals.dbp");
            cells.Add(("血压（BP）", $"{(sbp.Length > 0 ? sbp : "—")}/{(dbp.Length > 0 ? dbp : "—")}{unit}"));
        }
        if (fields.TryGetValue("vitals.spo2", out var spo2Field)) cells.Add((spo2Field.Label is { Length: > 0 } ? spo2Field.Label : "血氧（SpO₂）", ValUnit("vitals.spo2")));
        var coreIds = new HashSet<string> { "vitals.temp", "vitals.pulse", "vitals.resp", "vitals.sbp", "vitals.dbp", "vitals.spo2" };
        foreach (var field in section.Fields)
        {
            if (coreIds.Contains(field.Id)) continue;
            var computed = RecordEngine.ComputedValue(field, v);
            var value = computed.Length > 0 ? computed : Raw(field.Id);
            var label = field.Label.EndsWith("（自动计算）", StringComparison.Ordinal)
                ? field.Label[..^"（自动计算）".Length]
                : field.Label;
            var display = value.Length == 0 ? "—" : value + field.Unit;
            cells.Add((label, display));
        }
        return cells;
    }

    public static List<List<(string Label, string Value)>> VitalsRows(SectionDef section, CaseRecord record)
    {
        var cells = VitalsCells(section, record);
        var rows = new List<List<(string Label, string Value)>>();
        if (cells.Count == 0) return rows;
        var index = 0;
        while (index < cells.Count)
        {
            var row = new List<(string Label, string Value)>();
            for (var col = 0; col < VitalsColumns; col++)
                row.Add(index + col < cells.Count ? cells[index + col] : ("", ""));
            rows.Add(row);
            index += VitalsColumns;
        }
        return rows;
    }

    /// <summary>兼容旧调用：每行返回「标签 数值」文本。</summary>
    public static List<string> VitalsLines(SectionDef section, CaseRecord record)
    {
        var cells = VitalsCells(section, record);
        if (cells.Count == 0) return new List<string> { "（未填写）" };
        var lines = new List<string>();
        for (var i = 0; i < cells.Count; i += VitalsColumns)
        {
            var row = cells.Skip(i).Take(VitalsColumns)
                .Where(c => c.Label.Length > 0).Select(c => $"{c.Label}：{c.Value}");
            lines.Add(string.Join("  ", row));
        }
        return lines;
    }

    public static MedicalDocument Build(CaseRecord record, Template template, Catalog catalog)
    {
        var p = record.Patient;
        var doc = new MedicalDocument
        {
            PatientName = string.IsNullOrWhiteSpace(p.Name) ? "未命名患者" : p.Name.Trim(),
            TemplateName = template.Name,
            AccentHex = template.Accent,
        };
        var blocks = doc.Blocks;
        blocks.Add(new DocTitle { Title = "入 院 记 录", Subtitle = "" });

        var gender = catalog.PatientFields.Genders.FirstOrDefault(g => g.Code == p.Gender)?.Label ?? "—";
        var unit = catalog.PatientFields.AgeUnits.FirstOrDefault(u => u.Code == p.AgeUnit)?.Label ?? "";
        var age = (p.Age.Trim() + unit).Trim();
        var deptParts = new List<string>();
        if (p.Institution.Trim().Length > 0) deptParts.Add(p.Institution.Trim());
        if (p.Ward.Trim().Length > 0) deptParts.Add(p.Ward.Trim());
        var deptText = deptParts.Count > 0 ? string.Join(" ", deptParts) : "—";
        // 顶部基本信息两栏（左：个人资料；右：入出院与科室资料）；其后的主诉等正文均为单栏。
        var leftInfo = new[]
        {
            $"姓　　名：{OrDash(p.Name)}",
            $"性　　别：{gender}",
            $"年　　龄：{OrDash(age)}",
            $"民　　族：{OrDash(p.Ethnicity)}",
            $"婚　　姻：{OrDash(p.MaritalStatus)}",
            $"出 生 地：{OrDash(p.BirthPlace)}",
            $"职　　业：{OrDash(p.Occupation)}",
            $"现 住 址：{OrDash(p.Address)}",
        };
        var rightInfo = new[]
        {
            $"入院日期：{FormatDate(p.AdmissionDate)}",
            $"记录日期：{FormatDate(p.RecordDate)}",
            $"病史陈述者：{OrDash(p.Source)}",
            $"可靠程度：{OrDash(p.Reliability)}",
            $"科室/病区：{deptText}",
            $"床　　号：{OrDash(p.BedNo)}",
            $"记 录 者：{OrDash(p.Recorder)}",
            "",
        };
        var infoRows = new List<(string Left, string Right)>();
        for (var index = 0; index < leftInfo.Length; index++)
            infoRows.Add((leftInfo[index], index < rightInfo.Length ? rightInfo[index] : ""));
        blocks.Add(new DocInfoGrid { Rows = infoRows });

        var byId = template.Sections.GroupBy(s => s.Id).ToDictionary(g => g.Key, g => g.First());

        // 主诉：「主诉：」加粗行内标题 + 内容
        if (byId.TryGetValue("chief", out var chief))
        {
            var fields = Applicable(chief, p);
            var values = fields.Select(f => ValueOf(record, f.Id)).Where(v => v.Length > 0).ToList();
            if (values.Count > 0) blocks.Add(new DocInline { Title = "主诉", Text = JoinValues(values) });
            else if (fields.Any(f => f.Required)) blocks.Add(new DocInline { Title = "主诉", Text = "（未填写）" });
        }

        // 现病史：各科室专科问诊 *_focus 作为补充信息并入同一段
        var focusSections = template.Sections.Where(s => s.Id.EndsWith("_focus")).ToList();
        byId.TryGetValue("hpi", out var hpiSection);
        if (hpiSection is not null || focusSections.Count > 0)
        {
            var parts = new List<string>();
            if (hpiSection is not null)
            {
                foreach (var f in Applicable(hpiSection, p))
                {
                    var value = ValueOf(record, f.Id);
                    if (value.Length > 0) parts.Add(value);
                }
            }
            foreach (var sec in focusSections)
            {
                foreach (var f in Applicable(sec, p))
                {
                    var value = ValueOf(record, f.Id);
                    if (value.Length > 0) parts.Add($"{f.Label}：{value}");
                }
            }
            var text = JoinProse(parts);
            blocks.Add(new DocInline { Title = "现病史", Text = text.Length > 0 ? text : "（未填写）" });
        }

        // 既往史、个人史、婚育史/月经史、家族史、儿科病史等：行内加粗标题 + 段落
        var specialIds = new HashSet<string> { "chief", "hpi", "vitals", "pe", "aux", "diagnosis", "plan" };
        foreach (var sec in template.Sections)
        {
            if (specialIds.Contains(sec.Id) || sec.Id.EndsWith("_focus") || sec.Id.EndsWith("_exam") || sec.Id.StartsWith("custom.")) continue;
            if (sec.Id == "repro")
            {
                var fields = Applicable(sec, p);
                if (fields.Count == 0) continue;
                var marital = fields.FirstOrDefault(f => f.Id == "repro.marital") ?? fields[0];
                var menstrual = fields.FirstOrDefault(f => f.Id == "repro.menstrual");
                var mv = ValueOf(record, marital.Id);
                if (mv.Length > 0 || marital.Required)
                    blocks.Add(new DocInline { Title = "婚育史", Text = mv.Length > 0 ? mv : "（未填写）" });
                if (p.Gender == "female" && menstrual is not null)
                {
                    var fv = ValueOf(record, menstrual.Id);
                    if (fv.Length > 0 || menstrual.Required)
                        blocks.Add(new DocInline { Title = "月经史", Text = fv.Length > 0 ? fv : "（未填写）" });
                }
                continue;
            }
            var title = sec.Id switch
            {
                "family" or "peds_family" => "家族史",
                "peds_birth" => "出生史",
                "peds_feed" => "喂养史",
                "peds_growth" => "生长发育及预防接种史",
                "past" => "既往史",
                "personal" => "个人史",
                _ => sec.Title,
            };
            var fields2 = Applicable(sec, p);
            if (fields2.Count == 0) continue;
            var values = fields2.Select(f => ValueOf(record, f.Id)).Where(v => v.Length > 0).ToList();
            var text = JoinProse(values);
            if (text.Length > 0) blocks.Add(new DocInline { Title = title, Text = text });
            else if (fields2.Any(f => f.Required)) blocks.Add(new DocInline { Title = title, Text = "（未填写）" });
        }

        // 体格检查：居中标题；生命体征分栏表格 + 系统查体
        byId.TryGetValue("vitals", out var vitalsSection);
        byId.TryGetValue("pe", out var peSection);
        var peRows = peSection is null
            ? new List<(FieldDef Field, string Value)>()
            : Applicable(peSection, p).Select(f => (Field: f, Value: ValueOf(record, f.Id)))
                .Where(x => x.Value.Length > 0 || x.Field.Required).ToList();
        if (vitalsSection is not null || peRows.Count > 0)
        {
            var peTitle = peSection is not null && !string.IsNullOrWhiteSpace(peSection.Title) ? peSection.Title.Trim() : "体格检查";
            blocks.Add(new DocSection { Title = peTitle });
            if (vitalsSection is not null)
            {
                var rows = VitalsRows(vitalsSection, record);
                if (rows.Count > 0) blocks.Add(new DocVitals { Rows = rows });
            }
            foreach (var (f, v) in peRows)
                blocks.Add(new DocPara { Prefix = f.Label + "：", Text = v.Length == 0 ? "（未填写）" : v });
        }

        // 专科情况：居中标题，合并各科室 *_exam 章节
        var examRows = new List<(string Label, string Value)>();
        foreach (var sec in template.Sections.Where(s => s.Id.EndsWith("_exam")))
        {
            foreach (var f in Applicable(sec, p))
            {
                var v = ValueOf(record, f.Id);
                if (v.Length == 0 && !f.Required) continue;
                examRows.Add((f.Label, v.Length == 0 ? "（未填写）" : v));
            }
        }
        if (examRows.Count > 0)
        {
            blocks.Add(new DocSection { Title = "专科情况" });
            foreach (var (label, v) in examRows)
                blocks.Add(new DocPara { Prefix = label + "：", Text = v });
        }

        // 辅助检查：居中标题
        if (byId.TryGetValue("aux", out var aux))
        {
            var rows = Applicable(aux, p).Select(f => (Field: f, Value: ValueOf(record, f.Id)))
                .Where(x => x.Value.Length > 0 || x.Field.Required).ToList();
            if (rows.Count > 0)
            {
                blocks.Add(new DocSection { Title = "辅助检查" });
                if (rows.Count == 1) blocks.Add(new DocPara { Text = rows[0].Value.Length == 0 ? "（未填写）" : rows[0].Value });
                else foreach (var (f, v) in rows) blocks.Add(new DocPara { Prefix = f.Label + "：", Text = v.Length == 0 ? "（未填写）" : v });
            }
        }

        // 诊断：上方「初步诊断」与诊断依据同一左对齐；下方在诊疗计划后再补一个右侧「初步诊断」（与医师签名左对齐）
        var primaryText = "";
        if (byId.TryGetValue("diagnosis", out var diagnosis))
        {
            var fields = Applicable(diagnosis, p);
            var byField = fields.GroupBy(f => f.Id).ToDictionary(g => g.Key, g => g.First());
            var known = new HashSet<string> { "diag.primary", "diag.basis", "diag.differential" };
            if (byField.TryGetValue("diag.primary", out var primary))
            {
                var v = ValueOf(record, primary.Id);
                if (v.Length > 0 || primary.Required)
                {
                    primaryText = v.Length > 0 ? v : "（未填写）";
                    blocks.Add(new DocInline { Title = "初步诊断", Text = primaryText });
                }
            }
            if (byField.TryGetValue("diag.basis", out var basis))
            {
                var v = ValueOf(record, basis.Id);
                if (v.Length > 0 || basis.Required)
                    blocks.Add(new DocInline { Title = "诊断依据", Text = v.Length > 0 ? v : "（未填写）" });
            }
            if (byField.TryGetValue("diag.differential", out var diff))
            {
                var v = ValueOf(record, diff.Id);
                if (v.Length > 0 || diff.Required)
                    blocks.Add(new DocInline { Title = "鉴别诊断", Text = v.Length > 0 ? v : "（未填写）" });
            }
            foreach (var f in fields.Where(f => !known.Contains(f.Id)))
            {
                var v = ValueOf(record, f.Id);
                if (v.Length == 0 && !f.Required) continue;
                blocks.Add(new DocInline { Title = f.Label.Length > 0 ? f.Label : "诊断", Text = v.Length > 0 ? v : "（未填写）" });
            }
        }

        // 诊疗计划：行内加粗标题 + 段落
        if (byId.TryGetValue("plan", out var plan))
        {
            var fields = Applicable(plan, p);
            var values = fields.Select(f => ValueOf(record, f.Id)).Where(v => v.Length > 0).ToList();
            var text = JoinProse(values);
            if (text.Length > 0) blocks.Add(new DocInline { Title = "诊疗计划", Text = text });
            else if (fields.Any(f => f.Required)) blocks.Add(new DocInline { Title = "诊疗计划", Text = "（未填写）" });
        }

        // 自定义模块：行内加粗标题 + 内容
        foreach (var sec in template.Sections.Where(s => s.Id.StartsWith("custom.")))
        {
            var rows = Applicable(sec, p).Select(f => (Field: f, Value: ValueOf(record, f.Id)))
                .Where(x => x.Value.Length > 0 || x.Field.Required).ToList();
            if (rows.Count == 0) continue;
            var customTitle = sec.Title.Length > 0 ? sec.Title : "自定义模块";
            var nonEmpty = rows.Where(x => x.Value.Length > 0).ToList();
            if (nonEmpty.Count == 0)
            {
                blocks.Add(new DocInline { Title = customTitle, Text = "（未填写）" });
                continue;
            }
            var text = nonEmpty.Count == 1
                ? nonEmpty[0].Value
                : JoinProse(nonEmpty.Select(x => $"{x.Field.Label}：{x.Value}"));
            blocks.Add(new DocInline { Title = customTitle, Text = text });
        }

        // 末尾再补一个「初步诊断」：在诊疗计划（及自定义模块）之后，整体靠右，与「医师签名」左边缘平齐
        if (primaryText.Length > 0)
            blocks.Add(new DocRight { Prefix = "初步诊断", Text = primaryText });
        blocks.Add(new DocSpacer { Height = 18 });
        blocks.Add(new DocSign { Text = "医师签名：" + (p.Recorder.Trim().Length > 0 ? p.Recorder.Trim() : "________________") });
        blocks.Add(new DocSign { Text = "日期：" + FormatDate(p.RecordDate) });
        return doc;
    }
}
