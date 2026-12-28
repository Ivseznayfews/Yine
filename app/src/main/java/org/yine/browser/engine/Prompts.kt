package org.yine.browser.engine

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PromptDelegate as Delegate

class WebPrompt(val owner: GeckoSession, val prompt: Delegate.BasePrompt) {
    val result = GeckoResult<Delegate.PromptResponse>()
}

/** There is at most one visible prompt and only the foreground tab may initiate it. */
class Prompts(private val visible: (GeckoSession) -> Boolean) : Delegate {
    var current by mutableStateOf<WebPrompt?>(null)
        private set

    private fun ask(session: GeckoSession, prompt: Delegate.BasePrompt): GeckoResult<Delegate.PromptResponse> {
        if (!visible(session) || current != null) return GeckoResult.fromValue(prompt.dismiss())
        val request = WebPrompt(session, prompt)
        current = request
        prompt.delegate = object : Delegate.PromptInstanceDelegate {
            override fun onPromptDismiss(prompt: Delegate.BasePrompt) {
                if (current === request) current = null
            }
            override fun onPromptUpdate(prompt: Delegate.BasePrompt) {
                if (current === request) dismiss()
            }
        }
        return request.result
    }

    fun respond(request: WebPrompt, answer: () -> Delegate.PromptResponse) {
        if (request !== current) return
        current = null
        if (!request.prompt.isComplete) {
            request.result.complete(runCatching(answer).getOrElse { request.prompt.dismiss() })
        }
    }

    fun dismiss() {
        val request = current ?: return
        respond(request) { request.prompt.dismiss() }
    }

    override fun onAlertPrompt(session: GeckoSession, prompt: Delegate.AlertPrompt) = ask(session, prompt)
    override fun onButtonPrompt(session: GeckoSession, prompt: Delegate.ButtonPrompt) = ask(session, prompt)
    override fun onTextPrompt(session: GeckoSession, prompt: Delegate.TextPrompt) = ask(session, prompt)
    override fun onChoicePrompt(session: GeckoSession, prompt: Delegate.ChoicePrompt) = ask(session, prompt)
    override fun onFilePrompt(session: GeckoSession, prompt: Delegate.FilePrompt) =
        if (prompt.type == Delegate.FilePrompt.Type.FOLDER) GeckoResult.fromValue(prompt.dismiss()) else ask(session, prompt)
}
