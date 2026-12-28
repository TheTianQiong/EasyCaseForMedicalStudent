namespace EasyCase.Core;

/// <summary>Structured blocks for the printable / PDF standard medical record (入院记录) layout.</summary>
public abstract class DocBlock { }

public sealed class DocTitle : DocBlock
{
    public string Title { get; init; } = "";
    public string Subtitle { get; init; } = "";
}

public sealed class DocInfo : DocBlock
{
    public string Text { get; init; } = "";
}

public sealed class DocSection : DocBlock
{
    public string Title { get; init; } = "";
}

public sealed class DocPara : DocBlock
{
    public string Prefix { get; init; } = "";
    public string Text { get; init; } = "";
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

    private static void AddPlainOrLabeled(List<DocBlock> blocks, string title, SectionDef section, CaseRecord record, PatientInfo p)
    {
        var rows = Applicable(section, p).Select(f => (Field: f, Value: ValueOf(record, f.Id)))
            .Where(x => x.Value.Length > 0 || x.Field.Required).ToList();
        if (rows.Count == 0) return;
        blocks.Add(new DocSection { Title = title });
        if (rows.Count == 1)
        {
            blocks.Add(new DocPara { Text = rows[0].Value.Length == 0 ? "（未填写）" : rows[0].Value });
        }
        else
        {
            foreach (var (f, v) in rows)
                blocks.Add(new DocPara { Prefix = f.Label + "：", Text = v.Length == 0 ? "（未填写）" : v });
        }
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
        if (p.BedNo.Trim().Length > 0) deptParts.Add(p.BedNo.Trim());
        blocks.Add(new DocInfo { Text = $"姓　　名：{OrDash(p.Name)}    性　　别：{gender}    年　　龄：{OrDash(age)}    民　　族：{OrDash(p.Ethnicity)}" });
        blocks.Add(new DocInfo { Text = $"婚　　姻：{OrDash(p.MaritalStatus)}    出 生 地：{OrDash(p.BirthPlace)}    职　　业：{OrDash(p.Occupation)}" });
        blocks.Add(new DocInfo { Text = $"入院日期：{FormatDate(p.AdmissionDate)}    记录日期：{FormatDate(p.RecordDate)}" });
        blocks.Add(new DocInfo { Text = $"病史陈述者：{OrDash(p.Source)}（可靠程度：{OrDash(p.Reliability)}）" });
        blocks.Add(new DocInfo { Text = $"现 住 址：{OrDash(p.Address)}" });
        if (deptParts.Count > 0 || p.Recorder.Trim().Length > 0)
            blocks.Add(new DocInfo { Text = $"科室/病区/床号：{OrDash(string.Join(" ", deptParts))}    记录者：{OrDash(p.Recorder)}" });

        var byId = template.Sections.GroupBy(s => s.Id).ToDictionary(g => g.Key, g => g.First());

        // 主诉
        if (byId.TryGetValue("chief", out var chief)) AddPlainOrLabeled(blocks, "主诉", chief, record, p);

        // 现病史（并将各科室专科问诊 *_focus 作为补充段落归入现病史）
        var focusSections = template.Sections.Where(s => s.Id.EndsWith("_focus")).ToList();
        byId.TryGetValue("hpi", out var hpiSection);
        if (hpiSection is not null || focusSections.Count > 0)
        {
            blocks.Add(new DocSection { Title = "现病史" });
            if (hpiSection is not null)
            {
                var rows = Applicable(hpiSection, p).Select(f => (Field: f, Value: ValueOf(record, f.Id)))
                    .Where(x => x.Value.Length > 0 || x.Field.Required).ToList();
                if (rows.Count == 0) blocks.Add(new DocPara { Text = "（未填写）" });
                else if (rows.Count == 1) blocks.Add(new DocPara { Text = rows[0].Value.Length == 0 ? "（未填写）" : rows[0].Value });
                else foreach (var (f, v) in rows) blocks.Add(new DocPara { Prefix = f.Label + "：", Text = v.Length == 0 ? "（未填写）" : v });
            }
            else blocks.Add(new DocPara { Text = "（未填写）" });
            foreach (var sec in focusSections)
            {
                foreach (var f in Applicable(sec, p))
                {
                    var v = ValueOf(record, f.Id);
                    if (v.Length == 0 && !f.Required) continue;
                    blocks.Add(new DocPara { Prefix = f.Label + "：", Text = v.Length == 0 ? "（未填写）" : v });
                }
            }
        }

        // 既往史、个人史、婚育史/月经史、家族史及儿科等标准病史章节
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
                {
                    blocks.Add(new DocSection { Title = "婚育史" });
                    blocks.Add(new DocPara { Text = mv.Length == 0 ? "（未填写）" : mv });
                }
                if (p.Gender == "female" && menstrual is not null)
                {
                    var fv = ValueOf(record, menstrual.Id);
                    if (fv.Length > 0 || menstrual.Required)
                    {
                        blocks.Add(new DocSection { Title = "月经史" });
                        blocks.Add(new DocPara { Text = fv.Length == 0 ? "（未填写）" : fv });
                    }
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
            AddPlainOrLabeled(blocks, title, sec, record, p);
        }

        // 体格检查：生命体征 + 系统体格检查合并为一个标准章节
        byId.TryGetValue("vitals", out var vitalsSection);
        byId.TryGetValue("pe", out var peSection);
        var peRows = peSection is null
            ? new List<(FieldDef Field, string Value)>()
            : Applicable(peSection, p).Select(f => (Field: f, Value: ValueOf(record, f.Id)))
                .Where(x => x.Value.Length > 0 || x.Field.Required).ToList();
        if (vitalsSection is not null || peRows.Count > 0)
        {
            blocks.Add(new DocSection { Title = "体格检查" });
            if (vitalsSection is not null)
                foreach (var line in RecordEngine.VitalsLines(vitalsSection, record))
                    blocks.Add(new DocPara { Text = line });
            foreach (var (f, v) in peRows)
                blocks.Add(new DocPara { Prefix = f.Label + "：", Text = v.Length == 0 ? "（未填写）" : v });
        }

        // 专科情况：汇总各科室 *_exam 章节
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

        // 辅助检查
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

        // 诊断：初步诊断 / 诊断依据 / 鉴别诊断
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
                    blocks.Add(new DocSection { Title = "初步诊断" });
                    blocks.Add(new DocPara { Text = v.Length == 0 ? "（未填写）" : v });
                }
            }
            if (byField.TryGetValue("diag.basis", out var basis))
            {
                var v = ValueOf(record, basis.Id);
                if (v.Length > 0 || basis.Required)
                {
                    blocks.Add(new DocSection { Title = "诊断依据" });
                    blocks.Add(new DocPara { Text = v.Length == 0 ? "（未填写）" : v });
                }
            }
            if (byField.TryGetValue("diag.differential", out var diff))
            {
                var v = ValueOf(record, diff.Id);
                if (v.Length > 0 || diff.Required)
                {
                    blocks.Add(new DocSection { Title = "鉴别诊断" });
                    blocks.Add(new DocPara { Text = v.Length == 0 ? "（未填写）" : v });
                }
            }
            foreach (var f in fields.Where(f => !known.Contains(f.Id)))
            {
                var v = ValueOf(record, f.Id);
                if (v.Length == 0 && !f.Required) continue;
                blocks.Add(new DocSection { Title = f.Label.Length > 0 ? f.Label : "诊断" });
                blocks.Add(new DocPara { Text = v.Length == 0 ? "（未填写）" : v });
            }
        }

        // 诊疗计划
        if (byId.TryGetValue("plan", out var plan))
        {
            var rows = Applicable(plan, p).Select(f => (Field: f, Value: ValueOf(record, f.Id)))
                .Where(x => x.Value.Length > 0 || x.Field.Required).ToList();
            if (rows.Count > 0)
            {
                blocks.Add(new DocSection { Title = "诊疗计划" });
                if (rows.Count == 1) blocks.Add(new DocPara { Text = rows[0].Value.Length == 0 ? "（未填写）" : rows[0].Value });
                else foreach (var (f, v) in rows) blocks.Add(new DocPara { Prefix = f.Label + "：", Text = v.Length == 0 ? "（未填写）" : v });
            }
        }

        // 自定义模块（用户模板扩展，如案例摘要、学习收获、带教点评等）
        foreach (var sec in template.Sections.Where(s => s.Id.StartsWith("custom.")))
        {
            var rows = Applicable(sec, p).Select(f => (Field: f, Value: ValueOf(record, f.Id)))
                .Where(x => x.Value.Length > 0 || x.Field.Required).ToList();
            if (rows.Count == 0) continue;
            blocks.Add(new DocSection { Title = sec.Title.Length > 0 ? sec.Title : "自定义模块" });
            if (rows.Count == 1) blocks.Add(new DocPara { Text = rows[0].Value.Length == 0 ? "（未填写）" : rows[0].Value });
            else foreach (var (f, v) in rows) blocks.Add(new DocPara { Prefix = f.Label + "：", Text = v.Length == 0 ? "（未填写）" : v });
        }

        blocks.Add(new DocSpacer { Height = 18 });
        blocks.Add(new DocSign { Text = "医师签名：" + (p.Recorder.Trim().Length > 0 ? p.Recorder.Trim() : "________________") });
        blocks.Add(new DocSign { Text = "日期：" + FormatDate(p.RecordDate) });
        return doc;
    }
}
