package app.easycase.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.easycase.core.AppLog
import app.easycase.core.LogRedactor
import app.easycase.core.MedicalDocumentBuilder
import app.easycase.core.MedicalDocumentRenderer
import app.easycase.core.RecordEngine
import app.easycase.data.Catalog
import app.easycase.data.CaseRecord
import app.easycase.data.Template
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Preview of the standard 入院记录 image before sharing/saving.
 * Preview is rendered at 144 dpi to keep memory low; sharing/saving renders the full 300 dpi PNG.
 */
@Composable
fun StandardRecordPreviewDialog(
    vm: AppViewModel,
    record: CaseRecord,
    template: Template,
    catalog: Catalog,
    onDismiss: () -> Unit,
    onMoreExport: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var sharing by remember { mutableStateOf(false) }

    LaunchedEffect(record.id, record.values, record.patient, template.id) {
        busy = true
        error = ""
        AppLog.info("Preview", "render start record=${LogRedactor.shortId(record.id)} template=${template.id}")
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val doc = MedicalDocumentBuilder.build(record, template, catalog)
                val bytes = MedicalDocumentRenderer.renderPreviewPng(doc)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }
        }
        result.onSuccess {
            AppLog.info("Preview", "render success dpi=144")
            if (it == null) error = "无法生成预览图片" else image = it
        }.onFailure {
            AppLog.error("Preview", "render failed", it)
            error = "生成预览失败：${it.message ?: "未知错误"}"
        }
        busy = false
    }

    Dialog(
        onDismissRequest = { if (!sharing) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = overlayPanelColor(),
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
                .heightIn(max = 780.dp),
        ) {
            Column(
                Modifier
                    .padding(14.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("标准病历图片预览", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "${record.patient.name.ifBlank { "未命名患者" }} · ${template.name} · 分享前预览",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onDismiss, enabled = !sharing) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭预览")
                    }
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 480.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        when {
                            busy -> Column(
                                modifier = Modifier.padding(36.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 3.dp)
                                Text("正在生成标准病历预览…", style = MaterialTheme.typography.bodySmall)
                            }
                            error.isNotBlank() -> Text(
                                error,
                                modifier = Modifier.padding(24.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = CriticalColor(),
                            )
                            image != null -> Image(
                                bitmap = image!!,
                                contentDescription = "标准病历图片预览",
                                contentScale = ContentScale.FillWidth,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (sharing) return@Button
                            sharing = true
                            AppLog.action("preview_share_image", "record=${LogRedactor.shortId(record.id)} template=${template.id}")
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    runCatching {
                                        val doc = MedicalDocumentBuilder.build(record, template, catalog)
                                        val bytes = MedicalDocumentRenderer.renderPng(doc)
                                        val who = record.patient.name.trim().ifEmpty { "未命名" }
                                            .replace(Regex("""[\\/:*?"<>|\s]+"""), "_")
                                        val tplName = template.shortName.ifBlank { template.id }
                                        val name = "易病历-${who}-${tplName}-${RecordEngine.stampForFile()}.png"
                                        FileIo.shareImage(context, "分享标准病历", name, bytes)
                                    }
                                }
                                sharing = false
                                result.onSuccess { AppLog.info("Preview", "share image launched") }
                                result.onFailure {
                                    AppLog.error("Preview", "share image failed", it)
                                    vm.showMessage("分享图片失败：${it.message ?: "未知错误"}")
                                }
                            }
                        },
                        enabled = !sharing && image != null,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        if (sharing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("正在生成 300 DPI 图片…")
                        } else {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("分享图片")
                        }
                    }
                    OutlinedButton(
                        onClick = { onMoreExport() },
                        enabled = !sharing,
                        shape = RoundedCornerShape(12.dp),
                    ) { Text("导出 / 保存 / 复制") }
                }
                Text(
                    "点击「分享图片」会生成 300 DPI 高清长图并调起系统分享；从「导出 / 保存 / 复制」可保存到下载目录（300 DPI PNG / PDF）或导出 JSON、复制全文。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
