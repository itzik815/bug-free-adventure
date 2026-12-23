package app.lifeos

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick

import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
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

    /** Settings survive between tests in one JVM, so onboarding shows only the first time. */
    private fun onboard() {
        rule.waitForIdle()
        org.robolectric.Shadows.shadowOf(rule.activity.application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val nodes = rule.onAllNodesWithText("מתחילים").fetchSemanticsNodes()
        if (nodes.isNotEmpty()) rule.onNodeWithText("מתחילים").performScrollTo().performClick()
    }

    @Test fun onboardingThenAllTabs() {
        onboard()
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
        // Finance → statement import screen
        rule.onAllNodesWithText("כספים")[0].performClick(); rule.waitForIdle()
        rule.onNodeWithText("ייבוא דף חשבון").performClick(); rule.waitForIdle()
        assertEquals(1, rule.onAllNodesWithText("מה היה החודש?").fetchSemanticsNodes().size)
        rule.onNodeWithText("בחירת קבצים").assertExists()
        rule.activity.onBackPressedDispatcher.onBackPressed(); rule.waitForIdle()
        rule.onAllNodesWithText("בית")[0].performClick(); rule.waitForIdle()
        val more = listOf("העוזר", "העסק", "יעדים", "קניות וסידורים", "מסמכים", "תזכורות", "סיכומים",
            "זמני היום", "תאריכים עבריים", "שפה ולוח שנה", "חיבורים", "הגדרות")
        for (title in more) {
            rule.onAllNodesWithText("עוד")[0].performClick()
            rule.waitForIdle()
            rule.onAllNodesWithText(title)[0].performScrollTo().performClick()
            rule.waitForIdle()
            rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
            rule.waitForIdle()
        }
    }

    @Test fun floatingAssistantTextAndVoice() {
        onboard()
        repeat(50) {
            if (rule.onAllNodesWithContentDescription("העוזר. לחיצה ארוכה להקלטה").fetchSemanticsNodes().isNotEmpty()) return@repeat
            Thread.sleep(200); rule.waitForIdle()
        }
        // Voice: a recognizer that answers in Hebrew.
        val ri = android.content.pm.ResolveInfo().apply {
            activityInfo = android.content.pm.ActivityInfo().apply { packageName = "com.google.android.googlequicksearchbox"; name = "Recognizer" }
        }
        org.robolectric.Shadows.shadowOf(rule.activity.packageManager)
            .addResolveInfoForIntent(android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH), ri)
        // The bubble must be fully on screen (RTL once pushed it off the right edge).
        val b = rule.onNodeWithContentDescription("העוזר. לחיצה ארוכה להקלטה").fetchSemanticsNode().boundsInRoot
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue("bubble off screen: $b", b.left >= 0f && b.right <= root.right && b.bottom <= root.bottom)
        val shadow = org.robolectric.Shadows.shadowOf(rule.activity)
        rule.onNodeWithContentDescription("העוזר. לחיצה ארוכה להקלטה").performTouchInput { longClick() }
        rule.waitForIdle()
        val started = shadow.nextStartedActivityForResult
            ?: throw AssertionError("recognizer not started; screen:\n" + rule.onRoot().printToString())
        assertEquals(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH, started.intent.action)
        assertEquals("he-IL", started.intent.getStringExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE))
        val data = android.content.Intent().putStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS, arrayListOf("תרשום לי משימה לקנות חלב מחר"))
        shadow.receiveResult(started.intent, android.app.Activity.RESULT_OK, data)
        repeat(50) {
            if (rule.onAllNodesWithText("אישור וביצוע").fetchSemanticsNodes().isNotEmpty()) return@repeat
            Thread.sleep(200); rule.waitForIdle()
        }
        rule.onNodeWithText("תרשום לי משימה לקנות חלב מחר").assertExists()
        rule.onNodeWithText("אישור וביצוע").performClick()
        repeat(50) {
            val tasks = runBlocking { rule.activity.lifeApp.container.db.tasks().all().first() }
            if (tasks.isNotEmpty()) { assertEquals("לקנות חלב", tasks.single().title); return }
            Thread.sleep(200); rule.waitForIdle()
        }
        throw AssertionError("task was not created")
    }
}
