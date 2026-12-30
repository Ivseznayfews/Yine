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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.yine.browser.R
import org.yine.browser.data.AdFilters
import org.yine.browser.engine.*
import java.text.NumberFormat

@Composable
private fun currentReport(browser: Browser, version: Int = 0): AdReport? {
    val owner=browser.tab
    val url=owner.url
    val active=owner.hasPage && browser.shield.activeFor(browser.shield.host(url))
    var report by remember(owner,url,version,active) { mutableStateOf<AdReport?>(null) }
    LaunchedEffect(owner,url,version,active) {
        if (active) report=browser.inspector.report(owner,url)
    }
    return report
}

@Composable
private fun Metric(value: String, caption: String, modifier: Modifier=Modifier) {
    Column(modifier,verticalArrangement=Arrangement.spacedBy(2.dp)) {
        Text(value,fontSize=23.sp,lineHeight=29.sp,fontWeight=FontWeight.Bold,color=Color.White)
        Text(caption,fontSize=12.sp,color=Color(0xFFCDDCF6))
    }
}

@Composable
private fun ProtectionCard(browser: Browser, host: String, report: AdReport?) {
    val shield=browser.shield
    val on=shield.activeFor(host)
    val enhanced=shield.enhancedFor(host)
    val accent=if (on) Color(0xFF87EBD6) else Color(0xFFFFD1AF)
    val status=when {
        !shield.enabled -> "广告过滤已关闭"
        !on -> "本站已暂停过滤"
        enhanced -> "加强拦截"
        else -> "标准拦截"
    }
    Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF122F5C),
        if (on) Color(0xFF1C505D) else Color(0xFF424A60))),RoundedCornerShape(23.dp)).padding(19.dp),
        verticalArrangement=Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(13.dp)) {
            RoundGlyph(if (on) R.drawable.ic_shield_check else R.drawable.ic_shield_ban,accent,accent.copy(alpha=.13f),44.dp)
            Column(Modifier.weight(1f)) {
                Text(status,fontSize=18.sp,color=Color.White,fontWeight=FontWeight.Bold)
                Text(host.ifBlank { "本地规则 · 双内核" },color=Color(0xFFC6DBF2),fontSize=12.sp,maxLines=1,
                    overflow=TextOverflow.Ellipsis,modifier=Modifier.padding(top=2.dp))
            }
            if (on && host.isNotBlank()) Text("明细  ›",fontSize=13.sp,color=accent,fontWeight=FontWeight.SemiBold,
                modifier=Modifier.clip(CircleShape).background(accent.copy(alpha=.11f))
                    .clickable { browser.panel=Panel.BLOCK_LOG }.padding(horizontal=13.dp,vertical=11.dp))
        }
        if (on) {
            HorizontalDivider(color=Color.White.copy(alpha=.12f))
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                if (host.isNotBlank()) {
                    Metric(report?.takeIf { it.measured || browser.tab.system }?.total?.toString() ?: "—","本页请求",Modifier.weight(1f))
                    Metric(report?.takeIf { it.measured }?.hidden?.toString() ?: "—","动态隐藏",Modifier.weight(1f))
                    Metric((report?.redirects ?: 0).toString(),"拦下跳转",Modifier.weight(.84f))
                } else {
                    Metric(NumberFormat.getIntegerInstance().format(shield.hits),"本次运行拦截请求",Modifier.weight(1.4f))
                    Metric(shield.personal.size.toString(),"个人规则",Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SiteMode(browser: Browser, host: String) {
    val shield=browser.shield
    val current=when {
        host in shield.exceptions -> 3
        shield.mode(host)==true -> 2
        shield.mode(host)==false -> 1
        else -> 0
    }
    Group {
        Column(Modifier.padding(13.dp)) {
            Text("本网站",fontSize=13.sp,color=colors.onSurfaceVariant,modifier=Modifier.padding(start=4.dp,bottom=9.dp))
            Row(Modifier.fillMaxWidth().background(colors.surfaceVariant,CircleShape).padding(4.dp)) {
                listOf("跟随","标准","加强","关闭").forEachIndexed { i,label ->
                    val selected=current==i
                    Box(Modifier.weight(1f).clip(CircleShape).background(if (selected) colors.surface else Color.Transparent)
                        .clickable {
                            if (!selected) {
                                shield.setSite(host,i!=3)
                                shield.setMode(host,when(i) { 1->false; 2->true; else->null })
                                browser.filtersChanged()
                            }
                        }.padding(vertical=10.dp),contentAlignment=Alignment.Center) {
                        Text(label,fontSize=14.sp,color=if (selected) colors.primary else colors.onSurfaceVariant,
                            fontWeight=if (selected) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        }
    }
}

@Composable
fun FilterSettings(browser: Browser) {
    val shield=browser.shield
    val tab=browser.tab
    val host=if (tab.hasPage) shield.host(tab.url) else ""
    val report=currentReport(browser)
    ProtectionCard(browser,host,report)
    if (host.isNotBlank() && shield.enabled && !tab.privateMode) {
        SiteMode(browser,host)
        if (browser.inspector.supported(tab)) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Button({browser.panel=Panel.PICK_ELEMENT},Modifier.weight(1f).height(48.dp)) {
                Glyph(R.drawable.ic_scan_qr_code,size=18.dp,tint=colors.onPrimary)
                Spacer(Modifier.width(7.dp))
                Text("点选屏蔽")
            }
            FilledTonalButton({browser.panel=Panel.ELEMENT_RULES},Modifier.weight(1f).height(48.dp)) {
                Text("已屏蔽 · ${shield.personal.elements[host].orEmpty().size}")
            }
        }
        else if (tab.search.showing && shield.activeFor(host))
            Text("原生搜索已过滤推广结果。要点选网页上的元素，请先切换到原网页。",fontSize=13.sp,color=colors.onSurfaceVariant)
    }
    if (tab.privateMode) Text("无痕页沿用已有规则，不保存本站设置和点选记录。",fontSize=13.sp,color=colors.onSurfaceVariant)
    SectionTitle("全局设置")
    Group {
        ToggleSetting(R.drawable.ic_shield_ban,"拦截广告","过滤网络请求和常见广告位",shield.enabled) {
            shield.setGlobal(it)
            browser.filtersChanged()
        }
        if (shield.enabled) ToggleSetting(R.drawable.ic_wand_sparkles,"加强拦截","清理信息流推广、悬浮广告和应用唤起条，拦截已知的广告跳转",shield.enhanced) {
            shield.setDefaultEnhanced(it)
            browser.filtersChanged()
        }
        ToggleSetting(R.drawable.ic_square_stack,"禁止网页打开新窗口","也会拦截点击链接后打开的新标签",browser.library.blockPopups) {
            browser.library.blockPopups=it
        }
        ToggleSetting(R.drawable.ic_shield_check,"Gecko 严格跟踪保护","单独控制 Gecko 的跟踪保护",browser.library.tracking) {
            browser.library.protect(it)
            browser.applySettings()
            if (tab.hasPage && !tab.system) browser.reload()
        }
    }
    if (!tab.privateMode) {
        Group {
            Setting(R.drawable.ic_code_xml,"自定义过滤","拦截 ${shield.personal.blockedCount} 条  ·  放行 ${shield.personal.allowedCount} 条  ·  导入与导出") {
                browser.panel=Panel.CUSTOM_FILTERS
            }
            Setting(R.drawable.ic_eye_off,"已屏蔽元素","共 ${shield.personal.elementCount} 条，可随时恢复") { browser.panel=Panel.ELEMENT_RULES }
        }
        val saved=(shield.exceptions+shield.standardSites+shield.strongSites).sorted()
        if (saved.isNotEmpty()) {
            SectionTitle("网站设置")
            Group {
                saved.forEach { name ->
                    val label=when(name) { in shield.exceptions -> "已关闭"; in shield.strongSites -> "加强"; else -> "标准" }
                    Setting(R.drawable.ic_globe,name,label,trailing={Glyph(R.drawable.ic_undo,"恢复跟随全局")}) {
                        shield.setMode(name,null)
                        shield.setSite(name,true)
                        browser.filtersChanged(reload=host==name)
                    }
                }
            }
        }
    }
    val count=if (shield.ruleCount>0) " · 共 ${NumberFormat.getIntegerInstance().format(shield.ruleCount)} 条内置规则和例外" else ""
    Text("Gecko · ${shield.state}$count\n内置 EasyList、EasyPrivacy 与中文补充规则的可用子集。内嵌视频广告、个性化推荐仍可能出现。网页显示异常时可将本站调为标准或关闭。",
        fontSize=12.sp,lineHeight=19.sp,color=colors.onSurfaceVariant,modifier=Modifier.padding(horizontal=6.dp))
}

@Composable
fun BlockLog(browser: Browser) {
    val owner=browser.tab
    val shield=browser.shield
    val site=shield.host(owner.url)
    var refresh by remember { mutableIntStateOf(0) }
    val data=currentReport(browser,refresh)
    var allow by remember { mutableStateOf("") }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(site,fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis)
        Action(R.drawable.ic_rotate_cw,"刷新统计") {refresh++}
    }
    if (data==null) LinearProgressIndicator(Modifier.fillMaxWidth())
    else {
        Group {
            Column(Modifier.fillMaxWidth().padding(17.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("拦截 ${data.total} 次请求   ·   阻止 ${data.redirects} 次跳转",fontWeight=FontWeight.Bold)
                Text(if (data.measured) "动态隐藏 ${data.hidden} 处，其中信息流推广 ${data.feed} 处，点选规则命中 ${data.manual} 处。静态样式隐藏的广告位不计入。"
                    else "暂时无法读取完整统计，可在页面加载后刷新。",color=colors.onSurfaceVariant,fontSize=13.sp,lineHeight=20.sp)
            }
        }
        if (data.rows.isNotEmpty()) {
            SectionTitle("被拦截的资源域名")
            Group {
                for (entry in data.rows) {
                    val canAllow = !owner.privateMode && AdFilters.host(site)!=null && AdFilters.host(entry.host)!=null
                    Row(Modifier.fillMaxWidth().padding(start=16.dp,end=9.dp,top=12.dp,bottom=12.dp),verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(entry.host,fontWeight=FontWeight.Medium,fontSize=14.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                            Text("拦截 ${entry.count} 次" + when(entry.personal) {
                                0 -> "   ·   内置规则"
                                entry.count -> "   ·   个人规则"
                                else -> "   ·   个人规则 ${entry.personal} 次"
                            },fontSize=12.sp,color=colors.onSurfaceVariant)
                        }
                        if (canAllow) TextButton({allow=entry.host}) {Text("本站放行")}
                    }
                }
            }
        } else Text("当前没有可显示的域名。",fontSize=14.sp,color=colors.onSurfaceVariant)
    }
    Text("每页最多列出 40 个域名，仅在内存中统计。伊涅不保存请求路径、参数或内容。",fontSize=12.sp,lineHeight=19.sp,color=colors.onSurfaceVariant)
    TextButton(browser::back,Modifier.fillMaxWidth()) {Text("返回广告过滤")}
    if (allow.isNotBlank()) AlertDialog(onDismissRequest={allow=""},title={Text("仅在本站放行？")},
        text={Text("在 $site 上允许加载 $allow 及其子域名的资源。这可能恢复部分功能，也可能放行广告或跟踪请求。可以在自定义过滤中移除。")},
        confirmButton={TextButton({
            if (shield.adjustRule(AdFilters.siteAllow(site,allow),true)) browser.filtersChanged()
            else browser.notifyUser("未保存，请检查规则数量")
            allow=""
        }) {Text("放行并刷新")}},dismissButton={TextButton({allow=""}) {Text("取消")}})
}

@Composable
fun ElementRules(browser: Browser) {
    val shield=browser.shield
    val site=if (browser.tab.hasPage) shield.host(browser.tab.url) else ""
    val elements=shield.personal.elements
    var search by remember { mutableStateOf("") }
    val ordered=elements.keys.sortedWith(compareBy<String> { it!=site }.thenBy { it })
    if (elements.isEmpty()) EmptyState(R.drawable.ic_eye,"还没有屏蔽元素","在普通网页打开广告过滤 → 点选屏蔽，选择要隐藏的广告。")
    else {
        if (elements.size>1 || search.isNotEmpty()) FilterInput(search,"筛选网站") {search=it}
        for (domain in ordered.filter { it.contains(search,true) }) {
            SectionTitle(if (site==domain) "本网站 · $domain" else domain)
            Group {
                for (selector in elements[domain].orEmpty()) {
                    Setting(R.drawable.ic_eye_off,selector,trailing={Glyph(R.drawable.ic_undo,"恢复元素")}) {
                        if (shield.adjustRule("$domain##$selector",false)) {
                            browser.notifyUser("已移除这条屏蔽规则")
                            browser.filtersChanged(reload=site==domain)
                        }
                    }
                }
            }
        }
    }
    TextButton(browser::back,Modifier.fillMaxWidth()) {Text("返回广告过滤")}
}
