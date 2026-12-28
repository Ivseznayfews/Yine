package org.yine.browser.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay
import org.yine.browser.R
import org.yine.browser.engine.Browser
import org.yine.browser.security.*
import java.nio.CharBuffer

@Composable
fun VaultScreen(browser: Browser) {
    val activity = LocalActivity.current as? FragmentActivity ?: return
    val vault = remember(activity) { Vault(activity) }
    var editor by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Login?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val entries = vault.entries
    fun closeEditor() {
        editing = null
        editor = false
        deleting = false
    }
    fun lock() {
        closeEditor()
        vault.lock()
    }
    fun back() {
        if (editor && !vault.busy) closeEditor()
        else { lock(); browser.panel = null }
    }
    BackHandler { back() }
    DisposableEffect(activity) {
        val watcher = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP || (event == Lifecycle.Event.ON_PAUSE && !vault.busy)) lock()
        }
        activity.lifecycle.addObserver(watcher)
        onDispose { activity.lifecycle.removeObserver(watcher); vault.lock() }
    }
    LaunchedEffect(entries != null) {
        if (entries != null) {
            delay(60_000)
            lock()
        }
    }
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
            .padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().height(60.dp), verticalAlignment = Alignment.CenterVertically) {
                Action(R.drawable.ic_arrow_left, "退出密码保管器") { back() }
                Text(if (editor) (if (editing == null) "添加密码" else "编辑密码") else "密码保管器",
                    fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (entries != null) Action(R.drawable.ic_lock_keyhole, "立即锁定") { lock() }
            }
            Column(Modifier.widthIn(max = 580.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
                if (vault.error.isNotEmpty()) Text(vault.error, color = colors.error, fontSize = 14.sp)
                when {
                    entries == null -> {
                        EmptyState(R.drawable.ic_shield_check, "仅在这台设备上保存", "网址、账号和密码一起加密，使用系统身份验证解锁。")
                        Group {
                            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                                Text("没有云端副本", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                Text("卸载、清除应用数据或系统密钥失效后将无法恢复。请保留独立的安全备份。", fontSize = 14.sp,
                                    color = colors.onSurfaceVariant, lineHeight = 22.sp)
                                Text("切到后台即锁定，每次解锁最多 60 秒。伊涅不会把密码复制到剪贴板。", color = colors.onSurfaceVariant,
                                    fontSize = 14.sp, lineHeight = 22.sp)
                            }
                        }
                        Button(vault::unlock, Modifier.fillMaxWidth().height(52.dp), enabled = !vault.busy) {
                            Text(if (vault.busy) "正在验证" else if (vault.exists) "验证并解锁" else "创建本地密码库")
                        }
                    }
                    editor -> Editor(browser, vault, editing, entries, { closeEditor() }, { deleting = true })
                    else -> {
                        val tab = browser.tab
                        val origin = if (tab.hasPage && tab.secure && !tab.privateMode && tab.session != null)
                            secureOrigin(tab.url) else null
                        Button({ editor = true }, Modifier.fillMaxWidth().height(48.dp)) { Text("添加密码") }
                        Text("已解锁  ·  ${entries.size} 个账号  ·  60 秒后锁定", color = colors.onSurfaceVariant, fontSize = 13.sp)
                        if (entries.isEmpty()) EmptyState(R.drawable.ic_key_round, "还没有密码", "手动添加账号，或生成一个随机密码。")
                        entries.sortedByDescending { it.origin == origin }.forEach { item ->
                            Group {
                                Setting(R.drawable.ic_key_round, item.origin, item.username,
                                    trailing = { Glyph(R.drawable.ic_pencil, size = 17.dp) }) {
                                    editing = item
                                    editor = true
                                }
                                if (origin == item.origin) TextButton({
                                    if (fillLogin(browser.tab, item)) {
                                        lock()
                                        browser.panel = null
                                        browser.notifyUser("已请求填入登录表单，请核对后再提交")
                                    } else browser.notifyUser("未找到唯一匹配且向本站安全提交的登录表单，未填入")
                                }, Modifier.padding(start = 42.dp)) { Text("填入此网站") }
                            }
                        }
                        Text("仅在普通 Gecko 标签中，向同一 HTTPS 网站的单个 POST 登录表单手动填入。不会自动登录。", fontSize = 13.sp,
                            lineHeight = 20.sp, color = colors.onSurfaceVariant)
                    }
                }
                if (deleting && editing != null && entries != null) {
                    Text("删除后无法恢复。", color = colors.error)
                    Row {
                        TextButton({ deleting = false }) { Text("取消") }
                        TextButton({ vault.save(entries - editing!!) { closeEditor() } }, enabled = !vault.busy) {
                            Text("验证并永久删除", color = colors.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Editor(browser: Browser, vault: Vault, original: Login?, entries: List<Login>, done: () -> Unit, delete: () -> Unit) {
    val page = browser.tab
    val initial = if (page.hasPage && page.secure && !page.privateMode) secureOrigin(page.url) else null
    var site by remember { mutableStateOf(original?.origin ?: initial.orEmpty()) }
    var account by remember { mutableStateOf(original?.username.orEmpty()) }
    val password = remember { TextFieldState() }
    var visible by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var proposed by remember { mutableStateOf<Login?>(null) }
    DisposableEffect(Unit) {
        original?.let { password.edit { replace(0, length, CharBuffer.wrap(it.password)) } }
        onDispose {
            password.edit { replace(0, length, "") }
            if (proposed !in vault.entries.orEmpty()) proposed?.clear()
        }
    }
    LaunchedEffect(visible) { if (visible) { delay(8_000); visible = false } }
    val shape = RoundedCornerShape(18.dp)
    OutlinedTextField(site, { site = it.take(500) }, Modifier.fillMaxWidth(), enabled = !vault.busy,
        label = { Text("HTTPS 网站") }, shape = shape, singleLine = true)
    OutlinedTextField(account, { account = it.take(256) }, Modifier.fillMaxWidth(), enabled = !vault.busy,
        label = { Text("账号") }, shape = shape, singleLine = true)
    Row(Modifier.fillMaxWidth().border(1.dp, colors.outline, shape).padding(start = 16.dp).height(58.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            if (password.text.isEmpty()) Text("密码", color = colors.onSurfaceVariant)
            BasicSecureTextField(password, Modifier.fillMaxWidth().semantics { contentDescription = "密码输入框" },
                enabled = !vault.busy, inputTransformation = InputTransformation.maxLength(1024),
                textStyle = TextStyle(fontSize = 16.sp, color = colors.onSurface), cursorBrush = SolidColor(colors.primary),
                textObfuscationMode = if (visible) TextObfuscationMode.Visible else TextObfuscationMode.Hidden)
        }
        Action(if (visible) R.drawable.ic_eye_off else R.drawable.ic_eye, if (visible) "隐藏密码" else "显示 8 秒") { visible = !visible }
    }
    FilledTonalButton({
        val generated = generatePassword()
        try { password.edit { replace(0, length, CharBuffer.wrap(generated)) } } finally { generated.fill('\u0000') }
        visible = false
    }, enabled = !vault.busy) { Text("生成 24 位随机密码") }
    if (error.isNotEmpty()) Text(error, color = colors.error)
    Button({
        val origin = secureOrigin(site.trim())
        val username = account.trim()
        when {
            origin == null -> error = "请输入有效的 HTTPS 网站"
            username.isEmpty() || password.text.isEmpty() -> error = "请填写账号和密码"
            entries.any { it !== original && it.origin == origin && it.username == username } -> error = "此账号已存在，请编辑原记录"
            original == null && entries.size >= VaultFormat.MAX_ITEMS -> error = "密码库已满"
            else -> {
                visible = false
                proposed?.clear()
                val item = Login(origin, username, CharArray(password.text.length) { password.text[it] })
                proposed = item
                vault.save(entries.filterNot { it === original } + item, done)
            }
        }
    }, Modifier.fillMaxWidth().height(48.dp), enabled = !vault.busy) { Text("验证并保存") }
    if (original != null) TextButton(delete, enabled = !vault.busy) { Text("删除此账号", color = colors.error) }
}
