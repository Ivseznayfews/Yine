package org.yine.browser

import android.content.Intent
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import org.yine.browser.engine.Browser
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

    override fun onStart() {
        super.onStart()
        browser.updateForeground(true)
    }

    override fun onStop() {
        browser.updateForeground(false)
        super.onStop()
    }
}
