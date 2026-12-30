package org.yine.browser.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import org.yine.browser.BuildConfig
import org.yine.browser.R
import org.yine.browser.data.AppRelease
import org.yine.browser.engine.Browser
import org.yine.browser.engine.Panel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun Updates(browser: Browser) {
    val updates=browser.updates
    val current=BuildConfig.VERSION_NAME
    val latest=updates.available
    val context=LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    var permission by remember { mutableStateOf(false) }
    val checked=updates.lastCheck
    val stamp=remember(checked) {
        if (checked==0L) "" else DateTimeFormatter.ofPattern("MM 月 dd 日  HH:mm")
            .format(Instant.ofEpochMilli(checked).atZone(ZoneId.systemDefault()))
    }
    Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(
        listOf(colors.primaryContainer,colors.surface)),RoundedCornerShape(24.dp)).padding(19.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(9.dp)) {
        Brand(58.dp)
        Text(when {
            !updates.supported -> "本地开发版"
            updates.ready -> "更新已就绪"
            latest!=null -> "发现新版本 ${latest.version}"
            updates.busy -> "正在检查更新"
            updates.error.isNotBlank() -> "暂时无法检查更新"
            checked>0L -> "已是最新版本"
            else -> "伊涅浏览器"
        },fontSize=21.sp,fontWeight=FontWeight.Bold)
        Text(if (latest==null) "当前版本  $current" else "$current   →   ${latest.version}   ·   ${latest.abi}",
            color=colors.onSurfaceVariant,fontSize=14.sp)
        if (updates.busy) {
            val percent=updates.progress
            if (percent>0f && percent<1f) LinearProgressIndicator(progress={percent},modifier=Modifier.fillMaxWidth())
            else LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(updates.status+if (percent in .001f..0.999f) "  ${(percent*100).toInt()}%" else "",fontSize=13.sp)
            TextButton(updates::cancel) { Text("取消") }
        } else if (updates.supported) {
            if (updates.error.isNotBlank()) Text(updates.error,fontSize=13.sp,color=colors.error)
            if (latest!=null) {
                if (updates.ready) Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    Glyph(R.drawable.ic_shield_check,size=16.dp,tint=colors.tertiary)
                    Text("已通过完整性与签名检查",color=colors.tertiary,fontSize=13.sp)
                }
                Button({
                    if (!updates.ready) confirm=true
                    else if (!context.packageManager.canRequestPackageInstalls()) permission=true
                    else updates.install { intent ->
                        browser.foreground && browser.panel==Panel.UPDATES && !browser.tab.privateMode &&
                            runCatching { browser.persist(); context.startActivity(intent); true }.getOrDefault(false)
                    }
                },Modifier.fillMaxWidth().height(47.dp),enabled=!browser.tab.privateMode) {
                    Text(if (updates.ready) "安装更新" else "立即下载")
                }
                if (browser.tab.privateMode) Text("请切换到普通标签后更新",fontSize=13.sp)
            }
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                if (latest==null) Button(updates::check,Modifier.fillMaxWidth().height(46.dp)) { Text("检查更新") }
                else TextButton(updates::check) { Text("重新检查") }
                if (updates.ready) TextButton(updates::discard) { Text("删除安装包") }
            }
        }
        if (stamp.isNotEmpty()) Text("上次检查  $stamp",fontSize=12.sp,color=colors.onSurfaceVariant)
    }
    Group {
        if (updates.supported) {
            ToggleSetting(R.drawable.ic_rotate_cw,"自动检查更新","打开伊涅时和后台定期检查正式版",updates.enabled,updates::setChecking)
            if (updates.enabled) ToggleSetting(R.drawable.ic_download,"Wi-Fi 自动下载",
                "仅在不计流量的 Wi-Fi 下自动下载，安装前需确认",updates.wifiDownload,updates::setWifi)
        }
        Setting(R.drawable.ic_external_link,"查看 GitHub 版本说明","Ivseznayfews / Yine") {
            browser.navigate(AppRelease.ROOT+"/latest")
        }
    }
    Text(if (updates.supported) "检查时只向 GitHub 获取公开的版本校验清单，不发送浏览记录。安装前会核对包名、版本、架构、SHA-256 和签名。"
        else "开发版与正式版的包名不同，不会自动下载安装包。",color=colors.onSurfaceVariant,
        fontSize=13.sp,lineHeight=20.sp,modifier=Modifier.padding(horizontal=6.dp))
    if (confirm) AlertDialog(onDismissRequest={confirm=false},title={Text("现在下载安装包？")},
        text={Text("本次手动下载约 100 MB，可能使用移动流量。安装前会再次请你确认。")},
        confirmButton={TextButton({confirm=false; updates.downloadNow()}) {Text("下载")}},
        dismissButton={TextButton({confirm=false}) { Text("取消") }})
    if (permission) AlertDialog(onDismissRequest={permission=false},title={Text("允许伊涅安装更新")},
        text={Text("请在系统设置里为伊涅开启「允许来自此来源」，返回后再点「安装更新」。完成后可在系统设置中关闭该权限。")},
        confirmButton={TextButton({
            permission=false
            runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                ("package:"+context.packageName).toUri())) }.onFailure { browser.notifyUser("请在系统设置中允许伊涅安装应用") }
        }) { Text("前往设置") }},dismissButton={TextButton({ permission=false }) { Text("稍后") }})
}
