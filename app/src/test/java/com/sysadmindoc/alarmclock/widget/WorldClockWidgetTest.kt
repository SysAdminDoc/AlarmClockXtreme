package com.sysadmindoc.alarmclock.widget

import android.app.Application
import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextClock
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.compose
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.ui.navigation.resolveDeepLinkRoute
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser
import java.time.Duration
import java.time.ZonedDateTime
import java.util.TimeZone

/** The phone is in New York, just after eight in the evening on New Year's Eve. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS")
class WorldClockWidgetTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val phoneZone = TimeZone.getDefault()

    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        SystemClock.setCurrentTimeMillis(
            ZonedDateTime.parse("2026-12-31T20:05:10-05:00").toInstant().toEpochMilli()
        )
    }

    @After
    fun tearDown() = TimeZone.setDefault(phoneZone)

    @Test
    fun `a city that is already in tomorrow shows its own date`() {
        val widget = show("America/New_York", "Asia/Tokyo", "Europe/London")

        assertEquals(listOf("New York", "Tokyo", "London"), widget.texts(R.id.widget_city_name))
        assertEquals(listOf("Thu, Dec 31", "Fri, Jan 1", "Fri, Jan 1"), widget.texts(R.id.widget_city_date))
        assertEquals(listOf("8:05 PM", "10:05 AM", "1:05 AM"), widget.texts(R.id.widget_city_time))
    }

    @Test
    fun `the app's 24-hour setting is followed`() {
        val widget = show("America/New_York", "Asia/Tokyo", "Europe/London", is24Hour = true)

        assertEquals(listOf("20:05", "10:05", "01:05"), widget.texts(R.id.widget_city_time))
    }

    @Test
    fun `it shows four cities, or as many as fit`() {
        val saved = arrayOf("Asia/Tokyo", "Asia/Seoul", "Europe/Paris", "Europe/Rome", "Africa/Cairo")

        assertEquals(listOf("Tokyo", "Seoul", "Paris", "Rome"), show(*saved).texts(R.id.widget_city_name))
        assertEquals(listOf("Tokyo", "Seoul"), show(*saved, height = 110.dp).texts(R.id.widget_city_name))
    }

    @Test
    fun `the clocks move on without an update`() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val widget = show("Asia/Tokyo")
        activity.setContentView(widget)
        // Robolectric keeps the window hidden, and a hidden clock stands still.
        widget.all().filterIsInstance<TextClock>().forEach { it.onVisibilityAggregated(true) }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofHours(14))

        assertEquals(listOf("12:05 AM"), widget.texts(R.id.widget_city_time))
        assertEquals(listOf("Sat, Jan 2"), widget.texts(R.id.widget_city_date))
        assertEquals(0, updatePeriodMillis())
    }

    @Test
    fun `a tap opens the world clock`() {
        val widget = show("Asia/Tokyo")
        assertNotNull(widget.all().firstOrNull { it.hasOnClickListeners() }?.performClick())
        shadowOf(Looper.getMainLooper()).idle()

        val link = shadowOf(context).nextStartedActivity.data
        assertEquals("world_clock", resolveDeepLinkRoute(link!!.pathSegments))
    }

    @Test
    fun `with every city removed it says so`() {
        val widget = show("")

        assertEquals(emptyList<String>(), widget.texts(R.id.widget_city_name))
        assertEquals(
            listOf(context.getString(R.string.world_no_world_clocks_yet)),
            widget.all().filterIsInstance<TextView>().map { it.text.toString() }
        )
    }

    private fun show(vararg zoneIds: String, is24Hour: Boolean = false, height: Dp = 180.dp): View {
        context.getSharedPreferences("world_clock_prefs", Context.MODE_PRIVATE).edit()
            .putString("zones", zoneIds.joinToString("|")).commit()
        val views = runBlocking {
            WorldClockWidget { flowOf(is24Hour) }.compose(context, size = DpSize(250.dp, height))
        }
        return views.apply(context, FrameLayout(context))
    }

    private fun View.all(): List<View> =
        listOf(this) + ((this as? ViewGroup)?.let { group -> (0 until group.childCount).flatMap { group.getChildAt(it).all() } }.orEmpty())

    private fun View.texts(id: Int) = all().filter { it.id == id }.map { (it as TextView).text.toString() }

    private fun updatePeriodMillis(): Int {
        val parser = context.resources.getXml(R.xml.world_clock_widget_info)
        while (parser.next() != XmlPullParser.START_TAG) Unit
        return parser.getAttributeIntValue("http://schemas.android.com/apk/res/android", "updatePeriodMillis", -1)
    }
}
