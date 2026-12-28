package org.yine.browser.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.mozilla.geckoview.GeckoSession.PromptDelegate.*
import org.yine.browser.data.Address
import org.yine.browser.engine.Browser
import org.yine.browser.engine.WebPrompt

private fun choices(data: Array<ChoicePrompt.Choice>): List<ChoicePrompt.Choice> = data.flatMap {
    val nested = it.items
    when {
        it.disabled || it.separator -> emptyList()
        nested != null -> choices(nested)
        else -> listOf(it)
    }
}

@Composable
fun PromptDialog(browser: Browser, actions: Actions, request: WebPrompt) {
    val prompt = request.prompt
    var value by remember { mutableStateOf((prompt as? TextPrompt)?.defaultValue.orEmpty()) }
    val options = remember { if (prompt is ChoicePrompt) choices(prompt.choices) else emptyList() }
    val selected = remember { mutableStateListOf<String>().apply { addAll(options.filter { it.selected }.map { it.id }) } }
    val multiple = prompt is ChoicePrompt && prompt.type == ChoicePrompt.Type.MULTIPLE
    val heading = Address.originLabel(browser.tab.url)
    AlertDialog(onDismissRequest = browser.prompts::dismiss,
        title = { Text(heading, fontSize = 17.sp) },
        text = {
            Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val message = when (prompt) {
                    is AlertPrompt -> prompt.message
                    is ButtonPrompt -> prompt.message
                    is TextPrompt -> prompt.message
                    is ChoicePrompt -> prompt.message
                    is FilePrompt -> "此网站请求上传文件，请仅选择你愿意提供给该网站的文件。"
                    else -> null
                }
                if (!message.isNullOrEmpty()) Text(message.take(2000))
                if (prompt is TextPrompt) OutlinedTextField(value, { value = it }, singleLine = true)
                options.forEach { option ->
                    Row(Modifier.fillMaxWidth().clickable {
                        if (multiple) {
                            if (option.id in selected) selected.remove(option.id) else selected.add(option.id)
                        } else browser.prompts.respond(request) { (prompt as ChoicePrompt).confirm(option.id) }
                    }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (multiple) Checkbox(option.id in selected, null) else RadioButton(option.id in selected, null)
                        Text(option.label)
                    }
                }
            }
        },
        confirmButton = {
            if (prompt !is ChoicePrompt || multiple) TextButton({
                if (prompt is FilePrompt) actions.upload(request)
                else browser.prompts.respond(request) {
                    when (prompt) {
                        is ButtonPrompt -> prompt.confirm(ButtonPrompt.Type.POSITIVE)
                        is TextPrompt -> prompt.confirm(value)
                        is ChoicePrompt -> prompt.confirm(selected.toTypedArray())
                        else -> prompt.dismiss()
                    }
                }
            }) { Text(if (prompt is FilePrompt) "选择文件" else "确定") }
        },
        dismissButton = {
            if (prompt !is AlertPrompt) TextButton({
                browser.prompts.respond(request) {
                    if (prompt is ButtonPrompt) prompt.confirm(ButtonPrompt.Type.NEGATIVE) else prompt.dismiss()
                }
            }) { Text("取消") }
        })
}
