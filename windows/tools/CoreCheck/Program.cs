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
        Run("guidedHpiNumericDurationAndInternalKeys", GuidedHpiNumeric);
        Run("consultPromptParseAndLogRoundTrip", ConsultPromptAndParser);
        Run("syncMergeAndSettingsResolution", SyncLogicTests);
        Run("qrSyncEncodeDecodeAndScannable", QrSyncTests);
        Run("onlineToolsPresetsAndDictation", OnlineToolsTests);
        Run("customModulesMergeAndExport", CustomModulesTests);
        Run("comprehensivePhysicalExamAndUserOverride", PhysicalExamOverrideTests);
        Run("aiUsageRecordingAndSummary", AiUsageTests);
        Run("aiUsageDeviceSyncAndSummarize", AiUsageDeviceSyncTests);
        Run("syncDeletionTombstones", SyncTombstoneTests);
        Run("consultTargetsDraftMergeAndFallback", ConsultTargetsTests);
        Run("genericSectionTemplateOverrides", GenericSectionOverrideTests);
        Run("onlineRecordCompareAndMutations", OnlineRecordsTests);
        Run("logRedactorMasksSensitiveValues", LogRedactorTests);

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
        Assert(text.Contains("BMI 22.5kg/m²"));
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
        var title = doc.Blocks.OfType<DocTitle>().Single();
        Eq("入 院 记 录", title.Title);
        Eq("", title.Subtitle);
        var grid = doc.Blocks.OfType<DocInfoGrid>().Single();
        Eq(8, grid.Rows.Count, "two-column info grid rows");
        Eq("姓　　名：张三", grid.Rows[0].Left, "left column name");
        Assert(grid.Rows[0].Right.StartsWith("入院日期："), "right column admission date");
        Assert(grid.Rows[3].Left.Contains("民　　族："), "ethnicity row");
        Assert(grid.Rows[4].Right.StartsWith("科室/病区：") && grid.Rows[4].Right.Contains("示例医院心内科"), "department in right column");
        Assert(grid.Rows[5].Right.StartsWith("床　　号：12床"), "bed number in right column");
        Eq("主诉", doc.Blocks.OfType<DocInline>().First().Title, "chief is first inline section");
        Eq("胸痛2小时", doc.Blocks.OfType<DocInline>().First().Text, "chief inline content");
        Eq(3, doc.Blocks.OfType<DocSection>().Count(), "only exam/aux headings are centered sections");
        Eq("体格检查,专科情况,辅助检查", string.Join(",", doc.Blocks.OfType<DocSection>().Select(s => s.Title)), "centered headings");
        Assert(doc.Blocks.OfType<DocVitals>().Single().Rows.Count >= 2, "vitals table rows");
        var vitalCells = doc.Blocks.OfType<DocVitals>().Single().Rows.SelectMany(r => r).ToList();
        Assert(vitalCells.Any(c => c.Label == "体温（T）" && c.Value == "36.5℃"), "vitals temp cell");
        Assert(vitalCells.Any(c => c.Label == "脉搏（P）" && c.Value == "82次/分"), "vitals pulse cell");
        Assert(vitalCells.Any(c => c.Label == "呼吸（R）" && c.Value == "18次/分"), "vitals resp cell");
        Assert(vitalCells.Any(c => c.Label == "血压（BP）" && c.Value == "128/78mmHg"), "vitals BP cell");
        Assert(vitalCells.Any(c => c.Label == "血氧饱和度（SpO₂）" && c.Value == "98%"), "vitals SpO2 cell");
        Assert(vitalCells.Any(c => c.Label == "BMI" && c.Value == "22.0kg/m²"), "vitals BMI cell");
        Assert(doc.Blocks.OfType<DocInline>().Any(i => i.Title == "现病史"), "HPI inline");
        Assert(doc.Blocks.OfType<DocInline>().Any(i => i.Title == "既往史" && i.Text.Contains("否认食物及药物过敏史")), "past history inline");
        Assert(doc.Blocks.OfType<DocInline>().Any(i => i.Title == "诊断依据" && i.Text.Contains("心电图示")), "diagnosis basis inline");
        Assert(doc.Blocks.OfType<DocInline>().Any(i => i.Title == "诊疗计划"), "plan inline");
        var inlineTitles = doc.Blocks.OfType<DocInline>().Select(i => i.Title).ToList();
        var primaryInlineIdx = inlineTitles.IndexOf("初步诊断");
        var basisInlineIdx = inlineTitles.IndexOf("诊断依据");
        Assert(primaryInlineIdx >= 0 && basisInlineIdx > primaryInlineIdx, "upper primary diagnosis inline aligned with diagnosis basis");
        var right = doc.Blocks.OfType<DocRight>().Single();
        Eq("初步诊断", right.Prefix);
        Assert(right.Text.Contains("急性冠脉综合征") && right.Text.Contains("\n2. 高血压病"), "lower primary diagnosis right block");
        var planBlockIdx = doc.Blocks.FindIndex(b => b is DocInline i && i.Title == "诊疗计划");
        var rightIdx = doc.Blocks.FindIndex(b => b is DocRight);
        var signIdx = doc.Blocks.FindIndex(b => b is DocSign);
        Assert(planBlockIdx >= 0 && rightIdx > planBlockIdx && signIdx > rightIdx, "lower primary diagnosis after plan and before signature block");
        Assert(doc.Blocks.OfType<DocPara>().Any(p => p.Prefix == "心脏听诊：" && p.Text.Length > 0), "specialty exam labeled paragraph");
        var signs = doc.Blocks.OfType<DocSign>().ToList();
        Eq(2, signs.Count, "signature blocks");
        Assert(signs[0].Text.StartsWith("医师签名："), "physician signature label");
        Assert(signs[1].Text.StartsWith("日期：") && signs[1].Text.Contains("年"), "date line formatted");
        Assert(doc.Blocks.OfType<DocInline>().Any(i => i.Title == "辅助检查") == false, "aux uses centered section not inline");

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
        Assert(pdfText.Contains("/Width 2480") && pdfText.Contains("/Height 3508"), "pdf pages embed 300-dpi A4 images");

        var png = MedicalDocumentRenderer.RenderPng(doc);
        Assert(png.Length > 100_000, $"png too small ({png.Length})");
        Assert(png[0] == 0x89 && png[1] == 0x50 && png[2] == 0x4E && png[3] == 0x47, "png signature");
        var pngW = (png[16] << 24) | (png[17] << 16) | (png[18] << 8) | png[19];
        var pngH = (png[20] << 24) | (png[21] << 16) | (png[22] << 8) | png[23];
        Eq(2480, pngW, "png 300 dpi width");
        Eq(pages * 3508 + (pages - 1) * 36, pngH, "png 300 dpi stacked height");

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

    private static void GuidedHpiNumeric()
    {
        var composed = RecordEngine.ComposeHpi(new Dictionary<string, string>
        {
            [RecordEngine.GuideOnsetNum] = "3",
            [RecordEngine.GuideOnsetUnit] = "天",
            [RecordEngine.GuideOnset] = "受凉后出现发热、咳嗽",
            [RecordEngine.GuideMain] = "体温最高39.0℃，伴咳黄痰",
            [RecordEngine.GuideGeneral] = "精神、食欲欠佳，大小便正常",
        });
        Assert(composed.StartsWith("患者3天前，受凉后出现发热、咳嗽"), "numeric onset prefix: " + composed);
        Assert(composed.Contains("体温最高39.0℃"), "main symptom kept");
        Eq("患者2小时前。", RecordEngine.ComposeHpi(new Dictionary<string, string> { [RecordEngine.GuideOnsetNum] = "2", [RecordEngine.GuideOnsetUnit] = "小时" }));
        Eq("患者3天前受凉后。", RecordEngine.ComposeHpi(new Dictionary<string, string> { [RecordEngine.GuideOnset] = "3天前受凉后" }));

        var rec = BaseRecord("general_internal");
        rec.Values["past.allergy"] = "否认药物过敏";
        rec.Values[ConsultLog.Key] = ConsultLog.Encode(new List<ConsultEntry> { new() { Question = "胸痛性质？", Answer = "压榨样胸痛伴大汗" } });
        var evidence = RecordEngine.EvidenceText(rec);
        Assert(evidence.Contains("否认药物过敏"), "normal fields included");
        Assert(!evidence.Contains("压榨样") && !evidence.Contains("_consult"), "internal consult log must not feed red flags");

        const string tpl = "患者于{{num}}天前无诱因出现，持续{{num}}小时后加重";
        Assert(RecordEngine.HasNumToken(tpl), "has num token");
        Assert(!RecordEngine.HasNumToken("无占位"), "no num token");
        Eq(2, RecordEngine.CountNumTokens(tpl), "count tokens");
        Eq("患者于（数字）天前无诱因出现，持续（数字）小时后加重", RecordEngine.DisplayTemplate(tpl), "display placeholder");
        Eq("天", RecordEngine.NumTokenUnitHint(tpl, 0), "unit hint first");
        Eq("小时", RecordEngine.NumTokenUnitHint(tpl, 1), "unit hint second");
        Eq("", RecordEngine.NumTokenUnitHint("无占位", 0), "unit hint missing");
        Eq("患者于3天前无诱因出现，持续6小时后加重", RecordEngine.FillNumTokens(tpl, new[] { "3", "6" }), "fill tokens");
    }

    private static void ConsultPromptAndParser()
    {
        var cardio = T("cardiology");
        var log = new List<ConsultEntry>
        {
            new() { Question = "胸痛的起病诱因是什么？", Answer = "情绪激动后", Topic = "起病与诱因" },
            new() { Question = "疼痛持续多久？", Answer = "30分钟", Topic = "症状特点" },
        };
        var record = BaseRecord("cardiology");
        record.Values["chief.complaint"] = "胸痛2小时";
        record.Values[ConsultLog.Key] = ConsultLog.Encode(log);
        var drafts = new Dictionary<string, string>
        {
            ["hpi.story"] = "患者2小时前情绪激动后突发胸痛，持续约30分钟。",
            ["past.allergy"] = "否认食物及药物过敏史",
        };
        var messages = AiPrompts.ConsultMessages(cardio, record, _catalog, log, drafts);
        Eq(2, messages.Count);
        var user = messages[1].Content;
        Assert(user.Contains("【主诉】胸痛2小时"), "prompt includes chief complaint");
        Assert(user.Contains("情绪激动后") && user.Contains("30分钟"), "prompt includes log answers");
        Assert(user.Contains("【本次问诊采集范围与当前草稿") && user.Contains("past.allergy") && user.Contains("cardio.symptoms"), "prompt includes multi-section target range");
        Assert(user.Contains("【当前草稿（JSON") && user.Contains("否认食物及药物过敏史"), "prompt includes structured drafts");
        Assert(user.Contains("【已问过的问题") && user.Contains("现病史 → 专科问诊 → 既往史"), "prompt lists asked questions and section order");
        var targetBlock = user[(user.IndexOf("【本次问诊采集范围与当前草稿", StringComparison.Ordinal) + 1)..user.IndexOf("【当前草稿（JSON", StringComparison.Ordinal)];
        Assert(!targetBlock.Contains("- pe.general") && !targetBlock.Contains("- aux.results") && !targetBlock.Contains("- diag.primary") && !targetBlock.Contains("- cardio.exam"), "prompt range excludes exam/aux/diagnosis/plan");
        Assert(targetBlock.Contains("- hpi.story") && targetBlock.Contains("- past.allergy") && targetBlock.Contains("- cardio.symptoms"), "prompt range includes target fields");
        Assert(!string.Join(" | ", messages.Select(m => m.Content)).Contains("测试患者"), "patient name must not be sent");
        var system = messages[0].Content;
        Assert(system.Contains("一次只问一个问题") && system.Contains("现病史 → 专科问诊 → 既往史 → 个人史") && system.Contains("每轮都必须更新并输出 drafts"), "system prompt enforces single question and multi-section drafts");
        Assert(system.Contains("choice") && system.Contains("直接提交"), "system prompt explains choice options");
        var retryMsgs = AiPrompts.ConsultMessages(cardio, record, _catalog, log, new Dictionary<string, string>(), "只问一个未问过的问题");
        Assert(retryMsgs[1].Content.Contains("【额外要求】只问一个未问过的问题"), "retry hint appended");
        Assert(ConsultRules.IsCompoundQuestion("胸痛是什么性质，是否伴有恶心？"), "compound question detected");
        Assert(!ConsultRules.IsCompoundQuestion("胸痛的起病诱因是什么？"), "single question accepted");
        Assert(ConsultRules.IsDuplicateQuestion("胸痛的起病诱因是什么？", new[] { "胸痛起病诱因？" }), "duplicate question detected");
        Assert(!ConsultRules.IsDuplicateQuestion("疼痛的部位在哪里？", new[] { "疼痛的性质是什么？" }), "different question accepted");
        Assert(ConsultRules.NeedsRetry("胸痛持续多久，是否伴大汗？", Array.Empty<string>()), "needs retry for compound");
        Eq("onset", ConsultRules.QuestionTopic("本次胸痛是在什么情况下出现的？"));
        Eq("nature", ConsultRules.QuestionTopic("这次胸痛是什么性质的疼痛？"));
        Eq("allergy", ConsultRules.QuestionTopic("有无食物或药物过敏史？"));
        Eq("family", ConsultRules.QuestionTopic("家族中有无类似疾病史？"));
        Assert(ConsultRules.IsDuplicateQuestion("胸痛的性质是什么？", new[] { "胸痛是什么性质的？" }), "same HPI topic with paraphrase is duplicate");
        Assert(!ConsultRules.IsDuplicateQuestion("是否向肩背部放射？", new[] { "疼痛是什么性质的？" }), "different HPI topic accepted");
        var fallback = ConsultRules.NextFallbackQuestion(new[] { "本次胸痛是在什么情况下出现的？" });
        Assert(fallback is not null, "fallback question available");
        Assert(ConsultRules.QuestionTopic(fallback!.Question) != "onset", "fallback skips asked onset topic");
        Assert(fallback.Options.Count >= 1, "fallback question has options");
        Eq(24, ConsultRules.MaxQuestions);
        Eq(12, ConsultRules.MinForceFinishAfter);
        Assert(ConsultRules.AutoFinishedSummary(5).Contains("为避免重复提问"), "auto finish summary");
        Eq("_consult.draft", ConsultLog.DraftKey);
        Eq("_consult.drafts", ConsultLog.DraftsKey);

        var step = AiParser.ParseConsult("{\"stage\":\"伴随症状\",\"question\":\"胸痛时是否伴有大汗、恶心或放射痛？\",\"options\":[{\"label\":\"伴大汗\",\"hint\":\"请描述出汗程度\",\"placeholder\":\"大汗淋漓\",\"inputType\":\"text\",\"unit\":\"\"},{\"label\":\"持续时间\",\"hint\":\"填写持续了多少分钟\",\"placeholder\":\"30\",\"inputType\":\"number\",\"unit\":\"分钟\"},{\"label\":\"无明显诱因\",\"hint\":\"无明确诱因\",\"placeholder\":\"\",\"inputType\":\"choice\",\"unit\":\"\"},{\"label\":\"否认\",\"hint\":\"\",\"placeholder\":\"\",\"inputType\":\"text\",\"unit\":\"\"}],\"finished\":false,\"summary\":\"\",\"draft\":\"\"}");
        Assert(!step.Finished, "not finished");
        Eq("伴随症状", step.Stage);
        Eq(4, step.Options.Count);
        Eq("number", step.Options[1].InputType);
        Eq("分钟", step.Options[1].Unit);
        Eq("text", step.Options[0].InputType);
        Eq("choice", step.Options[2].InputType, "explicit choice option");
        Eq("choice", step.Options[3].InputType, "bare text option without hint/placeholder becomes choice");
        Eq(0, step.Drafts.Count);

        var structured = AiParser.ParseConsult("{\"stage\":\"既往史 · 过敏史\",\"question\":\"有无食物或药物过敏史？\",\"options\":[],\"finished\":false,\"summary\":\"\",\"drafts\":{\"hpi.story\":\"患者2小时前情绪激动后突发胸骨后压榨样疼痛。\",\"past.allergy\":\"否认食物及药物过敏史\",\"personal.smoking\":\"不吸烟\"}}");
        Eq(3, structured.Drafts.Count);
        Eq("否认食物及药物过敏史", structured.Drafts["past.allergy"]);
        Eq("患者2小时前情绪激动后突发胸骨后压榨样疼痛。", structured.Draft);

        var done = AiParser.ParseConsult("```json\n{\"stage\":\"小结\",\"question\":\"问诊已较全面。\",\"options\":[],\"finished\":true,\"summary\":\"已覆盖起病、性质、伴随症状与既往史。\",\"draft\":\"患者2小时前情绪激动后突发胸骨后压榨样疼痛，持续约30分钟，伴大汗。\"}\n```");
        Assert(done.Finished && done.Options.Count == 0, "finished step");
        Assert(done.Draft.Contains("压榨样疼痛"), "draft parsed");
        Eq("患者2小时前情绪激动后突发胸骨后压榨样疼痛，持续约30分钟，伴大汗。", done.Drafts["hpi.story"]);
        Assert(done.Summary.Contains("已覆盖"), "summary parsed");

        var plain = AiParser.ParseConsult("请继续询问胸痛的放射部位。");
        Assert(!plain.Finished && plain.Options.Count == 0 && plain.PlainText.Contains("放射部位"), "plain text fallback");

        var round = ConsultLog.Parse(ConsultLog.Encode(log));
        Eq(2, round.Count);
        Eq("30分钟", round[1].Answer);
        Eq(0, ConsultLog.Parse("bad json").Count);

        var draftsRound = ConsultLog.ParseDrafts(ConsultLog.EncodeDrafts(drafts));
        Eq(2, draftsRound.Count);
        Eq("否认食物及药物过敏史", draftsRound["past.allergy"]);
        var migrated = ConsultLog.LoadDrafts(null, "旧草稿");
        Eq("旧草稿", migrated["hpi.story"]);
        var loaded = ConsultLog.LoadDrafts(ConsultLog.EncodeDrafts(drafts), "旧草稿");
        Eq(drafts.Count, loaded.Count);
    }

    private static void ConsultTargetsTests()
    {
        var cardio = T("cardiology");
        var gyne = T("gynecology");
        var femaleGyne = BaseRecord("gynecology");
        femaleGyne.Patient.Gender = "female";
        var gyneIds = ConsultTargets.Targets(gyne, femaleGyne).Select(t => t.FieldId).ToHashSet();
        Assert(gyneIds.Contains("hpi.story") && gyneIds.Contains("gyn.menstrual") && gyneIds.Contains("gyn.obstetric") && gyneIds.Contains("gyn.symptoms"), "gynecology targets include HPI and focus fields");
        Assert(gyneIds.Contains("past.allergy") && gyneIds.Contains("personal.smoking") && gyneIds.Contains("family.history"), "targets include history sections");
        Assert(!gyneIds.Contains("pe.general") && !gyneIds.Contains("aux.results") && !gyneIds.Contains("diag.primary") && !gyneIds.Contains("plan.treatment") && !gyneIds.Contains("gyn.exam.vulva"), "targets exclude exam/diagnosis/plan");

        var maleRec = BaseRecord("cardiology");
        var femaleRec = BaseRecord("cardiology");
        femaleRec.Patient.Gender = "female";
        var maleIds = ConsultTargets.Targets(cardio, maleRec).Select(t => t.FieldId).ToHashSet();
        var femaleIds = ConsultTargets.Targets(cardio, femaleRec).Select(t => t.FieldId).ToHashSet();
        Assert(!maleIds.Contains("repro.menstrual") && femaleIds.Contains("repro.menstrual"), "female-only menstrual field filtered by gender");
        Assert(maleIds.Contains("past.allergy") && maleIds.Contains("family.history") && maleIds.Contains("cardio.symptoms"), "male targets include other history + focus");

        var targets = ConsultTargets.Targets(cardio, femaleRec);
        Eq("胸痛；心悸", ConsultTargets.NormalizeValue("multi", new[] { "胸痛", "心悸", "水肿" }, "胸痛、心悸"));
        Eq("I级：日常活动不受限", ConsultTargets.NormalizeValue("select", new[] { "无呼吸困难", "I级：日常活动不受限", "II级：一般活动受限" }, "I级"));
        var updates = ConsultTargets.BuildApplyUpdates(targets, new Dictionary<string, string>
        {
            ["hpi.story"] = " 患者胸痛2小时 ",
            ["cardio.symptoms"] = "胸痛、心悸",
            ["past.allergy"] = "",
            ["not.a.target"] = "忽略",
        });
        Eq(2, updates.Count);
        Eq("患者胸痛2小时", updates["hpi.story"]);
        Eq("胸痛；心悸", updates["cardio.symptoms"]);
        Assert(!updates.ContainsKey("not.a.target"), "unknown field ids ignored");

        var baseD = new Dictionary<string, string> { ["hpi.story"] = "患者胸痛2小时", ["past.allergy"] = "否认" };
        var incoming = new Dictionary<string, string> { ["hpi.story"] = "患者胸痛2小时，伴大汗", ["past.allergy"] = "否认食物及药物过敏史", ["personal.smoking"] = "不吸烟" };
        var current = new Dictionary<string, string> { ["hpi.story"] = "患者胸痛2小时", ["past.allergy"] = "医生手改的过敏史" };
        var merged = ConsultTargets.MergeDrafts(baseD, incoming, current);
        Eq("患者胸痛2小时，伴大汗", merged["hpi.story"]);
        Eq("医生手改的过敏史", merged["past.allergy"]);
        Eq("不吸烟", merged["personal.smoking"]);

        var fieldFallback = ConsultTargets.NextFieldFallback(targets, new Dictionary<string, string> { ["hpi.story"] = "已有" }, Array.Empty<string>());
        Assert(fieldFallback is not null && fieldFallback.Options.Count > 0, "deterministic target fallback available");
        Eq("任意文本", ConsultTargets.NormalizeValue("text", Array.Empty<string>(), "任意文本"));
    }

    private static void GenericSectionOverrideTests()
    {
        var baseTpl = T("general_internal");
        var past = baseTpl.Sections.First(s => s.Id == "past");
        var over = new SectionDef
        {
            Id = CustomModules.OverrideId("past"),
            Title = "既往史（本院格式）",
            Subtitle = "按本院要求",
            Fields = new List<FieldDef>
            {
                new() { Id = "past.health", Label = "一般健康状况（本院）", Type = "text", Required = true, Normal = "良好" },
                new() { Id = "", Label = "家族聚集史", Type = "select", Options = new List<string> { "无", "有" } },
                new() { Id = "", Label = "备注", Type = "textarea" },
            },
        };
        var merged = CustomModules.Merge(_catalog, new Dictionary<string, List<SectionDef>> { ["general_internal"] = new() { over } });
        var tpl = merged.Templates.First(t => t.Id == "general_internal");
        var mp = tpl.Sections.First(s => s.Id == "past");
        Eq("既往史（本院格式）", mp.Title);
        Eq("按本院要求", mp.Subtitle);
        Eq(3, mp.Fields.Count);
        Eq("past.health", mp.Fields[0].Id);
        Eq("一般健康状况（本院）", mp.Fields[0].Label);
        Assert(mp.Fields[1].Id.StartsWith("past.custom.", StringComparison.Ordinal), "new past field gets past.custom id");
        Eq("无,有", string.Join(",", mp.Fields[1].Options));
        Assert(mp.Fields[2].Id.StartsWith("past.custom.", StringComparison.Ordinal), "second new field unique id");
        Eq(baseTpl.Sections.Count, tpl.Sections.Count);
        Eq("体格检查", tpl.Sections.First(s => s.Id == "pe").Title);
        Eq(T("cardiology").Sections.First(s => s.Id == "past").Title, merged.Templates.First(t => t.Id == "cardiology").Sections.First(s => s.Id == "past").Title);

        var cardio = T("cardiology");
        var focusOver = new SectionDef
        {
            Id = CustomModules.OverrideId("cardio_focus"),
            Title = "心血管专科问诊",
            Fields = new List<FieldDef>
            {
                new() { Id = "cardio.symptoms", Label = "心血管症状（本院）", Type = "multi", Required = true, Options = new List<string> { "胸痛", "心悸" } },
                new() { Id = "cardio.symptoms", Label = "重复ID", Type = "text" },
                new() { Id = "", Label = "起病诱因", Type = "textarea" },
            },
        };
        var merged2 = CustomModules.Merge(_catalog, new Dictionary<string, List<SectionDef>> { ["cardiology"] = new() { focusOver } });
        var cf = merged2.Templates.First(t => t.Id == "cardiology").Sections.First(s => s.Id == "cardio_focus");
        Eq("心血管专科问诊", cf.Title);
        Eq("cardio.symptoms", cf.Fields[0].Id);
        Assert(cf.Fields[1].Id.StartsWith("cardio_focus.custom.", StringComparison.Ordinal), "duplicate id renamed");
        Assert(cf.Fields[2].Id.StartsWith("cardio_focus.custom.", StringComparison.Ordinal), "new focus field id");
        Eq(cardio.Sections.Count, merged2.Templates.First(t => t.Id == "cardiology").Sections.Count);

        var reproOver = new SectionDef
        {
            Id = CustomModules.OverrideId("repro"),
            Title = "婚育史",
            Fields = new List<FieldDef>
            {
                new() { Id = "repro.marital", Label = "婚姻生育", Type = "text" },
                new() { Id = "repro.menstrual", Label = "月经史（本院）", Type = "textarea" },
            },
        };
        var merged3 = CustomModules.Merge(_catalog, new Dictionary<string, List<SectionDef>> { ["general_internal"] = new() { reproOver } });
        var repro = merged3.Templates.First(t => t.Id == "general_internal").Sections.First(s => s.Id == "repro");
        Eq("female", repro.Fields.First(f => f.Id == "repro.menstrual").AppliesTo);

        Assert(CustomModules.NormalizeOverride("past", new SectionDef { Title = "x", Fields = new List<FieldDef>() }) is null, "empty override rejected");
        var legacy = CustomModules.NormalizeExamOverride(new SectionDef { Id = "override.pe", Title = "查体", Fields = new List<FieldDef> { new() { Label = "一般" } } })!;
        Eq(CustomModules.PeOverrideId, legacy.Id);
    }

    private static void OnlineRecordsTests()
    {
        var localRec = BaseRecord("general_internal");
        localRec.Id = "local"; localRec.UpdatedAt = "2026-12-27T01:00:00.000Z"; localRec.Values["chief.complaint"] = "咳嗽";
        var cloudRec = BaseRecord("general_internal");
        cloudRec.Id = "cloud"; cloudRec.UpdatedAt = "2026-12-27T02:00:00.000Z"; cloudRec.Values["chief.complaint"] = "发热";
        var sameLocal = BaseRecord("general_internal");
        sameLocal.Id = "same"; sameLocal.UpdatedAt = "2026-12-27T03:00:00.000Z";
        var sameCloud = BaseRecord("general_internal");
        sameCloud.Id = "same"; sameCloud.UpdatedAt = "2026-12-27T03:00:00.000Z";
        var diffLocal = BaseRecord("general_internal");
        diffLocal.Id = "diff"; diffLocal.UpdatedAt = "2026-12-27T04:00:00.000Z";
        var diffCloud = BaseRecord("general_internal");
        diffCloud.Id = "diff"; diffCloud.UpdatedAt = "2026-12-27T05:00:00.000Z";
        var deletedCloud = BaseRecord("general_internal");
        deletedCloud.Id = "gone"; deletedCloud.UpdatedAt = "2026-12-27T06:00:00.000Z";
        var tomb = new DeletedRecord { Id = "gone", DeletedAt = "2026-12-27T07:00:00.000Z" };

        var diff = OnlineRecordsLogic.Compare(
            new[] { localRec, sameLocal, diffLocal },
            new[] { cloudRec, sameCloud, diffCloud, deletedCloud },
            Array.Empty<DeletedRecord>(),
            new[] { tomb });
        Eq(4, diff.Total);
        Eq(1, diff.LocalOnly);
        Eq(1, diff.CloudOnly);
        Eq(1, diff.Same);
        Eq(1, diff.Different);
        Assert(diff.Items.All(i => i.Id != "gone"), "cloud tombstoned copy hidden");
        var diffItem = diff.Items.First(i => i.Id == "diff");
        Eq("2026-12-27T04:00:00.000Z", diffItem.LocalUpdatedAt);
        Eq("2026-12-27T05:00:00.000Z", diffItem.CloudUpdatedAt);
        Eq("2026-12-27T05:00:00.000Z", diffItem.LatestUpdatedAt);
        Eq("local_only", diff.Items.First(i => i.Id == "local").Status);
        Eq("cloud_only", diff.Items.First(i => i.Id == "cloud").Status);
        Eq("same", diff.Items.First(i => i.Id == "same").Status);

        var uploaded = OnlineRecordsLogic.UploadRecord(new[] { cloudRec, diffCloud }, new[] { new DeletedRecord { Id = "diff", DeletedAt = "2026-12-27T07:00:00.000Z" }, tomb }, diffLocal);
        Eq(2, uploaded.Records.Count);
        Eq("2026-12-27T04:00:00.000Z", uploaded.Records.First(r => r.Id == "diff").UpdatedAt);
        Eq(1, uploaded.Deleted.Count);
        Eq("gone", uploaded.Deleted[0].Id);

        var pulled = OnlineRecordsLogic.PullRecord(new[] { localRec, diffLocal }, new[] { new DeletedRecord { Id = "cloud", DeletedAt = "2026-12-27T07:00:00.000Z" }, tomb }, cloudRec);
        Eq(3, pulled.Records.Count);
        Eq("cloud", pulled.Records.First(r => r.Id == "cloud").Id);
        Eq(1, pulled.Deleted.Count);
        Eq("gone", pulled.Deleted[0].Id);

        var deleted = OnlineRecordsLogic.DeleteRecord(
            new[] { localRec, diffLocal },
            new[] { cloudRec, diffCloud },
            new[] { tomb },
            Array.Empty<DeletedRecord>(),
            "diff",
            "2026-12-27T08:00:00.000Z");
        Assert(deleted.LocalRecords.All(r => r.Id != "diff") && deleted.RemoteRecords.All(r => r.Id != "diff"), "delete removes both copies");
        Eq("2026-12-27T08:00:00.000Z", deleted.LocalDeleted.First(t => t.Id == "diff").DeletedAt);
        Eq("2026-12-27T08:00:00.000Z", deleted.RemoteDeleted.First(t => t.Id == "diff").DeletedAt);
        Eq(2, deleted.LocalDeleted.Count);
        Eq(1, deleted.RemoteDeleted.Count);

        Assert(OnlineRecordsLogic.FindActiveRemoteRecord(new[] { deletedCloud }, new[] { tomb }, "gone") is null, "tombstone hides cloud record");
        var resurrected = BaseRecord("general_internal");
        resurrected.Id = "gone"; resurrected.UpdatedAt = "2026-12-27T09:00:00.000Z";
        Eq("gone", OnlineRecordsLogic.FindActiveRemoteRecord(new[] { resurrected }, new[] { tomb }, "gone")?.Id);
    }

    private static void CustomModulesTests()
    {
        var cardio = T("cardiology");
        // Normalize: title/fields trimmed, ids prefixed, select without options downgraded to text.
        var draft = new SectionDef
        {
            Id = "custom.MyCase",
            Title = "  案例摘要  ",
            Subtitle = " 教学摘要 ",
            Fields = new List<FieldDef>
            {
                new() { Id = "", Label = " 案例摘要 ", Type = "textarea", Required = true, Hint = "概括病例" },
                new() { Id = "", Label = "难度", Type = "select", Options = new List<string>() },
                new() { Id = "", Label = "  " , Type = "text" },
            },
        };
        var norm = CustomModules.Normalize(draft, "fallback");
        Assert(norm is not null, "normalized module");
        Eq("custom.mycase", norm!.Id);
        Eq("案例摘要", norm.Title);
        Eq("教学摘要", norm.Subtitle);
        Eq(2, norm.Fields.Count, "blank-label field dropped");
        Eq("custom.mycase.f1", norm.Fields[0].Id);
        Eq("custom.mycase.f2", norm.Fields[1].Id);
        Eq("text", norm.Fields[1].Type, "select without options becomes text");

        Assert(CustomModules.Normalize(new SectionDef { Title = "   ", Fields = draft.Fields }, "x") is null, "empty title rejected");
        Assert(CustomModules.Normalize(new SectionDef { Title = "空", Fields = new List<FieldDef>() }, "x") is null, "empty fields rejected");

        var map = new Dictionary<string, List<SectionDef>>
        {
            ["cardiology"] = new() { draft, draft }, // duplicate id should be deduped
            ["unknown_template"] = new() { draft },
        };
        var merged = CustomModules.Merge(_catalog, map);
        var mergedCardio = merged.Templates.First(t => t.Id == "cardiology");
        Eq(cardio.Sections.Count + 1, mergedCardio.Sections.Count, "one custom module appended");
        var custom = mergedCardio.Sections.Last();
        Assert(custom.Id.StartsWith(CustomModules.Prefix), "custom id prefix");
        Assert(merged.Templates.Count == _catalog.Templates.Count, "no extra templates created");
        Assert(merged.Templates.First(t => t.Id == "general_internal").Sections.Count == T("general_internal").Sections.Count, "other templates untouched");

        // Custom module renders after 诊疗计划 and before signatures; blank custom module is omitted.
        var rec = CompleteRecord(mergedCardio);
        rec.Values["custom.mycase.f1"] = "患者老年男性，因胸痛2小时入院，心电图提示 STEMI。";
        rec.Values["custom.mycase.f2"] = "中等";
        var doc = MedicalDocument.Build(rec, mergedCardio, merged);
        var planIdx = doc.Blocks.FindIndex(b => b is DocInline i && i.Title == "诊疗计划");
        var customIdx = doc.Blocks.FindIndex(b => b is DocInline i && i.Title == "案例摘要");
        var lowerPrimaryIdx = doc.Blocks.FindIndex(b => b is DocRight r && r.Prefix == "初步诊断");
        var signIdx = doc.Blocks.FindIndex(b => b is DocSign);
        Assert(planIdx >= 0 && customIdx > planIdx && lowerPrimaryIdx > customIdx && signIdx > lowerPrimaryIdx, "custom module placed after plan before lower primary diagnosis and signature");
        var customInline = (DocInline)doc.Blocks[customIdx];
        Assert(customInline.Text.Contains("STEMI") && customInline.Text.Contains("难度：中等"), "custom module inline content");
        Assert(doc.Blocks.OfType<DocSection>().All(s => s.Title is "体格检查" or "专科情况" or "辅助检查"), "custom module not a centered section");

        var blank = CompleteRecord(mergedCardio);
        blank.Values.Remove("custom.mycase.f1");
        blank.Values.Remove("custom.mycase.f2");
        blank.Values["custom.mycase.f1"] = "";
        blank.Values["custom.mycase.f2"] = "";
        var blankDoc = MedicalDocument.Build(blank, mergedCardio, merged);
        Assert(blankDoc.Blocks.OfType<DocInline>().Any(i => i.Title == "案例摘要" && i.Text == "（未填写）"), "required blank custom field still shown");
    }

    private static void SyncLogicTests()
    {
        var older = BaseRecord("general_internal");
        older.Id = "a"; older.UpdatedAt = "2026-12-27T01:00:00.000Z";
        var newer = BaseRecord("general_internal");
        newer.Id = "a"; newer.UpdatedAt = "2026-12-27T02:00:00.000Z"; newer.Values["chief.complaint"] = "新主诉";
        var localOnly = BaseRecord("general_internal");
        localOnly.Id = "b"; localOnly.UpdatedAt = "2026-12-27T01:30:00.000Z";
        var remoteOnly = BaseRecord("general_internal");
        remoteOnly.Id = "c"; remoteOnly.UpdatedAt = "2026-12-27T01:10:00.000Z";
        var remoteA = BaseRecord("general_internal");
        remoteA.Id = "a"; remoteA.UpdatedAt = "2026-12-27T01:00:00.000Z";
        var remoteD = BaseRecord("general_internal");
        remoteD.Id = "d"; remoteD.UpdatedAt = "2026-12-27T03:00:00.000Z";

        var merge = SyncLogic.MergeRecords(new[] { older, localOnly }, new[] { remoteA, remoteOnly, remoteD });
        Eq(4, merge.Merged.Count);
        Eq(2, merge.PulledNew);
        Eq(0, merge.PulledUpdated);
        Eq(1, merge.PushedNew);
        Eq(0, merge.PushedUpdated);
        Eq("2026-12-27T03:00:00.000Z", merge.Merged[0].UpdatedAt);

        var push = SyncLogic.MergeRecords(new[] { newer }, new[] { remoteA });
        Eq(1, push.PushedUpdated);
        Eq("新主诉", push.Merged[0].Values["chief.complaint"]);
        var pull = SyncLogic.MergeRecords(new[] { remoteA }, new[] { newer });
        Eq(1, pull.PulledUpdated);
        Eq("新主诉", pull.Merged[0].Values["chief.complaint"]);

        var local = new SyncableSettings { ThemeMode = "dark", ThemeColor = "blue", AiModel = "qwen-plus" };
        var remoteNewer = new SyncSettingsDoc { UpdatedAt = "2026-12-27T05:00:00.000Z", Settings = new SyncableSettings { ThemeMode = "light", ThemeColor = "rose" } };
        var olderRes = SyncLogic.ResolveSettings(local, "2026-12-27T04:00:00.000Z", remoteNewer, "2026-12-27T06:00:00.000Z");
        Eq("下载", olderRes.Action);
        Eq("light", olderRes.ApplyRemote!.Settings.ThemeMode);
        Assert(olderRes.PushDoc is null, "no push when remote newer");
        var newerRes = SyncLogic.ResolveSettings(local, "2026-12-27T07:00:00.000Z", remoteNewer, "2026-12-27T08:00:00.000Z");
        Eq("上传", newerRes.Action);
        Eq("dark", newerRes.PushDoc!.Settings.ThemeMode);
        Eq("2026-12-27T07:00:00.000Z", newerRes.PushDoc!.UpdatedAt);
        var fresh = SyncLogic.ResolveSettings(new SyncableSettings(), "", remoteNewer, "2026-12-27T08:00:00.000Z");
        Eq("下载", fresh.Action);
        Eq("rose", fresh.ApplyRemote!.Settings.ThemeColor);
        var same = SyncLogic.ResolveSettings(remoteNewer.Settings, "2026-12-27T05:00:00.000Z", remoteNewer, "2026-12-27T08:00:00.000Z");
        Eq("一致", same.Action);
        var noRemote = SyncLogic.ResolveSettings(local, "", null, "2026-12-27T08:00:00.000Z");
        Eq("上传", noRemote.Action);
        Eq("2026-12-27T08:00:00.000Z", noRemote.PushDoc!.UpdatedAt);

        var backup = RecordEngine.ExportBackupJson(new[] { newer, localOnly });
        Eq(2, SyncService.ParseRecords(backup).Count);
        Eq(0, SyncService.ParseRecords("").Count);
        Assert(SyncService.ParseSettings("") is null, "missing settings");
        Eq("dark", SyncService.ParseSettings("{\"kind\":\"easycase.sync.settings\",\"schemaVersion\":1,\"updatedAt\":\"t\",\"settings\":{\"themeMode\":\"dark\"}}")!.Settings.ThemeMode);
        var failed = false;
        try { SyncService.ParseSettings("{\"kind\":\"other\",\"settings\":{}}"); } catch (SyncException) { failed = true; }
        Assert(failed, "wrong settings kind rejected");
    }

    private static void QrSyncTests()
    {
        var settings = new AppSettings
        {
            Theme = "dark", ThemeColor = "blue", PresetId = "deepseek", BaseUrl = "https://api.deepseek.com/v1", Model = "deepseek-chat",
            Temperature = 0.2, UpdateChannel = "beta", AutoCheckUpdate = false,
            OcrPresetId = "bailian-ocr", OcrBaseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1", OcrModel = "qwen-vl-ocr-latest",
            VoicePresetId = "siliconflow", VoiceBaseUrl = "https://api.siliconflow.cn/v1", VoiceModel = "FunAudioLLM/SenseVoiceSmall",
        };
        var sync = new SyncConfig
        {
            Provider = "s3", S3Endpoint = "s3.bitiful.net", S3Region = "cn-east-1", S3Bucket = "software-release",
            S3Prefix = "easycase-sync", S3PathStyle = false, SyncRecords = true, SyncSettings = true, AutoSync = true,
        };
        var payload = QrSync.BuildFrom(settings, sync);
        var code = QrSync.Encode(payload);
        Assert(code.StartsWith(QrSync.Prefix), "prefix");
        Assert(code.Length < 1100, $"payload should stay compact, got {code.Length}");
        var decoded = QrSync.Decode(code);
        Eq("dark", decoded.S.ThemeMode());
        Eq("blue", decoded.S.Tc);
        Eq("deepseek-chat", decoded.S.Am);
        Eq("qwen-vl-ocr-latest", decoded.S.Om);
        Eq("siliconflow", decoded.S.Vp);
        Eq("s3", decoded.S.Sp);
        Eq("software-release", decoded.S.Sb);
        Eq(true, decoded.S.Rs);

        // Round-trip through a real QR image and decode it with an independent reader (ZXing.Net).
        var png = QrSync.RenderQrPng(code, 8);
        Assert(png.Length > 1000, "qr png generated");
        using var bmp = new System.Drawing.Bitmap(new MemoryStream(png));
        var rect = new System.Drawing.Rectangle(0, 0, bmp.Width, bmp.Height);
        var data = bmp.LockBits(rect, System.Drawing.Imaging.ImageLockMode.ReadOnly, System.Drawing.Imaging.PixelFormat.Format32bppArgb);
        var raw = new byte[bmp.Width * bmp.Height * 4];
        System.Runtime.InteropServices.Marshal.Copy(data.Scan0, raw, 0, raw.Length);
        bmp.UnlockBits(data);
        var source = new ZXing.RGBLuminanceSource(raw, bmp.Width, bmp.Height, ZXing.RGBLuminanceSource.BitmapFormat.BGRA32);
        var reader = new ZXing.BarcodeReaderGeneric
        {
            Options = new ZXing.Common.DecodingOptions
            {
                PossibleFormats = new List<ZXing.BarcodeFormat> { ZXing.BarcodeFormat.QR_CODE },
                TryHarder = true,
            },
        };
        var result = reader.Decode(source);
        Assert(result is not null, "QR image must decode with ZXing");
        Eq(code, result!.Text);
        Eq(code, QrSync.Encode(QrSync.Decode(result.Text)));

        // One-scan phone setup: secrets included by default with keys present, or explicitly omitted.
        var creds = new SyncSecrets { WebdavPassword = "pw-123", S3AccessKey = "AK-123", S3SecretKey = "SK-123" };
        var secureCode = QrSync.Encode(QrSync.BuildFrom(settings, sync, "sk-ai", "sk-ocr", "sk-voice", creds, includeSecrets: true));
        var secure = QrSync.Decode(secureCode);
        Eq("sk-ai", secure.S.Ak);
        Eq("sk-ocr", secure.S.Ok);
        Eq("sk-voice", secure.S.Vk);
        Eq("pw-123", secure.S.Wp);
        Eq("AK-123", secure.S.Ka);
        Eq("SK-123", secure.S.Ks);
        Assert(secureCode.Length < 1300, $"secret payload too large ({secureCode.Length})");
        var plain = QrSync.Decode(QrSync.Encode(QrSync.BuildFrom(settings, sync, "sk-ai", "sk-ocr", "sk-voice", creds, includeSecrets: false)));
        Eq("", plain.S.Ak);
        Eq("", plain.S.Ok);
        Eq("", plain.S.Vk);
        Eq("", plain.S.Wp);
        Eq("", plain.S.Ka);
        Eq("", plain.S.Ks);
        Assert(!SyncLogic.SettingsEqual(new SyncableSettings { AiApiKey = "a", ApiKeysIncluded = true }, new SyncableSettings { AiApiKey = "b", ApiKeysIncluded = true }), "API key differences must be detected");
        Assert(!SyncLogic.SettingsEqual(new SyncableSettings { AiApiKey = "a", ApiKeysIncluded = true }, new SyncableSettings { AiApiKey = "a", ApiKeysIncluded = false }), "API key inclusion flag must be compared");
        var syncWithKeys = SyncService.CurrentSettings(settings, syncApiKeys: true, aiKey: "sk-ai", ocrKey: "sk-ocr", voiceKey: "sk-voice");
        Assert(syncWithKeys.ApiKeysIncluded && syncWithKeys.AiApiKey == "sk-ai" && syncWithKeys.VoiceApiKey == "sk-voice", "sync settings include API keys when enabled");
        var syncWithoutKeys = SyncService.CurrentSettings(settings, syncApiKeys: false, aiKey: "sk-ai");
        Assert(!syncWithoutKeys.ApiKeysIncluded && syncWithoutKeys.AiApiKey == "", "sync settings omit API keys by default");

        var bad = false;
        try { QrSync.Decode("not-a-code"); } catch (InvalidDataException) { bad = true; }
        Assert(bad, "invalid sync code rejected");
        try
        {
            var dir = System.IO.Path.Combine(System.IO.Path.GetTempPath(), "easycase_doc");
            Directory.CreateDirectory(dir);
            File.WriteAllText(System.IO.Path.Combine(dir, "qr_sample.txt"), code);
            File.WriteAllBytes(System.IO.Path.Combine(dir, "qr_sample.png"), png);
            Console.WriteLine($"      qr code length={code.Length}, png={bmp.Width}x{bmp.Height}, {png.Length}B");
        }
        catch { }
    }

    private static void OnlineToolsTests()
    {
        Eq("abc，def", Dictation.Append("abc", "def"));
        Eq("abc。def", Dictation.Append("abc。", "def"));
        Eq("def", Dictation.Append("", "def"));
        Eq("胸痛2小时，伴大汗", Dictation.Append("胸痛2小时", "  伴大汗 "));
        Assert(OcrPresets.All.Any(p => p.Id == "bailian-ocr" && p.BaseUrl.Contains("dashscope")), "bailian ocr preset");
        Assert(OcrPresets.All.Any(p => p.Id == "deepseek-ocr" && p.Model == "deepseek-ocr"), "deepseek-ocr preset");
        Assert(VoicePresets.All.Any(p => p.Id == "system") && VoicePresets.All.Any(p => p.Id == "siliconflow"), "voice presets");
    }

    private static void PhysicalExamOverrideTests()
    {
        var cardio = T("general_internal");
        var pe = cardio.Sections.First(s => s.Id == "pe");
        var ids = pe.Fields.Select(f => f.Id).ToList();
        foreach (var id in new[]
        {
            "pe.general", "pe.skin", "pe.nodes", "pe.head", "pe.neck", "pe.chest", "pe.lungs", "pe.heart",
            "pe.abdomen", "pe.abdomen.organs", "pe.anus", "pe.genital", "pe.spine", "pe.neuro",
        })
            Assert(ids.Contains(id), "missing PE field " + id);
        Assert(pe.Fields.First(f => f.Id == "pe.head").Label.Contains("头颅") && pe.Fields.First(f => f.Id == "pe.head").Label.Contains("口腔"), "head field covers 头颅/眼/耳/鼻/口腔");
        Eq("胸廓", pe.Fields.First(f => f.Id == "pe.chest").Label);
        Eq("腹部器官", pe.Fields.First(f => f.Id == "pe.abdomen.organs").Label);
        Eq("肛门、直肠", pe.Fields.First(f => f.Id == "pe.anus").Label);
        Eq("外生殖器", pe.Fields.First(f => f.Id == "pe.genital").Label);

        var over = new SectionDef
        {
            Id = CustomModules.PeOverrideId,
            Title = "体格检查（本院）",
            Subtitle = "本院格式",
            Fields = new List<FieldDef>
            {
                new() { Id = "pe.general", Label = "一般情况（本院）", Type = "textarea", Required = true, Normal = "神志清，精神可。", Suggestions = new List<string> { "神志清", "精神差" } },
                new() { Id = "", Label = "腹围", Type = "number", Required = false, Normal = "80", Unit = "cm" },
            },
        };
        var map = new Dictionary<string, List<SectionDef>> { ["general_internal"] = new() { over } };
        var merged = CustomModules.Merge(_catalog, map);
        var mergedCardio = merged.Templates.First(t => t.Id == "general_internal");
        var cpe = mergedCardio.Sections.First(s => s.Id == "pe");
        Eq("体格检查（本院）", cpe.Title);
        Eq(2, cpe.Fields.Count);
        Eq("pe.general", cpe.Fields[0].Id);
        Eq("一般情况（本院）", cpe.Fields[0].Label);
        Eq("神志清，精神可。", cpe.Fields[0].Normal);
        Eq("神志清,精神差", string.Join(",", cpe.Fields[0].Suggestions));
        Assert(cpe.Fields[1].Id.StartsWith("pe.custom."), "new PE field gets pe.custom id");
        Eq("80", cpe.Fields[1].Normal);
        Eq("cm", cpe.Fields[1].Unit);
        Eq(_catalog.Templates.First(t => t.Id == "endocrinology").Sections.First(s => s.Id == "pe").Fields.Count,
           merged.Templates.First(t => t.Id == "endocrinology").Sections.First(s => s.Id == "pe").Fields.Count);
        var withCustom = CustomModules.Merge(_catalog, new Dictionary<string, List<SectionDef>>
        {
            ["general_internal"] = new()
            {
                over,
                new SectionDef { Id = "custom.case", Title = "案例摘要", Fields = new List<FieldDef> { new() { Label = "摘要", Type = "textarea" } } },
            },
        });
        Assert(withCustom.Templates.First(t => t.Id == "general_internal").Sections.Any(s => s.Id == "custom.case"), "custom modules still merge alongside PE override");

        var rec = BaseRecord("general_internal");
        rec.Values["pe.general"] = "神志清，精神可。";
        rec.Values[cpe.Fields[1].Id] = "82";
        var doc = MedicalDocument.Build(rec, mergedCardio, merged);
        Assert(doc.Blocks.OfType<DocSection>().Any(s => s.Title == "体格检查（本院）"), "custom PE section title used in export");
        Assert(doc.Blocks.OfType<DocPara>().Any(p => p.Prefix == "一般情况（本院）：" && p.Text == "神志清，精神可。"), "overridden PE field label exported");
        Assert(doc.Blocks.OfType<DocPara>().Any(p => p.Prefix == "腹围：" && p.Text == "82"), "new custom PE field exported");
        var restored = CustomModules.Merge(_catalog, new Dictionary<string, List<SectionDef>>()).Templates.First(t => t.Id == "general_internal").Sections.First(s => s.Id == "pe");
        Eq("体格检查", restored.Title);
        Eq(pe.Fields.Count, restored.Fields.Count);
    }

    private static void AiUsageTests()
    {
        var doc = new AiUsageDoc();
        doc = AiUsage.Record(doc, AiUsage.ModeReview, "内科通用", 120, 60, true, 800, 2, "2026-12-27");
        doc = AiUsage.Record(doc, AiUsage.ModePolish, "内科通用", 40, 0, false, 300, 0, "2026-12-28");
        doc = AiUsage.Record(doc, AiUsage.ModeChat, "外科", 80, 120, true, 1200, 0, "2026-12-28");
        doc = AiUsage.RecordApplied(doc, 1);
        var s = AiUsage.Summarize(doc, new DateTime(2026, 12, 28), 14);
        Eq(3L, s.TotalCalls);
        Eq(2L, s.SuccessCalls);
        Eq(1L, s.FailedCalls);
        Assert(Math.Abs(s.HitRate - 2.0 / 3.0) < 1e-6, "hit rate = success / total");
        Eq(240L, s.TotalInputChars);
        Eq(180L, s.TotalOutputChars);
        Assert(Math.Abs(s.OutputInputRatio - 0.75) < 1e-6, "output/input ratio");
        Eq(2300L / 3, s.AvgDurationMs);
        Eq(2L, s.TotalSuggestions);
        Eq(1L, s.TotalApplied);
        Assert(Math.Abs(s.AdoptionRate - 0.5) < 1e-6, "adoption rate");
        Eq(3, s.Modes.Count);
        Assert(s.Modes.Any(m => m.Mode == AiUsage.ModeReview && m.Label == "审核病历" && m.Calls == 1), "review mode stat");
        Assert(s.Modes.Any(m => m.Mode == AiUsage.ModeChat && m.Label == "病历问答" && m.Calls == 1), "chat mode stat");
        Eq(14, s.Daily.Count);
        Eq(1L, s.Daily[12].Count);
        Eq(2L, s.Daily[13].Count);
        Eq("12/28", s.Daily[13].Label);
        Eq(2, s.Templates.Count);
        Eq("内科通用", s.Templates[0].Name);
        Eq(2L, s.Templates[0].Calls);
        var empty = AiUsage.Summarize(new AiUsageDoc(), new DateTime(2026, 12, 28), 14);
        Eq(0L, empty.TotalCalls);
        Eq(0.0, empty.HitRate);
        Eq(14, empty.Daily.Count);
    }

    private static void AiUsageDeviceSyncTests()
    {
        var doc = AiUsage.EnsureDevice(new AiUsageDoc(), "dev-win", "MyPC", "windows", "2026-12-28T10:00:00.000Z");
        Eq("dev-win", doc.DeviceId);
        Eq(1, doc.Devices.Count);
        Eq(0L, doc.Devices["dev-win"].TotalCalls);
        doc = AiUsage.Record(doc, AiUsage.ModeReview, "内科通用", 100, 50, true, 1000, 2, "2026-12-28", "2026-12-28T10:01:00.000Z");
        doc = AiUsage.RecordApplied(doc, 1, "2026-12-28T10:02:00.000Z");
        Eq(1L, doc.Devices["dev-win"].TotalCalls);
        Eq(1L, doc.Devices["dev-win"].TotalApplied);
        Eq("2026-12-28T10:02:00.000Z", doc.Devices["dev-win"].UpdatedAt);

        var remoteAndroid = new AiUsageDevice
        {
            Id = "dev-android", Name = "Xiaomi 14", Platform = "android", UpdatedAt = "2026-12-28T11:00:00.000Z",
            TotalCalls = 3, SuccessCalls = 2, FailedCalls = 1, TotalInputChars = 300, TotalOutputChars = 150,
            TotalDurationMs = 3000, TotalSuggestions = 1, TotalApplied = 1,
            ModeUsage = new() { [AiUsage.ModeConsult] = new AiModeUsage { Calls = 3, Success = 2, Failed = 1, InputChars = 300, OutputChars = 150, DurationMs = 3000, Suggestions = 1 } },
            TemplateUsage = new() { ["心血管内科"] = 3 },
            DailyCounts = new() { ["2026-12-28"] = 3 },
        };
        var merged = AiUsage.MergeForSync(doc, new[] { remoteAndroid }, "2026-12-28T12:00:00.000Z");
        Eq(2, merged.Devices.Count);
        Eq(1L, merged.Devices["dev-win"].TotalCalls);
        Eq(3L, merged.Devices["dev-android"].TotalCalls);
        Eq("dev-android", merged.Devices["dev-android"].Id);

        var summary = AiUsage.Summarize(merged, new DateTime(2026, 12, 28), 14);
        Eq(4L, summary.TotalCalls);
        Eq(3L, summary.SuccessCalls);
        Eq(1L, summary.FailedCalls);
        Assert(Math.Abs(summary.HitRate - 0.75) < 1e-6, "hit rate aggregates devices");
        Eq(400L, summary.TotalInputChars);
        Eq(200L, summary.TotalOutputChars);
        Assert(Math.Abs(summary.OutputInputRatio - 0.5) < 1e-6, "io ratio aggregates devices");
        Eq(1000L, summary.AvgDurationMs);
        Eq(4000L, summary.TotalDurationMs);
        Eq(3L, summary.TotalSuggestions);
        Eq(2L, summary.TotalApplied);
        Eq(2, summary.Devices.Count);
        Eq("dev-android", summary.Devices[0].Id);
        Eq("Xiaomi 14", summary.Devices[0].Name);
        Eq("Android", summary.Devices[0].PlatformLabel);
        Assert(!summary.Devices[0].IsLocal, "peer device not local");
        Eq(3L, summary.Devices[0].Calls);
        Eq("2026-12-28", summary.Devices[0].LastActiveDate);
        Eq("dev-win", summary.Devices[1].Id);
        Eq("MyPC", summary.Devices[1].Name);
        Eq("Windows", summary.Devices[1].PlatformLabel);
        Assert(summary.Devices[1].IsLocal, "local device flagged");
        Eq(1L, summary.Devices[1].Calls);
        Assert(summary.Modes.Any(m => m.Mode == AiUsage.ModeReview && m.Calls == 1), "review mode aggregated");
        Assert(summary.Modes.Any(m => m.Mode == AiUsage.ModeConsult && m.Calls == 3), "consult mode aggregated");
        Assert(summary.Templates.Any(t => t.Name == "心血管内科" && t.Calls == 3), "templates aggregated");
        Eq(4L, summary.Daily.Last().Count);

        var staleOwn = new AiUsageDevice
        {
            Id = "dev-win", Name = "Old", Platform = "windows", UpdatedAt = "2026-12-28T13:00:00.000Z", TotalCalls = 99,
        };
        var mergedStaleOwn = AiUsage.MergeForSync(merged, new[] { staleOwn }, "2026-12-28T14:00:00.000Z");
        Eq(1L, mergedStaleOwn.Devices["dev-win"].TotalCalls);
        Eq("MyPC", mergedStaleOwn.Devices["dev-win"].Name);

        var newerAndroid = new AiUsageDevice
        {
            Id = remoteAndroid.Id, Name = remoteAndroid.Name, Platform = remoteAndroid.Platform,
            UpdatedAt = "2026-12-28T13:00:00.000Z", TotalCalls = 5,
        };
        var mergedNewer = AiUsage.MergeForSync(merged, new[] { newerAndroid }, "2026-12-28T14:00:00.000Z");
        Eq(5L, mergedNewer.Devices["dev-android"].TotalCalls);
        var olderAndroid = new AiUsageDevice
        {
            Id = remoteAndroid.Id, Name = remoteAndroid.Name, Platform = remoteAndroid.Platform,
            UpdatedAt = "2026-12-28T09:00:00.000Z", TotalCalls = 1,
        };
        var mergedOlder = AiUsage.MergeForSync(mergedNewer, new[] { olderAndroid }, "2026-12-28T14:00:00.000Z");
        Eq(5L, mergedOlder.Devices["dev-android"].TotalCalls);

        var next = AiUsage.Record(merged, AiUsage.ModeChat, "内科通用", 10, 20, true, 500, 0, "2026-12-28", "2026-12-28T15:00:00.000Z");
        Eq(2L, next.Devices["dev-win"].TotalCalls);
        Eq("2026-12-28T15:00:00.000Z", next.Devices["dev-win"].UpdatedAt);
        Eq(3L, next.Devices["dev-android"].TotalCalls);
        Eq(5L, AiUsage.Summarize(next, new DateTime(2026, 12, 28), 14).TotalCalls);

        var envelope = new AiUsageSyncEnvelope { UpdatedAt = "2026-12-28T16:00:00.000Z", Devices = merged.Devices.Values.ToList() };
        var json = AppJson.Serialize(envelope);
        var parsed = SyncService.ParseAiUsage(json);
        Eq(2, parsed.Devices.Count);
        Eq(AiUsage.KindAiUsage, parsed.Kind);
        Eq(3L, parsed.Devices.First(d => d.Id == "dev-android").TotalCalls);
        Eq(0, SyncService.ParseAiUsage("").Devices.Count);
        var bad = false;
        try { SyncService.ParseAiUsage("{\"kind\":\"other\",\"devices\":[]} "); } catch (SyncException) { bad = true; }
        Assert(bad, "wrong ai-usage.json kind rejected");
    }

    private static void SyncTombstoneTests()
    {
        var recA = BaseRecord("general_internal");
        recA.Id = "a"; recA.UpdatedAt = "2026-12-27T01:00:00.000Z";
        var tombA = new DeletedRecord { Id = "a", DeletedAt = "2026-12-27T03:00:00.000Z" };

        // Local deletion uploads tombstone and removes the stale remote record from records.json.
        var m1 = SyncLogic.MergeRecordsWithDeletions(new List<CaseRecord>(), new[] { recA }, new[] { tombA }, Array.Empty<DeletedRecord>());
        Eq(0, m1.Merged.Count);
        Eq(1, m1.RemoteDeletedRemoved);
        Eq(1, m1.MergedDeleted.Count);
        Assert(m1.Changed && m1.TombstonesChanged, "local deletion marks records + deleted files changed");

        // Another device syncs: cloud tombstone removes its local old copy and is not downloaded back.
        var m2 = SyncLogic.MergeRecordsWithDeletions(new[] { recA }, Array.Empty<CaseRecord>(), Array.Empty<DeletedRecord>(), new[] { tombA });
        Eq(0, m2.Merged.Count);
        Eq(1, m2.DeletedApplied);
        Eq(1, m2.MergedDeleted.Count);
        Assert(!m2.TombstonesChanged, "remote tombstone already up to date");

        // Sync again on the deleting device: old cloud record cannot resurrect.
        var m2b = SyncLogic.MergeRecordsWithDeletions(new List<CaseRecord>(), new[] { recA }, new[] { tombA }, new[] { tombA });
        Eq(0, m2b.Merged.Count);
        Eq(1, m2b.RemoteDeletedRemoved);
        Eq(1, m2b.MergedDeleted.Count);

        // A record newer than the deletion wins and clears the tombstone.
        var newer = BaseRecord("general_internal");
        newer.Id = "a"; newer.UpdatedAt = "2026-12-27T04:00:00.000Z";
        var m3 = SyncLogic.MergeRecordsWithDeletions(new[] { newer }, Array.Empty<CaseRecord>(), new[] { tombA }, new[] { tombA });
        Eq(1, m3.Merged.Count);
        Eq(0, m3.MergedDeleted.Count);
        Eq(0, m3.DeletedApplied);
        Assert(m3.TombstonesChanged, "newer record clears tombstone");

        // DeletedEnvelope JSON round-trip and wrong-kind rejection.
        var json = AppJson.Serialize(new DeletedEnvelope { UpdatedAt = "2026-12-27T03:00:00.000Z", Deleted = new List<DeletedRecord> { tombA } });
        var parsed = SyncService.ParseDeleted(json);
        Eq(1, parsed.Count);
        Eq("a", parsed[0].Id);
        Eq("2026-12-27T03:00:00.000Z", parsed[0].DeletedAt);
        Eq(0, SyncService.ParseDeleted("").Count);
        var bad = false;
        try { SyncService.ParseDeleted("{\"kind\":\"other\",\"deleted\":[]}"); } catch (SyncException) { bad = true; }
        Assert(bad, "wrong deleted.json kind rejected");
        Eq(0, SyncService.ParseRecords("{\"kind\":\"easycase.backup\",\"schemaVersion\":1,\"records\":[]}").Count);
    }

    private static void LogRedactorTests()
    {
        var raw = """
            action=ai_run apiKey=sk-1234567890abcdef password=hunter2 token: abcdef123456
            Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.signature123
            url=https://user:pass123@example.com/path?token=secret123&ok=1
            {"patientName":"张三","phone":"13812345678","note":"保留"}
            姓名：王小明 手机号：13900001111 身份证号：110101199001011234 邮箱 test.patient@example.com
            https://example.com/?X-Amz-Signature=abc123&Expires=60
            """;
        var safe = LogRedactor.Sanitize(raw);
        foreach (var secret in new[]
        {
            "sk-1234567890abcdef", "hunter2", "abcdef123456", "eyJhbGciOiJIUzI1NiJ9", "pass123", "secret123",
            "张三", "13812345678", "王小明", "13900001111", "110101199001011234", "test.patient@example.com", "abc123",
        })
            Assert(!safe.Contains(secret), "sensitive value leaked: " + secret + " -> " + safe);
        Assert(safe.Contains("ok=1"), "non-sensitive query param preserved");
        Assert(safe.Contains("保留"), "non-sensitive JSON value preserved");
        Assert(safe.Contains("user:***@example.com"), "url userinfo masked");
        Assert(safe.Contains("t***@example.com"), "email masked");
        var truncated = LogRedactor.Sanitize(new string('x', 3000));
        Assert(truncated.Contains("已截断"), "long message truncated");
        Eq("", LogRedactor.Sanitize(null));
        Eq("a123…56z9", LogRedactor.ShortId("a123456z9"));
        Eq("***", LogRedactor.ShortId("short"));
    }
}

internal static class QrSettingsTestExtensions
{
    public static string ThemeMode(this QrSettingsData s) => s.Tm;
}
