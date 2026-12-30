@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.easycase.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.easycase.core.AppVersion
import java.util.Locale

@Composable
fun UpdateSheet(vm: AppViewModel, state: AppState) {
    val info = state.updateInfo ?: return
    val dl = info.download ?: return
    val busy = state.updateBusy
    val force = info.forceUpdate
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { if (!busy && !force) vm.dismissUpdateDialog() },
        sheetState = sheetState,
        containerColor = overlayPanelColor(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("发现新版本 ${info.latestDisplay}", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                val latestIsBeta = info.latestVersion.contains("-beta", ignoreCase = true) ||
                    info.latestVersion.contains("beta", ignoreCase = true)
                StatusBadge(
                    "最新版本：" + if (latestIsBeta) "测试版" else "正式版",
                    MaterialTheme.colorScheme.primaryContainer,
                    MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Text(
                "当前版本 ${AppVersion.display} → 最新版本 ${info.latestDisplay}" +
                    if (info.releaseDate.isNotBlank()) " · ${info.releaseDate}" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (force) {
                Surface(shape = RoundedCornerShape(12.dp), color = CriticalContainer(), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "此版本为强制更新，请完成更新后继续使用。",
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = CriticalColor(),
                    )
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(info.notes.ifBlank { "包含问题修复与体验改进。" }, style = MaterialTheme.typography.bodyMedium)
            }
            val sizeText = if (dl.size > 0) " · 安装包 ${String.format(Locale.US, "%.1f", dl.size / 1024.0 / 1024.0)} MB" else ""
            Text(
                "下载后自动校验 SHA-256，再解压 APK 并调起系统安装。如系统提示，请允许本应用「安装未知应用」。$sizeText",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.updateBusy) {
                if (state.updatePercent >= 0) {
                    LinearProgressIndicator(
                        progress = { state.updatePercent / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Text(state.updateStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (state.updateError.isNotBlank()) {
                Surface(shape = RoundedCornerShape(12.dp), color = CriticalContainer(), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        state.updateError,
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = CriticalColor(),
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { vm.startUpdate() },
                    enabled = !busy && dl.url.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    if (busy) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(if (busy) "正在更新…" else if (state.updateError.isNotBlank()) "重试更新" else "立即更新")
                }
                if (!force) {
                    OutlinedButton(onClick = { vm.dismissUpdateDialog() }, enabled = !busy, shape = RoundedCornerShape(12.dp)) {
                        Text("稍后")
                    }
                }
            }
        }
    }
}
