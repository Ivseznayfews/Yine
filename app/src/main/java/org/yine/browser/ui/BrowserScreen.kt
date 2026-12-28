package org.yine.browser.ui

import androidx.activity.compose.LocalActivity
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.yine.browser.R
import org.yine.browser.data.Address
import org.yine.browser.engine.Browser
import org.yine.browser.engine.Panel

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun BrowserScreen(browser: Browser) {
    val tab = browser.tab
    val context = LocalContext.current
    val actions = rememberActions(browser)
    val panel = browser.panel
    LaunchedEffect(browser) {
        browser.messages.collect { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    }
    BackHandler(enabled = panel != null || !tab.home || browser.tabs.size > 1 || tab.privateMode) {
        browser.back()
    }
    YineTheme(browser.library.scheme, tab.privateMode) {
        WindowStyle(tab.fullScreen, panel == Panel.VAULT || panel == Panel.SCAN || tab.privateMode || (panel == Panel.TABS && browser.tabs.any { it.privateMode }))
        Box(Modifier.fillMaxSize().background(colors.background).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
            val frame = if (tab.fullScreen) Modifier else Modifier.navigationBarsPadding().imePadding()
            Column(frame.fillMaxSize()) {
                if (tab.home) Home(browser, actions.scan, Modifier.weight(1f))
                else {
                    val page = if (tab.fullScreen) Modifier else Modifier.statusBarsPadding()
                    Box(page.fillMaxWidth().weight(1f)) {
                        val session = tab.session
                        if (tab.error != null) {
                            Column(Modifier.align(Alignment.Center).padding(20.dp).verticalScroll(rememberScrollState()),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                EmptyState(R.drawable.ic_cloud_off, "无法打开网页", tab.error.orEmpty())
                                Button(browser::reload) { Text("重新加载") }
                                TextButton(browser::home) { Text("返回首页") }
                            }
                        } else if (tab.blink != null) {
                            val blink = requireNotNull(tab.blink)
                            key(blink) {
                                AndroidView(factory = blink::attach, modifier = Modifier.fillMaxSize(),
                                    onRelease = { blink.detach() }, update = { it.coveredBySearch(tab.search.showing) })
                            }
                        } else if (session != null) PageView(session, tab.search.showing)
                        if (tab.error == null && tab.search.showing) {
                            tab.search.page?.let { NativeResults(browser, it) }
                        }
                    }
                }
                if (!tab.fullScreen) {
                    if (panel == Panel.FIND) {
                        if (!tab.search.showing || tab.error != null) FindBar(browser)
                    }
                    else if (panel != Panel.SEARCH && (tab.home || !WindowInsets.isImeVisible)) Toolbar(browser)
                }
            }
            when (panel) {
                Panel.SCAN -> ScanScreen(browser, actions)
                Panel.VAULT -> VaultScreen(browser)
                Panel.SEARCH -> SearchScreen(browser, actions)
                null, Panel.FIND -> Unit
                else -> Panels(browser, actions, panel)
            }
            browser.prompts.current?.let { request ->
                key(request) { PromptDialog(browser, actions, request) }
            }
        }
    }
}

@Composable
private fun WindowStyle(full: Boolean, secure: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    val night = LocalNight.current
    DisposableEffect(window, full, secure, night) {
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = !night
        controller.isAppearanceLightNavigationBars = !night
        if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (full) controller.hide(WindowInsetsCompat.Type.systemBars())
        else controller.show(WindowInsetsCompat.Type.systemBars())
        if (android.os.Build.VERSION.SDK_INT >= 31) window.setHideOverlayWindows(secure)
        if (secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { }
    }
}

private fun View.coveredBySearch(covered: Boolean) {
    importantForAccessibility = if (covered) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
    if (covered && hasFocus()) clearFocus()
}

@Composable
private fun PageView(session: GeckoSession, covered: Boolean) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context -> GeckoView(context).apply { isSaveEnabled = false } },
        onRelease = { it.releaseSession() },
        update = { view ->
            if (view.session !== session) {
                view.releaseSession()
                view.setAutofillEnabled(false)
                view.importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
                view.setSession(session)
            }
            view.coveredBySearch(covered)
        }
    )
}

@Composable
private fun Toolbar(browser: Browser) {
    val t = browser.tab
    val night = LocalNight.current
    Column(Modifier.background(colors.surface).fillMaxWidth()) {
        if (!t.home) {
            if (t.loading) LinearProgressIndicator(progress = { t.progress / 100f },
                modifier = Modifier.fillMaxWidth().height(2.dp), color = colors.primary, trackColor = colors.surfaceVariant)
            else Spacer(Modifier.height(2.dp))
            Row(Modifier.padding(horizontal = 12.dp).padding(top = 6.dp).fillMaxWidth()
                .clip(CircleShape).background(colors.surfaceVariant).height(46.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Action(when {
                    t.privateMode -> R.drawable.ic_hat_glasses
                    t.secure -> R.drawable.ic_lock_keyhole
                    else -> R.drawable.ic_info
                }, "网站信息", if (t.secure) colors.tertiary else colors.onSurfaceVariant, size = 18.dp) {
                    browser.panel = Panel.SITE
                }
                if (t.system) Text("Blink", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = colors.primary,
                    modifier = Modifier.clip(CircleShape).background(colors.primaryContainer)
                        .clickable { browser.panel = Panel.ENGINE }.padding(horizontal = 8.dp, vertical = 4.dp))
                if (t.search.original && t.search.page != null && t.error == null) {
                    TextButton({ t.search.displayWeb(false) }, contentPadding = PaddingValues(horizontal = 7.dp)) {
                        Text("原生", fontSize = 13.sp)
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight().pointerInput(browser) {
                    var distance = 0f
                    detectHorizontalDragGestures(onDragStart = { distance = 0f },
                        onDragEnd = {
                            if (distance > 52.dp.toPx()) browser.cycle(-1)
                            if (distance < -52.dp.toPx()) browser.cycle(1)
                        }) { change, dx -> change.consume(); distance += dx }
                }.clickable { browser.search() }.semantics { contentDescription = "编辑网址" },
                    contentAlignment = Alignment.Center) {
                    Text(Address.originLabel(t.url), fontSize = 15.sp, fontWeight = FontWeight.Medium,
                        color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Action(if (t.loading) R.drawable.ic_x else R.drawable.ic_rotate_cw,
                    if (t.loading) "停止加载" else "刷新", size = 19.dp) {
                    if (t.loading) browser.stopLoading() else browser.reload()
                }
            }
        } else HorizontalDivider(color = colors.outlineVariant.copy(alpha = .58f))
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
            Action(R.drawable.ic_chevron_left, "后退", size = 26.dp,
                enabled = !t.home || browser.tabs.size > 1 || t.privateMode) { browser.back() }
            Action(R.drawable.ic_chevron_right, "前进", size = 26.dp,
                enabled = if (t.home) t.hasEngine else t.forward) { browser.forward() }
            Box(Modifier.size(46.dp).clip(CircleShape).background(
                Brush.linearGradient(if (night) listOf(colors.primaryContainer, colors.surfaceVariant)
                else listOf(Color(0xFF4D83FF), Color(0xFF2A50D6))))
                .combinedClickable(onClick = { if (t.home) browser.newTab() else browser.home() },
                    onLongClick = { browser.newTab(true) }, onLongClickLabel = "新建无痕标签"),
                contentAlignment = Alignment.Center) {
                Glyph(if (t.home) R.drawable.ic_plus else R.drawable.ic_house,
                    if (t.home) "新建标签" else "首页", if (t.home) 26.dp else 21.dp,
                    if (night) colors.primary else Color.White)
            }
            Box(Modifier.size(48.dp).clip(CircleShape).combinedClickable(
                onClick = { browser.panel = Panel.TABS }, onLongClick = { browser.newTab() },
                onLongClickLabel = "新建标签").semantics { contentDescription = "标签页" },
                contentAlignment = Alignment.Center) {
                Box(Modifier.size(21.dp).border(1.8.dp, colors.onSurface, RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center) {
                    Text("${browser.tabs.size}", style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = colors.onSurface))
                }
            }
            Action(R.drawable.ic_menu, "主菜单", size = 23.dp) { browser.panel = Panel.TOOLS }
        }
    }
}

@Composable
private fun FindBar(browser: Browser) {
    val finder = browser.tab.session?.finder
    val web = browser.tab.blink?.view
    val focus = remember { FocusRequester() }
    var query by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    var generation by remember { mutableIntStateOf(0) }
    fun find(previous: Boolean, next: Boolean) {
        val serial = ++generation
        if (query.isBlank()) {
            finder?.clear()
            web?.clearMatches()
            result = ""
            return
        }
        if (web != null) {
            if (next) web.findNext(!previous) else web.findAllAsync(query)
            return
        }
        if (finder == null) return
        finder.setDisplayFlags(GeckoSession.FINDER_DISPLAY_HIGHLIGHT_ALL)
        finder.find(if (next) null else query, if (previous) GeckoSession.FINDER_FIND_BACKWARDS else GeckoSession.FINDER_FIND_FORWARD)
            .accept({ match ->
                if (serial == generation && match != null) result = "${match.current.coerceAtLeast(0)}/${match.total.coerceAtLeast(0)}"
            }, { if (serial == generation) result = "0/0" })
    }
    DisposableEffect(finder, web) {
        web?.setFindListener { index, total, _ -> result = if (total == 0) "0/0" else "${index + 1}/$total" }
        onDispose { generation++; finder?.clear(); web?.setFindListener(null); web?.clearMatches() }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(query) { delay(180); find(false, false) }
    Row(Modifier.fillMaxWidth().background(colors.surface).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(query, { query = it }, Modifier.weight(1f).focusRequester(focus),
            textStyle = TextStyle(fontSize = 16.sp, color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary), singleLine = true,
            decorationBox = { inner -> if (query.isEmpty()) Text("在页面中查找", color = colors.onSurfaceVariant); inner() },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { find(false, true) }))
        Text(result, color = colors.onSurfaceVariant, fontSize = 12.sp)
        Action(R.drawable.ic_chevron_up, "上一处") { find(true, true) }
        Action(R.drawable.ic_chevron_down, "下一处") { find(false, true) }
        Action(R.drawable.ic_x, "关闭查找") { browser.panel = null }
    }
}
