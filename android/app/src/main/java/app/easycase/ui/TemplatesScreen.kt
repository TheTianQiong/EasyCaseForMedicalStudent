package app.easycase.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.easycase.core.CustomModules
import app.easycase.data.FieldDef
import app.easycase.data.SectionDef
import app.easycase.data.Template

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemplatesScreen(vm: AppViewModel, state: AppState) {
    var expandedId by rememberSaveable { mutableStateOf("") }
    var customDialogTemplateId by rememberSaveable { mutableStateOf("") }
    var examDialogTemplateId by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            windowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            title = {
                Column {
                    Text("科室模板", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "${state.catalog.templates.size} 个科室模板 · 按专科要求设计的病历结构",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Text(
                        "每个模板包含专属的问诊清单、专科问诊要点、体格检查与专科查体、辅助检查提示、红旗预警与鉴别诊断思路。点击「章节模板」可选择任意章节（主诉、现病史、专科问诊、既往史、个人史、婚育史、家族史、生命体征、体格检查、辅助检查、诊断、诊疗计划等）按本院格式修改标题、字段、顺序、必填、选项与默认值（仅本机生效）；模板结构与导出格式两端一致。",
                        modifier = Modifier.padding(14.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            items(state.catalog.templates, key = { it.id }) { tpl ->
                TemplateCard(
                    template = tpl,
                    expanded = expandedId == tpl.id,
                    customCount = vm.customModulesFor(tpl.id).size,
                    customizedCount = tpl.sections.count { !it.id.startsWith(CustomModules.PREFIX) && vm.sectionTemplateFor(tpl.id, it.id) != null },
                    onToggle = { expandedId = if (expandedId == tpl.id) "" else tpl.id },
                    onCreate = { vm.createRecord(tpl.id) },
                    onCustomModules = { customDialogTemplateId = tpl.id },
                    onExamTemplate = { examDialogTemplateId = tpl.id },
                )
            }
        }
    }
    val customTemplate = state.catalog.templates.firstOrNull { it.id == customDialogTemplateId }
    if (customTemplate != null) {
        CustomModuleDialog(
            vm = vm,
            template = customTemplate,
            modules = vm.customModulesFor(customTemplate.id),
            onDismiss = { customDialogTemplateId = "" },
        )
    }
    val examTemplate = state.catalog.templates.firstOrNull { it.id == examDialogTemplateId }
    if (examTemplate != null) {
        ExamTemplateDialog(
            vm = vm,
            template = examTemplate,
            onDismiss = { examDialogTemplateId = "" },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TemplateCard(
    template: Template,
    expanded: Boolean,
    customCount: Int,
    customizedCount: Int,
    onToggle: () -> Unit,
    onCreate: () -> Unit,
    onCustomModules: () -> Unit,
    onExamTemplate: () -> Unit,
) {
    val fieldCount = remember(template) { template.sections.sumOf { it.fields.size } }
    val accent = parseHexColor(template.accent)
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TemplateAvatar(template.accent, template.icon, 48.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(template.name, style = MaterialTheme.typography.titleMedium)
                        StatusBadge(template.department, accent.copy(alpha = 0.12f), accent)
                    }
                    Text(
                        "适用：${template.suitableFor}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(template.description, style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MetaChip("${template.sections.size} 个模块")
                MetaChip("$fieldCount 个字段")
                MetaChip("${template.checklist.size} 项问诊清单")
                if (template.redFlags.isNotEmpty()) MetaChip("${template.redFlags.size} 条预警规则")
                if (template.checklist.isNotEmpty()) {
                    MetaChip("${template.checklist.count { it.priority == "high" }} 项重点")
                }
                if (customCount > 0) MetaChip("$customCount 个自定义模块")
                if (customizedCount > 0) MetaChip("已定制 $customizedCount 个章节")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = onCreate, shape = RoundedCornerShape(12.dp)) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("用此模板新建")
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onToggle, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text(if (expanded) "收起" else "详情")
                    Icon(
                        if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onExamTemplate, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text("章节模板")
                }
                TextButton(onClick = onCustomModules, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text("自定义模块")
                }
            }
            if (expanded) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                DetailBlock("质控要点") { Text(template.aiFocus, style = MaterialTheme.typography.bodySmall) }
                DetailBlock("病历结构") {
                    template.sections.forEachIndexed { index, section ->
                        val required = section.fields.count { it.required && it.type != "computed" }
                        val isCustom = section.id.startsWith(CustomModules.PREFIX)
                        Row(
                            modifier = Modifier.padding(vertical = 3.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Surface(shape = CircleShape, color = accent.copy(alpha = 0.14f), modifier = Modifier.size(20.dp)) {
                                Text(
                                    "${index + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accent,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(section.title, style = MaterialTheme.typography.titleSmall)
                                    if (isCustom) {
                                        StatusBadge("自定义", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                                    }
                                    Text(
                                        if (required > 0) "必填 $required 项" else "选填",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (section.subtitle.isNotBlank()) {
                                    Text(
                                        section.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        "点击「章节模板」可选择任意内置章节，按不同医院格式修改章节标题、字段名称/类型/顺序/必填/单选多选选项/正常默认值与快捷短语（仅本机生效，可随时按章节恢复默认）；点击「自定义模块」可添加案例摘要、学习收获、带教点评或任意字段模块。两者都会出现在病历填写页并与病历一起导出。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onExamTemplate, shape = RoundedCornerShape(12.dp)) { Text("定制章节模板") }
                        OutlinedButton(onClick = onCustomModules, shape = RoundedCornerShape(12.dp)) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("管理自定义模块")
                        }
                    }
                }
                if (template.checklist.isNotEmpty()) {
                    DetailBlock("重点问诊清单") {
                        template.checklist.filter { it.priority == "high" }.forEach { item ->
                            BulletLine(item.text, MaterialTheme.colorScheme.onSurface)
                        }
                        val normalCount = template.checklist.count { it.priority != "high" }
                        if (normalCount > 0) {
                            Text(
                                "另有 $normalCount 项常规核对条目，在病历编辑页「问诊清单」中查看。",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (template.redFlags.isNotEmpty()) {
                    DetailBlock("红旗预警规则") {
                        template.redFlags.forEach { rule ->
                            val idx = rule.message.indexOf('：')
                            val title = if (idx in 1..24) rule.message.substring(0, idx) else rule.message.take(24)
                            BulletLine(title, CriticalColor())
                        }
                        Text(
                            "命中规则时，自动检查会立即给出处置提醒；规则仅作教学提示，不替代临床判断。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                DetailBlock("鉴别诊断思路") {
                    template.differentials.forEach { BulletLine(it) }
                }
            }
        }
    }
}

@Composable
private fun MetaChip(text: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.75f),
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun DetailBlock(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
        )
        content()
    }
}
