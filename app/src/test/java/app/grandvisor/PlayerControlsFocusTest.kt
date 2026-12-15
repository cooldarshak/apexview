package app.grandvisor

import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w960dp-h540dp-land-television", sdk = [34])
@OptIn(ExperimentalTestApi::class)
class PlayerControlsFocusTest {
    @get:Rule val rule = createComposeRule()

    @Test fun compactControlsNavigateAndActivateWithTheRemote() {
        val play = FocusRequester()
        val actions = mutableListOf<String>()
        rule.setContent {
            AppTheme(AppAppearance.LIGHT) {
                Row {
                    PlaybackControl("Pause", Modifier.focusRequester(play), icon = Icons.Rounded.Pause) { actions += "pause" }
                    PlaybackControl("Video quality 1080p", value = "1080p") { actions += "quality" }
                    PlaybackControl("Closed captions off", icon = Icons.Rounded.ClosedCaption) { actions += "captions" }
                    PlaybackControl("Audio", icon = Icons.Rounded.VolumeUp) { actions += "audio" }
                }
            }
        }
        rule.runOnIdle { play.requestFocus() }
        for (label in listOf("Video quality 1080p", "Closed captions off", "Audio")) {
            rule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
            rule.onNodeWithContentDescription(label).assertIsFocused()
            rule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        }
        rule.runOnIdle { assertEquals(listOf("quality", "captions", "audio"), actions) }
    }

    @Test fun appearanceIsPersistedWithoutRecreatingTheActivity() {
        val context = RuntimeEnvironment.getApplication()
        val settings = Settings(context)
        val before = settings.appearance
        try {
            settings.updateAppearance(AppAppearance.LIGHT)
            assertEquals(AppAppearance.LIGHT, Settings(context).appearance)
            settings.updateAppearance(AppAppearance.DARK)
            assertEquals(AppAppearance.DARK, Settings(context).appearance)
        } finally {
            settings.updateAppearance(before)
        }
    }
}
