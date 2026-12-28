package org.yine.browser.security

import android.util.SparseArray
import org.mozilla.geckoview.Autofill
import org.yine.browser.engine.Tab
import java.net.URI

/** An explicit POST, with no cross-origin or insecure submission target. */
internal fun allowsSubmission(page: String, method: String?, action: String?): Boolean {
    if (!method.equals("post", ignoreCase = true)) return false
    if (!page.startsWith("https://", true)) return false
    val origin = secureOrigin(page) ?: return false
    val target = action.orEmpty().trim()
    if (target.isEmpty()) return true
    if ('\\' in target || target.startsWith("///")) return false
    return runCatching { secureOrigin(URI(page).resolve(target).toString()) == origin }.getOrDefault(false)
}

internal fun allowedHint(value: String?): Boolean =
    value.orEmpty().lowercase().split(Regex("\\s+")).none { it == "new-password" || it == "one-time-code" }

/** Native Gecko form API only. Never inject scripts, inspect entered values or submit the form. */
fun fillLogin(tab: Tab, login: Login): Boolean {
    if (!tab.hasPage || tab.search.showing || tab.privateMode || tab.loading || !tab.secure || secureOrigin(tab.url) != login.origin) return false
    val session = tab.session?.autofillSession ?: return false
    return runCatching {
        // Reject ambiguous sign-up, reset or multi-login pages before filtering any fields.
        val root = session.root.children.singleOrNull { form ->
            form.children.any { it.hint == Autofill.Hint.PASSWORD }
        } ?: return false
        if (root.tag != "form" || secureOrigin(root.domain) != login.origin ||
            !allowsSubmission(tab.url, root.getAttribute("method"), root.getAttribute("action"))) return false
        if (root.children.any { it.getAttribute("formaction") != null || it.getAttribute("formmethod") != null }) return false
        fun editable(node: Autofill.Node) =
            node.enabled && node.focusable && node.tag == "input" &&
                node.domain.startsWith("https://") && secureOrigin(node.domain) == login.origin &&
                allowedHint(node.getAttribute("autocomplete")) && node.getAttribute("readonly") == null &&
                node.getAttribute("hidden") == null && !node.getAttribute("aria-hidden").equals("true", true)
        val password = root.children.singleOrNull { it.hint == Autofill.Hint.PASSWORD } ?: return false
        if (!editable(password)) return false
        val username = root.children.singleOrNull {
            it.hint == Autofill.Hint.USERNAME || it.hint == Autofill.Hint.EMAIL_ADDRESS
        }?.takeIf(::editable)
        val fields = SparseArray<CharSequence>()
        if (username != null) fields.put(session.dataFor(username).id, login.username)
        fields.put(session.dataFor(password).id, java.nio.CharBuffer.wrap(login.password))
        session.autofill(fields)
        true
    }.getOrDefault(false)
}
