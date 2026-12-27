package app.easycase

import app.easycase.core.AiParser
import app.easycase.core.AiPrompts
import app.easycase.core.DocBlock
import app.easycase.core.MedicalDocumentBuilder
import app.easycase.core.RecordEngine
import app.easycase.data.AiSettings
import app.easycase.data.AppJson
import app.easycase.data.CaseRecord
import app.easycase.data.Catalog
import app.easycase.data.PatientInfo
import app.easycase.data.Template
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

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
        assertTrue(doc.blocks.first() is DocBlock.Title)
        assertTrue(doc.blocks.filterIsInstance<DocBlock.Section>().any { it.title == "主诉" })
        assertTrue(doc.blocks.filterIsInstance<DocBlock.Section>().any { it.title == "心脏专科检查" })
        assertTrue(doc.blocks.filterIsInstance<DocBlock.Para>().any { it.text.contains("BP 128/78mmHg") && it.text.contains("SpO₂ 98%") })
        assertTrue(doc.blocks.filterIsInstance<DocBlock.Para>().any { it.text.contains("BMI 22.0 kg/m²") })
        assertTrue(doc.blocks.filterIsInstance<DocBlock.Para>().any { it.prefix == "诊断依据：" && it.text == "（未填写）" })
        assertEquals(2, doc.blocks.filterIsInstance<DocBlock.Sign>().size)

        val maleDoc = MedicalDocumentBuilder.build(baseRecord("cardiology", "male"), cardio, catalog)
        assertFalse(maleDoc.blocks.filterIsInstance<DocBlock.Section>().any { it.title.contains("月经史") })
        assertTrue(maleDoc.blocks.filterIsInstance<DocBlock.Section>().any { it.title == "婚育史" })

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
}
