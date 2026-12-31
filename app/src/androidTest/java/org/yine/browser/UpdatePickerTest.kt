package org.yine.browser

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.yine.browser.data.UpdateRoute
import org.yine.browser.ui.UpdateRoutePicker

class UpdatePickerTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()

    @Test fun sameSelectorHandlesAllFourRoutesAndHasNoRepositoryPrompt() {
        val selected=mutableStateOf(UpdateRoute.AUTO)
        val enabled=mutableStateOf(true)
        val largeText=mutableStateOf(false)
        rule.runOnUiThread {
            rule.activity.setContent {
                val density=Density(LocalDensity.current.density,if (largeText.value) 1.6f else 1f)
                CompositionLocalProvider(LocalDensity provides density) {
                    Box(Modifier.width(300.dp)) {
                        UpdateRoutePicker(selected.value,enabled.value) { selected.value=it }
                    }
                }
            }
        }
        val choices=listOf("自动","AtomGit","GitHub","镜像优先")
        fun rows()=choices.map { rule.onNodeWithText(it).fetchSemanticsNode().boundsInRoot.top }.distinct()
        assertEquals(1,rows().size)
        rule.onNodeWithText("自动").assertIsSelected()
        for (label in listOf("AtomGit","AtomGit","GitHub","镜像优先","自动")) {
            rule.onNodeWithText(label).performClick().assertIsSelected()
            rule.onAllNodes(hasSetTextAction()).assertCountEquals(0)
            choices.filterNot { it==label }.forEach { rule.onNodeWithText(it).assertIsNotSelected() }
        }
        rule.runOnIdle { largeText.value=true }
        assertEquals(2,rows().size)
        choices.forEach { rule.onNodeWithText(it).assertIsDisplayed() }
        rule.runOnIdle { enabled.value=false }
        choices.forEach { rule.onNodeWithText(it).assertIsNotEnabled() }
    }
}
