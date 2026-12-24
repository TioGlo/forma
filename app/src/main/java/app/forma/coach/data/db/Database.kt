package app.forma.coach.data.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "meals", indices = [Index("dayKey")])
data class MealEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val dayKey: String,
    val mealType: String,
    val name: String,
    val summary: String,
    val photoPath: String?,
    val userNote: String,
    val itemsJson: String,
    val portion: Double,
    val confidence: String,
    val assumptions: String,
    val coachNote: String,
    val healthConnectId: String? = null,
)

@Entity(tableName = "workouts", indices = [Index("status"), Index("dayKey")])
data class WorkoutEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAt: Long,
    val dayKey: String,
    val startedAt: Long? = null,
    val completedAt: Long? = null,
    val status: String,
    val planJson: String,
    val requestJson: String,
    val logsJson: String = "[]",
    val durationSeconds: Int = 0,
    val rpe: Int? = null,
    val feel: String? = null,
    val notes: String = "",
    val debrief: String? = null,
    val nextHint: String? = null,
    val healthConnectId: String? = null,
)

@Entity(tableName = "chat_messages")
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val fromUser: Boolean,
    val text: String,
    val isError: Boolean = false,
)

@Dao
interface MealDao {
    @Query("SELECT * FROM meals WHERE dayKey = :day ORDER BY timestamp")
    fun observeDay(day: String): Flow<List<MealEntity>>

    @Query("SELECT * FROM meals WHERE dayKey >= :fromDay ORDER BY timestamp")
    suspend fun since(fromDay: String): List<MealEntity>

    @Query("SELECT * FROM meals WHERE id = :id")
    fun observe(id: Long): Flow<MealEntity?>

    @Query("SELECT * FROM meals WHERE id = :id")
    suspend fun get(id: Long): MealEntity?

    @Insert
    suspend fun insert(entity: MealEntity): Long

    @Update
    suspend fun update(entity: MealEntity)

    @Query("DELETE FROM meals WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface WorkoutDao {
    @Query("SELECT * FROM workouts ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<WorkoutEntity>>

    @Query("SELECT * FROM workouts WHERE id = :id")
    fun observe(id: Long): Flow<WorkoutEntity?>

    @Query("SELECT * FROM workouts WHERE id = :id")
    suspend fun get(id: Long): WorkoutEntity?

    @Query("SELECT * FROM workouts WHERE status = 'done' ORDER BY completedAt DESC")
    suspend fun allDone(): List<WorkoutEntity>

    @Insert
    suspend fun insert(entity: WorkoutEntity): Long

    @Update
    suspend fun update(entity: WorkoutEntity)

    @Query("DELETE FROM workouts WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM workouts WHERE status = 'active'")
    suspend fun active(): List<WorkoutEntity>

    /** Removes plans that were never started. Sessions in progress are left alone. */
    @Query("DELETE FROM workouts WHERE status = 'planned' AND id != :keepId")
    suspend fun deleteOtherPlanned(keepId: Long)
}

@Dao
interface ChatDao {
    @Query("SELECT * FROM chat_messages ORDER BY id")
    fun observeAll(): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages ORDER BY id")
    suspend fun all(): List<ChatMessageEntity>

    @Insert
    suspend fun insert(entity: ChatMessageEntity): Long

    @Query("UPDATE chat_messages SET text = :text, isError = :isError WHERE id = :id")
    suspend fun setText(id: Long, text: String, isError: Boolean)

    @Query("DELETE FROM chat_messages WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM chat_messages")
    suspend fun clear()
}

@Database(
    entities = [MealEntity::class, WorkoutEntity::class, ChatMessageEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun meals(): MealDao
    abstract fun workouts(): WorkoutDao
    abstract fun chat(): ChatDao
}
