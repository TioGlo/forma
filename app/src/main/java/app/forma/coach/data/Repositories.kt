package app.forma.coach.data

import app.forma.coach.data.db.ChatDao
import app.forma.coach.data.db.ChatMessageEntity
import app.forma.coach.data.db.MealDao
import app.forma.coach.data.db.MealEntity
import app.forma.coach.data.db.WorkoutDao
import app.forma.coach.data.db.WorkoutEntity
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private fun MealEntity.toMeal() = Meal(
    id = id,
    timestamp = timestamp,
    dayKey = dayKey,
    mealType = MealType.from(mealType),
    name = name,
    summary = summary,
    photoPath = photoPath,
    userNote = userNote,
    items = runCatching { AppJson.decodeFromString<List<MealItem>>(itemsJson) }.getOrDefault(emptyList()),
    portion = portion,
    confidence = confidence,
    assumptions = assumptions,
    coachNote = coachNote,
    healthConnectId = healthConnectId,
)

private fun WorkoutEntity.toWorkout() = Workout(
    id = id,
    createdAt = createdAt,
    dayKey = dayKey,
    startedAt = startedAt,
    completedAt = completedAt,
    status = WorkoutStatus.from(status),
    plan = runCatching { AppJson.decodeFromString<WorkoutPlan>(planJson) }.getOrDefault(WorkoutPlan()),
    request = runCatching { AppJson.decodeFromString<WorkoutRequest>(requestJson) }.getOrDefault(WorkoutRequest()),
    logs = runCatching { AppJson.decodeFromString<List<SetLog>>(logsJson) }.getOrDefault(emptyList()),
    durationSeconds = durationSeconds,
    rpe = rpe,
    feel = feel,
    notes = notes,
    debrief = debrief,
    nextHint = nextHint,
    healthConnectId = healthConnectId,
)

class MealRepository(private val dao: MealDao) {
    fun observeDay(date: LocalDate): Flow<List<Meal>> =
        dao.observeDay(Days.key(date)).map { list -> list.map { it.toMeal() } }

    fun observe(id: Long): Flow<Meal?> = dao.observe(id).map { it?.toMeal() }

    suspend fun get(id: Long): Meal? = dao.get(id)?.toMeal()

    suspend fun since(date: LocalDate): List<Meal> = dao.since(Days.key(date)).map { it.toMeal() }

    suspend fun add(
        analysis: MealAnalysis,
        items: List<MealItem>,
        name: String,
        mealType: MealType,
        portion: Double,
        photoPath: String?,
        userNote: String,
        timestamp: Long = System.currentTimeMillis(),
    ): Long = dao.insert(
        MealEntity(
            timestamp = timestamp,
            dayKey = Days.keyOf(timestamp),
            mealType = mealType.id,
            name = name.ifBlank { analysis.mealName.ifBlank { "Meal" } },
            summary = analysis.summary,
            photoPath = photoPath,
            userNote = userNote,
            itemsJson = AppJson.encodeToString(items),
            portion = portion,
            confidence = analysis.confidence,
            assumptions = analysis.assumptions,
            coachNote = analysis.coachNote,
        ),
    )

    suspend fun setHealthConnectId(id: Long, recordId: String?) {
        dao.get(id)?.let { dao.update(it.copy(healthConnectId = recordId)) }
    }

    suspend fun delete(id: Long) {
        dao.get(id)?.photoPath?.let { runCatching { File(it).delete() } }
        dao.delete(id)
    }
}

class WorkoutRepository(private val dao: WorkoutDao) {
    fun observeAll(): Flow<List<Workout>> = dao.observeAll().map { list -> list.map { it.toWorkout() } }

    fun observe(id: Long): Flow<Workout?> = dao.observe(id).map { it?.toWorkout() }

    suspend fun get(id: Long): Workout? = dao.get(id)?.toWorkout()

    suspend fun allDone(): List<Workout> = dao.allDone().map { it.toWorkout() }

    /**
     * Stores a freshly generated plan in place of any older plan that was never started. A session
     * already in progress is kept: it is settled when the user starts a different one.
     */
    suspend fun addPlanned(plan: WorkoutPlan, request: WorkoutRequest): Long {
        val now = System.currentTimeMillis()
        val id = dao.insert(
            WorkoutEntity(
                createdAt = now,
                dayKey = Days.keyOf(now),
                status = WorkoutStatus.PLANNED.id,
                planJson = AppJson.encodeToString(plan),
                requestJson = AppJson.encodeToString(request),
            ),
        )
        dao.deleteOtherPlanned(id)
        return id
    }

    /** Replaces the plan of a session that has not started. Returns false once it has. */
    suspend fun updatePlan(id: Long, plan: WorkoutPlan): Boolean {
        val e = dao.get(id) ?: return false
        if (e.status != WorkoutStatus.PLANNED.id) return false
        dao.update(e.copy(planJson = AppJson.encodeToString(plan)))
        return true
    }

    /**
     * Marks a session as in progress. Only one can be: another left half-done is closed as a
     * finished partial session if any sets were logged, so that work still counts, or dropped
     * if nothing was.
     */
    suspend fun start(id: Long) {
        val e = dao.get(id) ?: return
        if (e.status == WorkoutStatus.DONE.id) return
        val now = System.currentTimeMillis()
        for (other in dao.active()) {
            if (other.id == id) continue
            val logged = runCatching { AppJson.decodeFromString<List<SetLog>>(other.logsJson) }.getOrDefault(emptyList())
            if (logged.any { !it.skipped }) {
                val end = other.completedAt ?: ((other.startedAt ?: other.createdAt) + other.durationSeconds * 1000L)
                dao.update(other.copy(status = WorkoutStatus.DONE.id, completedAt = end, dayKey = Days.keyOf(end)))
            } else {
                dao.delete(other.id)
            }
        }
        dao.update(e.copy(status = WorkoutStatus.ACTIVE.id, startedAt = e.startedAt ?: now))
    }

    /**
     * Saves the player's position. [ended] is true once the last step is done, which fixes the
     * time the training ended, however much later the session is rated.
     */
    suspend fun saveProgress(id: Long, logs: List<SetLog>, elapsedSeconds: Int, ended: Boolean) {
        val e = dao.get(id) ?: return
        // A finished session is final; a player left on the back stack must not rewrite it.
        if (e.status == WorkoutStatus.DONE.id) return
        dao.update(
            e.copy(
                logsJson = AppJson.encodeToString(logs),
                durationSeconds = elapsedSeconds,
                completedAt = if (ended) e.completedAt ?: System.currentTimeMillis() else null,
            ),
        )
    }

    /**
     * Corrects the weight logged for whole exercises, by [exerciseKey], before a session is rated.
     * 0 records that no weight was used.
     */
    suspend fun setWeights(id: Long, weightsKg: Map<String, Double>) {
        if (weightsKg.isEmpty()) return
        val e = dao.get(id) ?: return
        if (e.status == WorkoutStatus.DONE.id) return
        val logs = runCatching { AppJson.decodeFromString<List<SetLog>>(e.logsJson) }.getOrNull() ?: return
        val updated = logs.map { log ->
            val kg = weightsKg[exerciseKey(log.exercise)]
            if (kg == null || log.skipped) log else log.copy(weightKg = kg.coerceAtLeast(0.0))
        }
        dao.update(e.copy(logsJson = AppJson.encodeToString(updated)))
    }

    suspend fun finish(id: Long, rpe: Int, feel: String, notes: String) {
        val e = dao.get(id) ?: return
        val end = e.completedAt ?: System.currentTimeMillis()
        dao.update(
            e.copy(
                status = WorkoutStatus.DONE.id,
                completedAt = end,
                dayKey = Days.keyOf(end),
                rpe = rpe,
                feel = feel,
                notes = notes,
            ),
        )
    }

    suspend fun setDebrief(id: Long, debrief: WorkoutDebrief) {
        dao.get(id)?.let { dao.update(it.copy(debrief = debrief.debrief, nextHint = debrief.nextSessionHint)) }
    }

    suspend fun setHealthConnectId(id: Long, recordId: String?) {
        dao.get(id)?.let { dao.update(it.copy(healthConnectId = recordId)) }
    }

    suspend fun delete(id: Long) = dao.delete(id)
}

class ChatRepository(private val dao: ChatDao) {
    fun observe(): Flow<List<ChatMessage>> = dao.observeAll().map { list ->
        list.map { ChatMessage(it.id, it.timestamp, it.fromUser, it.text, it.isError) }
    }

    suspend fun all(): List<ChatMessage> =
        dao.all().map { ChatMessage(it.id, it.timestamp, it.fromUser, it.text, it.isError) }

    suspend fun add(fromUser: Boolean, text: String, isError: Boolean = false): Long =
        dao.insert(ChatMessageEntity(timestamp = System.currentTimeMillis(), fromUser = fromUser, text = text, isError = isError))

    suspend fun setText(id: Long, text: String, isError: Boolean = false) = dao.setText(id, text, isError)

    suspend fun delete(id: Long) = dao.delete(id)

    suspend fun clear() = dao.clear()
}
