package app.forma.coach

import app.forma.coach.ai.OnDeviceAi
import app.forma.coach.ai.AiProvider
import android.app.Application
import android.content.Context
import androidx.room.Room
import app.forma.coach.ai.CoachAi
import app.forma.coach.ai.CoachContextBuilder
import app.forma.coach.data.DailyInsight
import app.forma.coach.data.Days
import app.forma.coach.data.MealAnalysis
import app.forma.coach.data.MealItem
import app.forma.coach.data.MealPhotos
import app.forma.coach.data.MealRepository
import app.forma.coach.data.MealType
import app.forma.coach.data.ChatRepository
import app.forma.coach.data.PreparedPhoto
import app.forma.coach.data.SecureStore
import app.forma.coach.data.SettingsStore
import app.forma.coach.data.WorkoutRepository
import app.forma.coach.data.db.AppDatabase
import app.forma.coach.health.HealthConnectManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import app.forma.coach.data.WorkoutStatus
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class FormaApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/** Hand-rolled dependency container; everything is a lazily created singleton. */
class AppContainer(context: Context) {
    /** Outlives any screen, for work that should finish even if the user navigates away. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val db by lazy {
        Room.databaseBuilder(context, AppDatabase::class.java, "forma.db").build()
    }

    val settings by lazy { SettingsStore(context) }
    val secure by lazy { SecureStore(context) }
    val photos by lazy { MealPhotos(context) }
    val health by lazy { HealthConnectManager(context) }
    val meals by lazy { MealRepository(db.meals()) }
    val workouts by lazy { WorkoutRepository(db.workouts()) }
    val chat by lazy { ChatRepository(db.chat()) }
    val coachContext by lazy { CoachContextBuilder(settings, meals, workouts, health) }
    val ai by lazy { CoachAi(settings, secure, coachContext, OnDeviceAi()) }

    init {
        // The on-device model has to be asked whether it is there; keys are known without asking.
        appScope.launch {
            if (ai.provider.first() == AiProvider.ON_DEVICE) ai.onDevice.refresh()
        }
    }

    /** Logs an analyzed meal and mirrors it into Health Connect when syncing is on. */
    suspend fun saveMeal(
        analysis: MealAnalysis,
        items: List<MealItem>,
        name: String,
        mealType: MealType,
        portion: Double,
        photo: PreparedPhoto?,
        userNote: String,
        timestamp: Long = System.currentTimeMillis(),
    ): Long {
        val photoPath = photo?.let { photos.persist(it) }
        val id = meals.add(analysis, items, name, mealType, portion, photoPath, userNote, timestamp)
        if (settings.healthSync.first()) {
            appScope.launch {
                meals.get(id)?.let { meal -> health.writeMeal(meal)?.let { meals.setHealthConnectId(id, it) } }
            }
        }
        return id
    }

    suspend fun deleteMeal(id: Long) {
        meals.get(id)?.healthConnectId?.let { health.deleteMeal(it) }
        meals.delete(id)
    }

    /** Sessions whose debrief is being written right now. */
    val debriefing = MutableStateFlow<Set<Long>>(emptySet())

    /** Marks [id] as being debriefed. False if it already is, so only one request runs per session. */
    private fun claimDebrief(id: Long): Boolean {
        while (true) {
            val current = debriefing.value
            if (id in current) return false
            if (debriefing.compareAndSet(current, current + id)) return true
        }
    }

    /**
     * Marks a session finished, mirrors it into Health Connect and asks the trainer for a debrief.
     * The debrief also leaves a note that steers the next generated session.
     */
    suspend fun finishWorkout(id: Long, rpe: Int, feel: String, notes: String) {
        workouts.finish(id, rpe, feel, notes)
        val syncHealth = settings.healthSync.first()
        // Claimed before the background work starts, so the session screen shows it as on its way.
        val debrief = ai.ready.first() && claimDebrief(id)
        appScope.launch {
            try {
                val workout = workouts.get(id) ?: return@launch
                if (syncHealth && workout.healthConnectId == null) {
                    health.writeWorkout(workout)?.let { workouts.setHealthConnectId(id, it) }
                }
                // A failure leaves the session without a debrief; its screen offers to ask again.
                if (debrief) runCatching { writeDebrief(id) }
            } finally {
                if (debrief) debriefing.update { it - id }
            }
        }
    }

    /** Writes the trainer's debrief for a finished session on request. Throws if the AI call fails. */
    suspend fun debriefWorkout(id: Long) {
        if (!ai.ready.first() || !claimDebrief(id)) return
        try {
            writeDebrief(id)
        } finally {
            debriefing.update { it - id }
        }
    }

    private suspend fun writeDebrief(id: Long) {
        val workout = workouts.get(id)?.takeIf { it.status == WorkoutStatus.DONE } ?: return
        workouts.setDebrief(id, ai.debrief(coachContext.debriefInput(workout)))
    }

    /** Returns today's insight, generating it when there is none yet or [force] is set. */
    suspend fun refreshInsight(force: Boolean): DailyInsight {
        val today = Days.todayKey()
        if (!force) settings.insight.first()?.takeIf { it.dayKey == today }?.let { return it }
        val text = ai.dailyInsight()
        return DailyInsight(today, text).also { settings.setInsight(it) }
    }
}
