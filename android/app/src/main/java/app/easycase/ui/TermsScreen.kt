package app.easycase.ui

import android.app.Activity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.easycase.data.TermsDoc
import app.easycase.data.TermsSection

/** First-launch gate: the app is unusable until the user reads and accepts the current terms version. */
@Composable
fun TermsGate(vm: AppViewModel, terms: TermsDoc) {
    val context = LocalContext.current
    var checked by rememberSaveable { mutableStateOf(false) }
    var showDecline by rememberSaveable { mutableStateOf(false) }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
        ) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 10.dp)) {
                Text(
                    "欢迎使用易病历",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "首次使用前，请阅读并同意以下用户使用条款与隐私说明",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TermsBody(terms, Modifier.weight(1f))
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest, shadowElevation = 8.dp) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { checked = !checked }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LiquidGlassCheckbox(checked = checked, onCheckedChange = { checked = it })
                        Text(
                            "我已阅读并理解上述全部条款，同意遵守并承担相应责任",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TextButton(onClick = { showDecline = true }, modifier = Modifier.weight(1f)) {
                            Text("不同意")
                        }
                        Button(
                            onClick = { vm.acceptTerms() },
                            enabled = checked,
                            modifier = Modifier.weight(2f),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("同意并继续")
                        }
                    }
                    Text(
                        "您也可以随时在「设置 → 使用条款」中重新查看本条款。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }

    if (showDecline) {
        AlertDialog(
            onDismissRequest = { showDecline = false },
            title = { Text("需要同意条款才能使用") },
            text = { Text("易病历 EasyCase 是本地运行的病历采集与学习工具，需要您阅读并同意用户使用条款与隐私说明（特别是医疗免责、隐私保护与 AI/同步相关条款）后方可使用。如不同意，您可以选择退出应用。") },
            confirmButton = {
                TextButton(onClick = {
                    showDecline = false
                    (context as? Activity)?.finish()
                }) { Text("退出应用", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showDecline = false }) { Text("返回阅读") } },
        )
    }
}

/** Scrollable full terms text, shared by the first-launch gate and the settings reader. */
@Composable
fun TermsBody(terms: TermsDoc, modifier: Modifier = Modifier, scrollable: Boolean = true) {
    val base = modifier.fillMaxWidth()
    // 设置详情页外层已提供 verticalScroll；若此处再嵌套同方向滚动会在测量时报无限高度约束而崩溃。
    val container = if (scrollable) base.verticalScroll(rememberScrollState()) else base
    Column(
        modifier = container.padding(
            horizontal = if (scrollable) 16.dp else 0.dp,
            vertical = if (scrollable) 8.dp else 0.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(terms.title, style = MaterialTheme.typography.titleLarge)
                Text(
                    "条款版本：${terms.version} · 生效日期：${terms.effectiveDate.ifBlank { terms.version }} · 更新日期：${terms.updatedAt}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Text(terms.intro, style = MaterialTheme.typography.bodyMedium)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        terms.notice,
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        terms.sections.forEach { section ->
            TermsSectionCard(section)
        }
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                terms.footer,
                modifier = Modifier.padding(14.dp),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun TermsSectionCard(section: TermsSection) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(section.heading, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            section.paragraphs.forEach { paragraph ->
                Text(paragraph, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}
