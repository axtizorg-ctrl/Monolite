package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ui.rankForPercent
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Monolite", appName)
    }

    @Test
    fun `rank thresholds match daily xp percentage`() {
        assertEquals("DORMANT", rankForPercent(0, hasTasks = true).first)
        assertEquals("SPARK", rankForPercent(25, hasTasks = true).first)
        assertEquals("MOMENTUM", rankForPercent(55, hasTasks = true).first)
        assertEquals("APEX", rankForPercent(75, hasTasks = true).first)
        assertEquals("MONOLITH", rankForPercent(95, hasTasks = true).first)
    }
}
