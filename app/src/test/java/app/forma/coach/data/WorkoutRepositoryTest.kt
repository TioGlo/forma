package app.forma.coach.data

import app.forma.coach.data.db.WorkoutDao
import app.forma.coach.data.db.WorkoutEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules that keep a user's logged training from being lost or rewritten. */
class WorkoutRepositoryTest {
    private class FakeDao : WorkoutDao {
        val rows = MutableStateFlow<List<WorkoutEntity>>(emptyList())
        private var nextId = 1L

        override fun observeAll(): Flow<List<WorkoutEntity>> = rows.map { list -> list.sortedByDescending { it.createdAt } }
        override fun observe(id: Long): Flow<WorkoutEntity?> = rows.map { list -> list.firstOrNull { it.id == id } }
        override suspend fun get(id: Long): WorkoutEntity? = rows.value.firstOrNull { it.id == id }
        override suspend fun allDone(): List<WorkoutEntity> = rows.value.filter { it.status == "done" }
        override suspend fun insert(entity: WorkoutEntity): Long {
            val id = nextId++
            rows.value = rows.value + entity.copy(id = id)
            return id
        }
        override suspend fun update(entity: WorkoutEntity) {
            rows.value = rows.value.map { if (it.id == entity.id) entity else it }
        }
        override suspend fun delete(id: Long) {
            rows.value = rows.value.filter { it.id != id }
        }
        override suspend fun active(): List<WorkoutEntity> = rows.value.filter { it.status == "active" }
        override suspend fun deleteOtherPlanned(keepId: Long) {
            rows.value = rows.value.filter { it.status != "planned" || it.id == keepId }
        }
    }

    private val dao = FakeDao()
    private val repo = WorkoutRepository(dao)

    private val plan = WorkoutPlan(
        title = "Test session",
        blocks = listOf(WorkoutBlock(name = "Main", exercises = listOf(Exercise(name = "Squat", sets = 3, reps = 10)))),
    )
    private val oneSet = listOf(SetLog(stepIndex = 0, exercise = "Squat", set = 1, targetReps = 10, reps = 10))

    private suspend fun newPlan(): Long = repo.addPlanned(plan, WorkoutRequest())

    @Test
    fun `a new plan replaces an older plan that was never started`() = runBlocking {
        val first = newPlan()
        val second = newPlan()
        assertNull(repo.get(first))
        assertNotNull(repo.get(second))
    }

    @Test
    fun `a new plan leaves a session in progress and its logged sets alone`() = runBlocking {
        val active = newPlan()
        repo.start(active)
        repo.saveProgress(active, oneSet, 300, ended = false)

        val next = newPlan()

        val kept = repo.get(active)!!
        assertEquals(WorkoutStatus.ACTIVE, kept.status)
        assertEquals(1, kept.logs.size)
        assertEquals(WorkoutStatus.PLANNED, repo.get(next)!!.status)
    }

    @Test
    fun `starting another session closes a half-done one as a finished partial session`() = runBlocking {
        val first = newPlan()
        repo.start(first)
        repo.saveProgress(first, oneSet, 300, ended = false)
        val second = newPlan()

        repo.start(second)

        val closed = repo.get(first)!!
        assertEquals(WorkoutStatus.DONE, closed.status)
        assertEquals(1, closed.logs.size)
        assertEquals(closed.startedAt!! + 300_000L, closed.completedAt)
        assertEquals(WorkoutStatus.ACTIVE, repo.get(second)!!.status)
        assertEquals(1, dao.active().size)
    }

    @Test
    fun `starting another session drops one that was opened but never trained`() = runBlocking {
        val first = newPlan()
        repo.start(first)
        val second = newPlan()

        repo.start(second)

        assertNull(repo.get(first))
        assertEquals(WorkoutStatus.ACTIVE, repo.get(second)!!.status)
    }

    @Test
    fun `starting the same session again keeps its start time`() = runBlocking {
        val id = newPlan()
        repo.start(id)
        val startedAt = repo.get(id)!!.startedAt
        repo.saveProgress(id, oneSet, 60, ended = false)

        repo.start(id)

        assertEquals(startedAt, repo.get(id)!!.startedAt)
        assertEquals(1, repo.get(id)!!.logs.size)
    }

    @Test
    fun `a finished session cannot be rewritten by a late save`() = runBlocking {
        val id = newPlan()
        repo.start(id)
        repo.saveProgress(id, oneSet, 600, ended = true)
        repo.finish(id, rpe = 7, feel = "just right", notes = "")

        repo.saveProgress(id, emptyList(), 0, ended = false)
        repo.start(id)

        val done = repo.get(id)!!
        assertEquals(WorkoutStatus.DONE, done.status)
        assertEquals(1, done.logs.size)
        assertEquals(600, done.durationSeconds)
    }

    @Test
    fun `the end time is when training stopped, not when it was rated`() = runBlocking {
        val id = newPlan()
        repo.start(id)
        repo.saveProgress(id, oneSet, 600, ended = true)
        val ended = repo.get(id)!!.completedAt
        assertNotNull(ended)

        // Rated some time later: pretend the training ended an hour ago.
        val anHourAgo = ended!! - 3_600_000L
        dao.update(dao.get(id)!!.copy(completedAt = anHourAgo))
        repo.finish(id, rpe = 6, feel = "just right", notes = "")

        val done = repo.get(id)!!
        assertEquals(anHourAgo, done.completedAt)
        assertEquals(Days.keyOf(anHourAgo), done.dayKey)
    }

    @Test
    fun `going back into a session clears its end time until it ends again`() = runBlocking {
        val id = newPlan()
        repo.start(id)
        repo.saveProgress(id, oneSet, 600, ended = true)
        repo.saveProgress(id, oneSet, 660, ended = false)
        assertNull(repo.get(id)!!.completedAt)
    }

    @Test
    fun `a plan can be swapped only before the session starts`() = runBlocking {
        val id = newPlan()
        val changed = plan.copy(title = "Changed")
        assertTrue(repo.updatePlan(id, changed))
        assertEquals("Changed", repo.get(id)!!.plan.title)

        repo.start(id)

        assertFalse(repo.updatePlan(id, plan.copy(title = "Changed again")))
        assertEquals("Changed", repo.get(id)!!.plan.title)
    }

    @Test
    fun `weights corrected at the end apply to that exercise's sets only`() = runBlocking {
        val id = newPlan()
        repo.start(id)
        val logs = listOf(
            SetLog(stepIndex = 0, exercise = "Squat", set = 1, reps = 10, weightKg = 8.0),
            SetLog(stepIndex = 1, exercise = "Squat", set = 2, reps = 0, skipped = true),
            SetLog(stepIndex = 2, exercise = "Row", set = 1, reps = 12, weightKg = 6.0),
        )
        repo.saveProgress(id, logs, 300, ended = true)
        repo.setWeights(id, mapOf(exerciseKey("squats") to 10.0))
        val saved = repo.get(id)!!.logs
        assertEquals(listOf(10.0, null, 6.0), saved.map { it.weightKg })

        // Once the session is rated it is final.
        repo.finish(id, rpe = 6, feel = "just right", notes = "")
        repo.setWeights(id, mapOf(exerciseKey("Squat") to 20.0))
        assertEquals(10.0, repo.get(id)!!.logs.first().weightKg)
    }
}
