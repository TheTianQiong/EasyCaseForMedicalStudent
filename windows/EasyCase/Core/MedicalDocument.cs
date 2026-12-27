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
        blocks.Add(new DocTitle { Title = "入 院 记 录", Subtitle = template.Name });

        var gender = catalog.PatientFields.Genders.FirstOrDefault(g => g.Code == p.Gender)?.Label ?? "—";
        var unit = catalog.PatientFields.AgeUnits.FirstOrDefault(u => u.Code == p.AgeUnit)?.Label ?? "";
        var age = (p.Age.Trim() + unit).Trim();
        var dept = string.Join(" ", new[] { p.Institution.Trim(), p.Ward.Trim(), p.BedNo.Trim().Length > 0 ? p.BedNo.Trim() : "" }.Where(s => s.Length > 0));
        blocks.Add(new DocInfo { Text = $"姓名：{OrDash(p.Name)}    性别：{gender}    年龄：{OrDash(age)}    婚姻：{OrDash(p.MaritalStatus)}" });
        blocks.Add(new DocInfo { Text = $"职业：{OrDash(p.Occupation)}    出生地：{OrDash(p.BirthPlace)}" });
        blocks.Add(new DocInfo { Text = $"现住址：{OrDash(p.Address)}" });
        blocks.Add(new DocInfo { Text = $"入院日期：{OrDash(p.AdmissionDate)}    记录日期：{OrDash(p.RecordDate)}    病史陈述者：{OrDash(p.Source)}（{OrDash(p.Reliability)}）" });
        blocks.Add(new DocInfo { Text = $"科室/病区/床号：{OrDash(dept)}    记录者：{OrDash(p.Recorder)}" });

        foreach (var section in template.Sections)
        {
            if (section.Id == "vitals")
            {
                blocks.Add(new DocSection { Title = "生命体征" });
                foreach (var line in RecordEngine.VitalsLines(section, record))
                    blocks.Add(new DocPara { Text = line });
                continue;
            }
            var fields = section.Fields.Where(f => RecordEngine.IsApplicable(f, p) && f.Type != "computed").ToList();
            if (fields.Count == 0) continue;
            var sectionTitle = section.Id == "repro" && p.Gender != "female" ? "婚育史" : section.Title;
            if (fields.Count == 1)
            {
                var f = fields[0];
                var value = RecordEngine.ValueOf(record.Values, f.Id).Trim();
                var title = section.Id switch
                {
                    "chief" => "主诉",
                    "hpi" => "现病史",
                    "aux" => "辅助检查",
                    "repro" => sectionTitle,
                    _ => section.Title,
                };
                blocks.Add(new DocSection { Title = title });
                blocks.Add(new DocPara { Text = value.Length == 0 ? "（未填写）" : value });
            }
            else
            {
                var lines = new List<(string Label, string Value)>();
                foreach (var f in fields)
                {
                    var value = RecordEngine.ValueOf(record.Values, f.Id).Trim();
                    if (value.Length == 0 && !f.Required) continue;
                    lines.Add((f.Label, value.Length == 0 ? "（未填写）" : value));
                }
                if (lines.Count == 0) continue;
                blocks.Add(new DocSection { Title = sectionTitle });
                foreach (var (label, value) in lines)
                    blocks.Add(new DocPara { Prefix = label + "：", Text = value });
            }
        }

        blocks.Add(new DocSpacer { Height = 18 });
        blocks.Add(new DocSign { Text = "记录者签名：" + (p.Recorder.Trim().Length > 0 ? p.Recorder.Trim() : "________________") });
        blocks.Add(new DocSign { Text = "日期：" + (p.RecordDate.Trim().Length > 0 ? p.RecordDate.Trim() : "________________") });
        return doc;
    }
}
