package app.aniki.engine

import app.aniki.core.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** E37: every idea is in the list once, and its state follows from the register. */
class IdeasTest {
    private val steps = mapOf("id" to "paces", "title" to "Steps", "unit" to "steps", "high" to "much of it", "low" to "little of it", "ways" to listOf(mapOf("id" to "phone", "title" to "the phone", "from" to "steps", "take" to "sum", "seen" to listOf(mapOf("source" to "steps")))))
    private fun method(idea: String) = mapOf(
        "id" to "my_paces", "title" to "Steps", "question" to "How many?", "reads" to listOf("paces"), "compute" to "usual", "view" to "day", "days" to 14,
        "expects" to "The next days are alike.", "origin" to "made up", "idea" to idea,
    )

    @Test
    fun thereAre827IdeasEachOnce() {
        val ids = Ideas.entries.map { "${it["id"]}" }
        assertEquals(827, ids.size)
        assertEquals(827, ids.toSet().size)
        assertTrue(ids.all { it.matches(Regex("\\d+\\.\\d+")) })
        val fields = setOf("in", "with", "out", "open", "build", "waits", "lacks")
        for (entry in Ideas.entries) {
            val said = entry.keys - "id"
            assertEquals("${entry["id"]}: $said", 1, said.size)
            assertTrue("${entry["id"]}: $said", said.single() in fields)
        }
    }

    @Test
    fun aStateSaysWhereAnIdeaStands() {
        assertEquals("later", Ideas.state("85.1"))
        assertEquals("with", Ideas.state("90.3"))
        assertEquals("out", Ideas.state("82.6"))
        assertEquals("open", Ideas.state("90.62"))
        assertEquals("waits", Ideas.state("69.2"))
        assertEquals("runs", Ideas.state("69.3"))
        assertEquals("runs", Ideas.state("70.9"))
        assertEquals("later", Ideas.state("70.8"))
        assertEquals("later", Ideas.state("88.5"))
    }

    @Test
    fun anIdeaInARegisterEntryRuns() {
        val file = Json.write(mapOf("measures" to listOf(steps), "methods" to listOf(method("85.1 85.2"))))
        val register = Register.of(mapOf("body" to file)).also { assertEquals(emptyList<Refused>(), it.refused) }
        assertEquals("runs", Ideas.state("85.1", register))
        assertEquals("runs", Ideas.state("85.2", register))
        assertEquals("later", Ideas.state("85.1"))
    }

    @Test
    fun everyWithPointsToAnIdeaInAFileOrElsewhereInTheApp() {
        val byId = Ideas.entries.associateBy { "${it["id"]}" }
        for (entry in Ideas.entries) {
            val with = entry["with"] as? String ?: continue
            val target = byId[with] ?: throw AssertionError("${entry["id"]} points to $with, which is not an idea")
            assertTrue("${entry["id"]} -> $with", target.containsKey("in") || target.containsKey("build"))
        }
    }

    @Test
    fun noIdeaOfAFinishedPartIsLater() {
        for (part in Ideas.finishedParts) {
            val file = "r" + part.replace(".", "")
            val ideas = Ideas.entries.filter { it["in"] == file }.map { "${it["id"]}" }
            assertTrue("$part has no idea in $file", ideas.isNotEmpty())
            for (id in ideas) assertTrue("$part: $id", Ideas.state(id) != "later")
        }
    }
}
