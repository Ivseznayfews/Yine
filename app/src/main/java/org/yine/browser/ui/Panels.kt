package org.yine.browser.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.yine.browser.R
import org.yine.browser.data.Address
import org.yine.browser.data.Scheme
import org.yine.browser.engine.Browser
import org.yine.browser.engine.Panel
import org.yine.browser.engine.PageOutput
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Panels(browser: Browser, actions: Actions, panel: Panel) {
    var selecting by remember(panel) { mutableStateOf(false) }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { browser.panel = null },
        sheetState = sheet, containerColor = colors.background, contentColor = colors.onSurface,
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
        scrimColor = Color(0xFF080F25).copy(alpha = .42f),
        dragHandle = {
            Box(Modifier.height(21.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(34.dp, 4.dp).background(colors.outline.copy(alpha = .55f), CircleShape))
            }
        }
    ) {
        val header = when (panel) {
            Panel.TOOLS -> "工具箱"
            Panel.UPDATES -> "软件更新"
            Panel.TAB_ACTIONS -> "整理标签"
            Panel.RECENT -> "最近关闭"
            Panel.JOURNEY -> "当前标签的浏览记录"
            Panel.SAVED -> "离线阅读"
            Panel.NOVELS -> "小说书架"
            Panel.PRIVACY -> "隐私与权限"
            Panel.PREFERENCES -> "浏览偏好"
            Panel.CUSTOM_FILTERS -> "自定义过滤"
            Panel.BLOCK_LOG -> "本页拦截明细"
            Panel.ELEMENT_RULES -> "已屏蔽元素"
            Panel.EXTERNAL -> "外部应用"
            Panel.SHORTCUT -> "添加到手机桌面"
            Panel.TRANSLATE -> "网页翻译"
            Panel.PAGE_TOOLS -> "网页工具"
            Panel.EDIT_BOOKMARK -> if (browser.bookmarkTarget == null) "新建书签" else "编辑书签"
            Panel.IMPORT_BOOKMARKS -> "导入书签"
            Panel.SHIELD -> "广告过滤"
            Panel.ENGINE -> "切换内核"
            Panel.WEB_DOWNLOAD -> "系统下载"
            Panel.TABS -> if (selecting) "整理标签" else "标签页  ·  ${browser.tabs.size}"
            Panel.HISTORY -> "浏览历史"
            Panel.BOOKMARKS -> "我的书签"
            Panel.SETTINGS -> "设置"
            Panel.DOWNLOADS -> "下载管理"
            Panel.EDIT_PIN -> if (browser.editing == null) "添加快捷访问" else "编辑快捷访问"
            Panel.SITE -> "网站信息"
            Panel.LINK -> "链接操作"
            Panel.IMAGE -> "图片操作"
            Panel.QR -> "生成二维码"
            Panel.ABOUT -> "关于伊涅"
            Panel.CLEAR_DATA -> "清除浏览数据？"
            Panel.CLEAR_HISTORY -> "清空历史记录？"
            Panel.CLOSE_ALL -> "关闭全部标签？"
            Panel.CLEAN_LINK -> "净化链接"
            Panel.QR_READ -> "二维码内容"
            Panel.APPEARANCE -> "管理快捷访问"
            else -> ""
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(header, color = colors.onSurface, fontSize = 21.sp, fontWeight = FontWeight.Bold,
                    maxLines=if (panel==Panel.TABS) 1 else 2,overflow=TextOverflow.Ellipsis,modifier = Modifier.weight(1f))
                if (panel == Panel.HISTORY && browser.library.history.isNotEmpty())
                    TextButton({ browser.panel = Panel.CLEAR_HISTORY }) { Text("清空", color = colors.error) }
                if (panel == Panel.TABS) {
                    val grid=browser.library.tabGrid
                    Action(if (grid) R.drawable.ic_menu else R.drawable.ic_layout_grid,
                        if (grid) "切换列表视图" else "切换卡片视图",colors.primary,size=20.dp) { browser.library.tabGrid=!grid }
                    TextButton({ selecting=!selecting }) { Text(if (selecting) "完成" else "选择") }
                    if (!selecting) Action(R.drawable.ic_trash_2,"关闭全部",colors.onSurfaceVariant,size=19.dp) {
                        browser.panel=Panel.CLOSE_ALL
                    }
                }
                if (panel == Panel.RECENT) TextButton({ browser.recent.clear() }) { Text("清空",color=colors.error) }
                Action(R.drawable.ic_x, "关闭面板", colors.onSurfaceVariant, size = 20.dp) { browser.panel = null }
            }
            Spacer(Modifier.height(10.dp))
            key(panel) {
                when (panel) {
                    Panel.HISTORY, Panel.BOOKMARKS -> LibraryList(browser, panel == Panel.BOOKMARKS,actions)
                    Panel.RECENT -> RecentList(browser)
                    Panel.JOURNEY -> Journey(browser)
                    Panel.SAVED -> SavedArticles(browser)
                    Panel.NOVELS -> NovelLibrary(browser)
                    Panel.TABS -> TabList(browser,selecting) { selecting=false }
                    Panel.DOWNLOADS -> Downloads(browser, actions)
                    else -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (panel) {
                            Panel.TOOLS -> Toolbox(browser, actions)
                            Panel.PRIVACY -> Privacy(browser,actions)
                            Panel.PREFERENCES -> Preferences(browser)
                            Panel.CUSTOM_FILTERS -> CustomFilters(browser)
                            Panel.BLOCK_LOG -> BlockLog(browser)
                            Panel.ELEMENT_RULES -> ElementRules(browser)
                            Panel.EXTERNAL -> ExternalLink(browser,actions)
                            Panel.SHORTCUT -> DesktopShortcut(browser,actions)
                            Panel.TRANSLATE -> Translate(browser)
                            Panel.PAGE_TOOLS -> PageTools(browser,actions)
                            Panel.TAB_ACTIONS -> browser.tabTarget?.let { TabActions(browser,it) }
                            Panel.EDIT_BOOKMARK -> BookmarkEditor(browser)
                            Panel.IMPORT_BOOKMARKS -> ImportBookmarks(browser)
                            Panel.SHIELD -> FilterSettings(browser)
                            Panel.ENGINE -> EnginePicker(browser)
                            Panel.WEB_DOWNLOAD -> browser.download?.let {
                                Text(it.name, fontWeight = FontWeight.Bold)
                                Text("来自 ${Address.originLabel(it.url)}。将交给系统下载管理器。需要登录的文件建议改用 Gecko 下载。")
                                Button(browser::confirmWebDownload, Modifier.fillMaxWidth()) { Text("开始下载") }
                            }
                            Panel.SETTINGS -> Settings(browser, actions)
                            Panel.UPDATES -> Updates(browser)
                            Panel.EDIT_PIN -> PinEditor(browser)
                            Panel.APPEARANCE -> ManagePins(browser)
                            Panel.SITE -> SiteInfo(browser)
                            Panel.LINK -> LinkActions(browser, actions)
                            Panel.IMAGE -> browser.image?.let { ImageActions(browser, actions, it) }
                            Panel.QR -> QrPanel(browser, actions)
                            Panel.QR_READ -> ReadQr(browser, actions)
                            Panel.CLEAN_LINK -> CleanPanel(browser, actions)
                            Panel.ABOUT -> About(actions)
                            Panel.CLEAR_HISTORY -> Confirm("所有浏览历史将从本机移除，书签和已打开的标签会保留。", "清空历史",
                                { browser.panel = Panel.HISTORY }) { browser.library.forget(); browser.recent.clear(); browser.panel = Panel.HISTORY }
                            Panel.CLOSE_ALL -> Confirm("普通和无痕标签都会关闭，尚未提交的内容将丢失。", "全部关闭",
                                { browser.panel = Panel.TABS }, browser::closeAll)
                            Panel.CLEAR_DATA -> ClearOptions(browser)
                            else -> Unit
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Confirm(message: String, label: String, cancel: () -> Unit, confirm: () -> Unit) {
    Text(message, color = colors.onSurfaceVariant, fontSize = 15.sp, lineHeight = 24.sp,
        modifier = Modifier.padding(horizontal = 6.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FilledTonalButton(cancel, Modifier.weight(1f)) { Text("取消") }
        Button(confirm, Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError)) { Text(label) }
    }
}

private data class Tile(val icon: Int, val name: String, val active: Boolean = false, val action: () -> Unit)

@Composable
private fun TileGrid(tiles: List<Tile>, featured: Boolean = false) {
    val accents = toolTints()
    Group {
        Spacer(Modifier.height(5.dp))
        tiles.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEachIndexed { i, tile ->
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable(onClick = tile.action)
                        .padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val tint = if (tile.active) colors.primary else colors.onSurface
                        if (featured) RoundGlyph(tile.icon, accents[i], accents[i].copy(alpha = .12f), 43.dp)
                        else Glyph(tile.icon, size = 22.dp, tint = tint)
                        Text(tile.name, fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = 17.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, color = tint)
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Spacer(Modifier.height(5.dp))
    }
}

@Composable
private fun Toolbox(browser: Browser, actions: Actions) {
    val tab = browser.tab
    val library = browser.library
    val night = LocalNight.current
    val starred = library.bookmarks.any { it.url == tab.url }
    TileGrid(listOf(
        Tile(R.drawable.ic_bookmark, "书签") { browser.panel = Panel.BOOKMARKS },
        Tile(R.drawable.ic_history, "历史") { browser.panel = Panel.HISTORY },
        Tile(R.drawable.ic_download, "下载") { browser.panel = Panel.DOWNLOADS },
        Tile(R.drawable.ic_hat_glasses, if (tab.privateMode) "普通标签" else "无痕浏览") { browser.newTab(!tab.privateMode) }
    ), featured = true)
    if (tab.hasPage) {
        TileGrid(listOf(
            Tile(if (starred) R.drawable.ic_bookmark_check else R.drawable.ic_bookmark_plus, if (starred) "取消收藏" else "添加书签", starred, browser::bookmark),
            Tile(R.drawable.ic_search, if (tab.search.showing) "筛选结果" else "页内查找") { browser.panel = Panel.FIND },
            Tile(R.drawable.ic_monitor, if (tab.desktop) "手机模式" else "电脑模式", tab.desktop, browser::toggleDesktop),
            Tile(R.drawable.ic_file_down, "保存 PDF") {
                val blink = tab.blink
                if (blink != null && !tab.search.showing) { browser.panel = null; blink.savePdf(actions.context) }
                else browser.pdf()
            },
            Tile(R.drawable.ic_book,"阅读模式") { browser.reader.open() },
            if (!tab.search.showing) Tile(R.drawable.ic_feather,"小说模式") { browser.novel.open() }
            else if (!tab.privateMode) Tile(R.drawable.ic_feather,"小说书架") { browser.panel = Panel.NOVELS }
            else Tile(R.drawable.ic_copy, "复制链接") { actions.copy(tab.url); browser.panel = null },
            Tile(R.drawable.ic_share_2, "分享网页") { actions.share(tab.url); browser.panel = null },
            Tile(R.drawable.ic_pin, "固定首页") {
                val link = tab.page
                browser.editing = browser.library.pins.firstOrNull { it.url == link.url } ?: link
                browser.panel = Panel.EDIT_PIN
            },
            Tile(R.drawable.ic_shield_check, "网站信息") { browser.panel = Panel.SITE },
            if (!tab.search.showing) Tile(R.drawable.ic_translate,if (tab.translated) "还原原文" else "网页翻译",tab.translated) { browser.panel = Panel.TRANSLATE }
            else Tile(R.drawable.ic_history,"跳转记录") { browser.panel = Panel.JOURNEY },
            Tile(R.drawable.ic_shelf,"离线阅读") { browser.panel = Panel.SAVED },
            Tile(R.drawable.ic_menu_dots,"更多工具") { browser.panel=Panel.PAGE_TOOLS }
        ))
    }
    TileGrid(listOf(
        Tile(R.drawable.ic_qr_code, "生成二维码") {
            browser.qrText = if (tab.hasPage) tab.url else ""
            browser.panel = Panel.QR
        },
        Tile(R.drawable.ic_scan_line, "扫一扫", action = actions.scan),
        Tile(R.drawable.ic_wand_sparkles, "净化链接") { browser.panel = Panel.CLEAN_LINK },
        if (tab.privateMode) Tile(R.drawable.ic_trash_2, "关闭无痕") { browser.close(tab) }
        else Tile(if (night) R.drawable.ic_sun else R.drawable.ic_moon, if (night) "浅色模式" else "深色模式") {
            library.theme(if (night) Scheme.LIGHT else Scheme.DARK)
            browser.applySettings()
            browser.panel = null
        }
    ))
    TileGrid(listOf(
        Tile(R.drawable.ic_key_round, "密码保管器") { browser.panel = Panel.VAULT },
        Tile(R.drawable.ic_shield_check, "广告过滤", browser.shield.activeFor(browser.shield.host(tab.url))) { browser.panel = Panel.SHIELD },
        Tile(R.drawable.ic_sliders_horizontal, "快捷访问") { browser.panel = Panel.APPEARANCE },
        Tile(R.drawable.ic_layers_2, "切换内核", tab.system) { browser.panel = Panel.ENGINE }
    ))
    if (!tab.hasPage) Group {
        if (!tab.privateMode) Setting(R.drawable.ic_feather,"小说书架","本地 TXT 与网页小说  ·  ${browser.novel.shelf.books.size} 本") { browser.panel = Panel.NOVELS }
        Setting(R.drawable.ic_shelf,"离线阅读","已保存 ${browser.reader.shelf.books.size} 篇") { browser.panel = Panel.SAVED }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FilledTonalButton({ browser.panel = Panel.SETTINGS }, Modifier.weight(1f).height(48.dp)) {
            Glyph(R.drawable.ic_settings, size = 18.dp, tint = colors.onPrimaryContainer)
            Spacer(Modifier.width(6.dp))
            Text("设置")
        }
        Button({ browser.newTab() }, Modifier.weight(1f).height(48.dp)) {
            Glyph(R.drawable.ic_plus, size = 18.dp, tint = colors.onPrimary)
            Spacer(Modifier.width(6.dp))
            Text("新建标签")
        }
    }
}

@Composable
private fun PageTools(browser: Browser, actions: Actions) {
    val owner=browser.tab
    val activity=androidx.activity.compose.LocalActivity.current as? androidx.activity.ComponentActivity ?: return
    Group {
        Setting(R.drawable.ic_fullscreen,"沉浸浏览","隐藏工具栏，点右下角或返回即可退出") {
            browser.panel=null
            owner.immersive=true
        }
        if (!owner.privateMode) Setting(R.drawable.ic_camera,"网页截图","保存当前可见区域，不含浏览器工具栏") {
            activity.lifecycleScope.launch { PageOutput.screenshot(browser,activity) }
        }
        Setting(R.drawable.ic_printer,"打印网页","打开系统打印预览") { PageOutput.print(browser,activity,activity.lifecycleScope) }
        if (!owner.privateMode) Setting(R.drawable.ic_house,"添加到手机桌面") { browser.panel=Panel.SHORTCUT }
    }
    Group {
        if (!owner.privateMode) Setting(R.drawable.ic_feather,"小说书架","导入 TXT 和继续阅读") { browser.panel=Panel.NOVELS }
        Setting(R.drawable.ic_copy,"复制链接") { actions.copy(owner.url); browser.panel=null }
        Setting(R.drawable.ic_history,"当前标签的浏览记录") { browser.panel=Panel.JOURNEY }
        Setting(R.drawable.ic_copy,"复制标签页") { browser.openLater(owner.page,owner,true) }
        Setting(R.drawable.ic_star,"编辑书签与文件夹") {
            val existing=browser.library.bookmarks.firstOrNull { it.url == owner.url }
            browser.editBookmark(existing ?: owner.page,existing)
        }
    }
}

@Composable
private fun SiteInfo(browser: Browser) {
    val tab = browser.tab
    var clear by remember { mutableStateOf(false) }
    val site = browser.shield.host(tab.url)
    Group {
        Column(Modifier.padding(19.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SiteIcon(tab.page)
                Column {
                    Line(Address.originLabel(tab.url))
                    Text(if (tab.secure) "连接已加密" else "未确认安全连接", fontSize = 13.sp,
                        color = if (tab.secure) colors.tertiary else colors.error)
                }
            }
            Text(tab.url, fontSize = 13.sp, color = colors.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
    }
    Group {
        Setting(R.drawable.ic_layers_2, "切换内核", if (tab.system) "系统 WebView · Blink" else "GeckoView · Gecko") { browser.panel = Panel.ENGINE }
        Setting(R.drawable.ic_shield_ban, "广告过滤", if (!browser.shield.activeFor(site)) "本网站已关闭"
            else if (browser.shield.enhancedFor(site)) "加强拦截" else "标准拦截") { browser.panel = Panel.SHIELD }
        if (browser.inspector.supported(tab)) Setting(R.drawable.ic_scan_qr_code,"点选屏蔽","手动隐藏本网站的广告") { browser.panel=Panel.PICK_ELEMENT }
        if (!tab.system) Setting(R.drawable.ic_shield_check, "Gecko 跟踪保护", if (browser.library.tracking) "本次加载已拦截 ${tab.blocked} 次请求" else "未开启",
            trailing = { Switch(browser.library.tracking, null) }) {
            browser.library.protect(!browser.library.tracking)
            browser.applySettings()
            browser.reload()
        }
        Setting(R.drawable.ic_monitor, "电脑模式", "仅当前标签", trailing = { Switch(tab.desktop, null) }, action = browser::toggleDesktop)
        Setting(R.drawable.ic_code_xml, "JavaScript", "仅当前标签", trailing = { Switch(tab.scripts, null) }, action = browser::toggleScripts)
        if (tab.deviceAccess) Setting(R.drawable.ic_camera,"结束网站设备访问","将重新加载此网页",warning=true) {
            browser.releaseDevices(tab); browser.restoreSelected()
        }
        if (!tab.privateMode) Setting(R.drawable.ic_house,"添加到手机桌面") { browser.panel=Panel.SHORTCUT }
        if (!tab.system && !tab.privateMode && site.isNotBlank())
            Setting(R.drawable.ic_trash_2,"清除此站点数据","仅 Gecko · "+site,warning=true) { clear=true }
    }
    if (clear) AlertDialog(onDismissRequest={clear=false},title={Text("清除站点数据？")},
        text={Text("将清除 $site 的 Gecko 缓存、Cookie 和站点记录，可能需要重新登录。")},
        confirmButton={TextButton({browser.clearWebsite(site)}){Text("确认清除",color=colors.error)}},
        dismissButton={TextButton({clear=false}){Text("取消")}})
}

@Composable
private fun LinkActions(browser: Browser, actions: Actions) {
    val link = browser.contextLink
    Column(Modifier.padding(horizontal = 6.dp)) {
        Line(link.title)
        Text(link.url, maxLines = 3, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant, fontSize = 13.sp)
    }
    Group {
        Setting(R.drawable.ic_square_plus, "在新标签打开") { if (browser.newTab() != null) browser.navigate(link.url) }
        Setting(R.drawable.ic_square_stack,"在后台标签打开") { browser.openLater(link) }
        Setting(R.drawable.ic_hat_glasses, "在无痕标签打开") { if (browser.newTab(true) != null) browser.navigate(link.url) }
        val existing = browser.library.bookmarks.firstOrNull { it.url == link.url }
        Setting(R.drawable.ic_bookmark_plus, if (existing == null) "添加到书签" else "编辑书签") {
            browser.editBookmark(existing ?: link,existing)
        }
        Setting(R.drawable.ic_copy, "复制链接") { actions.copy(link.url); browser.panel = null }
        Setting(R.drawable.ic_share_2, "分享链接") { actions.share(link.url); browser.panel = null }
    }
}
