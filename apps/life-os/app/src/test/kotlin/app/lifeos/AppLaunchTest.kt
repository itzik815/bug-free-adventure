package app.lifeos

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Runs the real app on the JVM: onboarding (with the Android 13+ notification
 * permission request), then every screen. Guards the 1.0.0 crash after "מתחילים".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class AppLaunchTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun onboardingThenAllTabs() {
        rule.waitForIdle()
        org.robolectric.Shadows.shadowOf(rule.activity.application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        rule.onNodeWithText("מתחילים").performScrollTo().performClick()
        repeat(50) {
            if (rule.onAllNodesWithText("בית").fetchSemanticsNodes().isNotEmpty()) return@repeat
            Thread.sleep(200); rule.waitForIdle()
        }
        val s = runBlocking { rule.activity.lifeApp.container.settings.settings.first() }
        assertTrue(s.onboarded)
        rule.waitForIdle()
        for (tab in listOf("לוח שנה", "משימות", "כספים", "עוד", "בית")) {
            rule.onAllNodesWithText(tab)[0].performClick()
            rule.waitForIdle()
        }
        val more = listOf("העוזר", "העסק", "יעדים", "קניות וסידורים", "מסמכים", "תזכורות", "סיכומים",
            "זמני היום", "תאריכים עבריים", "שפה ולוח שנה", "הגדרות")
        for (title in more) {
            rule.onAllNodesWithText("עוד")[0].performClick()
            rule.waitForIdle()
            rule.onAllNodesWithText(title)[0].performScrollTo().performClick()
            rule.waitForIdle()
            rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
            rule.waitForIdle()
        }
    }
}
