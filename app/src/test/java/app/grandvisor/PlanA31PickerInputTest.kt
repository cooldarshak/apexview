package app.grandvisor

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlanA31PickerInputTest {
    @get:Rule val rule = createComposeRule()

    @Test fun pointerReceiptBelongsToTheButtonThatAcceptedTheGesture() {
        val input = PlanA31PickerInput()
        var receipt: PlanA31PickerInput.Touch? = null
        rule.setContent {
            AppTheme {
                PrimaryButton("Add feed", modifier = input.observe(Modifier)) {
                    receipt = input.take(System.nanoTime())
                }
            }
        }
        val button = rule.onNodeWithText("Add feed")
        button.performTouchInput {
            down(center)
            advanceEventTime(90L)
            up()
        }
        rule.runOnIdle {
            assertNotNull(receipt)
            assertEquals(90L, checkNotNull(receipt).let { it.upUptimeMs-it.downUptimeMs })
        }
        button.performSemanticsAction(SemanticsActions.OnClick) { it() }
        rule.runOnIdle { assertNull(receipt) }
    }
}
