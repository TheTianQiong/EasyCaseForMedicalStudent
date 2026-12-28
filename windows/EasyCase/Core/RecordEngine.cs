using System.Globalization;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace EasyCase.Core;

/// <summary>
/// Pure rules for EasyCase. Mirrors android/.../core/RecordEngine.kt one-to-one.
/// </summary>
public static class RecordEngine
{
    public const string GuideOnset = "_guide.onset";
    public const string GuideOnsetNum = "_guide.onsetNum";
    public const string GuideOnsetUnit = "_guide.onsetUnit";
    public const string GuideMain = "_guide.main";
    public const string GuideAssociated = "_guide.associated";
    public const string GuideTreatment = "_guide.treatment";
    public const string GuideGeneral = "_guide.general";

    private static readonly Regex DurationRegex = new(
        @"[0-9０-９一二两三四五六七八九十半数]+\s*[⁰¹²³⁴⁵⁶⁷⁸⁹⁺\-]*\s*(余)?\s*(分钟|小时|天|日|周|月|年)",
        RegexOptions.Compiled);

    private static readonly string[] HpiQualityWords =
    {
        "伴", "无", "曾", "治疗", "就诊", "精神", "食欲", "睡眠", "体重", "大小便", "缓解", "加重", "诱因"
    };

    private static readonly string[] Negations = { "否认", "未见", "没有", "不伴", "无明显", "无", "未", "不" };

    private static readonly HashSet<string> VitalCore = new()
    {
        "vitals.temp", "vitals.pulse", "vitals.resp", "vitals.sbp", "vitals.dbp", "vitals.spo2"
    };

    // ------------------------------------------------------------------ helpers

    public static string NowIso() => DateTime.UtcNow.ToString("yyyy-MM-dd'T'HH:mm:ss.fff'Z'", CultureInfo.InvariantCulture);
    public static string TodayYmd() => DateTime.Now.ToString("yyyy-MM-dd", CultureInfo.InvariantCulture);
    public static string StampForFile() => DateTime.Now.ToString("yyyyMMdd-HHmm", CultureInfo.InvariantCulture);
    public static string NewId() => Guid.NewGuid().ToString();

    public static bool IsApplicable(FieldDef field, PatientInfo patient) =>
        field.AppliesTo != "female" || patient.Gender == "female";

    public static bool IsItemApplicable(ChecklistItem item, PatientInfo patient) =>
        item.AppliesTo != "female" || patient.Gender == "female";

    public static List<FieldDef> AllFields(Template template) =>
        template.Sections.SelectMany(s => s.Fields).ToList();

    public static Dictionary<string, FieldDef> FieldMap(Template template)
    {
        var map = new Dictionary<string, FieldDef>();
        foreach (var field in AllFields(template)) map[field.Id] = field;
        return map;
    }

    public static (SectionDef Section, FieldDef Field)? Locate(Template template, string fieldId)
    {
        foreach (var section in template.Sections)
        {
            foreach (var field in section.Fields)
            {
                if (field.Id == fieldId) return (section, field);
            }
        }
        return null;
    }

    public static double? ParseDouble(string? raw)
    {
        if (string.IsNullOrWhiteSpace(raw)) return null;
        var text = raw.Trim().Replace(',', '.');
        return double.TryParse(text, NumberStyles.Float, CultureInfo.InvariantCulture, out var value) && double.IsFinite(value)
            ? value
            : null;
    }

    public static string FmtNum(double value) =>
        value == Math.Floor(value)
            ? ((int)value).ToString(CultureInfo.InvariantCulture)
            : value.ToString("0.0", CultureInfo.InvariantCulture);

    public static double? Bmi(IReadOnlyDictionary<string, string> values)
    {
        if (!values.TryGetValue("vitals.height", out var hs) || !values.TryGetValue("vitals.weight", out var ws)) return null;
        var h = ParseDouble(hs);
        var w = ParseDouble(ws);
        if (h is null || w is null) return null;
        if (h < 50.0 || h > 250.0 || w < 2.0 || w > 500.0) return null;
        return w.Value / ((h.Value / 100.0) * (h.Value / 100.0));
    }

    public static string ValueOf(IReadOnlyDictionary<string, string> values, string key) =>
        values.TryGetValue(key, out var v) ? v ?? "" : "";

    public static string ComputedValue(FieldDef field, IReadOnlyDictionary<string, string> values)
    {
        if (field.Type != "computed") return ValueOf(values, field.Id).Trim();
        return field.Formula == "bmi"
            ? (Bmi(values) is { } bmi ? bmi.ToString("0.0", CultureInfo.InvariantCulture) : "")
            : "";
    }

    public static string ComputedDisplay(FieldDef field, IReadOnlyDictionary<string, string> values)
    {
        var v = ComputedValue(field, values);
        if (v.Length == 0) return "—";
        return string.IsNullOrWhiteSpace(field.Unit) ? v : $"{v} {field.Unit}";
    }

    public static string ApplySuggestion(FieldDef field, string current, string suggestion)
    {
        var cur = (current ?? "").Trim();
        if (field.Type == "text" || cur.Length == 0) return suggestion;
        var normal = field.Normal?.Trim();
        if (!string.IsNullOrEmpty(normal) && cur == normal) return suggestion;
        var sep = cur.EndsWith('。') || cur.EndsWith('；') || cur.EndsWith(';') || cur.EndsWith('，') ? "" : "；";
        return cur + sep + suggestion;
    }

    // ------------------------------------------------- {{num}} numeric tokens

    public const string NumToken = "{{num}}";
    private static readonly Regex NumUnitRegex = new(@"^\s*(小时|分钟|mmol/L|mmHg|ml|kg|cm|天|日|周|月|年|岁|次|分|时|层|支|两|片|℃|%)", RegexOptions.Compiled);

    public static bool HasNumToken(string? text) => text is not null && text.Contains(NumToken, StringComparison.Ordinal);

    public static int CountNumTokens(string? text)
    {
        if (string.IsNullOrEmpty(text)) return 0;
        var count = 0;
        var from = 0;
        while (true)
        {
            var idx = text.IndexOf(NumToken, from, StringComparison.Ordinal);
            if (idx < 0) return count;
            count++;
            from = idx + NumToken.Length;
        }
    }

    /// <summary>Text shown in placeholders / suggestion chips where {{num}} will prompt for a number.</summary>
    public static string DisplayTemplate(string? text) => (text ?? "").Replace(NumToken, "（数字）", StringComparison.Ordinal);

    /// <summary>Unit-like text right after the token (e.g. "天" in "{{num}}天前") for the numeric keyboard dialog label.</summary>
    public static string NumTokenUnitHint(string? text, int tokenIndex)
    {
        var s = text ?? "";
        var from = 0;
        for (var i = 0; i <= tokenIndex; i++)
        {
            var idx = s.IndexOf(NumToken, from, StringComparison.Ordinal);
            if (idx < 0) return "";
            from = idx + NumToken.Length;
        }
        var m = NumUnitRegex.Match(s[from..]);
        return m.Success ? m.Groups[1].Value : "";
    }

    /// <summary>Replaces each {{num}} occurrence in order with the supplied numeric strings.</summary>
    public static string FillNumTokens(string? text, IReadOnlyList<string> nums)
    {
        var output = text ?? "";
        foreach (var n in nums)
        {
            var idx = output.IndexOf(NumToken, StringComparison.Ordinal);
            if (idx < 0) break;
            output = output[..idx] + (n ?? "").Trim() + output[(idx + NumToken.Length)..];
        }
        return output;
    }

    public static List<string> ParseMulti(string? value) =>
        (value ?? "").Split('；', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries).ToList();

    public static string ToggleMulti(string? current, string option, IReadOnlyList<string> options)
    {
        var selected = ParseMulti(current).ToHashSet();
        if (!selected.Remove(option)) selected.Add(option);
        return string.Join("；", options.Where(selected.Contains));
    }

    // ------------------------------------------------------------ guided HPI

    public static string ComposeHpi(IReadOnlyDictionary<string, string> values)
    {
        string Clean(string key) => ValueOf(values, key).Trim();
        static string StripTail(string s) => s.TrimEnd('，', ',', '。', '.', '；', ';', '、', ' ');

        var onsetNum = Clean(GuideOnsetNum).Replace("，", "").Replace(",", "");
        var onsetUnit = Clean(GuideOnsetUnit);
        var onsetRaw = StripTail(Clean(GuideOnset));
        if (onsetRaw.StartsWith("患者", StringComparison.Ordinal)) onsetRaw = onsetRaw[2..];
        var onset = "";
        if (onsetNum.Length > 0) onset = onsetNum + (onsetUnit.Length > 0 ? onsetUnit : "天") + "前";
        if (onsetRaw.Length > 0)
        {
            if (onset.Length > 0 && !onsetRaw.StartsWith("，") && !onsetRaw.StartsWith(",")) onset += "，";
            onset += onsetRaw;
        }
        var main = StripTail(Clean(GuideMain));
        var sb = new StringBuilder();
        if (onset.Length > 0) sb.Append("患者").Append(onset);
        if (main.Length > 0)
        {
            if (sb.Length > 0) sb.Append('，');
            sb.Append(main);
        }
        if (sb.Length > 0) sb.Append('。');
        foreach (var key in new[] { GuideAssociated, GuideTreatment, GuideGeneral })
        {
            var part = StripTail(Clean(key));
            if (part.Length > 0) sb.Append(part).Append('。');
        }
        return sb.ToString();
    }

    // -------------------------------------------------------------- progress

    public static TemplateProgress Progress(CaseRecord record, Template template)
    {
        var p = record.Patient;
        var baselineDone = new[] { p.Name, p.Gender, p.Age }.Count(v => !string.IsNullOrWhiteSpace(v));
        var reqTotal = 3;
        var reqDone = baselineDone;
        var secDone = new Dictionary<string, int> { ["patient"] = baselineDone };
        var secTotal = new Dictionary<string, int> { ["patient"] = 3 };
        foreach (var section in template.Sections)
        {
            var st = 0;
            var sd = 0;
            foreach (var field in section.Fields)
            {
                if (field.Type == "computed" || !IsApplicable(field, p) || !field.Required) continue;
                st++;
                reqTotal++;
                if (!string.IsNullOrWhiteSpace(ValueOf(record.Values, field.Id)))
                {
                    sd++;
                    reqDone++;
                }
            }
            secTotal[section.Id] = st;
            secDone[section.Id] = sd;
        }
        var highTotal = 0;
        var highDone = 0;
        var clTotal = 0;
        var clDone = 0;
        foreach (var item in template.Checklist)
        {
            if (!IsItemApplicable(item, p)) continue;
            clTotal++;
            var done = record.Checklist.TryGetValue(item.Id, out var c) && c;
            if (done) clDone++;
            if (item.Priority == "high")
            {
                highTotal++;
                if (done) highDone++;
            }
        }
        return new TemplateProgress
        {
            RequiredTotal = reqTotal,
            RequiredDone = reqDone,
            HighTotal = highTotal,
            HighDone = highDone,
            ChecklistTotal = clTotal,
            ChecklistDone = clDone,
            SectionDone = secDone,
            SectionTotal = secTotal,
        };
    }

    // ----------------------------------------------------------- local review

    private static bool IsNegatedBefore(string text, int index)
    {
        var start = Math.Max(0, index - 6);
        var window = text.Substring(start, index - start);
        return Negations.Any(window.Contains);
    }

    private static bool HasAffirmedKeyword(string text, string keyword)
    {
        if (string.IsNullOrEmpty(keyword)) return false;
        var from = 0;
        while (true)
        {
            var idx = text.IndexOf(keyword, from, StringComparison.Ordinal);
            if (idx < 0) return false;
            if (!IsNegatedBefore(text, idx)) return true;
            from = idx + keyword.Length;
        }
    }

    public static string EvidenceText(CaseRecord record) =>
        string.Join("\n", record.Values.Where(kv => !kv.Key.StartsWith("_", StringComparison.Ordinal)).Select(kv => kv.Value ?? ""));

    public static List<string> MatchRedFlags(CaseRecord record, Template template)
    {
        var text = EvidenceText(record);
        var output = new List<string>();
        if (string.IsNullOrWhiteSpace(text)) return output;
        foreach (var rule in template.RedFlags)
        {
            if (!rule.Keywords.Any(k => HasAffirmedKeyword(text, k))) continue;
            if (rule.Requires.All(k => HasAffirmedKeyword(text, k))) output.Add(rule.Message);
        }
        return output;
    }

    private static string TitleOf(string message)
    {
        var idx = message.IndexOf('：');
        return idx >= 1 && idx <= 24 ? message[..idx] : "临床警示";
    }

    private static List<string> VitalCriticalAlerts(CaseRecord record, Template template)
    {
        var fields = FieldMap(template);
        var v = record.Values;
        var alerts = new List<string>();
        var spo2 = ParseDouble(ValueOf(v, "vitals.spo2"));
        if (fields.ContainsKey("vitals.spo2") && spo2 is < 90)
            alerts.Add("SpO₂ < 90%：立即评估氧合与气道，给予氧疗并排查低氧原因。");
        var sbp = ParseDouble(ValueOf(v, "vitals.sbp"));
        if (fields.ContainsKey("vitals.sbp") && sbp is < 90)
            alerts.Add("收缩压 < 90 mmHg：警惕休克，评估组织灌注并建立静脉通路。");
        var dbp = ParseDouble(ValueOf(v, "vitals.dbp"));
        if (fields.ContainsKey("vitals.sbp") && fields.ContainsKey("vitals.dbp") && sbp is not null && dbp is not null && (sbp >= 180 || dbp >= 110))
            alerts.Add("血压显著升高（≥180/110 mmHg）：评估高血压急症及靶器官损害。");
        var pulse = ParseDouble(ValueOf(v, "vitals.pulse"));
        if (fields.ContainsKey("vitals.pulse") && pulse is not null && (pulse > 120 || pulse < 50))
            alerts.Add("脉搏异常（>120 或 <50 次/分）：复查并完善心电图，评估血流动力学。");
        var resp = ParseDouble(ValueOf(v, "vitals.resp"));
        if (fields.ContainsKey("vitals.resp") && resp is > 30)
            alerts.Add("呼吸频率 >30 次/分：警惕呼吸窘迫，评估氧合与通气。");
        var temp = ParseDouble(ValueOf(v, "vitals.temp"));
        if (fields.ContainsKey("vitals.temp") && temp is not null && (temp >= 39.5 || temp <= 35.0))
            alerts.Add("体温异常（≥39.5℃ 或 ≤35.0℃）：评估高热或低体温原因并处理。");
        return alerts;
    }

    private static string RangeText(FieldDef field)
    {
        var sb = new StringBuilder("超出常见参考范围（");
        if (field.WarnLow is not null && field.WarnHigh is not null) sb.Append(FmtNum(field.WarnLow.Value)).Append('–').Append(FmtNum(field.WarnHigh.Value));
        else if (field.WarnLow is not null) sb.Append('≥').Append(FmtNum(field.WarnLow.Value));
        else if (field.WarnHigh is not null) sb.Append('≤').Append(FmtNum(field.WarnHigh.Value));
        sb.Append(field.Unit).Append('）');
        return sb.ToString();
    }

    public static AiReport LocalReport(CaseRecord record, Template template, Catalog catalog)
    {
        var issues = new List<ReviewIssue>();
        var prog = Progress(record, template);
        var p = record.Patient;

        // 0. Baseline patient information
        var baseline = new (string Id, string Label, string Value)[]
        {
            ("patient.name", "姓名", p.Name),
            ("patient.gender", "性别", p.Gender),
            ("patient.age", "年龄", p.Age),
        };
        foreach (var (fid, label, value) in baseline)
        {
            if (string.IsNullOrWhiteSpace(value))
            {
                issues.Add(new ReviewIssue
                {
                    Severity = "warning", FieldId = fid, SectionId = "patient",
                    Title = $"未填写：患者{label}",
                    Message = "患者基本信息（页首）必填项，请先完善。",
                    Suggestion = $"在「患者基本信息」中填写{label}。",
                });
            }
        }

        // 1. Missing required fields
        foreach (var section in template.Sections)
        {
            foreach (var field in section.Fields)
            {
                if (field.Type == "computed" || !IsApplicable(field, p) || !field.Required) continue;
                if (!string.IsNullOrWhiteSpace(ValueOf(record.Values, field.Id))) continue;
                var suggestion = !string.IsNullOrWhiteSpace(field.Normal)
                    ? "可参考：" + field.Normal
                    : field.Suggestions.Count > 0
                        ? "可点击快捷短语：" + field.Suggestions[0]
                        : "请结合问诊/查体结果填写。";
                issues.Add(new ReviewIssue
                {
                    Severity = "warning",
                    FieldId = field.Id,
                    SectionId = section.Id,
                    Title = "未填写：" + field.Label,
                    Message = $"「{section.Title}」必填项。" + field.Hint,
                    Suggestion = suggestion,
                });
            }
        }

        // 2. Abnormal vitals
        foreach (var section in template.Sections)
        {
            foreach (var field in section.Fields)
            {
                if (field.Type != "number" || (field.WarnLow is null && field.WarnHigh is null)) continue;
                var raw = ValueOf(record.Values, field.Id).Trim();
                if (raw.Length == 0) continue;
                var num = ParseDouble(raw);
                if (num is null)
                {
                    issues.Add(new ReviewIssue
                    {
                        Severity = "info", FieldId = field.Id, SectionId = section.Id,
                        Title = "数值格式待确认：" + field.Label,
                        Message = $"当前填写“{raw}”，无法识别为数字，请核对后填写数值。",
                    });
                    continue;
                }
                if ((field.WarnLow is not null && num < field.WarnLow) || (field.WarnHigh is not null && num > field.WarnHigh))
                {
                    issues.Add(new ReviewIssue
                    {
                        Severity = "warning", FieldId = field.Id, SectionId = section.Id,
                        Title = $"{field.Label}异常：{raw}{field.Unit}",
                        Message = RangeText(field) + "，请复核测量并评估病情。",
                        Suggestion = "结合患者基础水平与临床表现判断，必要时复查。",
                    });
                }
            }
        }

        // 3. Red flags
        var redFlags = new List<string>();
        redFlags.AddRange(MatchRedFlags(record, template));
        redFlags.AddRange(VitalCriticalAlerts(record, template));
        foreach (var message in redFlags)
            issues.Add(new ReviewIssue { Severity = "critical", Title = TitleOf(message), Message = message });

        // 4. Unchecked checklist highlights
        var uncheckedHigh = template.Checklist
            .Where(it => IsItemApplicable(it, p) && it.Priority == "high" && !(record.Checklist.TryGetValue(it.Id, out var c) && c))
            .ToList();
        if (uncheckedHigh.Count > 0)
        {
            var msg = string.Join("；", uncheckedHigh.Take(6).Select(i => i.Text)) + (uncheckedHigh.Count > 6 ? " 等" : "");
            issues.Add(new ReviewIssue
            {
                Severity = "info",
                Title = $"问诊清单还有 {uncheckedHigh.Count} 项重点条目未确认",
                Message = msg,
                Suggestion = "逐项核对；患者否认或病历中已记录后，在「问诊清单」勾选确认。",
            });
        }

        // 5. Quality checks
        var chief = ValueOf(record.Values, "chief.complaint").Trim();
        var hpi = ValueOf(record.Values, "hpi.story").Trim();
        var aux = ValueOf(record.Values, "aux.results").Trim();
        var chiefHasDuration = chief.Length > 0 && DurationRegex.IsMatch(chief);
        if (chief.Length > 0 && !chiefHasDuration)
        {
            issues.Add(new ReviewIssue
            {
                Severity = "warning", FieldId = "chief.complaint", SectionId = "chief",
                Title = "主诉缺少持续时间",
                Message = "主诉应包含主要症状（或体征）及持续时间，例如“发热3天”“胸痛2小时”。",
                Suggestion = "补充持续时间；症状较多时按发生先后排列，一般不超过 20 字。",
            });
        }
        var qualityWords = HpiQualityWords.Count(hpi.Contains);
        var hpiLongEnough = hpi.Length >= 30;
        var hpiRichEnough = qualityWords >= 2;
        if (hpi.Length > 0 && !hpiLongEnough)
        {
            issues.Add(new ReviewIssue
            {
                Severity = "warning", FieldId = "hpi.story", SectionId = "hpi",
                Title = $"现病史描述过于简略（{hpi.Length} 字）",
                Message = "建议按时间顺序补充起病时间与诱因、主要症状特点、伴随症状及重要阴性症状、诊治经过和一般情况。",
                Suggestion = "使用「引导式采集」逐项填写后一键合成现病史草稿，再按实际病情修改。",
            });
        }
        else if (hpi.Length > 0 && !hpiRichEnough)
        {
            issues.Add(new ReviewIssue
            {
                Severity = "info", FieldId = "hpi.story", SectionId = "hpi",
                Title = "现病史要素可能不完整",
                Message = "现病史中较少出现伴随症状、阴性症状、诊治经过或一般情况的描述，建议核对是否遗漏。",
                Suggestion = "检查是否写明：伴发症状、有鉴别意义的阴性症状、院外诊治经过、发病以来一般情况。",
            });
        }

        var qualityChecks = new[]
        {
            hpiLongEnough && hpiRichEnough,
            hpi.Length > 0 && qualityWords >= 2,
            chiefHasDuration,
            aux.Length > 0,
        };
        var qualityRatio = qualityChecks.Count(x => x) / 4.0;
        var highRatio = prog.HighTotal == 0 ? 1.0 : (double)prog.HighDone / prog.HighTotal;
        var score = (int)Math.Clamp(Math.Round(75.0 * prog.RequiredRatio + 15.0 * highRatio + 10.0 * qualityRatio, MidpointRounding.AwayFromZero), 0, 100);

        var sorted = issues.OrderBy(i => i.Severity switch { "critical" => 0, "warning" => 1, _ => 2 }).ToList();
        var critical = sorted.Count(i => i.Severity == "critical");
        var warn = sorted.Count(i => i.Severity == "warning");
        var info = sorted.Count(i => i.Severity == "info");
        var summary = $"本地规则检查：必填项 {prog.RequiredDone}/{prog.RequiredTotal}，重点问诊 {prog.HighDone}/{prog.HighTotal}；临床警示 {critical} 项、待完善 {warn} 项、提示 {info} 项。" +
                      (critical == 0 ? "未触发科室红旗规则。" : "") + "本结果由内置规则生成，不含生成式 AI 分析。";
        return new AiReport
        {
            Source = "local",
            Mode = "local",
            Score = score,
            Summary = summary,
            Issues = sorted,
            RedFlags = redFlags,
            Differentials = template.Differentials.ToList(),
            Questions = uncheckedHigh.Take(8).Select(i => i.Text).ToList(),
        };
    }

    // ------------------------------------------------------------ text export

    private static string OrDash(string? s) => string.IsNullOrWhiteSpace(s) ? "—" : s.Trim();

    /// <summary>Vital-sign lines: first line = T/P/R/BP/SpO₂, optional second line = height/weight/BMI/head circumference.</summary>
    public static List<string> VitalsLines(SectionDef section, CaseRecord record)
    {
        var fields = section.Fields.ToDictionary(f => f.Id);
        var v = record.Values;
        var core = new List<string>();
        string Val(string id) => ValueOf(v, id).Trim() is { Length: > 0 } s ? s : "—";
        if (fields.TryGetValue("vitals.temp", out var temp)) core.Add($"T {Val("vitals.temp")}{temp.Unit}");
        if (fields.TryGetValue("vitals.pulse", out var pulse)) core.Add($"P {Val("vitals.pulse")}{pulse.Unit}");
        if (fields.TryGetValue("vitals.resp", out var resp)) core.Add($"R {Val("vitals.resp")}{resp.Unit}");
        if (fields.ContainsKey("vitals.sbp") || fields.ContainsKey("vitals.dbp"))
        {
            var unit = fields.TryGetValue("vitals.sbp", out var sbpField) ? sbpField.Unit : fields.TryGetValue("vitals.dbp", out var dbpField) ? dbpField.Unit : "mmHg";
            core.Add($"BP {Val("vitals.sbp")}/{Val("vitals.dbp")}{unit}");
        }
        if (fields.TryGetValue("vitals.spo2", out var spo2)) core.Add($"SpO₂ {Val("vitals.spo2")}{spo2.Unit}");

        var others = new List<string>();
        foreach (var field in section.Fields)
        {
            if (VitalCore.Contains(field.Id)) continue;
            var value = ComputedValue(field, v);
            if (value.Length == 0) continue;
            var label = field.Label.EndsWith("（自动计算）", StringComparison.Ordinal) ? field.Label[..^"（自动计算）".Length] : field.Label;
            others.Add($"{label} {value}{field.Unit}");
        }
        var lines = new List<string>();
        if (core.Count == 0 && others.Count == 0)
        {
            lines.Add("（未填写）");
            return lines;
        }
        if (core.Count > 0) lines.Add(string.Join("  ", core));
        if (others.Count > 0) lines.Add(string.Join("  ", others));
        return lines;
    }

    private static void AppendVitals(StringBuilder sb, SectionDef section, CaseRecord record)
    {
        sb.Append("生命体征\n");
        foreach (var line in VitalsLines(section, record)) sb.Append(line).Append('\n');
        sb.Append('\n');
    }

    public static string FormatText(CaseRecord record, Template template, Catalog catalog)
    {
        var p = record.Patient;
        var sb = new StringBuilder();
        void Line(string s = "") => sb.Append(s).Append('\n');

        Line("入 院 记 录");
        Line($"（{template.Name}）");
        Line();
        var gender = catalog.PatientFields.Genders.FirstOrDefault(g => g.Code == p.Gender)?.Label ?? "—";
        var unit = catalog.PatientFields.AgeUnits.FirstOrDefault(u => u.Code == p.AgeUnit)?.Label ?? "";
        var age = (p.Age.Trim() + unit).Trim();
        Line($"姓名：{OrDash(p.Name)}    性别：{gender}    年龄：{OrDash(age)}");
        Line($"职业：{OrDash(p.Occupation)}    婚姻：{OrDash(p.MaritalStatus)}");
        Line($"出生地：{OrDash(p.BirthPlace)}");
        Line($"现住址：{OrDash(p.Address)}");
        Line($"入院日期：{OrDash(p.AdmissionDate)}    记录日期：{OrDash(p.RecordDate)}");
        Line($"病史陈述者：{OrDash(p.Source)}    可靠程度：{OrDash(p.Reliability)}");
        var dept = string.Join(" ", new[] { p.Institution.Trim(), p.Ward.Trim() }.Where(s => s.Length > 0));
        Line($"科室/病区：{OrDash(dept)}    床号：{OrDash(p.BedNo)}");
        Line($"记录者：{OrDash(p.Recorder)}");
        Line();

        foreach (var section in template.Sections)
        {
            if (section.Id == "vitals")
            {
                AppendVitals(sb, section, record);
                continue;
            }
            var fields = section.Fields.Where(f => IsApplicable(f, p) && f.Type != "computed").ToList();
            if (fields.Count == 0) continue;
            var block = new StringBuilder();
            var sectionTitle = section.Id == "repro" && p.Gender != "female" ? "婚育史" : section.Title;
            if (fields.Count == 1)
            {
                var f = fields[0];
                var value = ValueOf(record.Values, f.Id).Trim();
                var title = section.Id switch
                {
                    "chief" => "主诉",
                    "hpi" => "现病史",
                    "aux" => "辅助检查",
                    "repro" => sectionTitle,
                    _ => section.Title,
                };
                var display = value.Length == 0 ? "（未填写）" : value;
                if (value.Contains('\n')) block.Append(title).Append("：\n").Append(display).Append("\n\n");
                else block.Append(title).Append('：').Append(display).Append("\n\n");
            }
            else
            {
                var lines = new List<string>();
                foreach (var f in fields)
                {
                    var value = ValueOf(record.Values, f.Id).Trim();
                    if (value.Length == 0 && !f.Required) continue;
                    var display = value.Length == 0 ? "（未填写）" : value;
                    if (display.Contains('\n'))
                    {
                        lines.Add($"{f.Label}：");
                        lines.Add(display);
                    }
                    else lines.Add($"{f.Label}：{display}");
                }
                if (lines.Count > 0)
                {
                    block.Append(sectionTitle).Append('\n');
                    foreach (var ln in lines) block.Append(ln).Append('\n');
                    block.Append('\n');
                }
            }
            sb.Append(block);
        }
        Line($"                          记录者签名：{(p.Recorder.Trim().Length > 0 ? p.Recorder : "____________")}");
        Line($"                          日期：{(p.RecordDate.Trim().Length > 0 ? p.RecordDate : "____________")}");
        return sb.ToString().TrimEnd() + "\n";
    }

    // ----------------------------------------------------------- import/export

    public static string ExportRecordJson(CaseRecord record) =>
        AppJson.Serialize(new RecordEnvelope { ExportedAt = NowIso(), Record = record });

    public static string ExportBackupJson(IEnumerable<CaseRecord> records) =>
        AppJson.Serialize(new BackupEnvelope { ExportedAt = NowIso(), Records = records.ToList() });

    public static List<CaseRecord> ParseImport(string text)
    {
        var trimmed = (text ?? "").Trim().TrimStart('﻿');
        if (trimmed.Length == 0) throw new InvalidDataException("文件内容为空");
        JsonDocument doc;
        try
        {
            doc = JsonDocument.Parse(trimmed, new JsonDocumentOptions { AllowTrailingCommas = true, CommentHandling = JsonCommentHandling.Skip });
        }
        catch (JsonException)
        {
            throw new InvalidDataException("不是有效的 JSON 文件");
        }
        using (doc)
        {
            var root = doc.RootElement;
            if (root.ValueKind != JsonValueKind.Object) throw new InvalidDataException("无法识别的文件格式");
            string kind = root.TryGetProperty("kind", out var kindEl) && kindEl.ValueKind == JsonValueKind.String ? kindEl.GetString() ?? "" : "";
            try
            {
                if (kind == "easycase.backup")
                    return AppJson.Deserialize<BackupEnvelope>(trimmed)?.Records ?? new List<CaseRecord>();
                if (kind == "easycase.record")
                    return new List<CaseRecord> { AppJson.Deserialize<RecordEnvelope>(trimmed)?.Record ?? throw new InvalidDataException("病历文件缺少 record 字段") };
                if (root.TryGetProperty("records", out _))
                    return AppJson.Deserialize<BackupEnvelope>(trimmed)?.Records ?? new List<CaseRecord>();
                if (root.TryGetProperty("templateId", out _) && root.TryGetProperty("id", out _))
                    return new List<CaseRecord> { AppJson.Deserialize<CaseRecord>(trimmed) ?? throw new InvalidDataException("病历文件格式不正确") };
            }
            catch (JsonException e)
            {
                throw new InvalidDataException("病历文件结构不正确：" + e.Message);
            }
            throw new InvalidDataException("无法识别的文件格式（需要 .ecase.json 或备份文件）");
        }
    }
}

public static class StringExtensions
{
    public static bool IsNullOrBlank(this string? s) => string.IsNullOrWhiteSpace(s);
}
