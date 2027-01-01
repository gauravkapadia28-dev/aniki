package app.aniki

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PermissionInfo
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.App
import app.aniki.ui.Defined
import app.aniki.ui.Listed
import app.aniki.ui.Rights
import app.aniki.ui.RightsBook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** Q8, S14: every right, one by one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RightsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val listed = Rights.listed(
        """
        android.permission.READ_A${'\t'}used${'\t'}app.aniki,app.aniki.reader${'\t'}What you do
        android.permission.READ_B${'\t'}used${'\t'}app.aniki${'\t'}What you do
        android.permission.WRITE_A${'\t'}not${'\t'}-${'\t'}It changes something
        android.permission.WRITE_B${'\t'}not${'\t'}-${'\t'}It changes something
        """.trimIndent(),
    )
    private val known = listOf(Defined("android.permission.READ_A", "android", true), Defined("android.permission.WRITE_A", "android", true), Defined("android.permission.SYSTEM_ONLY", "android", false))
    private val others = listOf(
        Defined("org.example.tune.PLAY", "org.example.tune", true, "start a tune", "Lets an app start a tune."), Defined("org.example.tune.STOP", "org.example.tune", true),
        Defined("org.example.tune.OWN", "org.example.tune", false), Defined("app.aniki.HAND", "app.aniki", false),
    )

    private fun story(defined: List<Defined>) = Rights.story(listed, defined, { name, _ -> if (name.endsWith("READ_A")) "given" else "not given" }) { if (it == "org.example.tune") "Tunes" else it }

    @Test
    fun aRightThatTheListDoesntKnowStandsOnTop() {
        assertEquals(emptyList<String>(), story(known + others).unknown)
        val new = Defined("android.permission.READ_C", "android", true)
        assertEquals("one that only the system can get doesn't count, nor one of another app", listOf("READ_C"), story(known + new + others).unknown)
        assertEquals("Health Connect belongs to Android", 1, Rights.unknown(listed, listOf(Defined("android.permission.health.READ_C", "com.android.healthconnect.controller", true), Defined("android.permission.health.WRITE_C", "com.android.healthconnect.controller", true))).size)
    }

    @Test
    fun eachRightInUseSaysWhoHasItAndWhatFor() {
        val used = story(known).used.associateBy { it.app }
        assertEquals(App.entries.map { it.id }.toSet(), used.keys)
        assertEquals(listOf(Triple("What you do", listOf("READ_A"), "given"), Triple("What you do", listOf("READ_B"), "not given")), used.getValue("app.aniki").lines.map { Triple(it.why, it.names, it.state) })
        assertEquals(listOf("READ_A"), used.getValue("app.aniki.reader").lines.flatMap { it.names })
        assertTrue(used.getValue("app.aniki.companion").lines.isEmpty())
        assertEquals("those with the same reason stand together", listOf("It changes something" to listOf("WRITE_A", "WRITE_B")), story(known).left.map { it.why to it.names })
    }

    @Test
    fun rightsOfOtherAppsStandByApp() {
        assertEquals("none", 0, story(known).others.size)
        val app = story(known + others).others.single()
        assertEquals("Tunes", app.app)
        assertEquals("one without words of its own goes by its name", listOf("start a tune", "org.example.tune.STOP"), app.lines.map { it.why })
        assertEquals(listOf("Lets an app start a tune."), app.lines.first().names)
        assertEquals("those for the same maker's apps are counted and not listed", 1, app.closed)
    }

    @Test
    fun theReportGetsANumberAndNoName() {
        assertEquals("Your phone has no rights that this version doesn't know.", Rights.line(0))
        assertEquals("Your phone has 1 right that this version doesn't know.", Rights.line(1))
        assertEquals("Your phone has 3 rights that this version doesn't know.", Rights.line(3))
    }

    @Test
    fun theListComesWithTheApp() {
        val book = RightsBook(context)
        assertEquals(Rights.listed(File("../tools/ci/rights.tsv").readText()).map { it.name }, book.listed.map { it.name })
        assertTrue(book.listed.size > 200)
        assertEquals("a name stands in the list once", book.listed.size, book.listed.map { it.name }.toSet().size)
        shadowOf(context.packageManager).installPackage(
            PackageInfo().apply {
                packageName = "org.example.tune"
                permissions = arrayOf(PermissionInfo().apply { name = "org.example.tune.PLAY"; packageName = "org.example.tune"; nonLocalizedLabel = "start a tune" })
            },
        )
        val story = book.story()
        assertTrue("with nothing allowed, the page is there and says so", story.used.first().lines.any { it.state == "not given" })
        fun state(app: String, name: String) = story.used.first { it.app == app }.lines.first { name in it.names }.state
        assertEquals("not given", state("app.aniki", "READ_CONTACTS"))
        assertEquals("what no version asks for yet wasn't refused", "not asked for", state("app.aniki", "health.READ_MENSTRUATION"))
        assertEquals("not installed", state("app.aniki.companion", "READ_SMS"))
        assertEquals("start a tune", story.others.first { it.app.contains("tune") }.lines.single().why)
        assertFalse(story.used.flatMap { it.lines }.any { it.names.any { name -> name.startsWith("android.permission.") } })
    }
}
