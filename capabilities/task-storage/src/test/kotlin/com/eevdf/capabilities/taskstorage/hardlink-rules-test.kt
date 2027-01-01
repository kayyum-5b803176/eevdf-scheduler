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

    private val knownBroken = setOf(LinkRule.R1_HOME, LinkRule.R3_ONCE, LinkRule.R4_LOOP, LinkRule.R5_START, LinkRule.R7_LAG, LinkRule.R9_DELETE)

    @Test
    fun `only the rules that are known to be broken break`() = runBlocking {
        val broken = sortedMapOf<LinkRule, String>()
        for (careful in listOf(false, true)) for (seed in 1L..SEEDS) {
            val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TaskDatabase::class.java).allowMainThreadQueries().build()
            try { run(RandomSteps(db, Random(seed), careful), broken) } finally { db.close() }
        }
        assertEquals(broken.entries.joinToString("\n") { "${it.key}: ${it.value}" }, knownBroken, broken.keys.toSet())
    }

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

    private companion object { const val SEEDS = 150L; const val STEPS = 40 }
}
