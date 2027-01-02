package app.aniki.ui

import android.app.AlarmManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.os.Build
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.aniki.core.App
import app.aniki.record.PhoneNeed
import app.aniki.record.has

/** A right as the list has it: who uses it, and what for, or why nobody does. */
class Listed(val name: String, val apps: Set<String>, val why: String)

/** A right as the phone knows it: which [app] made it, and whether an app of anybody's [can] get it. */
class Defined(val name: String, val app: String, val can: Boolean, val label: String = "", val about: String = "")

/** Some rights with the same reason, and how they stand. */
class RightsLine(val why: String, val names: List<String>, val state: String)

/** The rights that one app uses, or that another app has made. [closed] are those that only its own maker's apps can get. */
class RightsOf(val app: String, val lines: List<RightsLine>, val closed: Int = 0)

/** Every right, one by one (Q8). */
class RightsStory(val unknown: List<String>, val used: List<RightsOf>, val left: List<RightsLine>, val others: List<RightsOf>)

object Rights {
    private const val USED = "used"

    /** The list that the build takes along: a line for each right with its name, whether it is used, by whom, and why or why not. */
    fun listed(text: String): List<Listed> = text.lineSequence().filter { it.isNotBlank() }.map { it.split("\t") }.filter { it.size == 4 }.map { (name, used, apps, why) ->
        Listed(name.trim(), if (used.trim() == USED) apps.split(",").map { it.trim() }.filter { it.isNotEmpty() && it != "-" }.toSet() else emptySet(), why.trim())
    }.toList()

    /** Android's own, and those of Health Connect, which is a part of Android from version 14 on. */
    private fun androids(app: String) = app == "android" || "healthconnect" in app.lowercase() || "healthfitness" in app.lowercase()

    /** What an app could get on this phone although the list doesn't have it. The same is looked for on simulated phones, by tools/ci/rights.py. */
    fun unknown(listed: List<Listed>, defined: List<Defined>): List<String> {
        val known = listed.mapTo(HashSet()) { it.name }
        // Aniki writes no health records, and the list says so once for all of them.
        return defined.filter { it.can && androids(it.app) && it.name !in known && ".health.WRITE_" !in it.name }.map { it.name }.distinct().sorted()
    }

    /** What the test report says about it: a number, and no app's name. */
    fun line(unknown: Int): String = when (unknown) {
        0 -> "Your phone has no rights that this version doesn't know."
        1 -> "Your phone has 1 right that this version doesn't know."
        else -> "Your phone has $unknown rights that this version doesn't know."
    }

    /** [state] says how a right of one of Aniki's apps stands, and [called] what an app is called. */
    fun story(listed: List<Listed>, defined: List<Defined>, state: (String, App) -> String, called: (String) -> String): RightsStory {
        fun lines(rights: List<Pair<Listed, String>>) = rights.groupBy { (right, stands) -> right.why to stands }.map { (key, some) -> RightsLine(key.first, some.map { brief(it.first.name) }, key.second) }
        return RightsStory(
            unknown(listed, defined).map(::brief),
            App.entries.map { app -> RightsOf(app.id, lines(listed.filter { app.id in it.apps }.map { it to state(it.name, app) })) },
            lines(listed.filter { it.apps.isEmpty() }.map { it to "" }),
            defined.filter { !androids(it.app) && it.app != HEALTH_BEFORE && App.entries.none { app -> app.id == it.app } }.groupBy { it.app }.map { (app, rights) ->
                val (open, closed) = rights.sortedBy { it.name }.partition { it.can }
                RightsOf(called(app), open.map { RightsLine(it.label.ifBlank { brief(it.name) }, listOf(it.about).filter { about -> about.isNotBlank() }, "") }, closed.size)
            }.sortedBy { it.app.lowercase() },
        )
    }

    /** Android's rights without what all their names begin with. */
    private fun brief(name: String) = name.removePrefix("android.permission.")

    /** Health Connect before it became a part of Android. */
    private const val HEALTH_BEFORE = "com.google.android.apps.healthdata"
}

/** Looks the rights up, each time the page is opened. Nothing of it is kept. */
class RightsBook(private val context: Context) {
    private val apps = context.packageManager

    val listed: List<Listed> by lazy { context.assets.open("rights.tsv").use { Rights.listed(it.reader().readText()) } }

    fun unknown(): Int = Rights.unknown(listed, defined(labels = false)).size

    fun story(): RightsStory = Rights.story(listed, defined(labels = true), ::state) { app -> runCatching { apps.getApplicationLabel(apps.getApplicationInfo(app, 0)).toString() }.getOrDefault(app) }

    @Suppress("DEPRECATION")
    private fun defined(labels: Boolean): List<Defined> = apps.getInstalledPackages(PackageManager.GET_PERMISSIONS).flatMap { found ->
        found.permissions.orEmpty().map { right ->
            val can = right.protection == PermissionInfo.PROTECTION_NORMAL || right.protection == PermissionInfo.PROTECTION_DANGEROUS ||
                right.protectionFlags and (PermissionInfo.PROTECTION_FLAG_DEVELOPMENT or PermissionInfo.PROTECTION_FLAG_APPOP) != 0
            val told = labels && can && found.packageName != "android"
            Defined(right.name, found.packageName, can, if (told) right.loadLabel(apps).toString().takeIf { it != right.name }.orEmpty() else "", if (told) right.loadDescription(apps)?.toString().orEmpty() else "")
        }
    }

    /** What each of Aniki's apps asks Android for. One that isn't installed is missing. */
    private val asked: Map<App, Set<String>> by lazy {
        App.entries.mapNotNull { app -> runCatching { app to apps.getPackageInfo(app.id, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toSet() }.getOrNull() }.toMap()
    }

    private fun state(name: String, app: App): String {
        val some = asked[app] ?: return "not installed"
        // The list is ahead of the apps in places, and some rights are asked for on older Androids only.
        if (name !in some) return "not asked for"
        // Before Android 14 Health Connect is an app and keeps its rights itself.
        if (".health." in name && Build.VERSION.SDK_INT < 34) return "see Health Connect"
        // For these the switch in Android's settings counts.
        val given = when {
            app == App.ANIKI && name == android.Manifest.permission.PACKAGE_USAGE_STATS -> PhoneNeed.USAGE.met(context)
            app == App.ANIKI && name == android.Manifest.permission.MANAGE_EXTERNAL_STORAGE -> PhoneNeed.FILES.met(context)
            app == App.ANIKI && name == android.Manifest.permission.SCHEDULE_EXACT_ALARM -> context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
            app == App.ANIKI -> context.has(name)
            else -> apps.checkPermission(name, app.id) == PackageManager.PERMISSION_GRANTED
        }
        return if (given) "given" else "not given"
    }
}

/** What Aniki's apps may do, what they leave alone, and which rights other apps have made. It asks for nothing and has no button (S14). */
@Composable
fun RightsPage(model: MainModel, inset: PaddingValues) {
    val story = fresh("rights", 600_000) { model.rights() }
    var open by rememberSaveable { mutableStateOf("") }
    val edge = Modifier.padding(horizontal = EDGE, vertical = 4.dp)
    ListPage(inset) {
        item { Heading("Every right, one by one", "A right is what Android lets an app do. This page only shows them.") }
        if (story == null) {
            item { Quiet("Looking…", edge) }
            return@ListPage
        }
        if (story.unknown.isNotEmpty()) item { AmountLine(Rights.line(story.unknown.size), "No app of Aniki's asks for them. Their names stand at the end of this page.", "") }
        item { Title("What Aniki's apps have") }
        for (app in story.used) {
            item(key = app.app) { Text(NAMES.getValue(app.app), edge, style = MaterialTheme.typography.titleMedium) }
            items(app.lines) { AmountLine(it.why, it.names.joinToString(", "), it.state) }
        }
        item { Title("What they don't have, and why") }
        items(story.left) { AmountLine(it.why, it.names.joinToString(", "), "") }
        item { Title("Rights that other apps made") }
        item { Quiet(if (story.others.isEmpty()) "None." else "Apps can make rights of their own, for other apps to ask for. Aniki's apps have none of them.", edge) }
        for ((i, app) in story.others.withIndex()) {
            val key = "$i ${app.app}"
            item(key = key) { Fold(app.app, counted(app), open == key) { open = if (open == key) "" else key } }
            if (open == key) items(app.lines) { AmountLine(it.why, it.names.joinToString(", "), "") }
        }
        if (story.unknown.isNotEmpty()) {
            item { Title("Rights that this version doesn't know") }
            item { Quiet(story.unknown.joinToString(", "), edge) }
        }
    }
}

private val NAMES = mapOf(App.ANIKI.id to "Aniki", App.COMPANION.id to "The companion", App.READER.id to "The reader")

private fun counted(app: RightsOf): String = listOfNotNull(
    app.lines.size.takeIf { it > 0 }?.let { "$it that any app can ask for" },
    app.closed.takeIf { it > 0 }?.let { "$it only for apps of the same maker" },
).joinToString(", ")
