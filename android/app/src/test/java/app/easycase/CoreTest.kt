package app.easycase

import app.easycase.core.AiParser
import app.easycase.core.AiPrompts
import app.easycase.core.AiModeUsage
import app.easycase.core.AiUsage
import app.easycase.core.AiUsageDevice
import app.easycase.core.AiUsageDoc
import app.easycase.core.AiUsageSyncEnvelope
import app.easycase.core.AppearanceOptions
import app.easycase.core.NavLabels
import app.easycase.core.OledSupport
import app.easycase.core.ConsultLog
import app.easycase.core.ConsultTargets
import app.easycase.core.CustomModules
import app.easycase.core.DocBlock
import app.easycase.core.LogRedactor
import app.easycase.core.MedicalDocumentBuilder
import app.easycase.core.OcrPresets
import app.easycase.core.OnlineRecordsLogic
import app.easycase.core.QrPayload
import app.easycase.core.QrSettingsData
import app.easycase.core.QrSync
import app.easycase.core.RecordEngine
import app.easycase.core.ScienceText
import app.easycase.core.SyncLogic
import app.easycase.core.SyncService
import app.easycase.core.VoicePresets
import app.easycase.core.appendDictation
import app.easycase.data.AiSettings
import app.easycase.data.AppJson
import app.easycase.data.CaseRecord
import app.easycase.data.Catalog
import app.easycase.data.ConsultEntry
import app.easycase.data.DeletedEnvelope
import app.easycase.data.DeletedRecord
import app.easycase.data.FieldDef
import app.easycase.data.PatientInfo
import app.easycase.data.SectionDef
import app.easycase.data.SyncSettingsDoc
import app.easycase.data.SyncableSettings
import app.easycase.data.Template
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

class CoreTest {
    private val catalog: Catalog by lazy { loadCatalog() }

    private fun loadCatalog(): Catalog {
        val candidates = listOf(
            "../shared/catalog/catalog.json",
            "../../shared/catalog/catalog.json",
            "shared/catalog/catalog.json",
        )
        val file = candidates.map { File(it) }.firstOrNull { it.exists() }
            ?: error("catalog.json not found (cwd=${File(".").absolutePath})")
        return AppJson.decodeFromString(Catalog.serializer(), file.readText(Charsets.UTF_8))
    }

    private fun template(id: String): Template = catalog.templates.first { it.id == id }

    private fun baseRecord(templateId: String, gender: String = "male"): CaseRecord {
        val tpl = template(templateId)
        return CaseRecord(
            id = "test-id",
            templateId = tpl.id,
            templateName = tpl.name,
            patient = PatientInfo(name = "测试患者", gender = gender, age = "45", ageUnit = "year"),
        )
    }

    @Test
    fun catalogHasTwelveValidTemplates() {
        assertEquals(12, catalog.templates.size)
        assertEquals(12, catalog.templates.map { it.id }.toSet().size)
        assertTrue(catalog.templates.any { it.id == "pediatrics" && it.defaultGender == null })
        assertEquals("female", template("gynecology").defaultGender)
        assertEquals("female", template("obstetrics").defaultGender)
        assertTrue(catalog.aiPresets.size >= 4)
        assertTrue(catalog.hpiGuide.size == 5)
        catalog.templates.forEach { tpl ->
            val ids = RecordEngine.allFields(tpl).map { it.id }
            assertEquals("duplicate field ids in ${tpl.id}", ids.size, ids.toSet().size)
            assertTrue("${tpl.id} should have hpi.story", "hpi.story" in ids)
            assertTrue("${tpl.id} should have checklist", tpl.checklist.size >= 10)
            assertTrue("${tpl.id} should have differentials", tpl.differentials.size >= 4)
            assertTrue("${tpl.id} hpi suggestions should use {{num}}", tpl.hpiSuggestions.any { RecordEngine.hasNumToken(it) })
            assertTrue("${tpl.id} placeholders should be clean", RecordEngine.displayTemplate(tpl.hpiSuggestions.first { RecordEngine.hasNumToken(it) }).contains("（数字）"))
        }
    }

    @Test
    fun composeHpiFromGuide() {
        val values = mapOf(
            RecordEngine.GUIDE_ONSET to "3天前受凉后",
            RecordEngine.GUIDE_MAIN to "出现发热，体温最高39.0℃",
            RecordEngine.GUIDE_ASSOCIATED to "伴咳嗽、咳痰，无胸痛",
            RecordEngine.GUIDE_TREATMENT to "曾口服布洛芬，体温可暂时下降",
            RecordEngine.GUIDE_GENERAL to "发病以来精神、食欲可，大小便正常",
        )
        val text = RecordEngine.composeHpi(values)
        assertEquals(
            "患者3天前受凉后，出现发热，体温最高39.0℃。伴咳嗽、咳痰，无胸痛。曾口服布洛芬，体温可暂时下降。发病以来精神、食欲可，大小便正常。",
            text,
        )
        assertEquals("", RecordEngine.composeHpi(emptyMap()))
        assertEquals("患者2小时前，突发胸痛。", RecordEngine.composeHpi(mapOf(
            RecordEngine.GUIDE_ONSET to "患者2小时前",
            RecordEngine.GUIDE_MAIN to "突发胸痛。",
        )))
    }

    @Test
    fun computedBmiAndSuggestions() {
        val values = mapOf("vitals.height" to "170", "vitals.weight" to "65")
        assertEquals("22.5", RecordEngine.computedValue(template("cardiology").sections.first { it.id == "vitals" }.fields.first { it.id == "vitals.bmi" }, values))
        val cardio = template("cardiology")
        val bmiField = RecordEngine.fieldMap(cardio).getValue("vitals.bmi")
        assertEquals("22.5 kg/m²", RecordEngine.computedDisplay(bmiField, values))
        assertEquals("—", RecordEngine.computedDisplay(bmiField, mapOf("vitals.height" to "170")))
        assertEquals("—", RecordEngine.computedDisplay(bmiField, mapOf("vitals.height" to "999", "vitals.weight" to "65")))

        val lung = RecordEngine.fieldMap(cardio).getValue("pe.lungs")
        val normal = lung.normal!!
        assertEquals("双肺呼吸音粗", RecordEngine.applySuggestion(lung, normal, "双肺呼吸音粗"))
        assertEquals("双肺呼吸音清。双肺呼吸音粗", RecordEngine.applySuggestion(lung, "双肺呼吸音清。", "双肺呼吸音粗"))
        assertEquals("双肺呼吸音粗；可闻及湿性啰音", RecordEngine.applySuggestion(lung, "双肺呼吸音粗", "可闻及湿性啰音"))
        val chief = RecordEngine.fieldMap(cardio).getValue("chief.complaint")
        assertEquals("胸痛2小时", RecordEngine.applySuggestion(chief, "胸痛", "胸痛2小时"))
    }

    @Test
    fun progressIncludesPatientBasicsAndSkipsFemaleOnlyForMale() {
        val cardio = template("cardiology")
        val empty = CaseRecord()
        val p0 = RecordEngine.progress(empty, cardio)
        assertEquals(3 + RecordEngine.allFields(cardio).count { it.required && it.appliesTo != "female" }, p0.requiredTotal)
        assertEquals(0, p0.requiredDone)
        assertEquals(0, p0.percent)

        val male = baseRecord("cardiology", "male")
        val pMale = RecordEngine.progress(male, cardio)
        val female = baseRecord("cardiology", "female")
        val pFemale = RecordEngine.progress(female, cardio)
        assertEquals(pMale.requiredTotal + 1, pFemale.requiredTotal) // repro.menstrual applies only to female
        assertEquals(3, pMale.requiredDone)

        val maleReport = RecordEngine.localReport(male, cardio, catalog)
        assertTrue(maleReport.issues.none { it.fieldId == "repro.menstrual" })
        val femaleReport = RecordEngine.localReport(female, cardio, catalog)
        assertTrue(femaleReport.issues.any { it.fieldId == "repro.menstrual" })
    }

    @Test
    fun localReviewReachesFullScoreWhenComplete() {
        val cardio = template("cardiology")
        val record = baseRecord("cardiology", "female").copy(
            values = mapOf(
                "chief.complaint" to "胸痛2小时",
                "hpi.story" to "患者2小时前情绪激动时突发胸骨后压榨样疼痛，持续不缓解，伴大汗、恶心，无呕吐、晕厥，曾自服硝酸甘油1片无效，发病以来精神差，未进食，大小便正常，体重无明显变化。",
                "aux.results" to "暂缺",
            ),
            checklist = cardio.checklist.associate { it.id to true },
        )
        val values = record.values.toMutableMap()
        for (field in RecordEngine.allFields(cardio)) {
            if (field.type == "computed" || values.containsKey(field.id) || !field.required) continue
            values[field.id] = when {
                field.normal != null -> field.normal
                field.type == "multi" -> field.options.last()
                field.type == "select" -> field.options.first()
                field.type == "number" -> "10"
                field.type == "date" -> "2026-12-27"
                else -> if (field.id.startsWith("diag.") || field.id.startsWith("plan.")) "已填写足够长度的诊疗计划与依据内容用于测试。" else "已填写"
            }
        }
        val full = record.copy(values = values)
        val progress = RecordEngine.progress(full, cardio)
        assertEquals(progress.requiredTotal, progress.requiredDone)
        assertEquals(100, progress.percent)
        val report = RecordEngine.localReport(full, cardio, catalog)
        assertEquals(100, report.score)
        // "10" for vitals triggers out-of-range warnings, so no missing-field warnings should remain
        assertTrue(report.issues.none { it.title.startsWith("未填写") })
    }

    @Test
    fun missingRequiredFieldsAreReported() {
        val cardio = template("cardiology")
        val report = RecordEngine.localReport(CaseRecord(), cardio, catalog)
        assertTrue(report.issues.any { it.fieldId == "patient.name" && it.title == "未填写：患者姓名" })
        assertTrue(report.issues.any { it.fieldId == "patient.gender" })
        assertTrue(report.issues.any { it.fieldId == "chief.complaint" })
        assertTrue(report.issues.any { it.fieldId == "hpi.story" })
        assertTrue(report.issues.any { it.fieldId == "aux.results" })
        assertEquals(0, report.score)
        assertTrue(report.differentials.isNotEmpty())
    }

    @Test
    fun redFlagsRespectNegationAndRequirements() {
        val cardio = template("cardiology")
        val positive = baseRecord("cardiology").copy(values = mapOf("chief.complaint" to "胸痛2小时", "hpi.story" to "伴大汗，持续2小时不缓解"))
        val flags = RecordEngine.matchRedFlags(positive, cardio)
        assertTrue(flags.any { it.contains("急性冠脉综合征") })
        assertTrue(flags.any { it.contains("持续时间较长") })

        val negative = baseRecord("cardiology").copy(values = mapOf("chief.complaint" to "胸痛2小时", "hpi.story" to "无大汗，无恶心呕吐，无呼吸困难，无晕厥"))
        assertTrue(RecordEngine.matchRedFlags(negative, cardio).isEmpty())

        val resp = template("respiratory")
        val reqMissing = baseRecord("respiratory").copy(values = mapOf("hpi.story" to "胸痛2小时，无呼吸困难，无咯血"))
        assertTrue(RecordEngine.matchRedFlags(reqMissing, resp).none { it.contains("肺栓塞") })
        val reqHit = baseRecord("respiratory").copy(values = mapOf("hpi.story" to "胸痛伴呼吸困难2小时，咯血1次"))
        assertTrue(RecordEngine.matchRedFlags(reqHit, resp).any { it.contains("肺栓塞") })

        val neuro = template("neurology")
        val stroke = baseRecord("neurology").copy(values = mapOf("hpi.story" to "突发右侧肢体无力伴言语不清2小时，无抽搐"))
        val neuroFlags = RecordEngine.matchRedFlags(stroke, neuro)
        assertTrue(neuroFlags.any { it.contains("脑卒中") })
        assertTrue(neuroFlags.none { it.contains("癫痫持续状态") })
    }

    @Test
    fun vitalAlertsAndAbnormalWarnings() {
        val cardio = template("cardiology")
        val record = baseRecord("cardiology").copy(
            values = mapOf("vitals.spo2" to "88", "vitals.sbp" to "200", "vitals.dbp" to "120", "vitals.pulse" to "130")
        )
        val report = RecordEngine.localReport(record, cardio, catalog)
        assertTrue(report.redFlags.any { it.startsWith("SpO₂ < 90%") })
        assertTrue(report.redFlags.any { it.contains("血压显著升高") })
        assertTrue(report.redFlags.any { it.contains("脉搏异常") })
        assertTrue(report.issues.any { it.fieldId == "vitals.spo2" && it.severity == "warning" && it.title.contains("异常") })
        assertTrue(report.issues.any { it.severity == "critical" && it.message.startsWith("SpO₂ < 90%") })
        assertTrue(report.score > 0)
    }

    @Test
    fun exportFormatAndRoundTrip() {
        val cardio = template("cardiology")
        val record = baseRecord("cardiology", "male").copy(
            values = mapOf(
                "chief.complaint" to "胸痛2小时",
                "hpi.story" to "患者2小时前突发胸痛。",
                "vitals.temp" to "36.5", "vitals.pulse" to "80", "vitals.resp" to "18",
                "vitals.sbp" to "120", "vitals.dbp" to "80", "vitals.spo2" to "98",
                "vitals.height" to "170", "vitals.weight" to "65",
            )
        )
        val text = RecordEngine.formatText(record, cardio, catalog)
        assertTrue(text.contains("入 院 记 录"))
        assertTrue(text.contains("主诉：胸痛2小时"))
        assertTrue(text.contains("BP 120/80mmHg"))
        assertTrue(text.contains("BMI 22.5 kg/m²"))
        assertTrue(text.contains("（未填写）"))
        assertFalse(text.contains("月经史"))

        val json = RecordEngine.exportRecordJson(record)
        val parsed = RecordEngine.parseImport(json)
        assertEquals(1, parsed.size)
        assertEquals(record.id, parsed.first().id)
        assertEquals("胸痛2小时", parsed.first().values["chief.complaint"])

        val ob = template("obstetrics")
        val obRecord = baseRecord("obstetrics", "female").copy(id = "ob-id", templateId = ob.id, templateName = ob.name, values = mapOf("ob.lmp" to "2026-03-20"))
        val backup = RecordEngine.exportBackupJson(listOf(record, obRecord))
        val restored = RecordEngine.parseImport(backup)
        assertEquals(2, restored.size)
        assertEquals("2026-03-20", restored.first { it.id == "ob-id" }.values["ob.lmp"])
        // Raw record object is also accepted
        assertEquals(1, RecordEngine.parseImport(AppJson.encodeToString(CaseRecord.serializer(), record)).size)
    }

    @Test
    fun aiPromptOmitsIdentityAndParsesJson() {
        val cardio = template("cardiology")
        val record = baseRecord("cardiology", "female").copy(
            patient = PatientInfo(
                name = "张三秘密姓名", gender = "female", age = "58", ageUnit = "year",
                occupation = "教师", birthPlace = "秘密出生地", address = "秘密住址路1号",
                institution = "某附属医院", ward = "心内一病区", bedNo = "12床", recorder = "李四记录者",
            ),
            values = mapOf("chief.complaint" to "胸痛2小时", "hpi.story" to "突发胸痛伴大汗。"),
        )
        val messages = AiPrompts.reviewMessages(cardio, record, catalog)
        assertEquals(2, messages.size)
        val all = messages.joinToString(" | ") { it.content }
        listOf("张三秘密姓名", "秘密出生地", "秘密住址路1号", "某附属医院", "心内一病区", "12床", "李四记录者").forEach {
            assertFalse("prompt must not contain identity: $it", all.contains(it))
        }
        assertTrue(all.contains("胸痛2小时"))
        assertTrue(all.contains("女"))
        assertTrue(all.contains(cardio.aiFocus))

        val complete = AiPrompts.completeMessages(cardio, record, catalog)
        assertTrue(complete.last().content.contains("待补全字段"))
        assertTrue(complete.last().content.contains("past.allergy"))
        val polish = AiPrompts.polishMessages(cardio, record, catalog)
        assertTrue(polish.last().content.contains("hpi.story"))
        val chat = AiPrompts.chatMessages(cardio, record, catalog, listOf(app.easycase.data.ChatTurn("user", "还缺什么？")))
        assertTrue(chat.first().content.contains("胸痛2小时"))
        assertEquals("user", chat.last().role)

        val reviewJson = """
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
        """.trimIndent()
        val report = AiParser.parse(reviewJson, AiPrompts.MODE_REVIEW, cardio)
        assertEquals(86, report.score)
        assertEquals("ai", report.source)
        assertEquals(3, report.issues.size)
        assertEquals("critical", report.issues[0].severity)
        assertEquals("hpi", report.issues[0].sectionId)
        assertEquals("", report.issues[1].fieldId)
        assertTrue(report.patches.isEmpty())
        assertTrue(report.redFlags.single().contains("ACS"))
        assertTrue(report.differentials.single().contains("ACS") && report.differentials.single().contains("支持"))
        assertEquals("胸痛是否向肩背部放射？", report.questions.single())

        val completeJson = """
            {"score": 0, "summary": "补全了 2 项，1 项无效。", "questions": ["过敏史需核实"],
             "patches": [
               {"fieldId": "past.allergy", "value": "【待核实】有无食物及药物过敏史", "reason": "病历未记录", "confidence": "low"},
               {"fieldId": "hpi.story", "value": "改写后的完整现病史", "reason": "条理更清晰", "confidence": "high"},
               {"fieldId": "vitals.bmi", "value": "22.5", "reason": "计算字段", "confidence": "high"},
               {"fieldId": "unknown.id", "value": "x"},
               {"fieldId": "past.allergy", "value": "重复字段"}
             ]}
        """.trimIndent()
        val completed = AiParser.parse(completeJson, AiPrompts.MODE_COMPLETE, cardio)
        assertEquals(2, completed.patches.size)
        assertEquals("past.allergy", completed.patches[0].fieldId)
        assertEquals("既往史", completed.patches[0].sectionTitle)
        assertEquals("食物及药物过敏史", completed.patches[0].label)
        assertEquals("low", completed.patches[0].confidence)
        assertEquals("high", completed.patches[1].confidence)
        assertEquals(0, completed.score)

        val raw = AiParser.parse("这里不是 JSON，只是一段审核意见。", AiPrompts.MODE_REVIEW, cardio)
        assertEquals("ai", raw.source)
        assertTrue(raw.summary.contains("审核意见"))
        assertTrue(raw.issues.isEmpty())
    }

    @Test
    fun aiSettingsDefaultsAndImportErrors() {
        val defaults = AiSettings()
        assertEquals("deepseek", defaults.presetId)
        assertTrue(defaults.baseUrl.startsWith("https://"))
        var failed = false
        try {
            RecordEngine.parseImport("not json")
        } catch (e: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)
        assertTrue(runCatching { RecordEngine.parseImport("{\"foo\":1}") }.isFailure)
    }

    @Test
    fun standardDocumentBlocksAndOcrPrompt() {
        val cardio = template("cardiology")
        val record = baseRecord("cardiology", "female").copy(
            values = mapOf(
                "chief.complaint" to "胸痛2小时",
                "hpi.story" to "患者2小时前情绪激动时突发胸骨后压榨样疼痛，伴大汗。",
                "vitals.temp" to "36.5", "vitals.pulse" to "82", "vitals.resp" to "18",
                "vitals.sbp" to "128", "vitals.dbp" to "78", "vitals.spo2" to "98",
                "vitals.height" to "165", "vitals.weight" to "60",
                "diag.primary" to "1. 急性冠脉综合征",
            )
        )
        val doc = MedicalDocumentBuilder.build(record, cardio, catalog)
        assertEquals("测试患者", doc.patientName)
        val title = doc.blocks.first() as DocBlock.Title
        assertEquals("入 院 记 录", title.title)
        assertEquals("", title.subtitle)
        val grid = doc.blocks.filterIsInstance<DocBlock.InfoGrid>().single()
        assertEquals(8, grid.rows.size)
        assertEquals("姓　　名：测试患者", grid.rows[0].first)
        assertTrue(grid.rows[0].second.startsWith("入院日期："))
        assertTrue(grid.rows[3].first.contains("民　　族："))
        assertTrue(grid.rows[4].second.startsWith("科室/病区："))
        assertTrue(grid.rows[5].second.startsWith("床　　号："))
        val inlines = doc.blocks.filterIsInstance<DocBlock.Inline>()
        assertEquals("主诉", inlines.first().title)
        assertEquals("胸痛2小时", inlines.first().text)
        val sections = doc.blocks.filterIsInstance<DocBlock.Section>().map { it.title }
        assertEquals(listOf("体格检查", "专科情况", "辅助检查"), sections)
        val vitals = doc.blocks.filterIsInstance<DocBlock.Vitals>().single()
        assertTrue(vitals.rows.size >= 2)
        val cells = vitals.rows.flatten()
        assertTrue(cells.any { it.first == "体温（T）" && it.second == "36.5℃" })
        assertTrue(cells.any { it.first == "脉搏（P）" && it.second == "82次/分" })
        assertTrue(cells.any { it.first == "呼吸（R）" && it.second == "18次/分" })
        assertTrue(cells.any { it.first == "血压（BP）" && it.second == "128/78mmHg" })
        assertTrue(cells.any { it.first == "血氧饱和度（SpO₂）" && it.second == "98%" })
        assertTrue(cells.any { it.first == "BMI" && it.second == "22.0kg/m²" })
        assertTrue(inlines.any { it.title == "现病史" })
        assertTrue(inlines.any { it.title == "既往史" })
        val inlineTitles = inlines.map { it.title }
        val primaryInlineIdx = inlineTitles.indexOf("初步诊断")
        val basisInlineIdx = inlineTitles.indexOf("诊断依据")
        assertTrue(primaryInlineIdx >= 0 && basisInlineIdx > primaryInlineIdx)
        assertTrue(inlines.any { it.title == "诊断依据" && it.text == "（未填写）" })
        assertTrue(inlines.any { it.title == "诊疗计划" })
        val right = doc.blocks.filterIsInstance<DocBlock.Right>().single()
        assertEquals("初步诊断", right.prefix)
        assertTrue(right.text.contains("急性冠脉综合征"))
        val planBlockIdx = doc.blocks.indexOfFirst { it is DocBlock.Inline && it.title == "诊疗计划" }
        val rightIdx = doc.blocks.indexOfFirst { it is DocBlock.Right }
        val signIdx = doc.blocks.indexOfFirst { it is DocBlock.Sign }
        assertTrue(planBlockIdx >= 0 && rightIdx > planBlockIdx && signIdx > rightIdx)
        assertTrue(doc.blocks.filterIsInstance<DocBlock.Para>().any { it.prefix == "心脏听诊：" })
        assertTrue(doc.blocks.filterIsInstance<DocBlock.Para>().any { it.text == "（未填写）" })
        val signs = doc.blocks.filterIsInstance<DocBlock.Sign>()
        assertEquals(2, signs.size)
        assertTrue(signs[0].text.startsWith("医师签名："))
        assertTrue(signs[1].text.startsWith("日期：") && signs[1].text.contains("年"))

        val maleDoc = MedicalDocumentBuilder.build(baseRecord("cardiology", "male"), cardio, catalog)
        assertFalse(maleDoc.blocks.filterIsInstance<DocBlock.Inline>().any { it.title.contains("月经史") })
        assertTrue(maleDoc.blocks.filterIsInstance<DocBlock.Inline>().any { it.title == "婚育史" })

        val ocrText = "主诉：咳嗽咳痰3天。现病史：3天前受凉后出现咳嗽，咳黄痰。查体：T 37.8℃，双肺呼吸音粗。"
        val messages = AiPrompts.ocrMessages(cardio, record, catalog, ocrText)
        assertEquals(2, messages.size)
        assertTrue(messages.last().content.contains("OCR 识别文字"))
        assertTrue(messages.last().content.contains("咳嗽咳痰3天"))
        assertFalse(messages.joinToString(" | ") { it.content }.contains("测试患者"))
        val parsed = AiParser.parse(
            """{"summary":"已整理","patches":[{"fieldId":"hpi.story","value":"患者3天前受凉后出现咳嗽、咳黄痰。","reason":"来自 OCR 现病史","confidence":"high"}]}""",
            AiPrompts.MODE_OCR, cardio
        )
        assertEquals(1, parsed.patches.size)
        assertEquals("hpi.story", parsed.patches.first().fieldId)
        assertTrue(parsed.patches.first().value.contains("咳黄痰"))
    }

    @Test
    fun guidedHpiNumericDurationAndInternalKeys() {
        val composed = RecordEngine.composeHpi(
            mapOf(
                RecordEngine.GUIDE_ONSET_NUM to "3",
                RecordEngine.GUIDE_ONSET_UNIT to "天",
                RecordEngine.GUIDE_ONSET to "受凉后出现发热、咳嗽",
                RecordEngine.GUIDE_MAIN to "体温最高39.0℃，伴咳黄痰",
                RecordEngine.GUIDE_GENERAL to "精神、食欲欠佳，大小便正常",
            )
        )
        assertTrue(composed.startsWith("患者3天前，受凉后出现发热、咳嗽"))
        assertTrue(composed.contains("体温最高39.0℃"))
        val unitOnly = RecordEngine.composeHpi(mapOf(RecordEngine.GUIDE_ONSET_NUM to "2", RecordEngine.GUIDE_ONSET_UNIT to "小时"))
        assertEquals("患者2小时前。", unitOnly)
        val legacy = RecordEngine.composeHpi(mapOf(RecordEngine.GUIDE_ONSET to "3天前受凉后"))
        assertEquals("患者3天前受凉后。", legacy)

        val rec = baseRecord("general_internal").copy(
            values = mapOf(
                "past.allergy" to "否认药物过敏",
                "_consult.log" to ConsultLog.encode(listOf(ConsultEntry("胸痛性质？", "压榨样胸痛伴大汗"))),
            )
        )
        val evidence = RecordEngine.evidenceText(rec)
        assertTrue(evidence.contains("否认药物过敏"))
        assertFalse(evidence.contains("压榨样") || evidence.contains("_consult"))
        val tpl = template("general_internal")
        val rule = tpl.redFlags.firstOrNull { r -> r.keywords.any { "大汗" in it } || r.keywords.any { "胸痛" in it } }
        if (rule != null) {
            assertFalse(RecordEngine.matchRedFlags(rec, tpl).any { it == rule.message })
        }

        val template = "患者于{{num}}天前无诱因出现，持续{{num}}小时后加重"
        assertTrue(RecordEngine.hasNumToken(template))
        assertFalse(RecordEngine.hasNumToken("无占位"))
        assertEquals(2, RecordEngine.countNumTokens(template))
        assertEquals("患者于（数字）天前无诱因出现，持续（数字）小时后加重", RecordEngine.displayTemplate(template))
        assertEquals("天", RecordEngine.numTokenUnitHint(template, 0))
        assertEquals("小时", RecordEngine.numTokenUnitHint(template, 1))
        assertEquals("", RecordEngine.numTokenUnitHint("无占位", 0))
        assertEquals("患者于3天前无诱因出现，持续6小时后加重", RecordEngine.fillNumTokens(template, listOf("3", "6")))
    }

    @Test
    fun consultPromptParseAndLogRoundTrip() {
        val cardio = template("cardiology")
        val log = listOf(
            ConsultEntry("胸痛的起病诱因是什么？", "情绪激动后", "起病与诱因"),
            ConsultEntry("疼痛持续多久？", "30分钟", "症状特点"),
        )
        val record = baseRecord("cardiology").copy(
            values = mapOf("chief.complaint" to "胸痛2小时", "_consult.log" to ConsultLog.encode(log))
        )
        val drafts = mapOf("hpi.story" to "患者2小时前情绪激动后突发胸痛，持续约30分钟。", "past.allergy" to "否认食物及药物过敏史")
        val messages = AiPrompts.consultMessages(cardio, record, catalog, log, drafts)
        assertEquals(2, messages.size)
        val userMsg = messages.last().content
        assertTrue(userMsg.contains("【主诉】胸痛2小时"))
        assertTrue(userMsg.contains("情绪激动后"))
        assertTrue(userMsg.contains("【本次问诊采集范围与当前草稿") && userMsg.contains("past.allergy") && userMsg.contains("cardio.symptoms"))
        assertTrue(userMsg.contains("【当前草稿（JSON") && userMsg.contains("否认食物及药物过敏史"))
        assertTrue(userMsg.contains("【已问过的问题") && userMsg.contains("现病史 → 专科问诊 → 既往史"))
        val targetBlock = userMsg.substringAfter("【本次问诊采集范围与当前草稿").substringBefore("【当前草稿（JSON")
        assertFalse(targetBlock.contains("- pe.general") || targetBlock.contains("- aux.results") || targetBlock.contains("- diag.primary") || targetBlock.contains("- cardio.exam"))
        assertTrue(targetBlock.contains("- hpi.story") && targetBlock.contains("- past.allergy") && targetBlock.contains("- cardio.symptoms"))
        assertFalse(messages.joinToString(" | ") { it.content }.contains("测试患者"))
        val system = messages.first().content
        assertTrue(system.contains("一次只问一个问题"))
        assertTrue(system.contains("现病史 → 专科问诊 → 既往史 → 个人史"))
        assertTrue(system.contains("每轮都必须更新并输出 drafts"))
        assertTrue(system.contains("choice") && system.contains("直接提交"))
        val retryMsgs = AiPrompts.consultMessages(cardio, record, catalog, log, emptyMap(), "只问一个未问过的问题")
        assertTrue(retryMsgs[1].content.contains("【额外要求】只问一个未问过的问题"))
        assertTrue(app.easycase.core.ConsultRules.isCompoundQuestion("胸痛是什么性质，是否伴有恶心？"))
        assertFalse(app.easycase.core.ConsultRules.isCompoundQuestion("胸痛的起病诱因是什么？"))
        assertTrue(app.easycase.core.ConsultRules.isDuplicateQuestion("胸痛的起病诱因是什么？", listOf("胸痛起病诱因？")))
        assertFalse(app.easycase.core.ConsultRules.isDuplicateQuestion("疼痛的部位在哪里？", listOf("疼痛的性质是什么？")))
        assertTrue(app.easycase.core.ConsultRules.needsRetry("胸痛持续多久，是否伴大汗？", emptyList()))
        assertEquals("onset", app.easycase.core.ConsultRules.questionTopic("本次胸痛是在什么情况下出现的？"))
        assertEquals("nature", app.easycase.core.ConsultRules.questionTopic("这次胸痛是什么性质的疼痛？"))
        assertEquals("allergy", app.easycase.core.ConsultRules.questionTopic("有无食物或药物过敏史？"))
        assertEquals("family", app.easycase.core.ConsultRules.questionTopic("家族中有无类似疾病史？"))
        assertTrue(app.easycase.core.ConsultRules.isDuplicateQuestion("胸痛的性质是什么？", listOf("胸痛是什么性质的？")))
        assertFalse(app.easycase.core.ConsultRules.isDuplicateQuestion("是否向肩背部放射？", listOf("疼痛是什么性质的？")))
        val fallback = app.easycase.core.ConsultRules.nextFallbackQuestion(listOf("本次胸痛是在什么情况下出现的？"))
        assertTrue(fallback != null)
        assertTrue(app.easycase.core.ConsultRules.questionTopic(fallback!!.question) != "onset")
        assertTrue(fallback.options.size >= 1)
        assertEquals(24, app.easycase.core.ConsultRules.MAX_QUESTIONS)
        assertEquals(12, app.easycase.core.ConsultRules.MIN_FORCE_FINISH_AFTER)
        assertTrue(app.easycase.core.ConsultRules.autoFinishedSummary(5).contains("为避免重复提问"))
        assertEquals("_consult.draft", ConsultLog.DRAFT_KEY)
        assertEquals("_consult.drafts", ConsultLog.DRAFTS_KEY)

        val step = AiParser.parseConsult(
            """{"stage":"伴随症状","question":"胸痛时是否伴有大汗、恶心或放射痛？","options":[
                {"label":"伴大汗","hint":"请描述出汗程度及持续时间","placeholder":"大汗淋漓","inputType":"text","unit":""},
                {"label":"持续时间","hint":"填写胸痛持续了多少分钟","placeholder":"30","inputType":"number","unit":"分钟"},
                {"label":"无伴随症状","hint":"请补充有无其他不适","placeholder":"无明显恶心、呕吐","inputType":"text"},
                {"label":"无明显诱因","hint":"无明确诱因","placeholder":"","inputType":"choice","unit":""},
                {"label":"否认","hint":"","placeholder":"","inputType":"text","unit":""}
            ],"finished":false,"summary":"","draft":""}"""
        )
        assertFalse(step.finished)
        assertEquals("伴随症状", step.stage)
        assertEquals(5, step.options.size)
        assertEquals("number", step.options[1].inputType)
        assertEquals("分钟", step.options[1].unit)
        assertEquals("text", step.options[0].inputType)
        assertEquals("choice", step.options[3].inputType)
        assertEquals("choice", step.options[4].inputType) // bare text option without hint/placeholder becomes choice
        assertTrue(step.drafts.isEmpty())

        val structured = AiParser.parseConsult(
            """{"stage":"既往史 · 过敏史","question":"有无食物或药物过敏史？","options":[],"finished":false,"summary":"","drafts":{"hpi.story":"患者2小时前情绪激动后突发胸骨后压榨样疼痛。","past.allergy":"否认食物及药物过敏史","personal.smoking":"不吸烟"}}"""
        )
        assertEquals(3, structured.drafts.size)
        assertEquals("否认食物及药物过敏史", structured.drafts["past.allergy"])
        assertEquals("患者2小时前情绪激动后突发胸骨后压榨样疼痛。", structured.draft)

        val done = AiParser.parseConsult(
            """```json
            {"stage":"小结","question":"问诊已较全面。","options":[],"finished":true,"summary":"已覆盖起病、性质、伴随症状与既往史。","draft":"患者2小时前情绪激动后突发胸骨后压榨样疼痛，持续约30分钟，伴大汗。"}
            ```"""
        )
        assertTrue(done.finished)
        assertTrue(done.options.isEmpty())
        assertTrue(done.draft.contains("压榨样疼痛"))
        assertEquals("患者2小时前情绪激动后突发胸骨后压榨样疼痛，持续约30分钟，伴大汗。", done.drafts["hpi.story"])
        assertTrue(done.summary.contains("已覆盖"))

        val plain = AiParser.parseConsult("请继续询问胸痛的放射部位和伴随症状。")
        assertFalse(plain.finished)
        assertTrue(plain.options.isEmpty())
        assertTrue(plain.plainText.contains("放射部位"))

        val parsedLog = ConsultLog.parse(ConsultLog.encode(log))
        assertEquals(2, parsedLog.size)
        assertEquals("情绪激动后", parsedLog[0].answer)
        assertEquals("30分钟", parsedLog[1].answer)
        assertTrue(ConsultLog.parse("bad json").isEmpty())

        val round = ConsultLog.parseDrafts(ConsultLog.encodeDrafts(drafts))
        assertEquals(drafts, round)
        assertEquals(mapOf("hpi.story" to "旧草稿"), ConsultLog.loadDrafts(null, "旧草稿"))
        assertEquals(drafts, ConsultLog.loadDrafts(ConsultLog.encodeDrafts(drafts), "旧草稿"))
    }

    @Test
    fun consultTargetsDraftMergeAndFallback() {
        val cardio = template("cardiology")
        val female = baseRecord("gynecology", "female")
        val gyne = template("gynecology")
        val gyneTargets = ConsultTargets.targets(gyne, female)
        val ids = gyneTargets.map { it.fieldId }.toSet()
        assertTrue("hpi.story" in ids && "gyn.menstrual" in ids && "gyn.obstetric" in ids && "gyn.symptoms" in ids)
        assertTrue("past.allergy" in ids && "personal.smoking" in ids && "family.history" in ids)
        assertFalse("pe.general" in ids || "aux.results" in ids || "diag.primary" in ids || "plan.treatment" in ids || "gyn.exam.vulva" in ids)

        val femaleCardio = ConsultTargets.targets(cardio, baseRecord("cardiology", "female")).map { it.fieldId }.toSet()
        val maleCardio = ConsultTargets.targets(cardio, baseRecord("cardiology", "male")).map { it.fieldId }.toSet()
        assertTrue("repro.menstrual" in femaleCardio && "cardio.symptoms" in femaleCardio)
        assertFalse("repro.menstrual" in maleCardio)
        assertTrue("past.allergy" in maleCardio && "family.history" in maleCardio)

        val targets = ConsultTargets.targets(cardio, baseRecord("cardiology", "female"))
        assertEquals("胸痛；心悸", ConsultTargets.normalizeValue("multi", listOf("胸痛", "心悸", "水肿"), "胸痛、心悸"))
        assertEquals("I级：日常活动不受限", ConsultTargets.normalizeValue("select", listOf("无呼吸困难", "I级：日常活动不受限", "II级：一般活动受限"), "I级"))
        val updates = ConsultTargets.buildApplyUpdates(targets, mapOf(
            "hpi.story" to " 患者胸痛2小时 ",
            "cardio.symptoms" to "胸痛、心悸",
            "past.allergy" to "",
            "not.a.target" to "忽略",
        ))
        assertEquals(setOf("hpi.story", "cardio.symptoms"), updates.keys)
        assertEquals("患者胸痛2小时", updates["hpi.story"])
        assertEquals("胸痛；心悸", updates["cardio.symptoms"])
        assertEquals("胸痛；心悸", ConsultTargets.normalizeValue("multi", listOf("胸痛", "心悸"), "胸痛；心悸；不存在"))

        val base = mapOf("hpi.story" to "患者胸痛2小时", "past.allergy" to "否认")
        val incoming = mapOf("hpi.story" to "患者胸痛2小时，伴大汗", "past.allergy" to "否认食物及药物过敏史", "personal.smoking" to "不吸烟")
        val current = mapOf("hpi.story" to "患者胸痛2小时", "past.allergy" to "医生手改的过敏史")
        val merged = ConsultTargets.mergeDrafts(base, incoming, current)
        assertEquals("患者胸痛2小时，伴大汗", merged["hpi.story"]) // untouched by user -> adopt AI update
        assertEquals("医生手改的过敏史", merged["past.allergy"]) // manual edit preserved
        assertEquals("不吸烟", merged["personal.smoking"]) // new field from AI

        val fallback = ConsultTargets.nextFieldFallback(targets, mapOf("hpi.story" to "已有"), emptyList())
        assertTrue(fallback != null)
        assertEquals("任意文本", ConsultTargets.normalizeValue("text", emptyList(), "任意文本")) // plain text stays unchanged
        assertTrue(fallback!!.options.isNotEmpty())
    }

    @Test
    fun genericSectionTemplateOverrides() {
        val base = template("general_internal")
        val past = base.sections.first { it.id == "past" }
        val override = SectionDef(
            id = CustomModules.overrideId("past"),
            title = "既往史（本院格式）",
            subtitle = "按本院要求",
            fields = listOf(
                FieldDef(id = "past.health", label = "一般健康状况（本院）", type = "text", required = true, normal = "良好"),
                FieldDef(id = "", label = "家族聚集史", type = "select", required = false, options = listOf("无", "有")),
                FieldDef(id = "", label = "备注", type = "textarea"),
            ),
        )
        val merged = CustomModules.merge(catalog, mapOf("general_internal" to listOf(override)))
        val tpl = merged.templates.first { it.id == "general_internal" }
        val mp = tpl.sections.first { it.id == "past" }
        assertEquals("既往史（本院格式）", mp.title)
        assertEquals("按本院要求", mp.subtitle)
        assertEquals(3, mp.fields.size)
        assertEquals("past.health", mp.fields[0].id)
        assertEquals("一般健康状况（本院）", mp.fields[0].label)
        assertTrue(mp.fields[1].id.startsWith("past.custom."))
        assertEquals(listOf("无", "有"), mp.fields[1].options)
        assertTrue(mp.fields[2].id.startsWith("past.custom."))
        // Other sections and templates remain unchanged.
        assertEquals(base.sections.size, tpl.sections.size)
        assertEquals("体格检查", tpl.sections.first { it.id == "pe" }.title)
        assertEquals(
            catalog.templates.first { it.id == "cardiology" }.sections.first { it.id == "past" }.title,
            merged.templates.first { it.id == "cardiology" }.sections.first { it.id == "past" }.title,
        )

        // Specialist focus override (cardiology) works too, preserving original field ids.
        val cardio = template("cardiology")
        val focusOverride = SectionDef(
            id = CustomModules.overrideId("cardio_focus"),
            title = "心血管专科问诊",
            fields = listOf(
                FieldDef(id = "cardio.symptoms", label = "心血管症状（本院）", type = "multi", required = true, options = listOf("胸痛", "心悸")),
                FieldDef(id = "cardio.symptoms", label = "重复ID", type = "text"),
                FieldDef(id = "", label = "起病诱因", type = "textarea"),
            ),
        )
        val merged2 = CustomModules.merge(catalog, mapOf("cardiology" to listOf(focusOverride)))
        val cf = merged2.templates.first { it.id == "cardiology" }.sections.first { it.id == "cardio_focus" }
        assertEquals("心血管专科问诊", cf.title)
        assertEquals("cardio.symptoms", cf.fields[0].id)
        assertTrue(cf.fields[1].id.startsWith("cardio_focus.custom."))
        assertTrue(cf.fields[2].id.startsWith("cardio_focus.custom."))
        assertEquals(3, cf.fields.size)
        assertEquals("pe", merged2.templates.first { it.id == "cardiology" }.sections.first { it.id == "pe" }.id)
        assertEquals(cardio.sections.size, merged2.templates.first { it.id == "cardiology" }.sections.size)

        // Gender restriction metadata is preserved for existing fields.
        val reproOverride = SectionDef(
            id = CustomModules.overrideId("repro"),
            title = "婚育史",
            fields = listOf(
                FieldDef(id = "repro.marital", label = "婚姻生育", type = "text"),
                FieldDef(id = "repro.menstrual", label = "月经史（本院）", type = "textarea"),
            ),
        )
        val merged3 = CustomModules.merge(catalog, mapOf("general_internal" to listOf(reproOverride)))
        val repro = merged3.templates.first { it.id == "general_internal" }.sections.first { it.id == "repro" }
        assertEquals("female", repro.fields.first { it.id == "repro.menstrual" }.appliesTo)

        // Generic helper returns null for invalid overrides; old PE wrapper still returns override.pe.
        assertTrue(CustomModules.normalizeOverride("past", SectionDef(title = "x", fields = emptyList())) == null)
        val legacy = CustomModules.normalizeExamOverride(SectionDef(id = "override.pe", title = "查体", fields = listOf(FieldDef(label = "一般"))))!!
        assertEquals(CustomModules.PE_OVERRIDE_ID, legacy.id)
    }

    @Test
    fun onlineRecordCompareAndMutations() {
        val localRec = baseRecord("general_internal").copy(id = "local", updatedAt = "2026-12-27T01:00:00.000Z", values = mapOf("chief.complaint" to "咳嗽"))
        val cloudRec = baseRecord("general_internal").copy(id = "cloud", updatedAt = "2026-12-27T02:00:00.000Z", values = mapOf("chief.complaint" to "发热"))
        val sameLocal = localRec.copy(id = "same", updatedAt = "2026-12-27T03:00:00.000Z")
        val sameCloud = sameLocal.copy(patient = PatientInfo(name = "云端同一份", gender = "male"))
        val diffLocal = localRec.copy(id = "diff", updatedAt = "2026-12-27T04:00:00.000Z")
        val diffCloud = diffLocal.copy(updatedAt = "2026-12-27T05:00:00.000Z")
        val deletedCloud = cloudRec.copy(id = "gone", updatedAt = "2026-12-27T06:00:00.000Z")
        val tomb = DeletedRecord(id = "gone", deletedAt = "2026-12-27T07:00:00.000Z")

        val diff = OnlineRecordsLogic.compare(
            listOf(localRec, sameLocal, diffLocal),
            listOf(cloudRec, sameCloud, diffCloud, deletedCloud),
            emptyList(),
            listOf(tomb),
        )
        assertEquals(4, diff.total)
        assertEquals(1, diff.localOnly)
        assertEquals(1, diff.cloudOnly)
        assertEquals(1, diff.same)
        assertEquals(1, diff.different)
        assertTrue(diff.items.none { it.id == "gone" })
        val diffItem = diff.items.first { it.id == "diff" }
        assertEquals("2026-12-27T04:00:00.000Z", diffItem.localUpdatedAt)
        assertEquals("2026-12-27T05:00:00.000Z", diffItem.cloudUpdatedAt)
        assertEquals("2026-12-27T05:00:00.000Z", diffItem.latestUpdatedAt)
        assertEquals("local_only", diff.items.first { it.id == "local" }.status)
        assertEquals("cloud_only", diff.items.first { it.id == "cloud" }.status)
        assertEquals("same", diff.items.first { it.id == "same" }.status)

        // Upload replaces the cloud copy and clears its tombstone; other cloud records stay.
        val uploaded = OnlineRecordsLogic.uploadRecord(listOf(cloudRec, diffCloud), listOf(tomb.copy(id = "diff"), tomb), diffLocal)
        assertEquals(2, uploaded.records.size)
        assertEquals("2026-12-27T04:00:00.000Z", uploaded.records.first { it.id == "diff" }.updatedAt)
        assertEquals(1, uploaded.deleted.size)
        assertEquals("gone", uploaded.deleted[0].id)

        // Pull replaces the local copy and clears the local tombstone.
        val pulled = OnlineRecordsLogic.pullRecord(listOf(localRec, diffLocal), listOf(tomb.copy(id = "cloud"), tomb), cloudRec)
        assertEquals(3, pulled.records.size)
        assertEquals("cloud", pulled.records.first { it.id == "cloud" }.id)
        assertEquals(1, pulled.deleted.size)
        assertEquals("gone", pulled.deleted[0].id)

        // Delete removes the record from both sides and writes the same tombstone timestamp on both sides.
        val deleted = OnlineRecordsLogic.deleteRecord(
            listOf(localRec, diffLocal),
            listOf(cloudRec, diffLocal.copy(updatedAt = "2026-12-27T05:00:00.000Z")),
            listOf(tomb),
            emptyList(),
            "diff",
            "2026-12-27T08:00:00.000Z",
        )
        assertTrue(deleted.localRecords.none { it.id == "diff" })
        assertTrue(deleted.remoteRecords.none { it.id == "diff" })
        assertEquals("2026-12-27T08:00:00.000Z", deleted.localDeleted.first { it.id == "diff" }.deletedAt)
        assertEquals("2026-12-27T08:00:00.000Z", deleted.remoteDeleted.first { it.id == "diff" }.deletedAt)
        assertEquals(2, deleted.localDeleted.size)
        assertEquals(1, deleted.remoteDeleted.size)

        // Deleted cloud copy hidden by tombstone; newer record resurrects over an older tombstone.
        assertTrue(OnlineRecordsLogic.findActiveRemoteRecord(listOf(deletedCloud), listOf(tomb), "gone") == null)
        val resurrected = deletedCloud.copy(updatedAt = "2026-12-27T09:00:00.000Z")
        assertEquals("gone", OnlineRecordsLogic.findActiveRemoteRecord(listOf(resurrected), listOf(tomb), "gone")?.id)
    }

    @Test
    fun syncMergeAndSettingsResolution() {
        val older = baseRecord("general_internal").copy(id = "a", updatedAt = "2026-12-27T01:00:00.000Z")
        val newer = older.copy(values = mapOf("chief.complaint" to "新主诉"), updatedAt = "2026-12-27T02:00:00.000Z")
        val localOnly = older.copy(id = "b", updatedAt = "2026-12-27T01:30:00.000Z")
        val remoteOnly = older.copy(id = "c", updatedAt = "2026-12-27T01:10:00.000Z")
        val remoteA = older.copy(updatedAt = "2026-12-27T01:00:00.000Z")
        val remoteB = older.copy(id = "d", updatedAt = "2026-12-27T03:00:00.000Z")

        val merge = SyncLogic.mergeRecords(listOf(older, localOnly), listOf(remoteA, remoteOnly, remoteB))
        assertEquals(setOf("a", "b", "c", "d"), merge.merged.map { it.id }.toSet())
        assertEquals(2, merge.pulledNew)      // c and d
        assertEquals(0, merge.pulledUpdated)  // a equal timestamps -> local kept
        assertEquals(1, merge.pushedNew)      // b missing remotely
        assertEquals(0, merge.pushedUpdated)
        assertEquals("2026-12-27T03:00:00.000Z", merge.merged.first().updatedAt)

        // local edit of an existing record wins over an older remote copy
        val pushMerge = SyncLogic.mergeRecords(listOf(newer), listOf(remoteA))
        assertEquals(1, pushMerge.pushedUpdated)
        assertEquals("新主诉", pushMerge.merged.single().values["chief.complaint"])
        // remote newer copy is pulled
        val pullMerge = SyncLogic.mergeRecords(listOf(remoteA), listOf(newer))
        assertEquals(1, pullMerge.pulledUpdated)
        assertEquals("新主诉", pullMerge.merged.single().values["chief.complaint"])

        val local = SyncableSettings(themeMode = "dark", themeColor = "blue", aiModel = "qwen-plus")
        val remoteNewer = SyncSettingsDoc(updatedAt = "2026-12-27T05:00:00.000Z", settings = SyncableSettings(themeMode = "light", themeColor = "rose"))
        val localOlder = SyncLogic.resolveSettings(local, "2026-12-27T04:00:00.000Z", remoteNewer, "2026-12-27T06:00:00.000Z")
        assertEquals("下载", localOlder.action)
        assertEquals("light", localOlder.applyRemote?.settings?.themeMode)
        assertTrue(localOlder.pushDoc == null)

        val localNewer = SyncLogic.resolveSettings(local, "2026-12-27T07:00:00.000Z", remoteNewer, "2026-12-27T08:00:00.000Z")
        assertEquals("上传", localNewer.action)
        assertEquals("dark", localNewer.pushDoc?.settings?.themeMode)
        assertEquals("2026-12-27T07:00:00.000Z", localNewer.pushDoc?.updatedAt)
        assertTrue(localNewer.applyRemote == null)

        val freshInstall = SyncLogic.resolveSettings(SyncableSettings(), "", remoteNewer, "2026-12-27T08:00:00.000Z")
        assertEquals("下载", freshInstall.action)
        assertEquals("rose", freshInstall.applyRemote?.settings?.themeColor)

        val same = SyncLogic.resolveSettings(remoteNewer.settings, "2026-12-27T05:00:00.000Z", remoteNewer, "2026-12-27T08:00:00.000Z")
        assertEquals("一致", same.action)
        val noRemote = SyncLogic.resolveSettings(local, "", null, "2026-12-27T08:00:00.000Z")
        assertEquals("上传", noRemote.action)
        assertEquals("2026-12-27T08:00:00.000Z", noRemote.pushDoc?.updatedAt)

        // Remote file parsing: backup envelope accepted; malformed settings rejected with a readable error
        val backup = RecordEngine.exportBackupJson(listOf(newer, localOnly))
        assertEquals(2, SyncService.parseRecords(backup).size)
        assertTrue(SyncService.parseRecords("").isEmpty())
        assertTrue(SyncService.parseSettings("") == null)
        assertTrue(SyncService.parseSettings("""{"kind":"easycase.sync.settings","schemaVersion":1,"updatedAt":"t","settings":{"themeMode":"dark"}}""")?.settings?.themeMode == "dark")
        var failed = false
        try {
            SyncService.parseSettings("""{"kind":"other","settings":{}}""")
        } catch (e: app.easycase.core.SyncException) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun qrSyncDecodesPcPayloadAndRoundTrips() {
        // Generated by the Windows client (QrSync.Encode(QrSync.BuildFrom(...))) — proves cross-platform compatibility.
        val fromPc = "ECASE1:H4sIAAAAAAACCn2SMW-DMBCF90j5DxFzbQKR2oqtS6d0StWh22GOxoqxKWegUZT_XmwSTFKpA9Ldu8_3HuDTcrFaRV2UrZIHXx6GMkKgowBCTmit1F8UjUPrhuk6fWRJytKn92STbZ6zdM2f0-TzwtDAnFzl-ModKKA5jEMnCSflqsVJgtpTiDUhBhJaJ--trSmLY6glvyJcmCrukkBW8wVM7MGGmcu85um1b0d_tBAQJ5WgCK-K8YlykEqCZkY0E2tuQhVAexKmRg5KHlstyEcbnhqszBWyyhQ4j2p81O8eNeuU28wUWKSQt_PWNDgLo0tl-jD58z1mFBd6btN5m9dWv7SFNNvtW7xDTfhhpMBdBUpNJI1-m0novU1o9W1bzO8Ho6MWYRWOq3gurSxbxTWG96LGDYVmw1nLQlLK_SFT2h4aZA2qAQh3g37-8VP3_61xJrZpg0D3AlwE15-Xi_MvnS0euwEDAAA"
        val p = QrSync.decode(fromPc)
        assertEquals(1, p.v)
        assertEquals("dark", p.s.tm)
        assertEquals("blue", p.s.tc)
        assertEquals("deepseek-chat", p.s.am)
        assertEquals("qwen-vl-ocr-latest", p.s.om)
        assertEquals("siliconflow", p.s.vp)
        assertEquals("s3", p.s.sp)
        assertEquals("software-release", p.s.sb)
        assertEquals(true, p.s.rs)
        assertEquals(false, p.s.ac)

        val round = QrSync.decode(QrSync.encode(QrPayload(t = "2026-12-27T12:00:00.000Z", s = QrSettingsData(tm = "light", tc = "rose", sp = "webdav", wu = "https://dav.example.com/dav", wn = "student"))))
        assertEquals("light", round.s.tm)
        assertEquals("rose", round.s.tc)
        assertEquals("webdav", round.s.sp)
        assertEquals("https://dav.example.com/dav", round.s.wu)

        val secure = QrSync.decode(QrSync.encode(QrPayload(s = QrSettingsData(tm = "dark", sp = "webdav", sk = true, ak = "sk-ai", ok = "sk-ocr", vk = "sk-voice", wp = "pw", ka = "AK", ks = "SK"))))
        assertEquals("sk-ai", secure.s.ak)
        assertEquals("sk-ocr", secure.s.ok)
        assertEquals("sk-voice", secure.s.vk)
        assertEquals("pw", secure.s.wp)
        assertEquals("AK", secure.s.ka)
        assertEquals("SK", secure.s.ks)
        assertEquals(true, secure.s.sk)

        var bad = false
        try { QrSync.decode("nope") } catch (e: IllegalArgumentException) { bad = true }
        assertTrue(bad)
        assertTrue(OcrPresets.items.any { it.id == "bailian-ocr" && it.baseUrl.contains("dashscope") })
        assertTrue(OcrPresets.items.any { it.id == "deepseek" && it.baseUrl.contains("api.deepseek.com") && it.model == "deepseek-chat" })
        assertTrue(OcrPresets.items.any { it.id == "deepseek-ocr-local" && it.model == "deepseek-ai/DeepSeek-OCR" })
        assertTrue(OcrPresets.items.any { it.id == "deepseek-ocr-siliconflow" && it.baseUrl.contains("siliconflow") })
        assertTrue(VoicePresets.items.any { it.id == "system" } && VoicePresets.items.any { it.id == "siliconflow" })

        assertEquals("胸痛2小时，伴大汗", appendDictation("胸痛2小时", " 伴大汗 "))
        assertEquals("已有。新增", appendDictation("已有。", "新增"))
        assertEquals("新增", appendDictation("", "新增"))
    }

    @Test
    fun customModulesNormalizeMergeAndExport() {
        val cardio = template("cardiology")
        val draft = SectionDef(
            id = "custom.MyCase",
            title = "  案例摘要  ",
            subtitle = " 教学摘要 ",
            fields = listOf(
                FieldDef(id = "", label = " 案例摘要 ", type = "textarea", required = true, hint = "概括病例"),
                FieldDef(id = "", label = "难度", type = "select", options = emptyList()),
                FieldDef(id = "", label = "  ", type = "text"),
            ),
        )
        val norm = CustomModules.normalize(draft, "fallback")!!
        assertEquals("custom.mycase", norm.id)
        assertEquals("案例摘要", norm.title)
        assertEquals("教学摘要", norm.subtitle)
        assertEquals(2, norm.fields.size)
        assertEquals("custom.mycase.f1", norm.fields[0].id)
        assertEquals("custom.mycase.f2", norm.fields[1].id)
        assertEquals("text", norm.fields[1].type)
        assertTrue(CustomModules.normalize(SectionDef(title = "  ", fields = draft.fields), "x") == null)
        assertTrue(CustomModules.normalize(SectionDef(title = "空", fields = emptyList()), "x") == null)

        val merged = CustomModules.merge(
            catalog,
            mapOf("cardiology" to listOf(draft, draft), "unknown_template" to listOf(draft)),
        )
        assertEquals(catalog.templates.size, merged.templates.size)
        val mergedCardio = merged.templates.first { it.id == "cardiology" }
        assertEquals(cardio.sections.size + 1, mergedCardio.sections.size)
        assertEquals("custom.mycase", mergedCardio.sections.last().id)
        assertEquals(template("general_internal").sections.size, merged.templates.first { it.id == "general_internal" }.sections.size)

        val rec = baseRecord("cardiology", "female").copy(
            values = mapOf(
                "custom.mycase.f1" to "患者老年男性，因胸痛2小时入院，心电图提示 STEMI。",
                "custom.mycase.f2" to "中等",
            )
        )
        val doc = MedicalDocumentBuilder.build(rec, mergedCardio, merged)
        val planIdx = doc.blocks.indexOfFirst { it is DocBlock.Inline && it.title == "诊疗计划" }
        val customIdx = doc.blocks.indexOfFirst { it is DocBlock.Inline && it.title == "案例摘要" }
        val lowerPrimaryIdx = doc.blocks.indexOfFirst { it is DocBlock.Right && it.prefix == "初步诊断" }
        val signIdx = doc.blocks.indexOfFirst { it is DocBlock.Sign }
        assertTrue(planIdx >= 0 && customIdx > planIdx && lowerPrimaryIdx > customIdx && signIdx > lowerPrimaryIdx)
        val customInline = doc.blocks[customIdx] as DocBlock.Inline
        assertTrue(customInline.text.contains("STEMI") && customInline.text.contains("难度：中等"))
        assertTrue(doc.blocks.filterIsInstance<DocBlock.Section>().all { it.title in setOf("体格检查", "专科情况", "辅助检查") })

        // Required blank custom field is still rendered with （未填写）。
        val blank = baseRecord("cardiology", "female")
        val blankDoc = MedicalDocumentBuilder.build(blank, mergedCardio, merged)
        assertTrue(blankDoc.blocks.filterIsInstance<DocBlock.Inline>().any { it.title == "案例摘要" && it.text == "（未填写）" })
    }

    @Test
    fun comprehensivePhysicalExamAndUserOverride() {
        val cardio = template("general_internal")
        val pe = cardio.sections.first { it.id == "pe" }
        val ids = pe.fields.map { it.id }
        listOf(
            "pe.general", "pe.skin", "pe.nodes", "pe.head", "pe.neck", "pe.chest", "pe.lungs", "pe.heart",
            "pe.abdomen", "pe.abdomen.organs", "pe.anus", "pe.genital", "pe.spine", "pe.neuro",
        ).forEach { assertTrue("missing $it", it in ids) }
        assertTrue(pe.fields.first { it.id == "pe.head" }.label.contains("头颅"))
        assertTrue(pe.fields.first { it.id == "pe.head" }.label.contains("口腔"))
        assertTrue(pe.fields.first { it.id == "pe.chest" }.label == "胸廓")
        assertTrue(pe.fields.first { it.id == "pe.abdomen.organs" }.label == "腹部器官")
        assertTrue(pe.fields.first { it.id == "pe.anus" }.label == "肛门、直肠")
        assertTrue(pe.fields.first { it.id == "pe.genital" }.label == "外生殖器")

        val override = SectionDef(
            id = CustomModules.PE_OVERRIDE_ID,
            title = "体格检查（本院）",
            subtitle = "本院格式",
            fields = listOf(
                FieldDef(
                    id = "pe.general", label = "一般情况（本院）", type = "textarea", required = true,
                    normal = "神志清，精神可。", suggestions = listOf("神志清", "精神差"),
                ),
                FieldDef(id = "", label = "腹围", type = "number", required = false, normal = "80", unit = "cm"),
            ),
        )
        val merged = CustomModules.merge(catalog, mapOf("general_internal" to listOf(override)))
        val mergedCardio = merged.templates.first { it.id == "general_internal" }
        val cpe = mergedCardio.sections.first { it.id == "pe" }
        assertEquals("体格检查（本院）", cpe.title)
        assertEquals(2, cpe.fields.size)
        assertEquals("pe.general", cpe.fields[0].id)
        assertEquals("一般情况（本院）", cpe.fields[0].label)
        assertEquals("神志清，精神可。", cpe.fields[0].normal)
        assertEquals(listOf("神志清", "精神差"), cpe.fields[0].suggestions)
        assertTrue(cpe.fields[1].id.startsWith("pe.custom."))
        assertEquals("80", cpe.fields[1].normal)
        assertEquals("cm", cpe.fields[1].unit)
        assertEquals(
            catalog.templates.first { it.id == "endocrinology" }.sections.first { it.id == "pe" }.fields.size,
            merged.templates.first { it.id == "endocrinology" }.sections.first { it.id == "pe" }.fields.size,
        )
        val withCustom = CustomModules.merge(catalog, mapOf("general_internal" to listOf(
            override,
            SectionDef(id = "custom.case", title = "案例摘要", fields = listOf(FieldDef(label = "摘要", type = "textarea"))),
        )))
        assertTrue(withCustom.templates.first { it.id == "general_internal" }.sections.any { it.id == "custom.case" })

        val rec = baseRecord("general_internal").copy(values = mapOf(
            "pe.general" to "神志清，精神可。",
            cpe.fields[1].id to "82",
        ))
        val doc = MedicalDocumentBuilder.build(rec, mergedCardio, merged)
        assertTrue(doc.blocks.filterIsInstance<DocBlock.Section>().any { it.title == "体格检查（本院）" })
        assertTrue(doc.blocks.filterIsInstance<DocBlock.Para>().any { it.prefix == "一般情况（本院）：" && it.text == "神志清，精神可。" })
        assertTrue(doc.blocks.filterIsInstance<DocBlock.Para>().any { it.prefix == "腹围：" && it.text == "82" })
        val restored = CustomModules.merge(catalog, emptyMap()).templates.first { it.id == "general_internal" }.sections.first { it.id == "pe" }
        assertEquals("体格检查", restored.title)
        assertEquals(pe.fields.size, restored.fields.size)
    }

    @Test
    fun aiUsageRecordingAndSummary() {
        var doc = AiUsageDoc()
        doc = AiUsage.record(doc, AiUsage.MODE_REVIEW, "内科通用", 120, 60, true, 800, 2, "2026-12-27")
        doc = AiUsage.record(doc, AiUsage.MODE_POLISH, "内科通用", 40, 0, false, 300, 0, "2026-12-28")
        doc = AiUsage.record(doc, AiUsage.MODE_CHAT, "外科", 80, 120, true, 1200, 0, "2026-12-28")
        doc = AiUsage.recordApplied(doc, 1)
        val s = AiUsage.summarize(doc, LocalDate.of(2026, 12, 28), 14)
        assertEquals(3L, s.totalCalls)
        assertEquals(2L, s.successCalls)
        assertEquals(1L, s.failedCalls)
        assertEquals(2.0 / 3.0, s.hitRate, 1e-6)
        assertEquals(240L, s.totalInputChars)
        assertEquals(180L, s.totalOutputChars)
        assertEquals(0.75, s.outputInputRatio, 1e-6)
        assertEquals(2300L / 3, s.avgDurationMs)
        assertEquals(2L, s.totalSuggestions)
        assertEquals(1L, s.totalApplied)
        assertEquals(0.5, s.adoptionRate, 1e-6)
        assertEquals(3, s.modes.size)
        assertTrue(s.modes.any { it.mode == AiUsage.MODE_REVIEW && it.label == "审核病历" && it.calls == 1L })
        assertTrue(s.modes.any { it.mode == AiUsage.MODE_CHAT && it.label == "病历问答" && it.calls == 1L })
        assertEquals(14, s.daily.size)
        assertEquals(1L, s.daily[12].count)
        assertEquals(2L, s.daily[13].count)
        assertEquals("12/28", s.daily[13].label)
        assertEquals(2, s.templates.size)
        assertEquals("内科通用", s.templates[0].name)
        assertEquals(2L, s.templates[0].calls)
        val empty = AiUsage.summarize(AiUsageDoc(), LocalDate.of(2026, 12, 28), 14)
        assertEquals(0L, empty.totalCalls)
        assertEquals(0.0, empty.hitRate, 1e-9)
        assertEquals(14, empty.daily.size)
    }

    @Test
    fun aiUsageDeviceSyncAndSummarize() {
        var doc = AiUsage.ensureDevice(AiUsageDoc(), "dev-win", "MyPC", "windows", "2026-12-28T10:00:00.000Z")
        assertEquals("dev-win", doc.deviceId)
        assertEquals(1, doc.devices.size)
        assertEquals(0L, doc.devices["dev-win"]!!.totalCalls)
        doc = AiUsage.record(doc, AiUsage.MODE_REVIEW, "内科通用", 100, 50, true, 1000, 2, "2026-12-28", "2026-12-28T10:01:00.000Z")
        doc = AiUsage.recordApplied(doc, 1, "2026-12-28T10:02:00.000Z")
        assertEquals(1L, doc.devices["dev-win"]!!.totalCalls)
        assertEquals(1L, doc.devices["dev-win"]!!.totalApplied)
        assertEquals("2026-12-28T10:02:00.000Z", doc.devices["dev-win"]!!.updatedAt)

        val remoteAndroid = AiUsageDevice(
            id = "dev-android", name = "Xiaomi 14", platform = "android", updatedAt = "2026-12-28T11:00:00.000Z",
            totalCalls = 3, successCalls = 2, failedCalls = 1, totalInputChars = 300, totalOutputChars = 150,
            totalDurationMs = 3000, totalSuggestions = 1, totalApplied = 1,
            modeUsage = mapOf(AiUsage.MODE_CONSULT to AiModeUsage(calls = 3, success = 2, failed = 1, inputChars = 300, outputChars = 150, durationMs = 3000, suggestions = 1)),
            templateUsage = mapOf("心血管内科" to 3L),
            dailyCounts = mapOf("2026-12-28" to 3L),
        )
        val merged = AiUsage.mergeForSync(doc, listOf(remoteAndroid), "2026-12-28T12:00:00.000Z")
        assertEquals(2, merged.devices.size)
        assertEquals(1L, merged.devices["dev-win"]!!.totalCalls)
        assertEquals(3L, merged.devices["dev-android"]!!.totalCalls)
        assertEquals("dev-android", merged.devices["dev-android"]!!.id)

        val summary = AiUsage.summarize(merged, LocalDate.of(2026, 12, 28), 14)
        assertEquals(4L, summary.totalCalls)
        assertEquals(3L, summary.successCalls)
        assertEquals(1L, summary.failedCalls)
        assertEquals(0.75, summary.hitRate, 1e-6)
        assertEquals(400L, summary.totalInputChars)
        assertEquals(200L, summary.totalOutputChars)
        assertEquals(0.5, summary.outputInputRatio, 1e-6)
        assertEquals(1000L, summary.avgDurationMs)
        assertEquals(4000L, summary.totalDurationMs)
        assertEquals(3L, summary.totalSuggestions)
        assertEquals(2L, summary.totalApplied)
        assertEquals(2, summary.devices.size)
        assertEquals("dev-android", summary.devices[0].id)
        assertEquals("Xiaomi 14", summary.devices[0].name)
        assertEquals("Android", summary.devices[0].platformLabel)
        assertFalse(summary.devices[0].isLocal)
        assertEquals(3L, summary.devices[0].calls)
        assertEquals("2026-12-28", summary.devices[0].lastActiveDate)
        assertEquals("dev-win", summary.devices[1].id)
        assertEquals("MyPC", summary.devices[1].name)
        assertEquals("Windows", summary.devices[1].platformLabel)
        assertTrue(summary.devices[1].isLocal)
        assertEquals(1L, summary.devices[1].calls)
        assertTrue(summary.modes.any { it.mode == AiUsage.MODE_REVIEW && it.calls == 1L })
        assertTrue(summary.modes.any { it.mode == AiUsage.MODE_CONSULT && it.calls == 3L })
        assertTrue(summary.templates.any { it.name == "心血管内科" && it.calls == 3L })
        assertEquals(4L, summary.daily.last().count)

        // Local device entry always wins over a stale remote copy of the same device id.
        val staleOwn = remoteAndroid.copy(id = "dev-win", name = "Old", platform = "windows", totalCalls = 99, updatedAt = "2026-12-28T13:00:00.000Z")
        val mergedStaleOwn = AiUsage.mergeForSync(merged, listOf(staleOwn), "2026-12-28T14:00:00.000Z")
        assertEquals(1L, mergedStaleOwn.devices["dev-win"]!!.totalCalls)
        assertEquals("MyPC", mergedStaleOwn.devices["dev-win"]!!.name)

        // Peer entry keeps the newer updatedAt; older remote data does not downgrade cached peer stats.
        val newerAndroid = remoteAndroid.copy(totalCalls = 5, updatedAt = "2026-12-28T13:00:00.000Z")
        val mergedNewer = AiUsage.mergeForSync(merged, listOf(newerAndroid), "2026-12-28T14:00:00.000Z")
        assertEquals(5L, mergedNewer.devices["dev-android"]!!.totalCalls)
        val olderAndroid = remoteAndroid.copy(totalCalls = 1, updatedAt = "2026-12-28T09:00:00.000Z")
        val mergedOlder = AiUsage.mergeForSync(mergedNewer, listOf(olderAndroid), "2026-12-28T14:00:00.000Z")
        assertEquals(5L, mergedOlder.devices["dev-android"]!!.totalCalls)

        // Recording after sync updates only the local entry and keeps peer snapshots.
        val next = AiUsage.record(merged, AiUsage.MODE_CHAT, "内科通用", 10, 20, true, 500, 0, "2026-12-28", "2026-12-28T15:00:00.000Z")
        assertEquals(2L, next.devices["dev-win"]!!.totalCalls)
        assertEquals("2026-12-28T15:00:00.000Z", next.devices["dev-win"]!!.updatedAt)
        assertEquals(3L, next.devices["dev-android"]!!.totalCalls)
        assertEquals(5L, AiUsage.summarize(next, LocalDate.of(2026, 12, 28), 14).totalCalls)

        // ai-usage.json envelope round-trip and wrong-kind rejection.
        val envelope = AiUsageSyncEnvelope(updatedAt = "2026-12-28T16:00:00.000Z", devices = merged.devices.values.toList())
        val json = AppJson.encodeToString(AiUsageSyncEnvelope.serializer(), envelope)
        val parsed = SyncService.parseAiUsage(json)
        assertEquals(2, parsed.devices.size)
        assertEquals(AiUsage.KIND_AI_USAGE, parsed.kind)
        assertEquals(3L, parsed.devices.first { it.id == "dev-android" }.totalCalls)
        assertTrue(SyncService.parseAiUsage("").devices.isEmpty())
        var bad = false
        try { SyncService.parseAiUsage("""{"kind":"other","devices":[]}""") } catch (e: app.easycase.core.SyncException) { bad = true }
        assertTrue(bad)
    }

    @Test
    fun syncDeletionTombstones() {
        val recA = baseRecord("general_internal").copy(id = "a", updatedAt = "2026-12-27T01:00:00.000Z")
        val tombA = DeletedRecord(id = "a", deletedAt = "2026-12-27T03:00:00.000Z")

        val m1 = SyncLogic.mergeRecordsWithDeletions(emptyList(), listOf(recA), listOf(tombA), emptyList())
        assertEquals(0, m1.merged.size)
        assertEquals(1, m1.remoteDeletedRemoved)
        assertEquals(1, m1.mergedDeleted.size)
        assertTrue(m1.changed && m1.tombstonesChanged)

        val m2 = SyncLogic.mergeRecordsWithDeletions(listOf(recA), emptyList(), emptyList(), listOf(tombA))
        assertEquals(0, m2.merged.size)
        assertEquals(1, m2.deletedApplied)
        assertEquals(1, m2.mergedDeleted.size)
        assertFalse(m2.tombstonesChanged)

        val m2b = SyncLogic.mergeRecordsWithDeletions(emptyList(), listOf(recA), listOf(tombA), listOf(tombA))
        assertEquals(0, m2b.merged.size)
        assertEquals(1, m2b.remoteDeletedRemoved)
        assertEquals(1, m2b.mergedDeleted.size)

        val newer = recA.copy(updatedAt = "2026-12-27T04:00:00.000Z")
        val m3 = SyncLogic.mergeRecordsWithDeletions(listOf(newer), emptyList(), listOf(tombA), listOf(tombA))
        assertEquals(1, m3.merged.size)
        assertEquals(0, m3.mergedDeleted.size)
        assertEquals(0, m3.deletedApplied)
        assertTrue(m3.tombstonesChanged)

        val json = AppJson.encodeToString(DeletedEnvelope.serializer(), DeletedEnvelope(updatedAt = "2026-12-27T03:00:00.000Z", deleted = listOf(tombA)))
        val parsed = SyncService.parseDeleted(json)
        assertEquals(1, parsed.size)
        assertEquals("a", parsed[0].id)
        assertEquals("2026-12-27T03:00:00.000Z", parsed[0].deletedAt)
        assertTrue(SyncService.parseDeleted("").isEmpty())
        var bad = false
        try { SyncService.parseDeleted("""{"kind":"other","deleted":[]}""") } catch (e: app.easycase.core.SyncException) { bad = true }
        assertTrue(bad)
        assertTrue(SyncService.parseRecords("""{"kind":"easycase.backup","schemaVersion":1,"records":[]}""").isEmpty())
    }

    @Test
    fun logRedactorMasksSensitiveValues() {
        val raw = """
            action=ai_run apiKey=sk-1234567890abcdef password=hunter2 token: abcdef123456
            Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.signature123
            url=https://user:pass123@example.com/path?token=secret123&ok=1
            {"patientName":"张三","phone":"13812345678","note":"保留"}
            姓名：王小明 手机号：13900001111 身份证号：110101199001011234 邮箱 test.patient@example.com
            https://example.com/?X-Amz-Signature=abc123&Expires=60
        """.trimIndent()
        val safe = LogRedactor.sanitize(raw)
        listOf("sk-1234567890abcdef", "hunter2", "abcdef123456", "eyJhbGciOiJIUzI1NiJ9", "pass123", "secret123", "张三", "13812345678", "王小明", "13900001111", "110101199001011234", "test.patient@example.com").forEach {
            assertFalse("sensitive value leaked: $it -> $safe", safe.contains(it))
        }
        assertTrue(safe.contains("ok=1"))
        assertTrue(safe.contains("保留") || safe.contains("note"))
        assertTrue(safe.contains("user:***@example.com"))
        assertTrue(safe.contains("t***@example.com") || safe.contains("***@example.com"))
        val long = LogRedactor.sanitize("x".repeat(3000))
        assertTrue(long.contains("已截断"))
        assertEquals("", LogRedactor.sanitize(null))
        assertEquals("a123…56z9", LogRedactor.shortId("a123456z9"))
        assertEquals("***", LogRedactor.shortId("short"))
    }

    @Test
    fun appearanceOptionsAndNavLabels() {
        assertEquals("信", NavLabels.shortLabel("patient", "患者信息"))
        assertEquals("主", NavLabels.shortLabel("chief", "主诉"))
        assertEquals("现", NavLabels.shortLabel("hpi", "现病史"))
        assertEquals("专", NavLabels.shortLabel("internal_focus", "专科问诊"))
        assertEquals("既", NavLabels.shortLabel("past", "既往史"))
        assertEquals("个", NavLabels.shortLabel("personal", "个人史"))
        assertEquals("婚", NavLabels.shortLabel("repro", "婚育史与月经史"))
        assertEquals("家", NavLabels.shortLabel("family", "家族史"))
        assertEquals("生", NavLabels.shortLabel("vitals", "生命体征"))
        assertEquals("体", NavLabels.shortLabel("pe", "体格检查"))
        assertEquals("专", NavLabels.shortLabel("internal_exam", "专科检查"))
        assertEquals("辅", NavLabels.shortLabel("aux", "辅助检查"))
        assertEquals("诊", NavLabels.shortLabel("diagnosis", "诊断与依据"))
        assertEquals("治", NavLabels.shortLabel("plan", "诊疗计划"))
        assertEquals("出", NavLabels.shortLabel("peds_birth", "出生史"))
        assertEquals("急", NavLabels.shortLabel("em_triage", "急诊分诊"))
        assertEquals("特", NavLabels.shortLabel("custom_section", "特殊记录"))

        assertEquals(AppearanceOptions.GLASS_CLASSIC, AppearanceOptions.normalizeGlass(null))
        assertEquals(AppearanceOptions.GLASS_FROSTED, AppearanceOptions.normalizeGlass("frosted"))
        assertEquals(AppearanceOptions.GLASS_LIQUID, AppearanceOptions.normalizeGlass("liquid"))
        assertEquals(AppearanceOptions.GLASS_CLASSIC, AppearanceOptions.normalizeGlass("unknown"))
        assertEquals(AppearanceOptions.NAV_STYLE_STRIP, AppearanceOptions.normalizeNavStyle(null))
        assertEquals(AppearanceOptions.NAV_STYLE_FLOATING, AppearanceOptions.normalizeNavStyle("floating"))
        assertEquals(AppearanceOptions.NAV_STYLE_STRIP, AppearanceOptions.normalizeNavStyle("other"))
        assertTrue(AppearanceOptions.effectivePureBlack("auto", true))
        assertFalse(AppearanceOptions.effectivePureBlack("auto", false))
        assertTrue(AppearanceOptions.effectivePureBlack("on", false))
        assertFalse(AppearanceOptions.effectivePureBlack("off", true))

        assertTrue(OledSupport.detectOledFrom(listOf("AMOLED panel"), "Xiaomi", "23127PN0CC"))
        assertFalse(OledSupport.detectOledFrom(listOf("LCD IPS display"), "Xiaomi", "23127PN0CC"))
        assertTrue(OledSupport.detectOledFrom(emptyList(), "Google", "Pixel 8"))
        assertTrue(OledSupport.detectOledFrom(emptyList(), "samsung", "SM-S918B"))
        assertTrue(OledSupport.detectOledFrom(emptyList(), "Xiaomi", "23127PN0CC"))
        assertTrue(OledSupport.detectOledFrom(emptyList(), "OnePlus", "PJZ110"))
        assertTrue(OledSupport.detectOledFrom(emptyList(), "HUAWEI", "ALN-AL00", brand = "HONOR"))
        assertFalse(OledSupport.detectOledFrom(emptyList(), "UnknownOEM", "Generic Tablet"))
        assertFalse(OledSupport.detectOledFrom(listOf("LCD IPS"), "Xiaomi", "23127PN0CC"))
    }

    @Test
    fun deepSeekOcrPromptDetectionAndCleanup() {
        val ds = app.easycase.data.ToolSettings("deepseek-ocr-local", "http://127.0.0.1:8000/v1", "deepseek-ai/DeepSeek-OCR")
        assertTrue(app.easycase.core.OnlineOcrClient.isDeepSeekOcr(ds))
        val dsApi = app.easycase.data.ToolSettings("deepseek", "https://api.deepseek.com/v1", "deepseek-chat")
        assertTrue(app.easycase.core.OnlineOcrClient.isDeepSeekOcr(dsApi))
        val sf = app.easycase.data.ToolSettings("deepseek-ocr-siliconflow", "https://api.siliconflow.cn/v1", "deepseek-ai/DeepSeek-OCR")
        assertTrue(app.easycase.core.OnlineOcrClient.isDeepSeekOcr(sf))
        val qwen = app.easycase.data.ToolSettings("bailian-ocr", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-vl-ocr-latest")
        assertFalse(app.easycase.core.OnlineOcrClient.isDeepSeekOcr(qwen))
        val raw = "<|grounding|><|ref|>血常规<|/ref|><|det|>[[10,20,300,40]]<|/det|>\n白细胞 6.5×10^9/L"
        val cleaned = app.easycase.core.OnlineOcrClient.cleanOcrText(raw)
        assertTrue(cleaned.contains("血常规"))
        assertTrue(cleaned.contains("白细胞 6.5×10^9/L"))
        assertFalse(cleaned.contains("<|"))
    }

    @Test
    fun updateDownloadSourceSelection() {
        val info = app.easycase.core.UpdateCheckDto(
            updateAvailable = true,
            download = app.easycase.core.UpdateDownloadDto(url = "https://software-release.s3.bitiful.net/easycase/a.zip", label = "S3"),
            downloads = listOf(
                app.easycase.core.UpdateDownloadDto(url = "https://software-release.s3.bitiful.net/easycase/a.zip", label = "S3"),
                app.easycase.core.UpdateDownloadDto(url = "https://github.com/x/y/releases/download/v1/a.zip", label = "GitHub"),
            ),
        )
        assertEquals("https://software-release.s3.bitiful.net/easycase/a.zip", app.easycase.core.UpdateClient.selectDownload(info, "auto")?.url)
        assertEquals("https://software-release.s3.bitiful.net/easycase/a.zip", app.easycase.core.UpdateClient.selectDownload(info, "s3")?.url)
        assertEquals("https://github.com/x/y/releases/download/v1/a.zip", app.easycase.core.UpdateClient.selectDownload(info, "github")?.url)
        val githubFirst = info.copy(download = info.downloads[1], downloads = info.downloads.reversed())
        assertEquals("https://github.com/x/y/releases/download/v1/a.zip", app.easycase.core.UpdateClient.selectDownload(githubFirst, "auto")?.url)
        assertEquals("https://software-release.s3.bitiful.net/easycase/a.zip", app.easycase.core.UpdateClient.selectDownload(githubFirst, "s3")?.url)
    }

    @Test
    fun providerGuidesHaveQuickLinksAndTutorials() {
        val ds = app.easycase.core.ProviderGuides.forId("deepseek")
        assertTrue(ds.keyUrl.contains("platform.deepseek.com"))
        assertTrue(ds.recommendedModels.contains("deepseek-chat"))
        assertTrue(ds.tutorial.contains("API Key"))
        val custom = app.easycase.core.ProviderGuides.forId("custom")
        assertTrue(custom.tutorial.isNotBlank())
        assertFalse(custom.keyUrl.isNotBlank())
        assertTrue(app.easycase.core.ProviderGuides.samePlatform("deepseek", "https://api.deepseek.com/v1", "deepseek", "https://api.deepseek.com/v1"))
        assertTrue(app.easycase.core.ProviderGuides.samePlatform("siliconflow", "https://api.siliconflow.cn/v1", "deepseek-ocr-siliconflow", "https://api.siliconflow.cn/v1"))
        assertTrue(app.easycase.core.ProviderGuides.samePlatform("qwen", "https://dashscope.aliyuncs.com/compatible-mode/v1", "bailian-ocr", "https://dashscope.aliyuncs.com/compatible-mode/v1"))
        assertFalse(app.easycase.core.ProviderGuides.samePlatform("deepseek-ocr-local", "http://127.0.0.1:8000/v1", "deepseek", "https://api.deepseek.com/v1"))
        assertFalse(app.easycase.core.ProviderGuides.samePlatform("custom", "", "deepseek", ""))
    }

    @Test
    fun scienceTextSuperscriptAndSubscript() {
        assertEquals("4.5×10⁹/L", ScienceText.normalizeScientific("4.5×10^9/L"))
        assertEquals("10⁻⁹", ScienceText.normalizeScientific("10^-9"))
        assertEquals("m²", ScienceText.normalizeScientific("m^2"))
        assertEquals("m²", ScienceText.normalizeScientific("m^{2}"))
        assertEquals("SpO₂", ScienceText.normalizeScientific("SpO_2"))
        assertEquals("H₂O", ScienceText.normalizeScientific("H_{2}O"))
        assertEquals("⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻", ScienceText.toSuperscript("0123456789+-"))
        assertEquals("₀₁₂₃₄₅₆₇₈₉₊₋", ScienceText.toSubscript("0123456789+-"))
        assertEquals("abc", ScienceText.toSuperscript("abc"))
        assertEquals("普通文本_abc", ScienceText.normalizeScientific("普通文本_abc"))
        // Typing normal values that are already Unicode stays unchanged.
        assertEquals("PaO₂ 98%，×10⁹/L", ScienceText.normalizeScientific("PaO₂ 98%，×10⁹/L"))
    }

    @Test
    fun documentTypeDetectionSupportsPngJpgPdf() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 13, 10, 26, 10)
        val jpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 0)
        val pdf = "%PDF-1.7".toByteArray()
        assertEquals("image", app.easycase.core.DocumentSupport.detectKind(png, "report.png", "image/png"))
        assertEquals("image", app.easycase.core.DocumentSupport.detectKind(jpg, "report.jpg", "image/jpeg"))
        assertEquals("pdf", app.easycase.core.DocumentSupport.detectKind(pdf, "report.pdf", "application/pdf"))
        assertEquals("image/png", app.easycase.core.DocumentSupport.mimeFor("image", png))
        assertEquals("application/pdf", app.easycase.core.DocumentSupport.mimeFor("pdf", pdf))
    }
}
