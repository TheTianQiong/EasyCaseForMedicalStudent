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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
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

private data class EditableExamField(
    val id: String = "",
    val label: String = "",
    val type: String = "textarea",
    val required: Boolean = true,
    val normal: String = "",
    val suggestions: String = "",
    val placeholder: String = "",
    val hint: String = "",
    val unit: String = "",
)

private val EXAM_FIELD_TYPES = listOf(
    "textarea" to "多行文本",
    "text" to "单行文本",
    "number" to "数字",
    "decimal" to "小数",
)

/** Editor for the built-in 体格检查 section; saved locally per template to match different hospital formats. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExamTemplateDialog(
    vm: AppViewModel,
    template: Template,
    currentPe: SectionDef?,
    hasOverride: Boolean,
    onDismiss: () -> Unit,
) {
    var title by remember(template.id) { mutableStateOf(currentPe?.title?.ifBlank { "体格检查" } ?: "体格检查") }
    var subtitle by remember(template.id) { mutableStateOf(currentPe?.subtitle.orEmpty()) }
    var fields by remember(template.id) {
        mutableStateOf(
            (currentPe?.fields.orEmpty()).map { f ->
                EditableExamField(
                    id = f.id,
                    label = f.label,
                    type = f.type.ifBlank { "textarea" }.let { if (it in setOf("textarea", "text", "number", "decimal")) it else "textarea" },
                    required = f.required,
                    normal = f.normal.orEmpty(),
                    suggestions = f.suggestions.joinToString("\n"),
                    placeholder = f.placeholder,
                    hint = f.hint,
                    unit = f.unit,
                )
            }.ifEmpty { listOf(EditableExamField(id = "pe.general", label = "一般情况")) }
        )
    }
    var error by remember { mutableStateOf("") }
    var confirmReset by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()

    fun move(index: Int, delta: Int) {
        val target = index + delta
        if (target !in fields.indices) return
        fields = fields.toMutableList().also { val item = it.removeAt(index); it.add(target, item) }
    }

    fun save() {
        val valid = fields.filter { it.label.isNotBlank() }
        if (valid.isEmpty()) {
            error = "请至少保留一个带名称的体格检查字段"
            return
        }
        val secFields = valid.map { ef ->
            val type = if (ef.type in setOf("textarea", "text", "number", "decimal")) ef.type else "textarea"
            FieldDef(
                id = ef.id,
                label = ef.label.trim(),
                type = type,
                required = ef.required,
                placeholder = ef.placeholder.trim().take(120),
                hint = ef.hint.trim().take(160),
                suggestions = ef.suggestions.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
                normal = ef.normal.trim().take(1000).ifEmpty { null },
                unit = if (type == "number" || type == "decimal") ef.unit.trim().take(16) else "",
                rows = if (type == "textarea") 1 else null,
            )
        }
        val ok = vm.savePeTemplate(
            template.id,
            SectionDef(
                id = CustomModules.PE_OVERRIDE_ID,
                title = title.trim().ifEmpty { "体格检查" },
                subtitle = subtitle.trim().take(80),
                normalPreset = true,
                fields = secFields,
            ),
        )
        if (!ok) error = "保存失败：请检查字段名称" else onDismiss()
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).heightIn(max = 740.dp),
        ) {
            Column(Modifier.padding(16.dp).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("体格检查模板", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "${template.name} · 可改章节标题、字段名称/顺序/必填、一键正常默认值与快捷短语",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, contentDescription = "关闭") }
                }
                Text(
                    "不同医院对体格检查的格式与条目要求不同：可自由增删、排序字段并调整正常描述，适配本院病历模板。保存后仅本机生效，可在模板页恢复默认；已有病历中同名字段的内容会保留。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(40); error = "" },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("章节标题") },
                    placeholder = { Text("体格检查") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                )
                OutlinedTextField(
                    value = subtitle,
                    onValueChange = { subtitle = it.take(80) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("章节说明（可选，仅填写页显示）") },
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
                                TextButton(onClick = { move(index, -1) }, enabled = index > 0, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp)) { Text("上移") }
                                TextButton(onClick = { move(index, 1) }, enabled = index < fields.lastIndex, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp)) { Text("下移") }
                                IconButton(onClick = { if (fields.size > 1) fields = fields.filterIndexed { i, _ -> i != index } }, enabled = fields.size > 1) {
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
                                placeholder = { Text("如：皮肤、黏膜 / 头部（头颅、眼、耳、鼻、口腔）") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = field.required,
                                    onCheckedChange = { checked -> fields = fields.mapIndexed { i, f -> if (i == index) f.copy(required = checked) else f } },
                                )
                                Text("必填", style = MaterialTheme.typography.labelMedium)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "不勾选时该字段留空不会出现在导出中；一键正常仍会填入默认值",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text("填写方式", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                EXAM_FIELD_TYPES.forEach { (code, label) ->
                                    SelectChip(label, field.type == code, onClick = {
                                        fields = fields.mapIndexed { i, f -> if (i == index) f.copy(type = code) else f }
                                    })
                                }
                            }
                            OutlinedTextField(
                                value = field.normal,
                                onValueChange = { v -> fields = fields.mapIndexed { i, f -> if (i == index) f.copy(normal = v.take(1000)) else f } },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("一键正常默认值（正常查体描述）") },
                                placeholder = { Text("留空则「一键正常」不填写该项") },
                                minLines = 2,
                                maxLines = 4,
                                shape = RoundedCornerShape(12.dp),
                            )
                            OutlinedTextField(
                                value = field.suggestions,
                                onValueChange = { v -> fields = fields.mapIndexed { i, f -> if (i == index) f.copy(suggestions = v.take(1200)) else f } },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("快捷异常短语（每行一条）") },
                                placeholder = { Text("如：双肺呼吸音粗\n可闻及湿性啰音") },
                                minLines = 2,
                                maxLines = 4,
                                shape = RoundedCornerShape(12.dp),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = field.hint,
                                    onValueChange = { v -> fields = fields.mapIndexed { i, f -> if (i == index) f.copy(hint = v.take(160)) else f } },
                                    modifier = Modifier.weight(1f),
                                    label = { Text("填写提示（可选）") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                )
                                OutlinedTextField(
                                    value = field.placeholder,
                                    onValueChange = { v -> fields = fields.mapIndexed { i, f -> if (i == index) f.copy(placeholder = v.take(120)) else f } },
                                    modifier = Modifier.weight(1f),
                                    label = { Text("占位提示（可选）") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                )
                            }
                            if (field.type == "number" || field.type == "decimal") {
                                OutlinedTextField(
                                    value = field.unit,
                                    onValueChange = { v -> fields = fields.mapIndexed { i, f -> if (i == index) f.copy(unit = v.take(16)) else f } },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("单位（可选）") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                )
                            }
                        }
                    }
                }
                OutlinedButton(onClick = { fields = fields + EditableExamField() }, shape = RoundedCornerShape(12.dp)) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("添加查体字段")
                }
                if (error.isNotBlank()) Text(error, style = MaterialTheme.typography.labelMedium, color = CriticalColor())
                Text(
                    "提示：标准病历按字段顺序输出为「**字段名称：**内容」；生命体征在导出中固定按 4 栏无框显示「**体温（T）：**36.5℃」形式。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { save() }, shape = RoundedCornerShape(12.dp)) { Text("保存模板") }
                    if (hasOverride) {
                        OutlinedButton(onClick = { confirmReset = true }, shape = RoundedCornerShape(12.dp)) { Text("恢复默认") }
                    }
                    OutlinedButton(onClick = onDismiss, shape = RoundedCornerShape(12.dp)) { Text("取消") }
                }
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("恢复默认体格检查模板？") },
            text = { Text("将删除当前模板的本机自定义体格检查字段/顺序/默认值，恢复为内置全面查体模板。已有病历数据不会被删除。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    vm.resetPeTemplate(template.id)
                    onDismiss()
                }) { Text("恢复默认", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("取消") } },
        )
    }
}
