package uk.hamdigital.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.material3.Text as MaterialText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uk.hamdigital.rig.Ic705
import uk.hamdigital.rig.MemoryFilter
import uk.hamdigital.rig.MemoryLayout
import uk.hamdigital.rig.MemoryOrder
import uk.hamdigital.rig.MemoryRange
import uk.hamdigital.rig.MemoryStatus
import uk.hamdigital.rig.SavedChannel
import uk.hamdigital.rig.memoryLabel

internal val MemoryFilterSaver = listSaver<MemoryFilter, Any>(
    save = { listOf(it.band, it.query, it.order.name) },
    restore = { MemoryFilter(it[0] as Int, it[1] as String, MemoryOrder.valueOf(it[2] as String)) },
)

@Composable
internal fun MemoryDialog(
    channels: List<SavedChannel>,
    unavailable: Set<SavedChannel>,
    filter: MemoryFilter,
    onFilter: (MemoryFilter) -> Unit,
    satelliteMode: Int,
    layout: MemoryLayout?,
    selected: SavedChannel?,
    enabled: Boolean,
    onSelect: (SavedChannel) -> Unit,
    onSaveCurrent: () -> Unit,
    onDelete: (SavedChannel) -> Unit,
    onDismiss: () -> Unit,
) {
    val visible = remember(channels, filter) { filter.apply(channels) }
    val labels = remember(channels) {
        channels.mapIndexed { index, channel -> channel to channel.memoryLabel(index) }.toMap()
    }
    val scroll = rememberLazyListState()
    var deleting by remember { mutableStateOf<SavedChannel?>(null) }
    // Incoming memory batches must not pull the list away from the user's scroll position.
    LaunchedEffect(selected, filter) {
        if (visible.isNotEmpty()) scroll.scrollToItem(visible.indexOf(selected).coerceAtLeast(0))
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.padding(horizontal = 8.dp).widthIn(max = 560.dp).fillMaxWidth().fillMaxHeight(0.95f),
            shape = RoundedCornerShape(16.dp), color = Pal.Surface1, contentColor = Pal.Text,
        ) {
            Column(Modifier.padding(horizontal = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MaterialText("MEM", color = Pal.Cyan, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    val count = if (visible.size == channels.size) "${channels.size}" else "${visible.size}/${channels.size}"
                    MaterialText(count, Modifier.padding(start = 8.dp).weight(1f), color = Pal.Text2, fontSize = 13.sp)
                    TextButton(onClick = onSaveCurrent, enabled = enabled) { Text("存入本机", fontSize = 14.sp) }
                    TextButton(onClick = onDismiss) { Text("关闭", fontSize = 14.sp) }
                }
                if (layout != null) MemorySources(layout, channels, filter.band) { band ->
                    if (layout == MemoryLayout.IC705 && band > 0) Ic705.radioMemories.prioritizeGroup(band)
                    onFilter(filter.copy(band = band))
                }
                MemorySearch(filter, onFilter)
                if (visible.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(when {
                            filter.query.isNotBlank() -> "未找到匹配的频道"
                            filter.band == MemoryFilter.LOCAL || layout == null -> "本机暂无频道，可用“存入本机”保存当前频率"
                            layout == MemoryLayout.IC705 && filter.band <= 0 -> "选择分组读取频道，或点“全量扫描”读取所有组"
                            else -> "当前范围暂无频道"
                        }, color = Pal.Text2, fontSize = 13.sp)
                    }
                } else {
                    LazyColumn(
                        Modifier.weight(1f), state = scroll,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(visible, key = { labels.getValue(it) }) { channel ->
                            MemoryRow(channel, labels.getValue(channel), channel == selected, enabled,
                                available = channel !in unavailable,
                                onSelect = { onSelect(channel) }, onDelete = { deleting = channel })
                        }
                    }
                }
                if (layout != null) MemoryProgress(satelliteMode, layout, filter.band)
                else Spacer(Modifier.height(8.dp))
            }
        }
    }
    deleting?.let { channel ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("删除本机频道？") },
            text = { MaterialText(channel.name + "  " + formatHz(channel.hz)) },
            confirmButton = {
                TextButton(onClick = { onDelete(channel); deleting = null }, enabled = enabled && channel in channels) {
                    Text("删除", color = Pal.Red)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun MemorySources(layout: MemoryLayout, channels: List<SavedChannel>, band: Int, onBand: (Int) -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    val groupTitle = if (layout == MemoryLayout.IC705) "分组" else "波段"
    fun label(group: Int) = if (layout == MemoryLayout.IC705) "G${(group - 1).toString().padStart(2, '0')}"
        else when (group) { 1 -> "144"; 2 -> "430"; else -> "1.2G" }
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        QuickCell("全部", band == MemoryFilter.ALL, true, Modifier.weight(1f)) { onBand(MemoryFilter.ALL) }
        QuickCell("本机", band == MemoryFilter.LOCAL, true, Modifier.weight(1f)) { onBand(MemoryFilter.LOCAL) }
        QuickCell("电台", band == MemoryFilter.RADIO, true, Modifier.weight(1f)) { onBand(MemoryFilter.RADIO) }
        QuickCell((if (band > 0) label(band) else groupTitle) + " ▾", band > 0, true, Modifier.weight(1.2f)) {
            choosing = true
        }
    }
    if (choosing) {
        val counts = remember(channels) { channels.mapNotNull { it.memory?.band }.groupingBy { it }.eachCount() }
        val grid = rememberLazyGridState(initialFirstVisibleItemIndex = (band - 1).coerceAtLeast(0))
        Dialog(onDismissRequest = { choosing = false }) {
            Surface(color = Pal.Surface1, shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("选择$groupTitle", Modifier.weight(1f), color = Pal.Text, fontWeight = FontWeight.Bold)
                        TextButton(onClick = { choosing = false }) { Text("取消") }
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(if (layout == MemoryLayout.IC705) 4 else 3),
                        state = grid, modifier = Modifier.heightIn(max = 360.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(layout.groups) { index ->
                            val group = index + 1
                            ArchPressable(onClick = { onBand(group); choosing = false }) {
                                Column(
                                    Modifier.fillMaxWidth().height(52.dp).background(
                                        if (group == band) Pal.IcomBlueDeep else Pal.Surface2, RoundedCornerShape(8.dp)),
                                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                                ) {
                                    MaterialText(label(group), color = if (group in counts) Pal.Cyan else Pal.Text2,
                                        fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    MaterialText(counts[group]?.let { "$it 个" } ?: "—", color = Pal.Text2, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MemorySearch(filter: MemoryFilter, onFilter: (MemoryFilter) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    fun label(order: MemoryOrder) = when (order) {
        MemoryOrder.NUMBER -> "编号"
        MemoryOrder.NAME -> "名称"
        MemoryOrder.FREQUENCY -> "频率"
    }
    Row(Modifier.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = filter.query, onValueChange = { onFilter(filter.copy(query = it)) },
            modifier = Modifier.weight(1f), singleLine = true, shape = RoundedCornerShape(10.dp),
            placeholder = { Text("搜索名称、编号或频率", fontSize = 13.sp, maxLines = 1) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            trailingIcon = if (filter.query.isEmpty()) null else ({
                IconButton(onClick = { onFilter(filter.copy(query = "")) }) {
                    Icon(Icons.Default.Close, contentDescription = "清空搜索")
                }
            }),
        )
        Box {
            TextButton(onClick = { expanded = true }) { Text(label(filter.order) + " ▾") }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                MemoryOrder.entries.forEach { order ->
                    DropdownMenuItem(
                        text = { Text("按${label(order)}排序") },
                        onClick = { expanded = false; onFilter(filter.copy(order = order)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MemoryRow(
    channel: SavedChannel, label: String, selected: Boolean, enabled: Boolean, available: Boolean,
    onSelect: () -> Unit, onDelete: () -> Unit,
) {
    val mode = MAIN_MODES.firstOrNull { it.code == channel.modeCode && it.data == channel.data }?.label ?: "—"
    val duplex = when (channel.split) { 0x01 -> " SPLIT"; 0x11 -> " DUP-"; 0x12 -> " DUP+"; else -> "" }
    Row(
        Modifier.fillMaxWidth().background(if (selected) Pal.IcomBlueDeep else Pal.Surface2, RoundedCornerShape(9.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArchPressable(onClick = onSelect, enabled = enabled && available, modifier = Modifier.weight(1f)) {
            Column(Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MaterialText(label, Modifier.width(72.dp), color = Pal.Cyan, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    MaterialText(channel.name.ifBlank { "未命名频道" }, color = Pal.Text, fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                MaterialText(formatHz(channel.hz) + "  " + mode + duplex, color = Pal.Text2, fontSize = 13.sp, maxLines = 1)
            }
        }
        if (!available) Text("仅查看", Modifier.padding(end = 8.dp), color = Pal.Amber, fontSize = 12.sp)
        if (channel.memory == null) TextButton(onClick = onDelete, enabled = enabled) {
            Text("删除", color = Pal.Red, fontSize = 12.sp)
        }
    }
}

@Composable
private fun MemoryProgress(satelliteMode: Int, layout: MemoryLayout, band: Int) {
    val status by Ic705.radioMemories.status.collectAsStateWithLifecycle()
    val missing = status.total - status.confirmed
    val phase = status.phase
    val grouped = layout == MemoryLayout.IC705
    val canRefresh = !status.busy && phase != MemoryStatus.Phase.DISCONNECTED && satelliteMode == 0
    var confirmScan by remember { mutableStateOf(false) }
    val scope = when (status.range) {
        MemoryRange.KNOWN -> "已知频道"
        MemoryRange.GROUP -> "G${(status.group - 1).toString().padStart(2, '0')}"
        MemoryRange.ALL -> "全量"
    }
    val message = when {
        phase == MemoryStatus.Phase.DISCONNECTED -> "请先连接并确认电台机型"
        satelliteMode == 1 -> "退出卫星模式后继续同步"
        satelliteMode != 0 -> "等待电台确认卫星模式"
        else -> when (phase) {
            MemoryStatus.Phase.READING -> if (status.checked < status.total) "$scope · 读取 ${status.checked}/${status.total}"
                else "正在补读 $missing 个槽位"
            MemoryStatus.Phase.PARTIAL -> if (status.invalidReplies > 0)
                "$missing 个未确认，其中 ${status.invalidReplies} 个回包异常，已保留原记录"
                else "$missing 个槽位未确认，已保留原记录"
            MemoryStatus.Phase.COMPLETE -> when {
                status.range == MemoryRange.ALL -> "已同步 ${status.confirmed}/${status.total} · " +
                    android.text.format.DateFormat.getTimeFormat(LocalContext.current).format(java.util.Date(status.lastComplete))
                status.total == 0 -> "暂无已知频道"
                else -> "$scope · 已核对 ${status.confirmed}/${status.total}"
            }
            MemoryStatus.Phase.ERROR -> "MEM 缓存读写失败，请重试"
            else -> "等待电台空闲"
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(message, Modifier.weight(1f), color = Pal.Text2, fontSize = 12.sp)
        TextButton(onClick = {
            if (grouped && band > 0) Ic705.radioMemories.prioritizeGroup(band)
            else Ic705.radioMemories.refresh()
        }, enabled = canRefresh) {
            Text(if (!grouped) "刷新" else if (band > 0) "刷新本组" else "复查已知", fontSize = 13.sp)
        }
        if (grouped) TextButton(onClick = { confirmScan = true }, enabled = canRefresh) {
            Text("全量扫描", fontSize = 13.sp)
        }
    }
    if (confirmScan) AlertDialog(
        onDismissRequest = { confirmScan = false },
        title = { Text("扫描全部 100 个组？") },
        text = { Text("将读取 10,000 个记忆位置，可能需要几分钟。关闭 MEM 后会继续读取。只需更新一个组时，直接点选分组即可。") },
        confirmButton = {
            TextButton(onClick = { confirmScan = false; Ic705.radioMemories.refreshAll() }, enabled = canRefresh) {
                Text("开始扫描")
            }
        },
        dismissButton = { TextButton(onClick = { confirmScan = false }) { Text("取消") } },
    )
}
