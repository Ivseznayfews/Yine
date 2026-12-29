package org.yine.browser.ui

import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import org.yine.browser.MainActivity
import org.yine.browser.R
import org.yine.browser.data.*
import org.yine.browser.engine.Browser
import org.yine.browser.engine.Panel
import java.util.UUID

@Composable
fun ToggleSetting(icon: Int, title: String, detail: String?, value: Boolean, change: (Boolean) -> Unit) =
    Setting(icon,title,detail,trailing={ Switch(value,null) }) { change(!value) }

@Composable
fun Preferences(browser: Browser) {
    val lib = browser.library
    SectionTitle("界面与手势")
    Group {
        ToggleSetting(R.drawable.ic_sliders_horizontal,"顶部地址栏","导航按钮仍在底部",lib.topAddress) {lib.topAddress=it}
        ToggleSetting(R.drawable.ic_globe,"显示完整网址","可在地址栏查看路径和参数",lib.fullUrl) {lib.fullUrl=it}
        ToggleSetting(R.drawable.ic_move,"滑动切换标签","在地址栏左右滑动",lib.swipeTabs) {lib.swipeTabs=it}
        ToggleSetting(R.drawable.ic_search,"本机地址建议","匹配书签、历史与当前模式的标签",lib.localSuggestions) {lib.localSuggestions=it}
    }
    SectionTitle("加载网页")
    Group {
        ToggleSetting(R.drawable.ic_image,"无图模式","减少网页图片请求。更改后刷新当前网页",lib.blockImages) {
            lib.blockImages=it
            browser.shield.images(it)
            browser.applySettings()
            if (browser.tab.hasPage) browser.reload()
        }
        ToggleSetting(R.drawable.ic_square_stack,"拦截新窗口","也会阻止点击链接开启的弹窗",lib.blockPopups) {
            lib.blockPopups=it
        }
        ToggleSetting(R.drawable.ic_external_link,"询问是否打开外部应用","仅电话、短信、邮件和地图，跳转前须确认",lib.externalLinks) {
            lib.externalLinks=it
        }
        Setting(R.drawable.ic_layers_2,"默认内核",if (lib.defaultBlink) "系统 WebView" else "GeckoView") { browser.panel=Panel.ENGINE }
    }
    Group {
        Setting(R.drawable.ic_keyboard,"外接键盘快捷键","Ctrl + L 地址栏    Ctrl + T 新标签\nCtrl + F 查找    Ctrl + R 刷新\nCtrl + D 书签    Ctrl + W 关闭\nCtrl + Shift + T 恢复关闭的标签\nCtrl + Tab 切换    Ctrl + Shift + N 无痕",
            trailing={}) {}
    }
}

@Composable
fun Privacy(browser: Browser, actions: Actions) {
    val lib=browser.library
    Group {
        ToggleSetting(R.drawable.ic_lock_keyhole,"仅 HTTPS 导航","输入 HTTP 网址时尝试使用 HTTPS，阻止未加密的网页跳转。本机回环地址除外",lib.httpsOnly) {
            lib.httpsOnly=it
        }
        ToggleSetting(R.drawable.ic_history,"记录普通浏览历史","关闭后不再添加历史和最近关闭记录，已有历史需单独清除",lib.saveHistory) {
            lib.saveHistory=it
            if (!it) browser.recent.clear()
        }
        ToggleSetting(R.drawable.ic_hat_glasses,"进入后台时关闭无痕标签","切换应用、锁屏或使用系统文件选择器时也可能关闭",lib.closePrivate) {lib.closePrivate=it}
        ToggleSetting(R.drawable.ic_square_stack,"启动时恢复普通标签","保留网址、标题、分组、固定状态和内核",lib.remember) {
            lib.resumeTabs(it); browser.persist()
        }
    }
    SectionTitle("网站设备权限")
    Group {
        ToggleSetting(R.drawable.ic_camera,"允许网站请求权限","仅限当前普通标签中的同源 HTTPS 页面。摄像头、麦克风和大致位置均需确认。不会影响伊涅内置扫码",lib.allowWebRequests) {
            lib.allowWebRequests=it
            if (!it) {
                browser.webPermissions.cancel()
                if (browser.tab.deviceAccess) {
                    browser.releaseDevices(browser.tab)
                    browser.restoreSelected()
                }
            }
        }
        Setting(R.drawable.ic_settings,"系统权限管理","在 Android 中查看或撤销伊涅权限") {
            runCatching { actions.context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                ("package:"+actions.context.packageName).toUri())) }.onFailure {browser.notifyUser("请从系统设置进入应用权限管理")}
        }
    }
    Group {
        Setting(R.drawable.ic_trash_2,"清除浏览数据","可以仅清除指定时间范围的历史",warning=true) { browser.panel=Panel.CLEAR_DATA }
    }
}

@Composable
fun ClearOptions(browser: Browser) {
    var history by remember { mutableStateOf(true) }
    var period by remember { mutableStateOf(Period.ALL) }
    var cookies by remember { mutableStateOf(false) }
    var cache by remember { mutableStateOf(true) }
    var downloads by remember { mutableStateOf(false) }
    Group {
        ToggleSetting(R.drawable.ic_history,"浏览历史与最近关闭","时间范围仅适用于历史，最近关闭将全部清空",history){history=it}
        if (history) Box(Modifier.padding(horizontal=14.dp)) {
            FilterRibbon(Period.entries.reversed(),period,{it.title}) {period=it}
        }
        ToggleSetting(R.drawable.ic_image,"网站缓存","两个内核的网页和图片缓存",cache){cache=it}
        ToggleSetting(R.drawable.ic_globe,"Cookie 和网站数据","会关闭全部标签，退出网站登录",cookies){cookies=it}
        ToggleSetting(R.drawable.ic_download,"下载记录","仅清理应用列表，保留文件和系统下载记录",downloads){downloads=it}
    }
    Text("保留密码库、书签、快捷访问和离线文章。",color=colors.onSurfaceVariant,fontSize=14.sp)
    Button({ browser.clearData(if (history) period.from() else null,cookies,cache,downloads) },
        Modifier.fillMaxWidth().height(46.dp),enabled=history || cookies || cache || downloads,
        colors=ButtonDefaults.buttonColors(containerColor=colors.error)) { Text("确认清除所选数据") }
    TextButton({ browser.panel=Panel.SETTINGS },Modifier.fillMaxWidth()) { Text("取消") }
}

@Composable
fun CustomFilters(browser: Browser) {
    val shield=browser.shield
    var value by remember { mutableStateOf(shield.custom.sorted().joinToString("\n")) }
    var error by remember { mutableStateOf(false) }
    Text("每行一个域名，最多 500 个。包含相应子域名的网页资源也会被拦截。直接打开该网站不受影响。",color=colors.onSurfaceVariant,lineHeight=22.sp)
    OutlinedTextField(value,{ value=it.take(65536); error=false },Modifier.fillMaxWidth(),minLines=5,maxLines=12,
        label={Text("拦截域名")},isError=error,shape=RoundedCornerShape(18.dp))
    if (error) Text("请检查域名格式和数量。无需填写协议、端口和路径。",color=colors.error)
    Button({
        if (shield.rules(value)) {
            browser.notifyUser("已保存 ${shield.custom.size} 条自定义规则")
            if (browser.tab.hasPage) browser.reload() else browser.panel=Panel.SHIELD
        } else error=true
    },Modifier.fillMaxWidth()) {Text("保存并应用")}
}

@Composable
fun ExternalLink(browser: Browser, actions: Actions) {
    val link=browser.externalAction ?: return
    val label=when(link.scheme) {
        "tel" -> "打开拨号界面"
        "mailto" -> "打开邮件应用"
        "geo" -> "打开地图应用"
        else -> "打开短信应用"
    }
    RoundGlyph(if (link.scheme=="geo") R.drawable.ic_location else R.drawable.ic_phone)
    Text(Address.originLabel(browser.tab.url)+" 正在请求打开外部应用。",color=colors.onSurfaceVariant)
    Text(link.destination,fontSize=17.sp,fontWeight=FontWeight.Medium)
    Button({
        val intent=Intent(when(link.scheme) { "tel" -> Intent.ACTION_DIAL; "geo" -> Intent.ACTION_VIEW; else -> Intent.ACTION_SENDTO },link.url.toUri())
        browser.panel=null
        runCatching { actions.context.startActivity(intent) }.onFailure { browser.notifyUser("没有可用的应用") }
    },Modifier.fillMaxWidth()) { Text(label) }
    TextButton({browser.panel=null},Modifier.fillMaxWidth()) {Text("留在浏览器")}
}

@Composable
fun DesktopShortcut(browser: Browser, actions: Actions) {
    val context=actions.context
    val page=remember { browser.tab.page }
    val link=Address.external(page.url) ?: return
    if (browser.tab.privateMode) return
    var label by remember { mutableStateOf(page.title.take(18)) }
    Row(horizontalArrangement=Arrangement.spacedBy(14.dp)) {
        SiteIcon(page,48.dp)
        Column { Line(page.title); Line(Address.originLabel(link),secondary=true) }
    }
    OutlinedTextField(label,{label=it.take(32)},Modifier.fillMaxWidth(),singleLine=true,label={Text("桌面图标名称")},shape=RoundedCornerShape(16.dp))
    Text("桌面会保存并显示该网址的快捷方式。",fontSize=13.sp,color=colors.onSurfaceVariant)
    Button({
        val ok=runCatching {
            val manager=context.getSystemService(ShortcutManager::class.java)
            if (!manager.isRequestPinShortcutSupported) false else {
                val intent=Intent(context,MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(link.toUri())
                val item=ShortcutInfo.Builder(context,UUID.randomUUID().toString())
                    .setShortLabel(label.trim()).setIntent(intent)
                    .setIcon(Icon.createWithResource(context,context.applicationInfo.icon)).build()
                manager.requestPinShortcut(item,null)
            }
        }.getOrDefault(false)
        browser.panel=null
        if (!ok) browser.notifyUser("当前桌面不支持添加快捷方式")
    },Modifier.fillMaxWidth(),enabled=label.isNotBlank()) { Text("添加到手机桌面") }
}
