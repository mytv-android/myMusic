package com.github.mytv.music.ui.local

import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.github.mytv.music.data.local.LocalLibrary
import com.github.mytv.music.data.local.LocalScanner
import com.github.mytv.music.data.lx.LxFolderPage
import com.github.mytv.music.data.lx.LxStorageRoot
import com.github.mytv.music.data.lx.LxTvStorage
import com.github.mytv.music.data.lx.TvFolderResult
import com.github.mytv.music.data.lx.requestStorageAccess
import com.github.mytv.music.data.lx.unreadableVolumeReason
import com.github.mytv.music.ui.components.AdaptiveSheet
import com.github.mytv.music.ui.components.ListRow
import com.github.mytv.music.ui.components.LocalAppSnackbar
import com.github.mytv.music.ui.components.SegmentGap
import com.github.mytv.music.ui.settings.SettingsNote
import com.github.mytv.music.ui.settings.SettingsTvFocus
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 应用内的文件夹选择器：电视上常常没有系统文件夹选择器，SAF 顾不上，这里直接用文件路径
 * 浏览内部存储和 U 盘，选中的目录连子文件夹一起扫描（U 盘根目录里的歌也能扫到）。
 *
 * 读存储的权限跟着本地音乐页那条走：Android 11 起是「所有文件管理」，更早是读取存储。
 */
@Composable
internal fun LocalFolderPickerDialog(
    library: LocalLibrary,
    onRequestPermission: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val snackbar = LocalAppSnackbar.current
    val storage = remember(context) { LxTvStorage(context.applicationContext) }
    val first = remember { FocusRequester() }

    var resumeTick by remember { mutableIntStateOf(0) }
    var needsPermission by remember { mutableStateOf(storage.needsPermission()) }
    var roots by remember { mutableStateOf<List<LxStorageRoot>>(emptyList()) }
    var path by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableStateOf<LxFolderPage?>(null) }
    var loading by remember { mutableStateOf(false) }

    // 从系统授权页回来、权限对话关掉都走这里：重查权限并刷新当前页
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumeTick++ }
    LaunchedEffect(resumeTick) {
        needsPermission = storage.needsPermission()
        roots = withContext(Dispatchers.IO) { storage.roots() }
    }
    LaunchedEffect(path, resumeTick) {
        val target = path
        page = null
        if (target == null) return@LaunchedEffect
        loading = true
        val result = withContext(Dispatchers.IO) { storage.list(target) }
        loading = false
        when (result) {
            is TvFolderResult.Page -> page = result.value
            TvFolderResult.Unreadable -> {
                page = null
                snackbar.showSnackbar(unreadableVolumeReason())
            }
            TvFolderResult.Missing -> {
                page = null
                path = null
                snackbar.showSnackbar("这个文件夹不在了，可能被删掉或存储被拔掉了")
            }
            TvFolderResult.Outside -> {
                page = null
                path = null
            }
        }
    }

    fun nameFor(selected: String): String {
        val relative = LocalScanner.volumeRelativePath(selected)
        if (relative.isNotEmpty()) return relative
        val root = roots.firstOrNull { selected == it.path || selected.startsWith(it.path + File.separator) }
        return root?.label ?: File(selected).name
    }

    fun choose(selected: String) {
        val name = nameFor(selected)
        library.launch {
            if (!library.addFolder(Uri.fromFile(File(selected)), name)) {
                snackbar.showSnackbar("这个文件夹读不了，换一个试试")
            }
        }
        onDismiss()
    }

    fun askPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) requestStorageAccess(context) else onRequestPermission()
    }

    SettingsTvFocus(first, key = path ?: roots.size)
    AdaptiveSheet(
        onDismiss = onDismiss,
        title = "添加文件夹",
        subtitle = path?.let { LocalScanner.volumeRelativePath(it).ifBlank { it } } ?: "媒体库没收录的目录也能扫",
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(SegmentGap),
        ) {
            if (needsPermission) {
                ListRow(
                    title = "允许读取存储",
                    index = 0,
                    count = 1,
                    onClick = ::askPermission,
                    icon = Icons.Filled.FolderOpen,
                    summary = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        "打开「所有文件管理」后才能浏览 U 盘"
                    } else {
                        "浏览 U 盘需要读取存储权限"
                    },
                    modifier = Modifier.focusRequester(first),
                )
            } else if (path == null) {
                if (roots.isEmpty()) {
                    ListRow(
                        title = "没有找到存储",
                        index = 0,
                        count = 1,
                        onClick = null,
                        icon = Icons.Filled.SdStorage,
                        summary = "U 盘或存储卡没接好",
                        showChevron = false,
                        modifier = Modifier.focusRequester(first),
                    )
                }
                roots.forEachIndexed { at, root ->
                    ListRow(
                        title = root.label,
                        index = at,
                        count = roots.size,
                        onClick = if (root.readable) ({ path = root.path }) else ::askPermission,
                        icon = Icons.Filled.SdStorage,
                        summary = if (root.readable) root.path else unreadableVolumeReason(),
                        modifier = if (at == 0) Modifier.focusRequester(first) else Modifier,
                    )
                }
            } else {
                val current = page
                if (current == null) {
                    ListRow(
                        title = if (loading) "正在读取…" else "读不了这个文件夹",
                        index = 0,
                        count = 1,
                        onClick = null,
                        icon = Icons.Filled.Folder,
                        showChevron = false,
                        modifier = Modifier.focusRequester(first),
                    )
                } else {
                    val folders = current.entries.filter { it.isDirectory }
                    val count = 2 + folders.size
                    ListRow(
                        title = "扫描这个文件夹",
                        index = 0,
                        count = count,
                        onClick = { choose(current.path) },
                        icon = Icons.Filled.Check,
                        summary = "连子文件夹一起，直接放在这里的歌也能扫到",
                        modifier = Modifier.focusRequester(first),
                    )
                    ListRow(
                        title = if (current.parent.isBlank()) "返回存储列表" else "上一级",
                        index = 1,
                        count = count,
                        onClick = { path = current.parent.ifBlank { null } },
                        icon = Icons.Filled.ArrowUpward,
                        summary = current.parent,
                    )
                    folders.forEachIndexed { at, entry ->
                        ListRow(
                            title = entry.name,
                            index = 2 + at,
                            count = count,
                            onClick = { path = entry.path },
                            icon = Icons.Filled.Folder,
                        )
                    }
                }
            }
            SettingsNote("只读取文件信息和标签，不改文件；选好之后随时能在设置里移除。")
        }
    }
}
