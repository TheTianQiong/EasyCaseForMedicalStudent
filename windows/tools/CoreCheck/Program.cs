using System.Text.Json;
using EasyCase.Core;

namespace EasyCase.CoreCheck;

internal static class Program
{
    private static Catalog _catalog = null!;
    private static int _passed;
    private static int _failed;

    private static int Main(string[] args)
    {
        Console.OutputEncoding = System.Text.Encoding.UTF8;
        try
        {
            _catalog = LoadCatalog(args);
        }
        catch (Exception e)
        {
            Console.WriteLine("FATAL: " + e.Message);
            return 2;
        }

        Run("catalogHasTwelveValidTemplates", CatalogValid);
        Run("composeHpiFromGuide", ComposeHpi);
        Run("computedBmiAndSuggestions", BmiAndSuggestions);
        Run("progressIncludesPatientBasicsAndSkipsFemaleOnlyForMale", ProgressGender);
        Run("localReviewReachesFullScoreWhenComplete", FullScoreComplete);
        Run("missingRequiredFieldsAreReported", MissingRequired);
        Run("redFlagsRespectNegationAndRequirements", RedFlagsNegation);
        Run("vitalAlertsAndAbnormalWarnings", Vitals);
        Run("exportFormatAndRoundTrip", ExportRoundTrip);
        Run("aiPromptOmitsIdentityAndParsesJson", PromptPrivacyAndParser);
        Run("dpapiRoundTrip", DpapiRoundTrip);
        Run("importErrors", ImportErrors);
        Run("standardRecordPdfAndPng", StandardRecordPdfAndPng);

        Console.WriteLine();
        Console.WriteLine($"RESULT: {_passed} passed, {_failed} failed");
        return _failed == 0 ? 0 : 1;
    }

    private static void Run(string name, Action test)
    {
        try
        {
            test();
            _passed++;
            Console.WriteLine("PASS  " + name);
        }
        catch (Exception e)
        {
            _failed++;
            Console.WriteLine("FAIL  " + name + "  " + e.Message);
        }
    }

    private static void Assert(bool condition, string message = "assertion failed")
    {
        if (!condition) throw new Exception(message);
    }

    private static void Eq<T>(T expected, T actual, string? message = null)
    {
        if (!EqualityComparer<T>.Default.Equals(expected, actual))
            throw new Exception($"{message ?? "value mismatch"}: expected <{expected}> but was <{actual}>");
    }

    private static Catalog LoadCatalog(string[] args)
    {
        var candidates = new List<string>();
        if (args.Length > 0) candidates.Add(args[0]);
        var dir = new DirectoryInfo(Directory.GetCurrentDirectory());
        while (dir is not null)
        {
            candidates.Add(Path.Combine(dir.FullName, "shared", "catalog", "catalog.json"));
            dir = dir.Parent;
        }
        candidates.Add(Path.Combine(AppContext.BaseDirectory, "catalog.json"));
        var path = candidates.FirstOrDefault(File.Exists) ?? throw new FileNotFoundException("catalog.json not found");
        return AppJson.Deserialize<Catalog>(File.ReadAllText(path)) ?? throw new InvalidDataException("catalog parse failed");
    }

    private static Template T(string id) => _catalog.Templates.First(t => t.Id == id);

    private static CaseRecord BaseRecord(string templateId, string gender = "male") => new()
    {
        Id = "test-id",
        TemplateId = templateId,
        TemplateName = T(templateId).Name,
        Patient = new PatientInfo { Name = "测试患者", Gender = gender, Age = "45", AgeUnit = "year" },
    };

    private static void CatalogValid()
    {
        Eq(12, _catalog.Templates.Count);
        Eq(12, _catalog.Templates.Select(t => t.Id).Distinct().Count());
        Eq("female", T("gynecology").DefaultGender);
        Eq("female", T("obstetrics").DefaultGender);
        Assert(_catalog.AiPresets.Count >= 4);
        Eq(5, _catalog.HpiGuide.Count);
        foreach (var tpl in _catalog.Templates)
        {
            var ids = RecordEngine.AllFields(tpl).Select(f => f.Id).ToList();
            Eq(ids.Count, ids.Distinct().Count(), $"duplicate field ids in {tpl.Id}");
            Assert(ids.Contains("hpi.story"), $"{tpl.Id} missing hpi.story");
            Assert(tpl.Checklist.Count >= 10, $"{tpl.Id} checklist too small");
            Assert(tpl.Differentials.Count >= 4, $"{tpl.Id} differentials too small");
            Assert(tpl.Sections.Count >= 11, $"{tpl.Id} sections too small");
        }
    }

    private static void ComposeHpi()
    {
        var text = RecordEngine.ComposeHpi(new Dictionary<string, string>
        {
            [RecordEngine.GuideOnset] = "3天前受凉后",
            [RecordEngine.GuideMain] = "出现发热，体温最高39.0℃",
            [RecordEngine.GuideAssociated] = "伴咳嗽、咳痰，无胸痛",
            [RecordEngine.GuideTreatment] = "曾口服布洛芬，体温可暂时下降",
            [RecordEngine.GuideGeneral] = "发病以来精神、食欲可，大小便正常",
        });
        Eq("患者3天前受凉后，出现发热，体温最高39.0℃。伴咳嗽、咳痰，无胸痛。曾口服布洛芬，体温可暂时下降。发病以来精神、食欲可，大小便正常。", text);
        Eq("", RecordEngine.ComposeHpi(new Dictionary<string, string>()));
        Eq("患者2小时前，突发胸痛。", RecordEngine.ComposeHpi(new Dictionary<string, string>
        {
            [RecordEngine.GuideOnset] = "患者2小时前",
            [RecordEngine.GuideMain] = "突发胸痛。",
        }));
    }

    private static void BmiAndSuggestions()
    {
        var cardio = T("cardiology");
        var fields = RecordEngine.FieldMap(cardio);
        var values = new Dictionary<string, string> { ["vitals.height"] = "170", ["vitals.weight"] = "65" };
        Eq("22.5", RecordEngine.ComputedValue(fields["vitals.bmi"], values));
        Eq("22.5 kg/m²", RecordEngine.ComputedDisplay(fields["vitals.bmi"], values));
        Eq("—", RecordEngine.ComputedDisplay(fields["vitals.bmi"], new Dictionary<string, string> { ["vitals.height"] = "170" }));
        Eq("—", RecordEngine.ComputedDisplay(fields["vitals.bmi"], new Dictionary<string, string> { ["vitals.height"] = "999", ["vitals.weight"] = "65" }));

        var lung = fields["pe.lungs"];
        var normal = lung.Normal!;
        Eq("双肺呼吸音粗", RecordEngine.ApplySuggestion(lung, normal, "双肺呼吸音粗"));
        Eq("双肺呼吸音粗；可闻及湿性啰音", RecordEngine.ApplySuggestion(lung, "双肺呼吸音粗", "可闻及湿性啰音"));
        Eq("双肺呼吸音清。双肺呼吸音粗", RecordEngine.ApplySuggestion(lung, "双肺呼吸音清。", "双肺呼吸音粗"));
        Eq("胸痛2小时", RecordEngine.ApplySuggestion(fields["chief.complaint"], "胸痛", "胸痛2小时"));
        Eq("a", RecordEngine.ToggleMulti("a；b", "b", new List<string> { "a", "b", "c" }));
        Eq("a；b；c", RecordEngine.ToggleMulti("a；b", "c", new List<string> { "a", "b", "c" }));
    }

    private static void ProgressGender()
    {
        var cardio = T("cardiology");
        var p0 = RecordEngine.Progress(new CaseRecord(), cardio);
        Eq(3 + RecordEngine.AllFields(cardio).Count(f => f.Required && f.AppliesTo != "female"), p0.RequiredTotal);
        Eq(0, p0.RequiredDone);
        Eq(0, p0.Percent);

        var male = BaseRecord("cardiology", "male");
        var female = BaseRecord("cardiology", "female");
        var pMale = RecordEngine.Progress(male, cardio);
        var pFemale = RecordEngine.Progress(female, cardio);
        Eq(pMale.RequiredTotal + 1, pFemale.RequiredTotal);
        Eq(3, pMale.RequiredDone);
        Assert(RecordEngine.LocalReport(male, cardio, _catalog).Issues.All(i => i.FieldId != "repro.menstrual"));
        Assert(RecordEngine.LocalReport(female, cardio, _catalog).Issues.Any(i => i.FieldId == "repro.menstrual"));
    }

    private static CaseRecord CompleteRecord(Template cardio)
    {
        var record = BaseRecord("cardiology", "female");
        record.Values["chief.complaint"] = "胸痛2小时";
        record.Values["hpi.story"] = "患者2小时前情绪激动时突发胸骨后压榨样疼痛，持续不缓解，伴大汗、恶心，无呕吐、晕厥，曾自服硝酸甘油1片无效，发病以来精神差，未进食，大小便正常，体重无明显变化。";
        record.Values["aux.results"] = "暂缺";
        foreach (var item in cardio.Checklist) record.Checklist[item.Id] = true;
        foreach (var field in RecordEngine.AllFields(cardio))
        {
            if (field.Type == "computed" || record.Values.ContainsKey(field.Id) || !field.Required) continue;
            record.Values[field.Id] = field.Normal is not null ? field.Normal
                : field.Type == "multi" ? field.Options[^1]
                : field.Type == "select" ? field.Options[0]
                : field.Type == "number" ? "10"
                : field.Type == "date" ? "2026-12-27"
                : field.Id.StartsWith("diag.") || field.Id.StartsWith("plan.") ? "已填写足够长度的诊疗计划与依据内容用于测试。"
                : "已填写";
        }
        return record;
    }

    private static void FullScoreComplete()
    {
        var cardio = T("cardiology");
        var full = CompleteRecord(cardio);
        var progress = RecordEngine.Progress(full, cardio);
        Eq(progress.RequiredTotal, progress.RequiredDone);
        Eq(100, progress.Percent);
        var report = RecordEngine.LocalReport(full, cardio, _catalog);
        Eq(100, report.Score);
        Assert(report.Issues.All(i => !i.Title.StartsWith("未填写")), "no missing warnings expected");
        Assert(report.Issues.Any(i => i.Title.Contains("异常")), "vitals '10' should trigger out-of-range warnings");
    }

    private static void MissingRequired()
    {
        var report = RecordEngine.LocalReport(new CaseRecord(), T("cardiology"), _catalog);
        Assert(report.Issues.Any(i => i.FieldId == "patient.name" && i.Title == "未填写：患者姓名"));
        Assert(report.Issues.Any(i => i.FieldId == "patient.gender"));
        Assert(report.Issues.Any(i => i.FieldId == "chief.complaint"));
        Assert(report.Issues.Any(i => i.FieldId == "hpi.story"));
        Assert(report.Issues.Any(i => i.FieldId == "aux.results"));
        Eq(0, report.Score);
        Assert(report.Differentials.Count >= 4);
    }

    private static void RedFlagsNegation()
    {
        var cardio = T("cardiology");
        var positive = BaseRecord("cardiology");
        positive.Values["chief.complaint"] = "胸痛2小时";
        positive.Values["hpi.story"] = "伴大汗，持续2小时不缓解";
        var flags = RecordEngine.MatchRedFlags(positive, cardio);
        Assert(flags.Any(f => f.Contains("急性冠脉综合征")), "ACS flag expected");
        Assert(flags.Any(f => f.Contains("持续时间较长")), "long pain flag expected");

        var negative = BaseRecord("cardiology");
        negative.Values["chief.complaint"] = "胸痛2小时";
        negative.Values["hpi.story"] = "无大汗，无恶心呕吐，无呼吸困难，无晕厥";
        Eq(0, RecordEngine.MatchRedFlags(negative, cardio).Count);

        var resp = T("respiratory");
        var reqMissing = BaseRecord("respiratory");
        reqMissing.Values["hpi.story"] = "胸痛2小时，无呼吸困难，无咯血";
        Assert(RecordEngine.MatchRedFlags(reqMissing, resp).All(f => !f.Contains("肺栓塞")));
        var reqHit = BaseRecord("respiratory");
        reqHit.Values["hpi.story"] = "胸痛伴呼吸困难2小时，咯血1次";
        Assert(RecordEngine.MatchRedFlags(reqHit, resp).Any(f => f.Contains("肺栓塞")));

        var neuro = T("neurology");
        var stroke = BaseRecord("neurology");
        stroke.Values["hpi.story"] = "突发右侧肢体无力伴言语不清2小时，无抽搐";
        var neuroFlags = RecordEngine.MatchRedFlags(stroke, neuro);
        Assert(neuroFlags.Any(f => f.Contains("脑卒中")));
        Assert(neuroFlags.All(f => !f.Contains("癫痫持续状态")));
    }

    private static void Vitals()
    {
        var cardio = T("cardiology");
        var record = BaseRecord("cardiology");
        record.Values["vitals.spo2"] = "88";
        record.Values["vitals.sbp"] = "200";
        record.Values["vitals.dbp"] = "120";
        record.Values["vitals.pulse"] = "130";
        var report = RecordEngine.LocalReport(record, cardio, _catalog);
        Assert(report.RedFlags.Any(f => f.StartsWith("SpO₂ < 90%")));
        Assert(report.RedFlags.Any(f => f.Contains("血压显著升高")));
        Assert(report.RedFlags.Any(f => f.Contains("脉搏异常")));
        Assert(report.Issues.Any(i => i.FieldId == "vitals.spo2" && i.Severity == "warning" && i.Title.Contains("异常")));
        Assert(report.Issues.Any(i => i.Severity == "critical" && i.Message.StartsWith("SpO₂ < 90%")));
        Assert(report.Score > 0);
    }

    private static void ExportRoundTrip()
    {
        var cardio = T("cardiology");
        var record = BaseRecord("cardiology", "male");
        record.Values["chief.complaint"] = "胸痛2小时";
        record.Values["hpi.story"] = "患者2小时前突发胸痛。";
        record.Values["vitals.temp"] = "36.5";
        record.Values["vitals.pulse"] = "80";
        record.Values["vitals.resp"] = "18";
        record.Values["vitals.sbp"] = "120";
        record.Values["vitals.dbp"] = "80";
        record.Values["vitals.spo2"] = "98";
        record.Values["vitals.height"] = "170";
        record.Values["vitals.weight"] = "65";
        var text = RecordEngine.FormatText(record, cardio, _catalog);
        Assert(text.Contains("入 院 记 录"));
        Assert(text.Contains("主诉：胸痛2小时"));
        Assert(text.Contains("BP 120/80mmHg"));
        Assert(text.Contains("BMI 22.5 kg/m²"));
        Assert(text.Contains("（未填写）"));
        Assert(!text.Contains("月经史"));
        Assert(text.Contains("婚育史"));

        var parsed = RecordEngine.ParseImport(RecordEngine.ExportRecordJson(record));
        Eq(1, parsed.Count);
        Eq(record.Id, parsed[0].Id);
        Eq("胸痛2小时", parsed[0].Values["chief.complaint"]);

        var ob = T("obstetrics");
        var obRecord = BaseRecord("obstetrics", "female");
        obRecord.Id = "ob-id";
        obRecord.TemplateId = ob.Id;
        obRecord.TemplateName = ob.Name;
        obRecord.Values["ob.lmp"] = "2026-03-20";
        var restored = RecordEngine.ParseImport(RecordEngine.ExportBackupJson(new[] { record, obRecord }));
        Eq(2, restored.Count);
        Eq("2026-03-20", restored.First(r => r.Id == "ob-id").Values["ob.lmp"]);
        Eq(1, RecordEngine.ParseImport(AppJson.Serialize(record)).Count);
    }

    private static void PromptPrivacyAndParser()
    {
        var cardio = T("cardiology");
        var record = BaseRecord("cardiology", "female");
        record.Patient = new PatientInfo
        {
            Name = "张三秘密姓名", Gender = "female", Age = "58", AgeUnit = "year",
            Occupation = "教师", BirthPlace = "秘密出生地", Address = "秘密住址路1号",
            Institution = "某附属医院", Ward = "心内一病区", BedNo = "12床", Recorder = "李四记录者",
        };
        record.Values["chief.complaint"] = "胸痛2小时";
        record.Values["hpi.story"] = "突发胸痛伴大汗。";
        var messages = AiPrompts.ReviewMessages(cardio, record, _catalog);
        Eq(2, messages.Count);
        var all = string.Join("\n", messages.Select(m => m.Content));
        foreach (var secret in new[] { "张三秘密姓名", "秘密出生地", "秘密住址路1号", "某附属医院", "心内一病区", "12床", "李四记录者" })
            Assert(!all.Contains(secret), "prompt must not contain identity: " + secret);
        Assert(all.Contains("胸痛2小时"));
        Assert(all.Contains("女"));
        Assert(all.Contains(cardio.AiFocus));

        var complete = AiPrompts.CompleteMessages(cardio, record, _catalog);
        Assert(complete[^1].Content.Contains("待补全字段") && complete[^1].Content.Contains("past.allergy"));
        var polish = AiPrompts.PolishMessages(cardio, record, _catalog);
        Assert(polish[^1].Content.Contains("hpi.story"));
        var chat = AiPrompts.ChatMessages(cardio, record, _catalog, new List<ChatTurn> { new("user", "还缺什么？") });
        Assert(chat[0].Content.Contains("胸痛2小时"));
        Eq("user", chat[^1].Role);

        var reviewJson = """
            ```json
            {"score": 86, "summary": "整体规范。",
             "issues": [
               {"severity": "high", "fieldId": "hpi.story", "title": "现病史欠具体", "message": "缺少起病诱因", "suggestion": "补充诱因"},
               {"severity": "info", "fieldId": "not.a.field", "title": "未知字段", "message": "应被过滤 fieldId"},
               {"severity": "warning", "title": "无字段问题", "message": "整体提示"}
             ],
             "redFlags": ["胸痛伴大汗：警惕 ACS"],
             "differentials": [{"name": "ACS", "support": "胸痛伴大汗", "against": "心电图未做"}],
             "questions": ["胸痛是否向肩背部放射？"],
             "patches": [{"fieldId": "hpi.story", "value": "不应在审核模式生效"}]}
            ```
            """;
        var report = AiParser.Parse(reviewJson, AiPrompts.ModeReview, cardio);
        Eq(86, report.Score);
        Eq("ai", report.Source);
        Eq(3, report.Issues.Count);
        Eq("critical", report.Issues[0].Severity);
        Eq("hpi", report.Issues[0].SectionId);
        Eq("", report.Issues[1].FieldId);
        Eq(0, report.Patches.Count);
        Assert(report.RedFlags.Single().Contains("ACS"));
        Assert(report.Differentials.Single().Contains("ACS") && report.Differentials.Single().Contains("支持"));
        Eq("胸痛是否向肩背部放射？", report.Questions.Single());

        var completeJson = """
            {"score": 0, "summary": "补全了 2 项，1 项无效。", "questions": ["过敏史需核实"],
             "patches": [
               {"fieldId": "past.allergy", "value": "【待核实】有无食物及药物过敏史", "reason": "病历未记录", "confidence": "low"},
               {"fieldId": "hpi.story", "value": "改写后的完整现病史", "reason": "条理更清晰", "confidence": "high"},
               {"fieldId": "vitals.bmi", "value": "22.5", "reason": "计算字段", "confidence": "high"},
               {"fieldId": "unknown.id", "value": "x"},
               {"fieldId": "past.allergy", "value": "重复字段"}
             ]}
            """;
        var completed = AiParser.Parse(completeJson, AiPrompts.ModeComplete, cardio);
        Eq(2, completed.Patches.Count);
        Eq("past.allergy", completed.Patches[0].FieldId);
        Eq("既往史", completed.Patches[0].SectionTitle);
        Eq("食物及药物过敏史", completed.Patches[0].Label);
        Eq("low", completed.Patches[0].Confidence);
        Eq("high", completed.Patches[1].Confidence);
        Eq(0, completed.Score);

        var raw = AiParser.Parse("这里不是 JSON，只是一段审核意见。", AiPrompts.ModeReview, cardio);
        Eq("ai", raw.Source);
        Assert(raw.Summary.Contains("审核意见"));
        Eq(0, raw.Issues.Count);
    }

    private static void DpapiRoundTrip()
    {
        var secret = "sk-test-1234567890-中文";
        var protectedText = SecretProtector.ProtectString(secret);
        Assert(protectedText.Length > 0, "DPAPI protect failed");
        Assert(!protectedText.Contains("sk-test"), "ciphertext must not contain plaintext");
        Eq(secret, SecretProtector.UnprotectString(protectedText));
        Eq("", SecretProtector.UnprotectString("not-base64"));
    }

    private static void ImportErrors()
    {
        foreach (var bad in new[] { "not json", "{\"foo\":1}", "{}", "[]" })
        {
            var threw = false;
            try { RecordEngine.ParseImport(bad); } catch (InvalidDataException) { threw = true; }
            Assert(threw, "expected InvalidDataException for: " + bad);
        }
    }

    private static void StandardRecordPdfAndPng()
    {
        var cardio = T("cardiology");
        var record = CompleteRecord(cardio);
        record.Patient.Name = "张三";
        record.Patient.Occupation = "退休";
        record.Patient.BirthPlace = "江苏南京";
        record.Patient.Address = "江苏省南京市鼓楼区示例路 1 号";
        record.Patient.Institution = "示例医院心内科";
        record.Patient.Ward = "心内一病区";
        record.Patient.BedNo = "12床";
        record.Patient.Recorder = "李四";
        record.Patient.Gender = "female";
        record.Values["vitals.temp"] = "36.5";
        record.Values["vitals.pulse"] = "82";
        record.Values["vitals.resp"] = "18";
        record.Values["vitals.sbp"] = "128";
        record.Values["vitals.dbp"] = "78";
        record.Values["vitals.spo2"] = "98";
        record.Values["vitals.height"] = "165";
        record.Values["vitals.weight"] = "60";
        record.Values["past.allergy"] = "否认食物及药物过敏史";
        record.Values["diag.primary"] = "1. 急性冠脉综合征\n2. 高血压病 2 级（很高危）";
        record.Values["diag.basis"] = "1. 病史：患者 2 小时前情绪激动时突发胸骨后压榨样疼痛，持续不缓解，伴大汗、恶心。\n2. 体征：BP 128/78mmHg，心界不大，心律齐，未闻及病理性杂音。\n3. 辅助检查：心电图示 V1–V4 导联 ST 段抬高，肌钙蛋白待回报。";

        var doc = MedicalDocument.Build(record, cardio, _catalog);
        Eq("张三", doc.PatientName);
        Assert(doc.Blocks.OfType<DocTitle>().Count() == 1, "one title block");
        Assert(doc.Blocks.OfType<DocSection>().Any(s => s.Title == "主诉"), "chief section block");
        Assert(doc.Blocks.OfType<DocSection>().Any(s => s.Title == "心脏专科检查"), "specialty exam block");
        Assert(doc.Blocks.OfType<DocPara>().Any(p => p.Text.Contains("BP 128/78mmHg") && p.Text.Contains("SpO₂ 98%")), "vitals core paragraph");
        Assert(doc.Blocks.OfType<DocPara>().Any(p => p.Text.Contains("BMI 22.0 kg/m²") && p.Text.Contains("身高 165 cm")), "vitals measurement paragraph");
        Assert(doc.Blocks.OfType<DocSign>().Count() == 2, "signature blocks");

        var pdf = MedicalDocumentRenderer.RenderPdf(doc);
        Assert(pdf.Length > 40_000, $"pdf too small ({pdf.Length})");
        var head = System.Text.Encoding.ASCII.GetString(pdf, 0, 8);
        Eq("%PDF-1.4", head);
        var tail = System.Text.Encoding.ASCII.GetString(pdf, Math.Max(0, pdf.Length - 32), Math.Min(32, pdf.Length));
        Assert(tail.Contains("%%EOF"), "pdf must end with %%EOF");
        var pdfText = System.Text.Encoding.ASCII.GetString(pdf);
        var pages = MedicalDocumentRenderer.CountPages(doc);
        Assert(pages >= 1, "at least one page");
        Assert(pdfText.Contains($"/Count {pages}"), "pdf page count matches layout");

        var png = MedicalDocumentRenderer.RenderPng(doc);
        Assert(png.Length > 40_000, $"png too small ({png.Length})");
        Assert(png[0] == 0x89 && png[1] == 0x50 && png[2] == 0x4E && png[3] == 0x47, "png signature");

        // A very long record must paginate into multiple pages and still produce a valid PDF.
        var longRecord = CompleteRecord(cardio);
        longRecord.Patient = record.Patient;
        longRecord.Values["hpi.story"] = string.Join("\n", Enumerable.Repeat("患者于2小时前情绪激动时突发胸骨后压榨样疼痛，持续不缓解，伴大汗、恶心，曾自服硝酸甘油无效，发病以来精神差，未进食，大小便正常，体重无明显变化。", 18));
        longRecord.Values["aux.results"] = string.Join("\n", Enumerable.Range(1, 26).Select(i => $"{i}. 检查项目 {i}：结果示例，参考范围示例，建议结合临床。"));
        var longDoc = MedicalDocument.Build(longRecord, cardio, _catalog);
        var longPages = MedicalDocumentRenderer.CountPages(longDoc);
        Assert(longPages >= 2, $"expected multiple pages, got {longPages}");
        var longPdf = MedicalDocumentRenderer.RenderPdf(longDoc);
        Assert(System.Text.Encoding.ASCII.GetString(longPdf).Contains($"/Count {longPages}"), "long pdf page count");

        try
        {
            var dir = System.IO.Path.Combine(System.IO.Path.GetTempPath(), "easycase_doc");
            Directory.CreateDirectory(dir);
            File.WriteAllBytes(System.IO.Path.Combine(dir, "sample.pdf"), pdf);
            File.WriteAllBytes(System.IO.Path.Combine(dir, "sample.png"), png);
            File.WriteAllBytes(System.IO.Path.Combine(dir, "long.pdf"), longPdf);
            Console.WriteLine($"      pages={pages}, pdf={pdf.Length}B, png={png.Length}B, longPages={longPages}, files={dir}");
        }
        catch { }
    }
}
