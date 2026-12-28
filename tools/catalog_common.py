# -*- coding: utf-8 -*-
"""Shared catalog helpers and reusable sections for EasyCase (易病历)."""

SCHEMA_VERSION = 1
UPDATED_AT = "2026-12-27"


def F(fid, label, type_="text", required=False, placeholder="", hint="",
      suggestions=None, normal=None, options=None, rows=None, unit=None,
      applies_to=None, warn=None, formula=None):
    d = {"id": fid, "label": label, "type": type_, "required": bool(required)}
    if placeholder:
        d["placeholder"] = placeholder
    if hint:
        d["hint"] = hint
    if suggestions:
        d["suggestions"] = suggestions
    if normal is not None:
        d["normal"] = normal
    if options:
        d["options"] = options
    if rows is not None:
        d["rows"] = rows
    if unit:
        d["unit"] = unit
    if applies_to:
        d["appliesTo"] = applies_to
    if warn:
        d["warnLow"], d["warnHigh"] = warn
    if formula:
        d["formula"] = formula
    return d


def S(sid, title, subtitle, fields, normal_preset=False):
    return {
        "id": sid,
        "title": title,
        "subtitle": subtitle,
        "normalPreset": normal_preset,
        "fields": fields,
    }


def C(cid, group, text, priority="normal", applies_to=None):
    d = {"id": cid, "group": group, "text": text, "priority": priority}
    if applies_to:
        d["appliesTo"] = applies_to
    return d


def RF(rid, keywords, message, requires=None):
    d = {"id": rid, "keywords": keywords, "message": message}
    if requires:
        d["requires"] = requires
    return d


# ---------------------------------------------------------------------------
# Fixed patient block & AI presets (shared by both clients)
# ---------------------------------------------------------------------------

PATIENT_FIELDS = {
    "genders": [
        {"code": "male", "label": "男"},
        {"code": "female", "label": "女"},
        {"code": "other", "label": "其他"},
    ],
    "ageUnits": [
        {"code": "year", "label": "岁"},
        {"code": "month", "label": "月"},
        {"code": "day", "label": "天"},
    ],
    "maritalStatuses": ["未婚", "已婚", "离异", "丧偶"],
    "sources": ["患者本人", "家属代诉", "陪同人员", "其他"],
    "reliabilities": ["可靠", "基本可靠", "不可靠"],
}

HPI_GUIDE = [
    {"key": "_guide.onset", "label": "起病时间与诱因",
     "placeholder": "如：3天前受凉后；或：2小时前情绪激动时（女性注意与月经、妊娠的关系）"},
    {"key": "_guide.main", "label": "主要症状特点",
     "placeholder": "部位、性质、程度、持续时间、频率、加重与缓解因素、演变过程"},
    {"key": "_guide.associated", "label": "伴随症状及有鉴别意义的阴性症状",
     "placeholder": "如：伴发热、寒战、咳嗽、咳痰，无胸痛、咯血、呼吸困难"},
    {"key": "_guide.treatment", "label": "诊治经过",
     "placeholder": "院外就诊机构、检查结果、用药名称/剂量/疗程及疗效"},
    {"key": "_guide.general", "label": "发病以来一般情况",
     "placeholder": "如：发病以来精神、食欲、睡眠可，大小便正常，体重无明显变化"},
]

AI_PRESETS = [
    {"id": "deepseek", "name": "DeepSeek", "baseUrl": "https://api.deepseek.com/v1",
     "model": "deepseek-chat", "note": "DeepSeek 开放平台，OpenAI 兼容接口"},
    {"id": "qwen", "name": "通义千问", "baseUrl": "https://dashscope.aliyuncs.com/compatible-mode/v1",
     "model": "qwen-plus", "note": "阿里云百炼 DashScope 兼容模式"},
    {"id": "glm", "name": "智谱 GLM", "baseUrl": "https://open.bigmodel.cn/api/paas/v4",
     "model": "glm-4-flash", "note": "智谱开放平台，模型名可按账号权限修改"},
    {"id": "kimi", "name": "Kimi", "baseUrl": "https://api.moonshot.cn/v1",
     "model": "moonshot-v1-8k", "note": "月之暗面开放平台，长病历可换更大上下文模型"},
    {"id": "custom", "name": "自定义", "baseUrl": "", "model": "",
     "note": "任意 OpenAI 兼容接口（POST {baseUrl}/chat/completions）"},
]


# ---------------------------------------------------------------------------
# Reusable sections
# ---------------------------------------------------------------------------

def chief_section(suggestions):
    return S("chief", "主诉", "主要症状（或体征）+ 持续时间，一句话概括，一般不超过 20 字", [
        F("chief.complaint", "主诉内容", "text", True,
          placeholder="如：发热伴咳嗽、咳痰3天",
          hint="按发生先后排列；不用诊断名词或检查结果代替症状；时间要具体。",
          suggestions=suggestions, rows=1),
    ])


def hpi_section(suggestions, hint, placeholder=None):
    return S("hpi", "现病史",
             "按时间顺序记录起病、主要症状、伴随症状、诊治经过和一般情况；可用「引导式采集」快速成稿",
             [
                 F("hpi.story", "现病史内容", "textarea", True,
                   rows=8,
                   placeholder=placeholder or "从起病时间与诱因写起，依次描述主要症状特点、伴随症状、诊治经过及发病以来一般情况……",
                   hint=hint or "务必写明起病时间、诱因、主要症状特点（部位/性质/程度/持续时间/加重缓解因素）、伴随症状及有鉴别意义的阴性症状、诊治经过和一般情况。",
                   suggestions=suggestions),
             ])


def focused_section(sid, title, subtitle, fields):
    return S(sid, title, subtitle, fields)


def past_section(exposure_sugs=None, include_vaccination=True, extra_fields=None):
    fields = [
        F("past.health", "一般健康状况", "text", True,
          placeholder="如：平素体健",
          suggestions=["平素体健", "体弱，易患感冒", "一般情况可"]),
        F("past.diseases", "既往疾病史", "text", True,
          placeholder="慢性病、传染病以外的各系统疾病及诊治情况",
          hint="记录疾病名称、诊断时间、治疗及控制情况；无则写“否认……”。",
          suggestions=["否认高血压、糖尿病、冠心病等慢性病史",
                       "高血压病史  年，最高血压  /  mmHg，规律服用  ",
                       "2型糖尿病病史  年，目前用药  ",
                       "否认肝炎、结核等传染病史"]),
        F("past.infectious", "传染病史", "text", True,
          placeholder="肝炎、结核、伤寒、麻疹、艾滋病等",
          suggestions=["否认肝炎、结核、伤寒等传染病史", "肺结核病史，已规范抗结核治疗"]),
        F("past.surgery", "手术及外伤史", "text", True,
          placeholder="手术名称、时间、医院；外伤名称、时间",
          suggestions=["否认手术、外伤史", "  年因  行  手术，术后恢复可", "否认重大外伤史"]),
        F("past.transfusion", "输血史", "text", True,
          placeholder="是否输过血或血制品，有无输血反应",
          suggestions=["否认输血史", "曾因  输血  次，无输血反应"]),
        F("past.allergy", "食物及药物过敏史", "text", True,
          placeholder="过敏原及过敏表现",
          hint="必填项，务必向患者及家属核实，并记录过敏表现。",
          suggestions=["否认食物及药物过敏史", "青霉素过敏（皮试阳性）", "头孢类药物过敏", "磺胺类药物过敏", "海鲜过敏"]),
    ]
    if include_vaccination:
        fields.append(F("past.vaccination", "预防接种史", "text", True,
                        placeholder="按计划接种情况",
                        suggestions=["按计划预防接种", "预防接种史不详"]))
    if extra_fields:
        fields.extend(extra_fields)
    fields.append(F("past.medication", "目前用药史", "text", False,
                    placeholder="长期或近期服用的药物名称、剂量、频次（无则写“无”）",
                    suggestions=["目前未规律服药", "长期服用  ，每次  ，每日  次", "近期服用  ，共  天"]))
    return S("past", "既往史", "一般健康状况、疾病史、传染病史、手术外伤、输血、过敏及用药史", fields)


def personal_section(exposure_sugs=None):
    return S("personal", "个人史", "出生地、职业、烟酒嗜好、毒品及疫区/毒物接触史", [
        F("personal.birth", "出生地及居住地", "text", False,
          placeholder="如：出生于江苏南京，久居本地",
          suggestions=["出生于  省  市，久居本地", "有疫区久居史（  ）"]),
        F("personal.occupation", "职业及工作条件", "text", True,
          placeholder="职业、工作环境、是否接触粉尘/毒物/放射性物质",
          suggestions=["  职业，工作环境良好，无粉尘及毒物接触", "学生", "退休", "务农", "无业"]),
        F("personal.smoking", "吸烟史", "text", True,
          placeholder="是否吸烟、年限、每日支数、是否戒烟",
          suggestions=["否认吸烟史", "吸烟  年，每日  支，未戒", "吸烟  年，每日  支，已戒  年"]),
        F("personal.alcohol", "饮酒史", "text", True,
          placeholder="是否饮酒、种类、年限、每日量、是否戒酒",
          suggestions=["否认饮酒史", "饮酒  年，每日  两（啤酒  ml），未戒", "已戒酒  年"]),
        F("personal.drugs", "毒品及特殊嗜好史", "text", True,
          placeholder="有无毒品接触及特殊嗜好",
          suggestions=["否认毒品接触史及特殊嗜好", "否认吸毒史"]),
        F("personal.exposure", "疫区、毒物及放射性物质接触史", "text", True,
          placeholder="疫区/疫水接触，毒物、粉尘、放射性物质接触",
          suggestions=exposure_sugs or ["否认疫区接触史及毒物、放射性物质接触史",
                                         "否认疫水接触史",
                                         "无粉尘、毒物及放射性物质接触史"]),
    ])


def reproductive_section():
    return S("repro", "婚育史与月经史", "婚姻、配偶及子女情况；女性填写月经史", [
        F("repro.marital", "婚育史", "text", True,
          placeholder="婚姻状况、配偶及子女健康状况",
          suggestions=["未婚未育", "已婚未育", "已婚，育有1子，配偶及子女体健",
                       "已婚，育有1子1女，配偶及子女体健"]),
        F("repro.menstrual", "月经史", "text", True, applies_to="female",
          placeholder="初潮年龄、经期/周期、末次月经（LMP）、经量、痛经、绝经年龄",
          hint="女性填写：初潮年龄 经期天数/月经周期，LMP：年-月-日，经量、颜色、痛经及伴随症状；绝经者记录绝经年龄。",
          suggestions=["初潮13岁，经期5天/周期28天，LMP：2026-12-10，经量中等，无痛经",
                       "初潮  岁，经期  /周期  天，LMP：  ，经量  ，痛经  ",
                       "已绝经，绝经年龄  岁"]),
    ])


def family_section(normal=None, suggestions=None):
    return S("family", "家族史", "父母、兄弟姐妹、子女健康状况；家族性遗传病及传染病史", [
        F("family.history", "家族史", "textarea", True, rows=2,
          placeholder="父母、兄弟姐妹及子女健康状况；家族中是否有同类疾病、遗传病或传染病",
          hint="注意记录与患者所患疾病有关的家族史（如糖尿病、高血压、冠心病、肿瘤、遗传病等）。",
          normal=normal or "父母健在，兄弟姐妹及子女体健，否认家族性遗传病及传染病史。",
          suggestions=suggestions or ["父亲患高血压  年", "母亲患糖尿病  年",
                                       "否认家族性遗传病及传染病史", "家族中有  病史"]),
    ])


VITALS_FIELDS = [
    F("vitals.temp", "体温（T）", "number", True, unit="℃", placeholder="36.5",
      warn=(36.0, 37.3)),
    F("vitals.pulse", "脉搏（P）", "number", True, unit="次/分", placeholder="78",
      warn=(60, 100)),
    F("vitals.resp", "呼吸（R）", "number", True, unit="次/分", placeholder="18",
      warn=(12, 20)),
    F("vitals.sbp", "收缩压（SBP）", "number", True, unit="mmHg", placeholder="120",
      warn=(90, 140)),
    F("vitals.dbp", "舒张压（DBP）", "number", True, unit="mmHg", placeholder="80",
      warn=(60, 90)),
    F("vitals.spo2", "血氧饱和度（SpO₂）", "number", True, unit="%", placeholder="98",
      warn=(95, 100)),
    F("vitals.height", "身高", "number", False, unit="cm", placeholder="170"),
    F("vitals.weight", "体重", "number", False, unit="kg", placeholder="65"),
    F("vitals.bmi", "BMI（自动计算）", "computed", False, unit="kg/m²", formula="bmi"),
]


def vitals_section(extra=None, omit=None, required_height_weight=False):
    omit = set(omit or [])
    fields = []
    for item in VITALS_FIELDS:
        if item["id"] in omit:
            continue
        copied = dict(item)
        copied["suggestions"] = item.get("suggestions", [])
        if required_height_weight and item["id"] in ("vitals.height", "vitals.weight"):
            copied["required"] = True
        fields.append({k: v for k, v in copied.items() if k != "suggestions" or v})
    if extra:
        # insert extra fields (e.g. head circumference) before BMI if present
        if fields and fields[-1]["id"] == "vitals.bmi":
            bmi = fields.pop()
            fields.extend(extra)
            fields.append(bmi)
        else:
            fields.extend(extra)
    return S("vitals", "生命体征", "入室/入院时生命体征；身高、体重、BMI 可自动计算", fields)


def _exam(fid, label, normal, suggestions, required=True):
    return F(fid, label, "textarea", required, rows=1, normal=normal, suggestions=suggestions)


PE_FIELDS = [
    _exam("pe.general", "一般情况",
          "神志清楚，精神可，发育正常，营养中等，自主体位，查体合作。",
          ["急性病容", "慢性病容", "精神差", "发育迟缓", "营养不良", "被动体位", "查体不合作"]),
    _exam("pe.skin", "皮肤、黏膜",
          "皮肤黏膜无黄染、皮疹及出血点，弹性良好，温湿度适中；巩膜无黄染，口唇无发绀。",
          ["皮肤巩膜黄染", "可见皮疹", "皮肤干燥、弹性差", "皮肤苍白", "皮肤湿冷", "紫绀", "出血点/瘀斑", "黏膜溃疡", "蜘蛛痣", "肝掌"]),
    _exam("pe.nodes", "浅表淋巴结",
          "全身浅表淋巴结未触及肿大。",
          ["颈部可触及肿大淋巴结", "锁骨上可触及肿大淋巴结", "腋窝可触及肿大淋巴结", "腹股沟可触及肿大淋巴结"]),
    _exam("pe.head", "头部（头颅、眼、耳、鼻、口腔）",
          "头颅大小、形态正常，无压痛及包块；眼睑无水肿，结膜无苍白、充血，巩膜无黄染，双侧瞳孔等大等圆，直径约3mm，对光反射灵敏，眼球各方向运动自如；双侧耳廓无畸形，外耳道无异常分泌物，乳突区无压痛，听力粗测正常；鼻外形正常，鼻中隔无偏曲，双侧鼻腔通畅，无异常分泌物，鼻窦区无压痛；口唇无发绀，口腔黏膜光滑无溃疡，牙龈无红肿及出血，伸舌居中，咽部无充血，双侧扁桃体无肿大。",
          ["方颅", "巨颅", "小头畸形", "头皮血肿", "头颅压痛", "结膜苍白", "结膜充血", "巩膜黄染", "眼睑水肿",
           "瞳孔不等大", "对光反射迟钝", "眼球运动受限", "耳廓畸形", "外耳道异常分泌物", "乳突压痛", "听力下降",
           "鼻中隔偏曲", "鼻腔异常分泌物", "鼻窦区压痛", "口唇发绀", "口腔溃疡", "牙龈红肿出血", "伸舌偏斜",
           "咽部充血", "扁桃体肿大"]),
    _exam("pe.neck", "颈部",
          "颈软，无抵抗，颈静脉无怒张，气管居中，甲状腺未触及肿大，未闻及血管杂音。",
          ["颈抵抗", "颈静脉怒张", "气管偏移", "甲状腺肿大", "甲状腺可触及结节", "可闻及血管杂音", "颈部包块", "颈部压痛"]),
    _exam("pe.chest", "胸廓",
          "胸廓对称，无畸形，胸骨无压痛，肋间隙正常，双侧乳房对称，未触及肿块。",
          ["桶状胸", "扁平胸", "鸡胸", "漏斗胸", "胸廓不对称", "肋间隙增宽", "肋间隙变窄", "胸骨压痛",
           "肋骨压痛", "乳房肿块", "胸壁静脉曲张"]),
    _exam("pe.lungs", "肺脏",
          "双侧呼吸运动对称，呼吸动度一致，触觉语颤对称，叩诊呈清音，双肺呼吸音清，未闻及干湿性啰音及胸膜摩擦音。",
          ["呼吸动度减弱", "语颤增强", "语颤减弱", "叩诊呈浊音", "叩诊呈实音", "叩诊呈过清音", "双肺呼吸音粗",
           "可闻及湿性啰音", "可闻及干性啰音", "可闻及哮鸣音", "呼吸音减弱", "呼吸音消失", "胸膜摩擦音"]),
    _exam("pe.heart", "心脏",
          "心前区无隆起，心尖搏动位置正常，未触及震颤及心包摩擦感，心界不大，心律齐，各瓣膜听诊区未闻及病理性杂音及心包摩擦音。",
          ["心前区隆起", "心尖搏动弥散", "可触及震颤", "心界向左下扩大", "心率增快", "心率减慢",
           "心率绝对不齐，第一心音强弱不等", "各瓣膜听诊区可闻及杂音", "心包摩擦音"]),
    _exam("pe.abdomen", "腹部",
          "腹平坦，未见胃肠型及蠕动波，腹壁静脉无曲张，腹软，全腹无压痛及反跳痛，移动性浊音阴性，肠鸣音正常，4次/分。",
          ["腹胀", "腹部膨隆", "腹壁静脉曲张", "可见胃肠型及蠕动波", "腹肌紧张", "压痛（部位：  ）", "反跳痛",
           "移动性浊音阳性", "液波震颤阳性", "肠鸣音减弱", "肠鸣音亢进", "未闻及肠鸣音", "腹部手术瘢痕", "脐疝"]),
    _exam("pe.abdomen.organs", "腹部器官",
          "肝脏未触及，肝区无叩击痛，胆囊未触及，Murphy征阴性，脾脏未触及，双肾未触及，双肾区无叩击痛，膀胱区无膨隆及压痛。",
          ["肝大（肋下  cm）", "肝区叩击痛", "胆囊可触及", "胆囊压痛", "Murphy征阳性", "脾大（肋下  cm）",
           "肾区叩击痛", "膀胱区膨隆", "膀胱区压痛", "腹部包块（部位/大小/质地/活动度：  ）"]),
    _exam("pe.anus", "肛门、直肠",
          "未查。",
          ["未查", "肛门外观未见异常，直肠指检未及异常", "肛门畸形", "肛裂", "肛瘘", "外痔", "内痔脱出",
           "直肠指检触及肿块（距肛缘  cm）", "指套染血", "肛门括约肌松弛", "直肠前壁触痛", "前列腺增生"],
          required=False),
    _exam("pe.genital", "外生殖器",
          "未查。",
          ["未查", "外生殖器发育正常，无畸形及溃疡", "外生殖器畸形", "外生殖器溃疡", "女性外阴异常分泌物",
           "男性鞘膜积液", "包皮过长/包茎", "睾丸肿块"],
          required=False),
    _exam("pe.spine", "脊柱、四肢",
          "脊柱生理弯曲存在，无畸形、压痛及叩击痛，活动自如；四肢无畸形，无肿胀及瘀斑，肌肉无萎缩，关节无红肿，活动自如，双下肢无水肿。",
          ["脊柱侧弯", "脊柱后凸", "脊柱前凸", "脊柱压痛", "脊柱叩击痛", "四肢畸形", "骨折畸形", "关节红肿",
           "关节活动受限", "杵状指（趾）", "双下肢水肿", "肌肉萎缩", "下肢静脉曲张", "足背动脉搏动减弱"]),
    _exam("pe.neuro", "神经系统",
          "四肢肌力、肌张力正常，生理反射存在，病理反射未引出，脑膜刺激征阴性。",
          ["肌力减退（  级）", "肌张力增高", "肌张力减低", "生理反射减弱", "病理反射阳性（Babinski征）",
           "脑膜刺激征阳性", "感觉减退"]),
]

def pe_section(omit=None, include=None, extra=None, subtitle=None):
    omit = set(omit or [])
    items = []
    for item in PE_FIELDS:
        if item["id"] in omit:
            continue
        if include is not None and item["id"] not in include:
            continue
        items.append(dict(item))
    if extra:
        items.extend(extra)
    return S("pe", "体格检查",
             subtitle or "按视、触、叩、听顺序记录各系统检查结果；可使用「一键正常」快速填入正常体征后再修改异常项",
             items, normal_preset=True)


def aux_section(suggestions, hint=None):
    return S("aux", "辅助检查", "记录院外及入院后已完成的实验室、影像、心电图等检查结果（注明日期及机构）；尚未检查填“暂缺”", [
        F("aux.results", "辅助检查结果", "textarea", True, rows=4,
          placeholder="按检查日期列出：检查项目、结果、检查机构；无则填“暂缺”",
          hint=hint or "只记录已获得的结果，不臆造数据；危急值需标注并立即处理。",
          suggestions=suggestions),
    ])


def diagnosis_section(primary_sugs=None, differential_sugs=None, basis_hint=None):
    return S("diagnosis", "诊断与依据", "初步诊断按主次排列；诊断依据按“病史—体征—辅助检查”分条书写；鉴别诊断要有针对性", [
        F("diag.primary", "初步诊断", "textarea", True, rows=2,
          placeholder="1. 主要诊断\n2. 次要诊断（按系统及严重程度排列）",
          hint="主要诊断在前；待查疾病注明“待查”并列出可能的诊断方向。",
          suggestions=primary_sugs),
        F("diag.basis", "诊断依据", "textarea", True, rows=4,
          placeholder="1. 病史：……\n2. 体征：……\n3. 辅助检查：……",
          hint=basis_hint or "每条依据注明来自病史、体格检查还是辅助检查，并与诊断逐一对应。",
          suggestions=["1. 病史：", "2. 体征：", "3. 辅助检查："]),
        F("diag.differential", "鉴别诊断", "textarea", True, rows=4,
          placeholder="疾病名称：支持点……；不支持点/待排依据……",
          hint="至少列出 2–3 个需要鉴别的疾病，并写明支持点与不支持点，避免只罗列病名。",
          suggestions=differential_sugs),
    ])


def plan_section(exam_sugs=None, treatment_sugs=None, monitor_sugs=None, extra_first=None):
    fields = []
    if extra_first:
        fields.extend(extra_first)
    fields.extend([
        F("plan.exams", "进一步检查", "textarea", True, rows=3,
          placeholder="入院后计划完善的检查项目及目的",
          suggestions=exam_sugs or ["完善血常规、尿常规、粪常规", "完善肝肾功能、电解质、血糖、血脂",
                                    "完善心电图、胸部影像学检查", "完善超声检查"]),
        F("plan.treatment", "治疗计划", "textarea", True, rows=4,
          placeholder="一般治疗、对因治疗、对症治疗、必要时手术/介入/会诊",
          suggestions=treatment_sugs or ["一般治疗：卧床休息，吸氧，心电监护", "对因治疗：", "对症治疗：", "必要时请  科会诊"]),
        F("plan.monitoring", "病情观察与医患沟通", "textarea", True, rows=2,
          placeholder="观察指标、复查计划、病情告知及知情同意",
          suggestions=monitor_sugs or ["密切观察生命体征及病情变化", "向患者及家属交代病情及可能出现的风险",
                                       "签署相关知情同意书"]),
    ])
    return S("plan", "诊疗计划", "进一步检查、治疗原则与具体方案、病情观察及医患沟通", fields)
