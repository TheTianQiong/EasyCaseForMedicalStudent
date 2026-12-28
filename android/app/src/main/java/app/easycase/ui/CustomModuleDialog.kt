package app.easycase.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.easycase.core.CustomModules
import app.easycase.data.FieldDef
import app.easycase.data.SectionDef
import app.easycase.data.Template

// ---------------------------------------------------------------------------
// Custom module manager + editor (案例摘要 / 学习收获 / 带教点评 / 任意字段)
// ---------------------------------------------------------------------------

private data class EditableField(
    val id: String = "",
    val label: String = "",
    val type: String = "textarea",
    val required: Boolean = false,
    val hint: String = "",
    val placeholder: String = "",
    val options: String = "",
    val unit: String = "",
)

private val FIELD_TYPES = listOf(
    "text" to "单行文本",
    "textarea" to "多行文本",
    "number" to "数字",
    "decimal" to "小数",
    "select" to "单选",
    "multi" to "多选",
)

private data class ModulePreset(
    val name: String,
    val title: String,
    val subtitle: String,
    val label: String,
    val hint: String,
    val placeholder: String,
)

private val MODULE_PRESETS = listOf(
    ModulePreset(
        "案例摘要",
        "案例摘要",
        "供教学讨论使用的病例摘要",
        "案例摘要",
        "简要概括主诉、现病史、查体、辅助检查、诊断与诊治要点",
        "患者××，因……就诊，查体……，辅助检查……，初步诊断……，予……治疗。",
    ),
    ModulePreset(
        "学习收获",
        "学习收获",
        "本次接诊与病历书写的学习体会",
        "学习收获",
        "总结问诊技巧、鉴别诊断思路、沟通方式与不足之处",
        "通过本例掌握了……问诊要点，认识到……",
    ),
    ModulePreset(
        "带教点评",
        "带教点评",
        "带教老师或小组互评意见",
        "带教点评",
        "记录带教老师或同学的点评与改进建议",
        "问诊条理清晰，需进一步追问……",
    ),
    ModulePreset(
        "空白模块",
        "",
        "",
        "内容",
        "",
        "",
    ),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomModuleDialog(
    vm: AppViewModel,
    template: Template,
    modules: List<SectionDef>,
    onDismiss: () -> Unit,
) {
    var editingId by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var subtitle by remember { mutableStateOf("") }
    var fields by remember { mutableStateOf(listOf(EditableField())) }
    var error by remember { mutableStateOf("") }
    val scroll = rememberScrollState()
    val accent = parseHexColor(template.accent)

    fun applyPreset(p: ModulePreset) {
        editingId = ""
        title = p.title
        subtitle = p.subtitle
        fields = listOf(
            EditableField(
                label = p.label,
                type = "textarea",
                hint = p.hint,
                placeholder = p.placeholder,
            )
        )
        error = ""
    }

    fun loadModule(m: SectionDef) {
        editingId = m.id
        title = m.title
        subtitle = m.subtitle
        fields = if (m.fields.isEmpty()) listOf(EditableField()) else m.fields.map { f ->
            EditableField(
                id = f.id,
                label = f.label,
                type = f.type,
                required = f.required,
                hint = f.hint,
                placeholder = f.placeholder,
                options = f.options.joinToString("\n"),
                unit = f.unit,
            )
        }
        error = ""
    }

    fun resetEditor() {
        editingId = ""
        title = ""
        subtitle = ""
        fields = listOf(EditableField())
        error = ""
    }

    fun save() {
        val t = title.trim()
        if (t.isEmpty()) {
            error = "请填写模块名称"
            return
        }
        val valid = fields.filter { it.label.isNotBlank() }
        if (valid.isEmpty()) {
            error = "请至少添加一个带名称的字段"
            return
        }
        val moduleId = if (editingId.startsWith(CustomModules.PREFIX)) {
            editingId
        } else {
            CustomModules.PREFIX + vm.nextModuleKey(modules.map { it.id }.toSet())
        }
        val secFields = valid.mapIndexed { idx, ef ->
            val fid = if (ef.id.startsWith("$moduleId.")) ef.id else "$moduleId.f${idx + 1}"
            val options = ef.options.split('\n', '，', ',', '；', ';')
                .map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            val type = if ((ef.type == "select" || ef.type == "multi") && options.isEmpty()) "text" else ef.type
            FieldDef(
                id = fid,
                label = ef.label.trim(),
                type = type,
                required = ef.required,
                placeholder = ef.placeholder.trim(),
                hint = ef.hint.trim(),
                options = options,
                unit = ef.unit.trim(),
                rows = if (type == "textarea") 4 else null,
            )
        }
        vm.saveCustomModule(
            template.id,
            SectionDef(
                id = moduleId,
                title = t,
                subtitle = subtitle.trim(),
                normalPreset = false,
                fields = secFields,
            ),
        )
        resetEditor()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            tonalElevation = 3.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
                .heightIn(max = 700.dp),
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("自定义模块", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "${template.name} · 保存后同步显示在病历填写、质控与导出中",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭")
                    }
                }

                if (modules.isNotEmpty()) {
                    Text("已有自定义模块（${modules.size}）", style = MaterialTheme.typography.titleSmall)
                    modules.forEach { m ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f),
                            border = BorderStroke(
                                1.dp,
                                if (editingId == m.id) accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(m.title, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        m.fields.joinToString("、") { it.label }.take(80),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                    )
                                }
                                IconButton(onClick = { loadModule(m) }) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "编辑 ${m.title}")
                                }
                                IconButton(onClick = {
                                    if (editingId == m.id) resetEditor()
                                    vm.deleteCustomModule(template.id, m.id)
                                }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "删除 ${m.title}")
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }

                Text("快速新建", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    MODULE_PRESETS.forEach { p ->
                        ActionChip(p.name, onClick = { applyPreset(p) })
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (editingId.startsWith(CustomModules.PREFIX)) "编辑模块" else "新建模块", style = MaterialTheme.typography.titleSmall)
                    if (editingId.startsWith(CustomModules.PREFIX)) {
                        TextButton(onClick = { resetEditor() }) { Text("取消编辑") }
                    }
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(40); error = "" },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("模块名称 *") },
                    placeholder = { Text("如：案例摘要") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                )
                OutlinedTextField(
                    value = subtitle,
                    onValueChange = { subtitle = it.take(80) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("模块说明（可选）") },
                    placeholder = { Text("显示在病历填写页顶部，例如：供教学讨论使用的病例摘要") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                )

                fields.forEachIndexed { index, field ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.8f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("字段 ${index + 1}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                                Checkbox(
                                    checked = field.required,
                                    onCheckedChange = { checked ->
                                        fields = fields.mapIndexed { i, f -> if (i == index) f.copy(required = checked) else f }
                                    },
                                )
                                Text("必填", style = MaterialTheme.typography.labelMedium)
                                Spacer(Modifier.width(4.dp))
                                IconButton(
                                    onClick = {
                                        if (fields.size > 1) fields = fields.filterIndexed { i, _ -> i != index }
                                    },
                                    enabled = fields.size > 1,
                                ) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "删除字段")
                                }
                            }
                            OutlinedTextField(
                                value = field.label,
                                onValueChange = { v ->
                                    fields = fields.mapIndexed { i, f -> if (i == index) f.copy(label = v.take(40)) else f }
                                    error = ""
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("字段名称 *") },
                                placeholder = { Text("如：案例摘要") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                            )
                            Text("填写方式", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                FIELD_TYPES.forEach { (code, label) ->
                                    SelectChip(label, field.type == code, onClick = {
                                        fields = fields.mapIndexed { i, f -> if (i == index) f.copy(type = code) else f }
                                    })
                                }
                            }
                            if (field.type == "select" || field.type == "multi") {
                                OutlinedTextField(
                                    value = field.options,
                                    onValueChange = { v ->
                                        fields = fields.mapIndexed { i, f -> if (i == index) f.copy(options = v) else f }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("选项（每行一个，或用逗号分隔）") },
                                    placeholder = { Text("选项一\n选项二\n选项三") },
                                    minLines = 2,
                                    maxLines = 4,
                                    shape = RoundedCornerShape(12.dp),
                                )
                            }
                            OutlinedTextField(
                                value = field.hint,
                                onValueChange = { v ->
                                    fields = fields.mapIndexed { i, f -> if (i == index) f.copy(hint = v.take(160)) else f }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("填写提示（可选）") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = field.placeholder,
                                    onValueChange = { v ->
                                        fields = fields.mapIndexed { i, f -> if (i == index) f.copy(placeholder = v.take(120)) else f }
                                    },
                                    modifier = Modifier.weight(1.6f),
                                    label = { Text("示例内容（可选）") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                )
                                if (field.type == "number" || field.type == "decimal") {
                                    OutlinedTextField(
                                        value = field.unit,
                                        onValueChange = { v ->
                                            fields = fields.mapIndexed { i, f -> if (i == index) f.copy(unit = v.take(16)) else f }
                                        },
                                        modifier = Modifier.weight(0.7f),
                                        label = { Text("单位") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(12.dp),
                                    )
                                }
                            }
                            Text(
                                if (field.type == "textarea" || field.type == "text") "需要数字输入时请选择「数字」或「小数」；模板示例中的数字可用 {{num}} 占位并弹出数字键盘"
                                else "填写时自动使用数字/选择输入方式",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                OutlinedButton(
                    onClick = { fields = fields + EditableField() },
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("添加字段")
                }
                if (error.isNotBlank()) {
                    Text(error, style = MaterialTheme.typography.labelMedium, color = CriticalColor())
                }
                Text(
                    "保存后点击「用此模板新建」即可填写自定义模块；导出的标准病历会在「诊疗计划」之后、签名之前输出对应章节；若某模块值留空则不会出现在导出文档中。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { save() }, shape = RoundedCornerShape(12.dp)) {
                        Text(if (editingId.startsWith(CustomModules.PREFIX)) "保存修改" else "保存模块")
                    }
                    OutlinedButton(onClick = onDismiss, shape = RoundedCornerShape(12.dp)) {
                        Text("关闭")
                    }
                }
            }
        }
    }
}
