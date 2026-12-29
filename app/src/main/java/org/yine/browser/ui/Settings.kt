package org.yine.browser.ui

import android.app.role.RoleManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.yine.browser.R
import org.yine.browser.data.Scheme
import org.yine.browser.data.SearchEngine
import org.yine.browser.engine.Browser
import org.yine.browser.engine.Panel

@Composable
fun Settings(browser: Browser, actions: Actions) {
    val library = browser.library
    var engineMenu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Scheme.entries.forEach { scheme ->
            val active = scheme == library.scheme
            val shape = RoundedCornerShape(18.dp)
            Column(Modifier.weight(1f).clip(shape).background(colors.surface)
                .border(if (active) 2.dp else 0.dp, if (active) colors.primary else colors.outlineVariant, shape)
                .clickable { library.theme(scheme); browser.applySettings() }, horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth().height(68.dp)) {
                    if (scheme != Scheme.DARK) Image(painterResource(R.drawable.dawn), null,
                        Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Crop, alignment = Alignment.BottomCenter)
                    if (scheme != Scheme.LIGHT) Image(painterResource(R.drawable.night), null,
                        Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Crop, alignment = Alignment.BottomCenter)
                }
                Text(scheme.title, fontWeight = FontWeight.Medium, fontSize = 13.sp, color = if (active) colors.primary else colors.onSurface,
                    modifier = Modifier.padding(vertical = 10.dp))
            }
        }
    }
    Group {
        Setting(R.drawable.ic_search, "搜索引擎", trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(library.engine.label, fontSize = 14.sp, color = colors.primary)
                Glyph(R.drawable.ic_chevron_down, size = 16.dp, tint = colors.primary)
            }
        }) { engineMenu = !engineMenu }
        if (engineMenu) SearchEngine.entries.forEach { engine ->
            Row(Modifier.fillMaxWidth().clickable { library.choose(engine); engineMenu = false }
                .padding(start = 50.dp, end = 20.dp, top = 10.dp, bottom = 10.dp)) {
                Text(engine.label, color = colors.onSurface, fontSize = 14.sp, modifier = Modifier.weight(1f))
                if (library.engine == engine) Glyph(R.drawable.ic_check, size = 17.dp, tint = colors.primary)
            }
        }
        Setting(R.drawable.ic_feather, "原生搜索", "四个引擎的网页结果都在本机排版，每页约 20 条",
            trailing = { Switch(library.nativeSearch, null) }, action = browser::toggleNativeSearch)
        Setting(R.drawable.ic_type, "网页字号", trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Action(R.drawable.ic_minus, "缩小字号", enabled = library.font > 75, size = 18.dp) {
                    library.scale(library.font - 5); browser.applySettings()
                }
                Text("${library.font}%", color = colors.primary, fontSize = 14.sp)
                Action(R.drawable.ic_plus, "放大字号", enabled = library.font < 175, size = 18.dp) {
                    library.scale(library.font + 5); browser.applySettings()
                }
            }
        }) { library.scale(100); browser.applySettings() }
        Setting(R.drawable.ic_layout_grid, "首页快捷访问") { browser.panel = Panel.APPEARANCE }
        Setting(R.drawable.ic_sliders_horizontal,"浏览偏好","地址栏位置、手势、无图模式和弹窗") { browser.panel=Panel.PREFERENCES }
        Setting(R.drawable.ic_layers_2, "当前标签内核", if (browser.tab.system) "系统 WebView · Blink" else "GeckoView · Gecko") { browser.panel = Panel.ENGINE }
        Setting(R.drawable.ic_compass, "设为默认浏览器") {
            val context = actions.context
            runCatching {
                val intent = if (Build.VERSION.SDK_INT >= 29) {
                    val manager = context.getSystemService(RoleManager::class.java)
                    if (manager.isRoleHeld(RoleManager.ROLE_BROWSER)) Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
                    else manager.createRequestRoleIntent(RoleManager.ROLE_BROWSER)
                } else Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
                context.startActivity(intent)
            }.onFailure { browser.notifyUser("请在系统默认应用中选择伊涅") }
        }
    }
    Group {
        Setting(R.drawable.ic_lock_keyhole,"隐私与权限","HTTPS 导航、历史、无痕和网站设备访问") { browser.panel=Panel.PRIVACY }
        Setting(R.drawable.ic_shield_ban, "广告过滤", if (browser.shield.enabled) "已开启 · 本地规则" else "已关闭") { browser.panel = Panel.SHIELD }
        Setting(R.drawable.ic_key_round, "密码保管器", "本机加密 · 系统验证") { browser.panel = Panel.VAULT }
        Setting(R.drawable.ic_shield_check, "跟踪保护", "过滤 Gecko 标签中的已知跟踪请求", trailing = { Switch(library.tracking, null) }) {
            library.protect(!library.tracking)
            browser.applySettings()
        }
        Setting(R.drawable.ic_trash_2, "清除浏览数据", warning = true) { browser.panel = Panel.CLEAR_DATA }
    }
    Group { Setting(R.drawable.ic_info, "关于伊涅", "0.4.0  ·  Gecko 和 Blink") { browser.panel = Panel.ABOUT } }
}

@Composable
fun About(actions: Actions) {
    var license by remember { mutableStateOf("") }
    if (license.isEmpty()) {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Brand(62.dp)
            Text("伊涅", color = colors.onSurface, fontWeight = FontWeight.Bold, fontSize = 22.sp)
            Text("Yine  0.4.0  ·  GeckoView 162", color = colors.onSurfaceVariant, fontSize = 13.sp)
        }
        Group {
            Setting(R.drawable.ic_file_text, "开源许可", "Apache License 2.0") { license = "apache" }
            Setting(R.drawable.ic_globe, "GeckoView 许可", "Mozilla Public License 2.0") { license = "mpl" }
            Setting(R.drawable.ic_external_link, "GeckoView 对应源码") {
                actions.browser.navigate("https://hg.mozilla.org/releases/mozilla-release/rev/b9752a64d66f3a56ba7c6ae2811da23650f41a50")
            }
            Setting(R.drawable.ic_shield_check, "过滤规则来源与许可") { license = "filters" }
            Setting(R.drawable.ic_feather, "Lucide 图标许可") { license = "lucide" }
        }
        Text("书签和浏览历史保存在本机。搜索时会连接所选引擎，切换搜索引擎会向新引擎提交当前搜索词。原生结果排版、本页筛选、二维码和链接净化都在本机完成。",
            color = colors.onSurfaceVariant, fontSize = 13.sp, lineHeight = 21.sp)
    } else {
        TextButton({ license = "" }) { Text("返回关于页面") }
        Text(remember(license) { actions.context.assets.open("licenses/$license.txt").bufferedReader().use { it.readText() } },
            color = colors.onSurface, fontSize = 13.sp, lineHeight = 19.sp)
    }
}

@Composable
fun FilterSettings(browser: Browser) {
    val shield = browser.shield
    val tab = browser.tab
    val host = if (tab.hasPage) shield.host(tab.url) else ""
    fun update() {
        if (tab.hasPage) browser.reload()
    }
    Group {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            RoundGlyph(R.drawable.ic_shield_check, colors.tertiary, colors.tertiaryContainer, 48.dp)
            Text("已拦截 ${shield.hits} 个请求", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("本次运行累计，仅统计网络规则命中。", color = colors.onSurfaceVariant, fontSize = 13.sp)
            Text("Gecko  ·  ${shield.state}" + if (shield.ruleCount > 0) "  ·  ${shield.ruleCount} 条" else "",
                color = colors.onSurfaceVariant, fontSize = 13.sp)
        }
    }
    Group {
        Setting(R.drawable.ic_shield_ban, "拦截广告", "阻止广告请求，隐藏常见广告位", trailing = { Switch(shield.enabled, null) }) {
            shield.setGlobal(!shield.enabled)
            update()
        }
        if (host.isNotBlank() && shield.enabled && !tab.privateMode) {
            Setting(R.drawable.ic_globe, "当前网站启用", host, trailing = { Switch(shield.activeFor(host), null) }) {
                shield.setSite(host, !shield.activeFor(host))
                update()
            }
        }
        Setting(R.drawable.ic_shield_check, "Gecko 严格跟踪保护", "与广告规则分别控制", trailing = { Switch(browser.library.tracking, null) }) {
            browser.library.protect(!browser.library.tracking)
            browser.applySettings()
            update()
        }
    }
    Text("内置 EasyList、EasyPrivacy 和中文补充规则的可用子集，随应用更新。另对必应、百度的底部推广条进行过滤。部分广告仍可能显示。网页异常时可单独为它关闭过滤。",
        color = colors.onSurfaceVariant, fontSize = 13.sp, lineHeight = 20.sp)
    if (shield.exceptions.isNotEmpty()) {
        SectionTitle("例外网站")
        Group {
            shield.exceptions.sorted().forEach { name ->
                Setting(R.drawable.ic_globe, name, trailing = { Glyph(R.drawable.ic_x, "移除例外") }) {
                    shield.setSite(name, true)
                    if (name == host) update()
                }
            }
        }
    }
    Group { Setting(R.drawable.ic_code_xml,"自定义过滤","已设置 ${shield.custom.size} 个拦截域名") { browser.panel=Panel.CUSTOM_FILTERS } }
}

@Composable
fun EnginePicker(browser: Browser) {
    val t = browser.tab
    val version = runCatching { android.webkit.WebView.getCurrentWebViewPackage()?.versionName }.getOrNull()
    Group {
        Setting(R.drawable.ic_shield_check, if (browser.library.defaultBlink) "GeckoView" else "GeckoView  ·  默认", "Gecko 162，支持无痕浏览和密码填入",
            trailing = { RadioButton(!t.system, null) }) { browser.switchEngine(false) }
        if (!t.privateMode && version != null) Setting(R.drawable.ic_layers_2, if (browser.library.defaultBlink) "系统 WebView  ·  默认" else "系统 WebView", "Blink · $version",
            trailing = { RadioButton(t.system, null) }) { browser.switchEngine(true) }
    }
    if (version != null && !t.privateMode) Group {
        ToggleSetting(R.drawable.ic_layers_2,"新普通标签默认用 Blink","只影响新建的普通标签",browser.library.defaultBlink) {
            browser.library.defaultBlink=it
        }
    }
    Text(when {
        t.privateMode -> "无痕标签仅使用 Gecko，避免系统 WebView 的共享存储影响隔离。"
        version == null -> "当前没有可用的系统 WebView。"
        else -> "切换当前标签会重新打开网址，清空本标签的前进后退记录，未提交的内容将丢失。普通标签恢复时保留内核。两个内核不共享登录状态。"
    }, color = colors.onSurfaceVariant, fontSize = 14.sp, lineHeight = 22.sp, modifier = Modifier.padding(horizontal = 5.dp))
}
