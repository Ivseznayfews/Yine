package org.yine.browser

import android.content.Intent
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import org.yine.browser.engine.Browser
import org.yine.browser.engine.Panel
import android.view.KeyEvent
import org.yine.browser.ui.BrowserScreen

class MainActivity : FragmentActivity() {
    private val browser: Browser by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) browser.receive(intent)
        browser.restoreSelected()
        setContent { BrowserScreen(browser) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        browser.receive(intent)
    }

    private var volumeTurn: Int? = null
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) &&
            browser.panel == Panel.NOVEL && browser.novel.turnPage != null && browser.novel.shelf.volume &&
            !browser.novel.busy && !browser.novel.showContents && browser.foreground) {
            volumeTurn = keyCode
            if (event.repeatCount == 0) browser.novel.turnPage?.invoke(if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) -1 else 1)
            return true
        }
        return super.onKeyDown(keyCode,event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (volumeTurn == keyCode) { volumeTurn=null; return true }
        return super.onKeyUp(keyCode,event)
    }

    override fun onKeyShortcut(keyCode: Int, event: KeyEvent): Boolean {
        if (!event.isCtrlPressed || event.isAltPressed || browser.panel != null ||
            browser.prompts.current != null || browser.webPermissions.request != null ||
            browser.uploads.pending != null || browser.tab.fullScreen) return super.onKeyShortcut(keyCode,event)
        when (keyCode) {
            KeyEvent.KEYCODE_L -> browser.search()
            KeyEvent.KEYCODE_T -> if (event.isShiftPressed) browser.recent.firstOrNull()?.let(browser::reopen)
                else browser.newTab()
            KeyEvent.KEYCODE_N -> browser.newTab(event.isShiftPressed)
            KeyEvent.KEYCODE_TAB -> browser.cycle(if (event.isShiftPressed) -1 else 1)
            KeyEvent.KEYCODE_W -> if (!browser.tab.pinned) browser.close(browser.tab)
            KeyEvent.KEYCODE_H -> browser.panel=Panel.HISTORY
            KeyEvent.KEYCODE_J -> browser.panel=Panel.DOWNLOADS
            KeyEvent.KEYCODE_F -> if (browser.tab.hasPage) browser.panel=Panel.FIND
            KeyEvent.KEYCODE_D -> if (browser.tab.hasPage) browser.bookmark()
            KeyEvent.KEYCODE_R -> if (browser.tab.hasPage) browser.reload()
            else -> return super.onKeyShortcut(keyCode,event)
        }
        return true
    }

    override fun onStart() {
        super.onStart()
        browser.updateForeground(true)
    }

    override fun onStop() {
        browser.updateForeground(false)
        super.onStop()
    }
}
