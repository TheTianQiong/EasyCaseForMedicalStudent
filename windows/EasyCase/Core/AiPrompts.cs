using System.Text;
using System.Text.Json.Nodes;

namespace EasyCase.Core;

/// <summary>
/// Prompt builders and JSON parser. Mirrors android/.../core/AiPrompts.kt.
/// Privacy: patient name, address, institution, bed number and recorder are NEVER sent to the model.
/// </summary>
public static class AiPrompts
{
    public const string ModeReview = "review";
    public const string ModeComplete = "complete";
    public const string ModePolish = "polish";
    public const string ModeOcr = "ocr";
    public const string ModeConsult = "consult";

    public static string BuildContext(Template template, CaseRecord record, Catalog catalog)
    {
        var p = record.Patient;
        var gender = catalog.PatientFields.Genders.FirstOrDefault(g => g.Code == p.Gender)?.Label ?? "未填";
        var unit = catalog.PatientFields.AgeUnits.FirstOrDefault(u => u.Code == p.AgeUnit)?.Label ?? "";
        var sb = new StringBuilder();
        sb.AppendLine($"【科室模板】{template.Name}（{template.Department}）");
        sb.AppendLine($"【模板质控要点】{template.AiFocus}");
        sb.AppendLine($"【患者信息（已隐去身份）】性别：{gender}；年龄：{(p.Age.Trim().Length > 0 ? p.Age.Trim() : "未填")}{unit}；职业：{(p.Occupation.Trim().Length > 0 ? p.Occupation.Trim() : "未填")}；婚姻：{(p.MaritalStatus.Trim().Length > 0 ? p.MaritalStatus.Trim() : "未填")}");

        sb.AppendLine("【已填写病历内容】");
        var filled = 0;
        foreach (var section in template.Sections)
        {
            foreach (var field in section.Fields)
            {
                if (field.Type == "computed" || !RecordEngine.IsApplicable(field, p)) continue;
                var value = RecordEngine.ValueOf(record.Values, field.Id).Trim();
                if (value.Length == 0) continue;
                filled++;
                sb.AppendLine($"- {section.Title}｜{field.Label} [{field.Id}]：{value.Replace("\n", " / ")}");
            }
        }
        if (filled == 0) sb.AppendLine("（暂无已填写内容）");

        var missing = new List<string>();
        foreach (var section in template.Sections)
        {
            foreach (var field in section.Fields)
            {
                if (field.Type is "computed" or "number" or "date") continue;
                if (!field.Required || !RecordEngine.IsApplicable(field, p)) continue;
                if (string.IsNullOrWhiteSpace(RecordEngine.ValueOf(record.Values, field.Id)))
                    missing.Add($"{section.Title}｜{field.Label} [{field.Id}]");
            }
        }
        sb.AppendLine("【未填写的必填项（文本类）】");
        if (missing.Count == 0) sb.AppendLine("（无）");
        else foreach (var m in missing) sb.AppendLine("- " + m);

        sb.AppendLine("【问诊清单情况】");
        var applicable = template.Checklist.Where(it => RecordEngine.IsItemApplicable(it, p)).ToList();
        var done = applicable.Count(it => record.Checklist.TryGetValue(it.Id, out var c) && c);
        var uncheckedHigh = applicable.Where(it => it.Priority == "high" && !(record.Checklist.TryGetValue(it.Id, out var c) && c)).ToList();
        sb.AppendLine($"已确认 {done}/{applicable.Count} 项；未确认的重点条目：{(uncheckedHigh.Count == 0 ? "无" : string.Join("；", uncheckedHigh.Select(i => i.Text)))}");

        sb.AppendLine("【可修改字段ID清单（fieldId 只能取自此表）】");
        foreach (var section in template.Sections)
        {
            foreach (var field in section.Fields)
            {
                if (field.Type == "computed") continue;
                sb.AppendLine($"- {field.Id}｜{field.Label}｜{section.Title}｜{(field.Required ? "必填" : "选填")}｜{field.Type}");
            }
        }

        var localFlags = RecordEngine.MatchRedFlags(record, template);
        if (localFlags.Count > 0)
        {
            sb.AppendLine("【本地红旗规则命中（仅供参考，请独立判断）】");
            foreach (var flag in localFlags) sb.AppendLine("- " + flag);
        }
        return sb.ToString().TrimEnd();
    }

    private const string SurveyNote =
        "注：以上清单中的既往疾病、过敏史、用药、家族史等“否认/无”类条目，若病历中没有明确记录，不得默认推断为“否认”；如需补全，请使用【待核实】提示。";

    public static List<ChatTurn> ReviewMessages(Template template, CaseRecord record, Catalog catalog)
    {
        const string system =
            """
            你是“易病历”临床病历质控与教学助手，服务对象是医学生和规培医生。请依据给定科室模板审核这份病历，帮助发现缺漏、逻辑问题和临床风险，并给出可执行的改进建议。
            必须遵守：
            1. 仅基于提供的病历内容进行评价，不编造患者信息、检查结果或既往史。
            2. 不替代上级医师的诊疗决策；发现危及生命的警示信号时，明确建议立即按临床规范处理。
            3. 使用规范、简洁的中文医学术语，语气像认真负责的带教老师。
            4. 只输出一个 JSON 对象，不要 Markdown 代码块，不要输出 JSON 以外的文字。结构如下：
            {"score": 0, "summary": "总体评价（2-4 句）", "issues": [{"severity": "critical|warning|info", "fieldId": "字段ID或空字符串", "title": "简短标题", "message": "具体问题与依据", "suggestion": "修改建议"}], "redFlags": ["需要立即关注的临床警示"], "differentials": ["结合本病例的鉴别诊断思路：疾病名——支持点/不支持点/待排检查"], "questions": ["建议下一步追问或核对的问题"], "patches": []}
            5. 评分（0-100）参考：必填项完整性 50%，病史内在质量与逻辑 25%，专科查体与辅助检查的针对性 15%，诊断、鉴别诊断与诊疗计划的合理性 10%。存在重大缺漏、逻辑矛盾或明显错误时应降低评分。
            6. issues 按严重程度排序，最多 12 条，尽量具体到字段；fieldId 必须来自【可修改字段ID清单】，无法对应时填空字符串。不要逐个罗列所有空白字段（本地检查已提示），请聚焦内容质量、逻辑一致性和临床思维。
            7. redFlags 只列真正需要警惕的临床风险，没有则给空数组；differentials 必须结合本病例已有信息，不要只罗列病名；questions 面向医学生下一步应追问或核对的问题，最多 8 条。
            8. patches 固定为空数组 []。
            """;
        var user = BuildContext(template, record, catalog) + "\n\n请审核以上病历，并按要求输出 JSON。";
        return new List<ChatTurn> { new("system", system), new("user", user) };
    }

    public static List<ChatTurn> CompleteMessages(Template template, CaseRecord record, Catalog catalog)
    {
        var p = record.Patient;
        var candidates = new List<string>();
        foreach (var section in template.Sections)
        {
            foreach (var field in section.Fields)
            {
                if (field.Type is "computed" or "number" or "date") continue;
                if (!field.Required || !RecordEngine.IsApplicable(field, p)) continue;
                if (!string.IsNullOrWhiteSpace(RecordEngine.ValueOf(record.Values, field.Id))) continue;
                var opts = field.Options.Count > 0 ? "；可选值：" + string.Join(" / ", field.Options) : "";
                var sug = field.Suggestions.Count > 0 ? "；常用表述：" + string.Join(" / ", field.Suggestions.Take(3)) : "";
                var ph = field.Placeholder.Trim().Length > 0 ? "；示例：" + field.Placeholder : "";
                candidates.Add($"- {field.Id}｜{section.Title}｜{field.Label}{ph}{opts}{sug}");
            }
        }
        const string system =
            """
            你是“易病历”临床病历完善助手，帮助医学生把病历草稿补充完整。请针对【待补全字段】给出可以直接粘贴的完整草稿。
            必须遵守：
            1. 只能依据已有病历内容进行合理推断；严禁编造具体的检查数值、既往疾病、过敏史、用药、家族史、发病时间等事实性信息。
            2. 若某字段无法从已有信息推断，请给出以“【待核实】”开头的规范化草稿或追问式占位（例如“【待核实】有无高血压、糖尿病病史及用药情况”），而不是下断言。
            3. 保留已有信息的原意，使用规范的中文医学术语，符合该字段的书写要求；value 必须是该字段完整的新文本，而不是只写新增部分。
            4. 不符合患者情况的字段（例如男性患者的月经史、与本次就诊无关的专科内容）不要生成补全。
            5. 最多 12 条 patches，优先补全必填项；没有把握的字段降低 confidence。
            6. 只输出一个 JSON 对象，不要 Markdown 代码块，不要输出 JSON 以外的文字。结构如下：
            {"score": 0, "summary": "补全思路说明（2-3 句）", "issues": [], "redFlags": [], "differentials": [], "questions": ["仍需向患者或上级医师核实的问题"], "patches": [{"fieldId": "字段ID", "value": "完整的新文本", "reason": "依据或为何需要核实", "confidence": "high|medium|low"}]}
            """;
        var user = new StringBuilder();
        user.Append(BuildContext(template, record, catalog)).AppendLine().AppendLine();
        user.AppendLine("【待补全字段】");
        if (candidates.Count == 0) user.AppendLine("（无：文本类必填项均已填写。请仅返回 summary 说明无需补全，patches 为空数组。）");
        else foreach (var c in candidates) user.AppendLine(c);
        user.AppendLine(SurveyNote);
        user.Append("请按要求输出 JSON。");
        return new List<ChatTurn> { new("system", system), new("user", user.ToString()) };
    }

    public static List<ChatTurn> PolishMessages(Template template, CaseRecord record, Catalog catalog)
    {
        var p = record.Patient;
        var candidates = new List<string>();
        foreach (var section in template.Sections)
        {
            foreach (var field in section.Fields)
            {
                if (field.Id.StartsWith("_guide.", StringComparison.Ordinal) || field.Type is not ("text" or "textarea")) continue;
                if (!RecordEngine.IsApplicable(field, p)) continue;
                var value = RecordEngine.ValueOf(record.Values, field.Id).Trim();
                if (value.Length > 0) candidates.Add($"- {field.Id}｜{section.Title}｜{field.Label}｜当前字数 {value.Length}");
            }
        }
        const string system =
            """
            你是“易病历”临床病历润色助手，帮助医学生把已填写的病历内容修改得更规范、精炼、条理清晰。
            必须遵守：
            1. 严格保留原文的全部事实信息：不得新增或删除症状、体征、时间、数值、剂量、阴阳性结论和诊断；不得改变原意。
            2. 仅优化医学术语、句式、逻辑顺序、条理和客观性（例如把口语改为规范书面语、按时间顺序重组现病史、使诊断依据分条更清晰）。
            3. 原文存在矛盾、缺漏或可疑之处时，不要臆测修改，把它写进 questions 供核实。
            4. 只对确实需要修改的字段输出 patch；不需要修改的字段不要输出。value 必须是修改后的完整文本。
            5. 最多 12 条 patches。只输出一个 JSON 对象，不要 Markdown 代码块，不要输出 JSON 以外的文字。结构如下：
            {"score": 0, "summary": "润色说明（2-3 句）", "issues": [], "redFlags": [], "differentials": [], "questions": ["需要核实的问题"], "patches": [{"fieldId": "字段ID", "value": "润色后的完整文本", "reason": "修改说明", "confidence": "high|medium|low"}]}
            """;
        var user = new StringBuilder();
        user.Append(BuildContext(template, record, catalog)).AppendLine().AppendLine();
        user.AppendLine("【可润色字段（已填写）】");
        if (candidates.Count == 0) user.AppendLine("（无：暂无可润色的文本内容。）");
        else foreach (var c in candidates) user.AppendLine(c);
        user.Append("请按要求输出 JSON。");
        return new List<ChatTurn> { new("system", system), new("user", user.ToString()) };
    }

    public static List<ChatTurn> OcrMessages(Template template, CaseRecord record, Catalog catalog, string ocrText)
    {
        const string system =
            """
            你是“易病历”病历整理助手。用户通过拍照识别（OCR）得到了一段纸质病历、问诊记录或查体笔记的文字，其中可能存在错别字、识别错误、顺序混乱、口语化表达和缺漏信息。
            请把这段文字准确整理并映射到当前病历模板的对应字段，同时在不编造事实的前提下帮助完善病历。
            必须遵守：
            1. 只使用【OCR 识别文字】中明确出现的事实，以及【已填写病历内容】中的已有信息；严禁编造 OCR 中没有的检查数值、既往史、过敏史、用药、家族史、时间等事实。
            2. 对 OCR 明显识别错误的医学术语可结合上下文纠正，并在 reason 中注明“已按上下文纠正 OCR 错字”。
            3. OCR 未提供、但该字段为必填或重要缺项时，可用“【待核实】”开头的规范化追问或占位草稿补全，不得下断言。
            4. 如果 OCR 文字同时涉及多个字段（例如主诉、现病史、既往史、查体、诊断），请分别输出对应的 patch；每个 value 是该字段完整的新文本。
            5. 不符合患者情况的字段（如男性患者的月经史、无关专科内容）不要生成。
            6. 最多 16 条 patches；OCR 中无法归属或含糊的内容写进 questions 供人工核对。
            7. 只输出一个 JSON 对象，不要 Markdown 代码块，不要输出 JSON 以外的文字。结构如下：
            {"score": 0, "summary": "整理思路说明（2-3 句）", "issues": [], "redFlags": [], "differentials": [], "questions": ["需要人工核对的问题"], "patches": [{"fieldId": "字段ID", "value": "完整的新文本", "reason": "来自 OCR 的哪段内容或补全依据", "confidence": "high|medium|low"}]}
            """;
        var user = new StringBuilder();
        user.Append(BuildContext(template, record, catalog)).AppendLine().AppendLine();
        user.AppendLine("【OCR 识别文字（经用户初步校对）】");
        user.AppendLine(ocrText.Trim());
        user.AppendLine();
        user.Append("请按要求输出 JSON。");
        return new List<ChatTurn> { new("system", system), new("user", user.ToString()) };
    }

    public static List<ChatTurn> ChatMessages(Template template, CaseRecord record, Catalog catalog, IReadOnlyList<ChatTurn> history)
    {
        var system =
            "你是“易病历”AI 临床带教助手，正在协助医学生分析当前这份病历。\n" +
            "要求：\n" +
            "1. 仅基于提供的病历内容和通用医学知识回答，不编造患者信息；信息不足时明确说明需要补充什么。\n" +
            "2. 回答简洁、分点、可操作，使用规范中文医学术语，像带教老师一样解释“为什么”。\n" +
            "3. 不替代上级医师决策；涉及危急情况时，先提示立即按临床规范处置。\n" +
            "4. 如果用户要求修改病历，请说明可以在「审核/补全/润色」中一键生成修改建议；不要声称你已经修改了病历。\n\n" +
            "【当前病历上下文】\n" + BuildContext(template, record, catalog);
        var turns = new List<ChatTurn> { new("system", system) };
        var recent = history.TakeLast(12).SkipWhile(t => t.Role != "user").ToList();
        turns.AddRange(recent);
        return turns;
    }

    /// <summary>智能问诊：one single non-repeated HPI question per turn, plus an updated editable HPI draft.</summary>
    public static List<ChatTurn> ConsultMessages(Template template, CaseRecord record, Catalog catalog, IReadOnlyList<ConsultEntry> log, string draft = "", string retryHint = "")
    {
        const string system =
            "你是“易病历”临床问诊带教助手，正在协助医学生围绕主诉，对患者进行系统、逐步的现病史问诊，并实时维护一份可编辑的现病史草稿。\n" +
            "必须严格遵守：\n" +
            "1. 一次只问一个问题（一问一答）：每轮的 question 只能包含一个疑问句，最多出现一个问号“？”；禁止“是否……以及……”“有没有……同时……”或一次抛出两个及以上症状/维度；只能追问当前最关键的一个缺失要素。options 只是这同一个问题的回答候选，不是新的问题。\n" +
            "2. 问诊范围严格限定于现病史：仅包括起病时间与诱因、主要症状的部位/性质/程度/持续时间/频率/加重或缓解因素/演变、伴随症状（每轮只问一个症状或一组密切相关症状）、本次发病后的诊治经过（就诊/自行用药及效果）、发病以来一般情况。严禁询问既往史（既往疾病、手术外伤、输血、传染病、过敏、预防接种、长期用药）、个人史、婚育史/月经史、家族史、体格检查、辅助检查、诊断、鉴别诊断或诊疗计划；这些内容不属于现病史，即使未填写也不要追问。若回答中夹带上述非现病史信息，只可在 summary 提醒记入相应章节，绝不得写入现病史草稿。\n" +
            "3. 避免重复询问：先对照【问诊记录】、【已问过的问题】和【现病史草稿】，已问过或已明确覆盖的要素不得再次提问（包括同义改写）；每个要素只问一次。回答为“无/否认”时记录该阴性结果并转入下一个未覆盖要素。优先选择对诊断与鉴别诊断最关键、尚未覆盖的现病史要素；通常 5–8 个有效问题即可覆盖主要要素。当【问诊记录】已有 5 个及以上问题，或你发现下一个候选问题与已问过的问题属于同一要素/同义改写时，不得继续提问，必须直接输出 finished=true（options=[]），把仍需核实的内容写入 summary，并在 draft 中输出完整定稿草稿。\n" +
            "4. 选项 label 要简短（2–10 个字），分两类：① 可直接作为回答、无需再输入（如“受凉后”“情绪激动后”“无明显诱因”“是”“否”“无”“否认”等），inputType 设为 \"choice\"，hint 可简短说明，placeholder 留空，点击后直接提交该选项并进入下一问；② 需要医学生补充描述（如“疼痛性质”“放射部位”“本次诊治经过”“其他”等），inputType 设为 \"text\"，必须给 hint 与 placeholder；需要填写数值（持续时间、次数、剂量、体温等）时 inputType 为 \"number\" 或 \"decimal\" 并在 unit 给出单位（如“天”“℃”“分”）。每个问题尽量同时包含 choice 选项与需要补充的 text/number 选项；\"其他\" 必须给 hint。\n" +
            "5. 每轮都必须更新并输出 draft（现病史草稿），即使尚未 finished：\n" +
            "   - 在【当前现病史草稿】基础上增量更新；若医学生已手动修改草稿，必须尽量保留其措辞并只补充/修正新获得的事实，不要整段推翻重写；\n" +
            "   - draft 只写现病史范围内的已确认事实，以“患者……”开头，按起病时间与诱因→主要症状特点→伴随症状→本次诊治经过→发病以来一般情况组织；不得写入既往史、个人史、婚育史/月经史、家族史、体格检查、辅助检查、诊断、长期用药等非现病史内容；严禁编造或把问句当作事实；\n" +
            "   - 尚未问及的重要阳性/阴性信息可暂不写入，或用“【待核实】……”简短标注；finished=true 时给出完整定稿（仍未核实者保留【待核实】标注）。\n" +
            "6. 当现病史核心要素已基本覆盖或已问 5–8 个有效问题后：finished 设为 true，options 为空数组，question 为简短结束语，summary 总结已覆盖内容、仍需核实之处及建议在其他章节补充的内容（不要写进现病史草稿）。\n" +
            "7. 绝不编造患者回答；不替代上级医师决策；涉及危急征象时在 question 或 summary 中提醒立即按临床规范处置。\n" +
            "8. 只输出一个 JSON 对象，不要 Markdown 代码块，不要输出 JSON 以外的文字。结构如下：\n" +
            "{\"stage\": \"起病与诱因\", \"question\": \"这一个问题的完整表述（只含一个问号）\", \"options\": [{\"label\": \"受凉后\", \"hint\": \"受凉后起病\", \"placeholder\": \"\", \"inputType\": \"choice\", \"unit\": \"\"}, {\"label\": \"持续时间\", \"hint\": \"填写症状已持续多久\", \"placeholder\": \"3\", \"inputType\": \"number\", \"unit\": \"天\"}, {\"label\": \"疼痛性质\", \"hint\": \"描述疼痛的性质\", \"placeholder\": \"压榨样、刺痛、胀痛等\", \"inputType\": \"text\", \"unit\": \"\"}], \"finished\": false, \"summary\": \"阶段小结（可选）\", \"draft\": \"基于当前草稿更新后的现病史草稿（每轮都要输出，仅限现病史）\"}";
        var logText = log.Count == 0
            ? "（尚无问诊记录）"
            : string.Join("\n", log.Select((e, i) => $"{i + 1}. 问题：{e.Question.Replace("\n", " ")}\n   回答：{e.Answer.Replace("\n", " ")}"));
        var askedText = log.Count == 0
            ? "（尚未提问）"
            : string.Join("\n", log.Select((e, i) => $"{i + 1}. {e.Question.Replace("\n", " ")}"));
        var chief = RecordEngine.ValueOf(record.Values, "chief.complaint").Trim();
        var user = new StringBuilder();
        user.Append(BuildContext(template, record, catalog));
        user.AppendLine();
        user.AppendLine();
        user.AppendLine($"【主诉】{(chief.Length > 0 ? chief : "（未填写）")}");
        user.AppendLine("【当前现病史草稿（医学生可手动修改；请在此基础上更新并尽量保留其措辞）】");
        user.AppendLine(string.IsNullOrWhiteSpace(draft) ? "（尚无草稿）" : draft.Trim());
        user.AppendLine("【问诊记录】");
        user.AppendLine(logText);
        user.AppendLine("【已问过的问题（禁止重复或同义改写再次询问）】");
        user.AppendLine(askedText);
        user.AppendLine("【注意】既往史、个人史、婚育史/月经史、家族史、体格检查、辅助检查、诊断与诊疗计划不属于现病史问诊范围，即使未填写也不要询问，也不要写入现病史草稿。");
        if (!string.IsNullOrWhiteSpace(retryHint)) user.AppendLine($"【额外要求】{retryHint}");
        user.AppendLine();
        user.Append("请按要求只提出一个尚未问过的现病史单一问题，并同时输出更新后的现病史草稿；若已较全面则输出 finished=true 与定稿草稿。只输出 JSON。");
        return new List<ChatTurn> { new("system", system), new("user", user.ToString()) };
    }
}

/// <summary>Persists the guided consultation Q&amp;A inside record.Values["_consult.log"] (never exported or treated as a field).</summary>
public static class ConsultLog
{
    public const string Key = "_consult.log";
    public const string DraftKey = "_consult.draft";

    public static List<ConsultEntry> Parse(string? raw)
    {
        if (string.IsNullOrWhiteSpace(raw)) return new List<ConsultEntry>();
        try { return AppJson.Deserialize<List<ConsultEntry>>(raw) ?? new List<ConsultEntry>(); }
        catch { return new List<ConsultEntry>(); }
    }

    public static string Encode(IReadOnlyList<ConsultEntry> entries) => AppJson.Serialize(entries);
}

/// <summary>Pure heuristics for keeping AI consultation to one non-repeated HPI question at a time.</summary>
public static class ConsultRules
{
    public const int MaxQuestions = 8;
    public const int MinForceFinishAfter = 4;

    private static readonly string[] Interrogatives =
    {
        "为什么", "为何", "多久", "多长时间", "几天", "多少", "什么", "怎样", "怎么", "如何",
        "哪些", "哪个", "哪里", "哪儿", "是否", "有没有", "有无", "能否", "可否", "吗",
    };
    private static readonly string[] Filler = { "请问", "患者", "目前", "具体", "一下", "情况", "现在", "那么", "呢", "吗", "的" };

    public sealed class FallbackQuestion
    {
        public string Stage { get; init; } = "";
        public string Question { get; init; } = "";
        public List<ConsultOption> Options { get; init; } = new();
    }

    public static string QuestionSignature(string question)
    {
        var s = new string((question ?? "").ToLowerInvariant().Where(char.IsLetterOrDigit).ToArray());
        foreach (var f in Filler) s = s.Replace(f, "");
        return s;
    }

    private static bool HasAny(string q, params string[] words) => words.Any(q.Contains);

    /// <summary>Classifies a question into one HPI dimension so paraphrased repeats are still detected.</summary>
    public static string QuestionTopic(string question)
    {
        var q = (question ?? "").Trim();
        if (q.Length == 0) return "";
        if (HasAny(q, "加重", "缓解")) return "modify";
        if (HasAny(q, "诱因", "起病", "出现", "发作", "诱发", "起病情况")) return "onset";
        if (HasAny(q, "部位", "哪里", "哪儿", "位置")) return "site";
        if (HasAny(q, "性质", "特点", "什么样", "怎样的")) return "nature";
        if (HasAny(q, "程度", "严重", "评分", "剧烈", "多痛")) return "severity";
        if (HasAny(q, "持续", "多久", "多长时间", "几天", "多少天", "几小时", "几分钟", "时长")) return "duration";
        if (HasAny(q, "频率", "次数", "多久一次", "反复", "经常")) return "frequency";
        if (HasAny(q, "放射", "牵涉", "肩背", "后背")) return "radiation";
        if (HasAny(q, "就诊", "医院", "诊治", "治疗", "用药", "服药", "效果")) return "treatment";
        if (HasAny(q, "精神", "食欲", "饮食", "睡眠", "大小便", "体重", "一般情况")) return "general";
        if (HasAny(q, "伴随", "伴有", "同时", "合并")) return "associated";
        return "";
    }

    public static bool IsCompoundQuestion(string question)
    {
        var q = (question ?? "").Trim();
        if (q.Length == 0) return false;
        var marks = q.Count(c => c == '？' || c == '?');
        if (marks > 1) return true;
        var hits = 0;
        var index = 0;
        while (index < q.Length)
        {
            var matched = false;
            foreach (var word in Interrogatives)
            {
                if (string.CompareOrdinal(q, index, word, 0, word.Length) == 0)
                {
                    hits++;
                    index += word.Length;
                    matched = true;
                    break;
                }
            }
            if (!matched) index++;
        }
        return hits >= 2;
    }

    private static HashSet<string> Bigrams(string s)
    {
        var set = new HashSet<string>();
        if (s.Length == 0) return set;
        if (s.Length == 1)
        {
            set.Add(s);
            return set;
        }
        for (var i = 0; i < s.Length - 1; i++) set.Add(s.Substring(i, 2));
        return set;
    }

    private static bool SimilarByBigrams(string a, string b)
    {
        if (a.Length < 4 || b.Length < 4) return false;
        var ga = Bigrams(a);
        var gb = Bigrams(b);
        if (ga.Count == 0 || gb.Count == 0) return false;
        var inter = ga.Count(gb.Contains);
        var union = ga.Count + gb.Count - inter;
        return union > 0 && inter * 10 >= union * 6;
    }

    public static bool IsDuplicateQuestion(string question, IReadOnlyList<string> asked)
    {
        var sig = QuestionSignature(question);
        if (sig.Length < 4) return false;
        var topic = QuestionTopic(question);
        foreach (var old in asked)
        {
            var other = QuestionSignature(old);
            if (other.Length < 4 && string.IsNullOrWhiteSpace(old)) continue;
            if (sig == other) return true;
            var otherTopic = QuestionTopic(old);
            if (topic.Length > 0 && topic == otherTopic) return true;
            if (other.Length >= 4)
            {
                var shorter = sig.Length <= other.Length ? sig : other;
                var longer = sig.Length <= other.Length ? other : sig;
                if (shorter.Length >= 6 && longer.Contains(shorter, StringComparison.Ordinal) && shorter.Length * 10 >= longer.Length * 6) return true;
                if (SimilarByBigrams(sig, other)) return true;
            }
        }
        return false;
    }

    public static bool NeedsRetry(string question, IReadOnlyList<string> asked) =>
        IsCompoundQuestion(question) || IsDuplicateQuestion(question, asked);

    private static ConsultOption Choice(string label, string hint) => new()
    {
        Label = label, Hint = hint, Placeholder = "", InputType = "choice", Unit = "",
    };

    private static ConsultOption FreeText(string label, string hint, string placeholder) => new()
    {
        Label = label, Hint = hint, Placeholder = placeholder, InputType = "text", Unit = "",
    };

    private static readonly List<FallbackQuestion> FallbackQuestions = new()
    {
        new()
        {
            Stage = "起病与诱因", Question = "本次症状是在什么情况下出现的？",
            Options = new()
            {
                Choice("无明显诱因", "无明确诱因"), Choice("受凉后", "受凉后出现"),
                Choice("劳累后", "体力活动或劳累后出现"), Choice("情绪激动后", "情绪波动后出现"),
                FreeText("其他情况", "描述起病情况", "如：饱餐后、静息时"),
            },
        },
        new()
        {
            Stage = "主要症状部位", Question = "症状主要位于什么部位？",
            Options = new() { FreeText("描述部位", "填写具体部位", "如：胸骨后、心前区、上腹部") },
        },
        new()
        {
            Stage = "主要症状性质", Question = "症状的性质是怎样的？",
            Options = new() { FreeText("描述性质", "填写性质特点", "如：压榨样、闷痛、刺痛、胀痛") },
        },
        new()
        {
            Stage = "主要症状程度", Question = "症状的严重程度如何？",
            Options = new()
            {
                Choice("轻度", "可忍受，不影响日常活动"), Choice("中度", "影响日常活动"), Choice("重度", "难以忍受"),
                FreeText("具体描述", "补充程度描述", "如：NRS 7 分"),
            },
        },
        new()
        {
            Stage = "主要症状持续时间", Question = "症状每次或目前已持续多长时间？",
            Options = new()
            {
                Choice("少于30分钟", "持续时间较短"), Choice("30分钟至1小时", "持续约半小时至1小时"),
                Choice("1至3小时", "持续数小时"), Choice("超过3小时", "持续时间较长"),
                FreeText("具体时长", "填写具体时间", "如：2小时，或 3天"),
            },
        },
        new()
        {
            Stage = "加重与缓解因素", Question = "哪些因素会加重或缓解症状？",
            Options = new() { FreeText("加重/缓解因素", "填写诱因与缓解方式", "如：活动后加重，休息或含服硝酸甘油后缓解") },
        },
        new()
        {
            Stage = "伴随症状", Question = "除主要症状外，是否伴有其他不适？",
            Options = new()
            {
                Choice("无明显伴随症状", "无其他伴随不适"), Choice("伴发热", "伴有发热"),
                Choice("伴恶心呕吐", "伴恶心、呕吐"), Choice("伴大汗", "伴大汗"),
                FreeText("其他伴随症状", "补充其他伴随症状", "如：胸闷、气促、头晕"),
            },
        },
        new()
        {
            Stage = "本次诊治经过", Question = "本次发病后是否就诊或自行用药？效果如何？",
            Options = new()
            {
                Choice("未就诊未用药", "未就诊、未自行用药"),
                FreeText("已就诊/用药", "填写就诊、检查及用药情况", "如：曾含服硝酸甘油1片，未就诊"),
            },
        },
        new()
        {
            Stage = "发病以来一般情况", Question = "发病以来精神、食欲、睡眠、大小便及体重有无变化？",
            Options = new()
            {
                Choice("一般情况尚可", "精神、食欲、睡眠、大小便均正常，体重无明显变化"),
                FreeText("一般情况欠佳", "具体描述变化", "如：精神差，食欲下降，睡眠差"),
            },
        },
    };

    /// <summary>Deterministic next question used when the model keeps repeating; returns null if all fallback topics are covered.</summary>
    public static FallbackQuestion? NextFallbackQuestion(IReadOnlyList<string> asked)
    {
        var askedTopics = asked.Select(QuestionTopic).Where(t => t.Length > 0).ToHashSet();
        return FallbackQuestions.FirstOrDefault(item =>
        {
            var topic = QuestionTopic(item.Question);
            return !askedTopics.Contains(topic) && !IsDuplicateQuestion(item.Question, asked);
        });
    }

    public static string AutoFinishedSummary(int answered) =>
        $"已记录 {answered} 个现病史问题；为避免重复提问，本次问诊自动结束。请核对现病史草稿，仍需核实的内容可在草稿中直接补充后写入病历。";
}

public static class AiParser
{
    private static string Str(JsonNode? node)
    {
        if (node is JsonValue value)
        {
            if (value.TryGetValue<string>(out var s)) return s.Trim();
            return value.ToJsonString().Trim();
        }
        return "";
    }

    private static IEnumerable<JsonNode> Arr(JsonObject root, string key) =>
        root[key] is JsonArray arr ? arr.Where(n => n is not null).Select(n => n!) : Enumerable.Empty<JsonNode>();

    private static JsonObject? ExtractObject(string content)
    {
        var text = (content ?? "").Trim();
        if (text.StartsWith("```", StringComparison.Ordinal))
        {
            text = System.Text.RegularExpressions.Regex.Replace(text, @"^```[a-zA-Z]*\s*", "");
            text = System.Text.RegularExpressions.Regex.Replace(text, @"\s*```$", "");
        }
        var start = text.IndexOf('{');
        var end = text.LastIndexOf('}');
        if (start < 0 || end <= start) return null;
        try { return JsonNode.Parse(text[start..(end + 1)]) as JsonObject; }
        catch { return null; }
    }

    private static string NormalizeInputType(string raw)
    {
        var s = (raw ?? "").Trim().ToLowerInvariant();
        if (s is "choice" or "quick" or "direct" or "select" or "boolean" or "yesno" || s.Contains("直接") || s.Contains("选择")) return "choice";
        if (s is "number" or "int" or "integer" || s.Contains("整数")) return "number";
        if (s is "decimal" or "float" or "double" || s.Contains("小数")) return "decimal";
        if (s is "textarea" or "multiline") return "textarea";
        return "text";
    }

    /// <summary>Parses the next consultation step; falls back to a plain-text step when the model ignored JSON.</summary>
    public static ConsultStep ParseConsult(string content)
    {
        var root = ExtractObject(content);
        if (root is null)
        {
            var plain = (content ?? "").Trim();
            if (plain.Length > 4000) plain = plain[..4000];
            return new ConsultStep
            {
                Stage = "AI 回复",
                Question = plain.Length > 0 ? plain : "AI 未返回有效内容，请重试。",
                Finished = false,
                PlainText = plain,
            };
        }
        var finishedRaw = Str(root["finished"]).ToLowerInvariant();
        var finished = finishedRaw == "true";
        var options = new List<ConsultOption>();
        if (!finished)
        {
            foreach (var el in Arr(root, "options"))
            {
                string label, hint, placeholder, inputType, unit;
                if (el is JsonObject obj)
                {
                    label = Str(obj["label"]);
                    if (label.Length == 0) label = Str(obj["text"]);
                    if (label.Length == 0) label = Str(obj["title"]);
                    hint = Str(obj["hint"]);
                    if (hint.Length == 0) hint = Str(obj["description"]);
                    placeholder = Str(obj["placeholder"]);
                    if (placeholder.Length == 0) placeholder = Str(obj["example"]);
                    var rawType = Str(obj["inputType"]);
                    if (rawType.Length == 0) rawType = Str(obj["input"]);
                    inputType = NormalizeInputType(rawType);
                    unit = Str(obj["unit"]);
                }
                else
                {
                    label = ElementText(el);
                    hint = "";
                    placeholder = "";
                    inputType = "text";
                    unit = "";
                }
                if (label.Length == 0 || options.Any(o => o.Label == label)) continue;
                // A plain "text" option with neither a hint nor a placeholder is a self-contained answer
                // (older prompts / models that omitted inputType=choice): let a single tap advance.
                var resolvedType = inputType == "text" && hint.Trim().Length == 0 && placeholder.Trim().Length == 0 ? "choice" : inputType;
                options.Add(new ConsultOption
                {
                    Label = label.Length > 24 ? label[..24] : label,
                    Hint = hint.Length > 120 ? hint[..120] : hint,
                    Placeholder = placeholder.Length > 120 ? placeholder[..120] : placeholder,
                    InputType = resolvedType,
                    Unit = unit.Length > 16 ? unit[..16] : unit,
                });
                if (options.Count >= 8) break;
            }
        }
        var stage = Str(root["stage"]);
        if (stage.Length == 0) stage = finished ? "问诊小结" : "问诊方向";
        var question = Str(root["question"]);
        if (question.Length == 0) question = finished ? "现病史问诊已较为全面。" : "下一步想了解哪个方向？";
        return new ConsultStep
        {
            Stage = stage,
            Question = question,
            Options = options,
            Finished = finished,
            Summary = Str(root["summary"]),
            Draft = Str(root["draft"]),
        };
    }

    private static string ElementText(JsonNode? el)
    {
        if (el is JsonValue) return Str(el);
        if (el is JsonObject obj)
        {
            var name = Str(obj["name"]);
            if (name.Length == 0) name = Str(obj["disease"]);
            if (name.Length == 0) name = Str(obj["title"]);
            var support = Str(obj["support"]);
            if (support.Length == 0) support = Str(obj["supports"]);
            var against = Str(obj["against"]);
            if (against.Length == 0) against = Str(obj["againstSupport"]);
            var desc = Str(obj["description"]);
            if (desc.Length == 0) desc = Str(obj["detail"]);
            if (name.Length > 0 && (support.Length > 0 || against.Length > 0))
            {
                var parts = new List<string> { name };
                if (support.Length > 0) parts.Add("支持：" + support);
                if (against.Length > 0) parts.Add("不支持/待排：" + against);
                return string.Join("；", parts);
            }
            if (name.Length > 0 && desc.Length > 0) return $"{name}：{desc}";
            if (name.Length > 0) return name;
            return desc;
        }
        return "";
    }

    private static string NormalizeSeverity(string raw)
    {
        var s = (raw ?? "").ToLowerInvariant();
        if (s.Contains("crit") || s.Contains("error") || s.Contains("high") || s.Contains("严重") || s.Contains("危急")) return "critical";
        if (s.Contains("info") || s.Contains("low") || s.Contains("提示")) return "info";
        return "warning";
    }

    private static string NormalizeConfidence(string raw)
    {
        var s = (raw ?? "").ToLowerInvariant();
        if (s.Contains("high") || s.Contains("高")) return "high";
        if (s.Contains("low") || s.Contains("低")) return "low";
        return "medium";
    }

    public static AiReport Parse(string content, string mode, Template template)
    {
        var root = ExtractObject(content);
        if (root is null)
        {
            var text = (content ?? "").Trim();
            return new AiReport
            {
                Source = "ai", Mode = mode, Score = 0,
                Summary = text.Length == 0 ? "AI 未返回有效内容，请重试。" : text[..Math.Min(4000, text.Length)],
            };
        }
        var score = int.TryParse(Str(root["score"]), System.Globalization.NumberStyles.Float, System.Globalization.CultureInfo.InvariantCulture, out var sc)
            ? sc
            : double.TryParse(Str(root["score"]), System.Globalization.NumberStyles.Float, System.Globalization.CultureInfo.InvariantCulture, out var sd) ? (int)sd : 0;
        score = Math.Clamp(score, 0, 100);
        var summary = Str(root["summary"]);
        if (summary.Length == 0) summary = mode == AiPrompts.ModeReview ? "AI 审核完成。" : "AI 处理完成。";
        var fields = RecordEngine.FieldMap(template);

        var issues = new List<ReviewIssue>();
        foreach (var el in Arr(root, "issues"))
        {
            if (el is not JsonObject obj) continue;
            var message = Str(obj["message"]);
            var title = Str(obj["title"]);
            if (title.Length == 0) title = "AI 提示";
            if (message.Length == 0 && title == "AI 提示") continue;
            var fieldId = Str(obj["fieldId"]);
            if (fieldId.Length == 0) fieldId = Str(obj["field"]);
            if (!fields.TryGetValue(fieldId, out var field) || field.Type == "computed") fieldId = "";
            var sectionId = fieldId.Length > 0 ? RecordEngine.Locate(template, fieldId)?.Section.Id ?? "" : "";
            var suggestion = Str(obj["suggestion"]);
            if (suggestion.Length == 0) suggestion = Str(obj["advice"]);
            issues.Add(new ReviewIssue
            {
                Severity = NormalizeSeverity(Str(obj["severity"])),
                FieldId = fieldId,
                SectionId = sectionId,
                Title = title,
                Message = message,
                Suggestion = suggestion,
            });
            if (issues.Count >= 16) break;
        }
        var redFlags = Arr(root, "redFlags").Select(ElementText).Where(s => s.Length > 0).Take(10).ToList();
        var differentials = Arr(root, "differentials").Select(ElementText).Where(s => s.Length > 0).Take(10).ToList();
        var questions = Arr(root, "questions").Select(ElementText).Where(s => s.Length > 0).Take(10).ToList();

        var patches = new List<AiPatch>();
        if (mode != AiPrompts.ModeReview)
        {
            foreach (var el in Arr(root, "patches"))
            {
                if (el is not JsonObject obj) continue;
                var fieldId = Str(obj["fieldId"]);
                if (fieldId.Length == 0) fieldId = Str(obj["field"]);
                var value = Str(obj["value"]);
                if (value.Length == 0) value = Str(obj["newValue"]);
                var located = RecordEngine.Locate(template, fieldId);
                if (located is null || located.Value.Field.Type == "computed" || value.Length == 0) continue;
                if (patches.Any(p => p.FieldId == fieldId)) continue;
                var reason = Str(obj["reason"]);
                if (reason.Length == 0) reason = Str(obj["explanation"]);
                patches.Add(new AiPatch
                {
                    FieldId = fieldId,
                    SectionTitle = located.Value.Section.Title,
                    Label = located.Value.Field.Label,
                    Value = value,
                    Reason = reason,
                    Confidence = NormalizeConfidence(Str(obj["confidence"])),
                });
                if (patches.Count >= 20) break;
            }
        }
        return new AiReport
        {
            Source = "ai",
            Mode = mode,
            Score = mode == AiPrompts.ModeReview ? score : 0,
            Summary = summary,
            Issues = issues.OrderBy(i => i.Severity switch { "critical" => 0, "warning" => 1, _ => 2 }).ToList(),
            RedFlags = redFlags,
            Differentials = differentials,
            Questions = questions,
            Patches = patches,
        };
    }
}
