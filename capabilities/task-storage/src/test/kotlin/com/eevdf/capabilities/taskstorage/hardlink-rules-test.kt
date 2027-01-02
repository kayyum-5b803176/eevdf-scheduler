package com.eevdf.capabilities.taskstorage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Random

/**
 * Random steps on tasks, hardlinks and symlinks, with the rules of docs/manual/LINK-RULES.md after each one.
 *
 * [knownBroken] are the rules that do not hold yet. The list may only get shorter: the test fails when another rule breaks, and also when
 * one of these holds, so that a fix takes its line away.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class HardlinkRulesTest {

    private val knownBroken = setOf(LinkRule.R7_LAG)

    @Test
    fun `only the rules that are known to be broken break`() = runBlocking {
        val broken = sortedMapOf<LinkRule, String>()
        for (seed in 1L..SEEDS) {
            val db = database()
            try { run(RandomSteps(db, Random(seed)), broken) } finally { db.close() }
        }
        assertEquals(broken.entries.joinToString("\n") { "${it.key}: ${it.value}" }, knownBroken, broken.keys.toSet())
    }

    /** Bug 16: the others went on while it was done. */
    @Test
    fun `a task that is not done any more starts at the average of every list it is in`() = runBlocking {
        val db = database()
        try {
            val steps = RandomSteps(db, Random(1))
            fun task(id: String, parent: String?, group: Boolean = false) = Task(id = id, name = id, priority = 4, timeSliceSeconds = 60L, isGroup = group, parentId = parent)
            listOf(task("work", null, true), task("evening", null, true), task("a", "work"), task("b", "evening"), task("read", "work")).forEach { steps.repo.insert(it) }
            steps.repo.createHardlink("read", "evening")
            steps.repo.markCompleted(db.taskDao().getTaskById("read")!!)
            steps.push("a", 500.0); steps.push("b", 900.0)
            steps.repo.update(db.taskDao().getTaskById("read")!!.copy(isCompleted = false))
            assertEquals(listOf(0.0, 0.0), steps.lags("read").values.toList())
            assertEquals(500.0 to 900.0, db.taskDao().getTaskById("read")!!.vruntime to db.taskMembershipDao().getAllSync().single().vruntime)
        } finally { db.close() }
    }

    /** A loop can still come from older data or from a sync. */
    @Test(timeout = 60_000)
    fun `saving and deleting end when two groups are inside each other`() = runBlocking {
        val db = database()
        try {
            val repo = RandomSteps(db, Random(1)).repo
            fun group(id: String, parent: String) = Task(id = id, name = id, priority = 4, timeSliceSeconds = 60L, isGroup = true, parentId = parent, loadFactorInherited = true, timeSliceInherited = true)
            listOf(group("a", "b"), group("b", "a")).forEach { db.taskDao().insert(it) }
            repo.update(db.taskDao().getTaskById("a")!!.copy(name = "new", timeSliceSeconds = 90L))
            assertEquals("new" to 90L, db.taskDao().getTaskById("a")!!.name to db.taskDao().getTaskById("b")!!.timeSliceSeconds)
            repo.delete(db.taskDao().getTaskById("a")!!)
            assertEquals(emptyList<Task>(), db.taskDao().getAllTasksForBackup())
        } finally { db.close() }
    }

    /** Two phones each moved a group into the other one; a task is in it. */
    @Test(timeout = 60_000)
    fun `groups that are inside each other are shown again`() = runBlocking {
        val db = database()
        try {
            val repo = RandomSteps(db, Random(1)).repo
            fun task(id: String, parent: String?, vrt: Double, group: Boolean = false) = Task(id = id, name = id, priority = 4, timeSliceSeconds = 60L, isGroup = group, parentId = parent, vruntime = vrt)
            listOf(task("a", "b", 5.0, true), task("b", "a", 5.0, true), task("x", "b", 7.0), task("other", null, 1000.0)).forEach { db.taskDao().insert(it) }
            assertEquals(1, repo.openLoops())
            val now = db.taskDao().getAllTasksForBackup().associateBy { it.id }
            assertEquals(listOf(null, "a", "b"), listOf("a", "b", "x").map { now.getValue(it).parentId })
            assertEquals(1000.0, now.getValue("a").vruntime, 1e-6)
            assertEquals(0, repo.openLoops())
        } finally { db.close() }
    }

    /** Bug 17: whatever two phones did, after a sync every rule about places holds, no task is lost, and both phones keep the same. */
    @Test
    fun `places that are too many go, and no task`() = runBlocking {
        var surplus = 0
        for (seed in 1..200) {
            val random = Random(seed.toLong())
            fun id(n: Int) = "t$n"
            val tasks = (0 until 7).map { Task(id = id(it), name = id(it), priority = 4, timeSliceSeconds = 60L, isGroup = it < 5, parentId = if (random.nextInt(3) == 0) null else id(random.nextInt(5)).takeIf { up -> up != id(it) }) }
            val links = (0 until random.nextInt(7)).map { TaskMembership("h$it", id(random.nextInt(7)), id(random.nextInt(5)), createdAt = random.nextInt(3).toLong()) }
            val left = listOf(tasks to links, tasks.reversed() to links.reversed()).map { (rows, more) ->
                val db = database()
                try {
                    val steps = RandomSteps(db, random)
                    rows.forEach { db.taskDao().insert(it) }
                    more.forEach { db.taskMembershipDao().insert(it) }
                    steps.repo.openLoops()
                    val after = steps.places()
                    assertEquals("seed $seed", emptyMap<LinkRule, String>(), after.broken())
                    assertEquals("seed $seed", tasks.map { it.id }.toSet(), after.reachable(emptySet()))
                    assertEquals("seed $seed: a second look finds nothing", 0, steps.repo.openLoops())
                    after.hardlinks.map { it.id }.toSet() to after.tasks.associate { it.id to it.parentId }
                } finally { db.close() }
            }
            assertEquals("seed $seed", left[0], left[1])
            surplus += links.size - left[0].first.size
        }
        check(surplus > 100) { "only $surplus places were too many" }
    }

    private fun database() =
        Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TaskDatabase::class.java).allowMainThreadQueries().build()

    /** Ends at the first broken rule: after that the data is wrong, and what follows says nothing. */
    private suspend fun run(steps: RandomSteps, broken: MutableMap<LinkRule, String>) {
        val done = ArrayList<String>()
        repeat(STEPS) {
            val (said, now) = steps.step()
            done += said
            now.forEach { (rule, text) -> broken.putIfAbsent(rule, "$text, after ${done.filter { it != "nothing" }}") }
            if (now.isNotEmpty()) return
        }
    }

    private companion object { const val SEEDS = 200L; const val STEPS = 40 }
}
