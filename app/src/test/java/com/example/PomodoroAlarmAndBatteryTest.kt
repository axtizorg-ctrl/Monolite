package com.example

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.example.blocker.PomodoroAlarmActivity
import com.example.blocker.PomodoroLockScreenAlarmContent
import com.example.data.AlarmSoundMode
import com.example.data.PomodoroAlarmPayload
import com.example.data.PomodoroAlertNotifier
import com.example.data.PomodoroPresetEntity
import com.example.data.WhiteNoisePlayer
import com.example.ui.FocusBlockerUiState
import com.example.ui.MonoliteUiState
import com.example.ui.MonoliteViewModel
import com.example.ui.screens.FocusScreen
import com.example.ui.theme.MonoliteTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PomodoroAlarmAndBatteryTest {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun tearDown() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        PomodoroAlertNotifier.acceptAndStopAlarm(context)
        WhiteNoisePlayer.getInstance(context).stopBlocking()
    }

    @Test
    fun notifyTimerCompleted_stopsWhiteNoiseFirstThenRingsAlarmAndAcceptSilencesBoth() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        val noise = WhiteNoisePlayer.getInstance(app)
        noise.startFromFocusTimer()
        assertTrue(noise.state.value.isPlaying)

        PomodoroAlertNotifier.notifyTimerCompleted(
            context = app,
            isBreakFinished = false,
            completedTitle = "Deep Work",
            focusedMinutes = 25,
            grantedSeconds = 1500L,
            restMinutes = 5,
            skippedBlockedAppsDuringRest = true
        )

        // Noise must already be stopped before/when alarm rings, and alarm must be active.
        assertFalse(noise.state.value.isPlaying)
        assertTrue(PomodoroAlertNotifier.isAlarmRinging.value)
        val payload = PomodoroAlertNotifier.activeAlarmPayload.value
        assertNotNull(payload)
        assertTrue(payload!!.noiseWasStopped)
        assertEquals("Deep Work", payload.completedTitle)

        // Posted notification carries fullScreenIntent for lock-screen wake and Accept action.
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val posted = Shadows.shadowOf(nm).allNotifications.firstOrNull()
        assertNotNull(posted)
        assertEquals(Notification.CATEGORY_ALARM, posted!!.category)
        assertEquals(NotificationCompat.VISIBILITY_PUBLIC, posted.visibility)
        assertNotNull(posted.fullScreenIntent)

        // Accepting stops alarm AND keeps white/brown noise stopped.
        PomodoroAlertNotifier.acceptAndStopAlarm(app)
        assertFalse(PomodoroAlertNotifier.isAlarmRinging.value)
        assertNull(PomodoroAlertNotifier.activeAlarmPayload.value)
        assertFalse(noise.state.value.isPlaying)
        assertTrue(Shadows.shadowOf(nm).allNotifications.isEmpty())
    }

    @Test
    fun alarmSoundPreferences_persistSelectedModeAndCustomUri() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        PomodoroAlertNotifier.setSoundMode(context, AlarmSoundMode.PHONE_RINGTONE)
        assertEquals(AlarmSoundMode.PHONE_RINGTONE, PomodoroAlertNotifier.getSoundPreference(context).mode)

        PomodoroAlertNotifier.setSoundMode(context, AlarmSoundMode.BUILTIN_CHIME)
        val chimePref = PomodoroAlertNotifier.getSoundPreference(context)
        assertEquals(AlarmSoundMode.BUILTIN_CHIME, chimePref.mode)
        assertNull(PomodoroAlertNotifier.resolveAlarmUri(context, chimePref))

        PomodoroAlertNotifier.setCustomAlarmSound(
            context = context,
            uriString = "content://media/external/audio/media/99",
            displayTitle = "Morning Bell.mp3"
        )
        val customPref = PomodoroAlertNotifier.getSoundPreference(context)
        assertEquals(AlarmSoundMode.CUSTOM_URI, customPref.mode)
        assertEquals("content://media/external/audio/media/99", customPref.customUri)
        assertEquals("Morning Bell.mp3", customPref.customTitle)
    }

    @Test
    @Config(qualifiers = "w320dp-h720dp-xhdpi", fontScale = 1.3f)
    fun lockScreenAlarmUi_rendersOnNarrowScreenAndAcceptWorks() {
        var accepted = false
        var openedFocus = false

        composeRule.setContent {
            MonoliteTheme {
                PomodoroLockScreenAlarmContent(
                    payload = PomodoroAlarmPayload(
                        isBreakFinished = false,
                        title = "Focus Over (25m)",
                        body = "Study Physics complete.",
                        completedTitle = "Study Physics",
                        focusedMinutes = 25,
                        grantedSeconds = 1500L,
                        restMinutes = 5,
                        skippedBlockedAppsDuringRest = true,
                        noiseWasStopped = true,
                        triggeredAtWallMs = 1_766_000_000_000L
                    ),
                    onAccept = { accepted = true },
                    onAcceptAndOpenFocus = { openedFocus = true }
                )
            }
        }

        composeRule.onNodeWithTag("alarm_clock_time").assertIsDisplayed()
        composeRule.onNodeWithTag("alarm_completed_title").assertIsDisplayed()
        composeRule.onNodeWithText("Brown / white noise stopped").assertIsDisplayed()
        composeRule.onNodeWithTag("alarm_accept_button")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()

        assertTrue(accepted)
        assertFalse(openedFocus)
    }

    @Test
    fun focusScreen_alarmCardAllowsChoosingModesAndPreview() {
        var chosenMode: AlarmSoundMode? = null
        var previewClicked = false

        val uiState = MonoliteUiState(
            isLoading = false,
            focusBlocker = FocusBlockerUiState(
                presets = listOf(
                    PomodoroPresetEntity(
                        id = 1L,
                        name = "Classic",
                        focusMinutes = 25,
                        restMinutes = 5,
                        isDefault = true
                    )
                )
            )
        )

        composeRule.setContent {
            MonoliteTheme {
                FocusScreen(
                    uiState = uiState,
                    onSelectPreset = {},
                    onCreateCustomPreset = { _, _, _ -> },
                    onDeleteCustomPreset = {},
                    onSelectLinkedTask = { _, _ -> },
                    onToggleRunning = {},
                    onResetPomodoro = {},
                    onCompleteTaskViaPomodoro = {},
                    onSelectAlarmSoundMode = { chosenMode = it },
                    onTogglePreviewAlarmSound = { previewClicked = true },
                    onToggleBlockedApp = { _, _ -> },
                    onSetExchangeMode = {},
                    onSpendStackedMinutes = {},
                    onSpendStackedSeconds = {},
                    onLockBlockedAppsNow = {}
                )
            }
        }

        composeRule.onAllNodes(hasScrollToNodeAction()).onFirst()
            .performScrollToNode(hasTestTag("pomodoro_alarm_card"))
        composeRule.onNodeWithTag("pomodoro_alarm_card").assertIsDisplayed()
        composeRule.onNodeWithTag("alarm_mode_phone_ringtone")
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeRule.onNodeWithTag("alarm_preview_button")
            .assertHeightIsAtLeast(48.dp)
            .performClick()

        assertEquals(AlarmSoundMode.PHONE_RINGTONE, chosenMode)
        assertTrue(previewClicked)
    }

    @Test
    fun viewModel_setUiActivePausesBackgroundTickerWithoutResettingRunningPomodoro() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val store = com.example.data.PomodoroTimerStore.getInstance(app)
        store.resetToIdle()
        val vm = MonoliteViewModel(app)

        vm.togglePomodoroRunning()
        assertTrue(store.readSnapshot().uiState.isRunning)

        vm.setUiActive(false)
        assertTrue(store.readSnapshot().uiState.isRunning)

        vm.setUiActive(true)
        vm.refreshBlockerStatus()
        assertTrue(store.readSnapshot().uiState.isRunning)

        vm.resetPomodoro()
        assertFalse(store.readSnapshot().uiState.isRunning)
    }
}
