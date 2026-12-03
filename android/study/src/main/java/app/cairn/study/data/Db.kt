package app.cairn.study.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

data class SubjectCount(val subject: String, val n: Int)
data class ChapterScore(val subject: String, val chapter: String, val pct: Double, val n: Int)
data class SubjectScore(val subject: String, val pct: Double, val n: Int)
data class ExamScore(val examId: Long, val pct: Double)

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY pinned DESC, updated DESC")
    fun all(): Flow<List<Note>>

    @Query("SELECT * FROM notes")
    suspend fun list(): List<Note>

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun get(id: Long): Note?

    @Query("SELECT * FROM notes WHERE id = :id")
    fun watch(id: Long): Flow<Note?>

    @Query("SELECT * FROM notes WHERE lower(title) = lower(:title) LIMIT 1")
    suspend fun byTitle(title: String): Note?

    @Query("SELECT id, title FROM notes ORDER BY updated DESC")
    suspend fun titles(): List<NoteTitle>

    @Query("SELECT notes.* FROM notes JOIN notes_fts ON notes.id = notes_fts.rowid WHERE notes_fts MATCH :q ORDER BY notes.updated DESC LIMIT 200")
    suspend fun search(q: String): List<Note>

    @Query("SELECT * FROM notes WHERE body LIKE '%[[' || :title || ']]%' OR body LIKE '%[[' || :title || '|%' ")
    suspend fun backlinks(title: String): List<Note>

    @Query("SELECT subject, COUNT(*) AS n FROM notes WHERE subject != '' GROUP BY subject ORDER BY n DESC")
    fun subjects(): Flow<List<SubjectCount>>

    @Query("SELECT COUNT(*) FROM notes")
    suspend fun count(): Int

    @Insert suspend fun insert(n: Note): Long
    @Update suspend fun update(n: Note)
    @Delete suspend fun delete(n: Note)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putAll(n: List<Note>)
    @Query("DELETE FROM notes") suspend fun clear()
}

data class NoteTitle(val id: Long, val title: String)

@Dao
interface AttachmentDao {
    @Query("SELECT * FROM attachments WHERE noteId = :noteId ORDER BY created DESC") fun forNote(noteId: Long): Flow<List<Attachment>>
    @Query("SELECT * FROM attachments ORDER BY created DESC") fun all(): Flow<List<Attachment>>
    @Query("SELECT * FROM attachments") suspend fun list(): List<Attachment>
    @Query("SELECT * FROM attachments WHERE id = :id") suspend fun get(id: Long): Attachment?
    @Insert suspend fun insert(a: Attachment): Long
    @Update suspend fun update(a: Attachment)
    @Delete suspend fun delete(a: Attachment)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putAll(a: List<Attachment>)
    @Query("DELETE FROM attachments") suspend fun clear()
}

@Dao
interface CardDao {
    @Query("SELECT * FROM cards ORDER BY created DESC") fun all(): Flow<List<Flashcard>>
    @Query("SELECT * FROM cards") suspend fun list(): List<Flashcard>
    @Query("SELECT * FROM cards WHERE due <= :day ORDER BY due, ease LIMIT 500") suspend fun due(day: Long): List<Flashcard>
    @Query("SELECT COUNT(*) FROM cards WHERE due <= :day") fun dueCount(day: Long): Flow<Int>
    @Query("SELECT COUNT(*) FROM cards WHERE due <= :day") suspend fun dueNow(day: Long): Int
    @Query("SELECT * FROM cards WHERE noteId = :noteId") fun forNote(noteId: Long): Flow<List<Flashcard>>
    @Insert suspend fun insert(c: Flashcard): Long
    @Update suspend fun update(c: Flashcard)
    @Delete suspend fun delete(c: Flashcard)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putAll(c: List<Flashcard>)
    @Query("DELETE FROM cards") suspend fun clear()
}

@Dao
interface ExamDao {
    @Query("SELECT * FROM exams ORDER BY date DESC") fun all(): Flow<List<Exam>>
    @Query("SELECT * FROM exams") suspend fun list(): List<Exam>
    @Query("SELECT * FROM exams WHERE id = :id") suspend fun get(id: Long): Exam?
    @Query("SELECT * FROM exams WHERE date >= :day ORDER BY date ASC") suspend fun upcoming(day: Long): List<Exam>
    @Query("SELECT * FROM exams WHERE date >= :day ORDER BY date ASC LIMIT 1") fun next(day: Long): Flow<Exam?>
    @Query("SELECT * FROM exams WHERE lower(name) = lower(:name) LIMIT 1") suspend fun byName(name: String): Exam?
    @Insert suspend fun insert(e: Exam): Long
    @Update suspend fun update(e: Exam)
    @Delete suspend fun delete(e: Exam)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putAll(e: List<Exam>)
    @Query("DELETE FROM exams") suspend fun clear()

    @Query("SELECT * FROM results WHERE examId = :examId ORDER BY subject, chapter") fun results(examId: Long): Flow<List<ExamResult>>
    @Query("SELECT * FROM results") fun allResults(): Flow<List<ExamResult>>
    @Query("SELECT * FROM results") suspend fun resultList(): List<ExamResult>
    @Insert suspend fun insertResult(r: ExamResult): Long
    @Update suspend fun updateResult(r: ExamResult)
    @Delete suspend fun deleteResult(r: ExamResult)
    @Query("DELETE FROM results WHERE examId = :examId") suspend fun deleteResultsOf(examId: Long)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putResults(r: List<ExamResult>)
    @Query("DELETE FROM results") suspend fun clearResults()

    @Query("SELECT subject, chapter, 100.0 * SUM(marks) / SUM(maxMarks) AS pct, COUNT(*) AS n FROM results WHERE chapter != '' AND maxMarks > 0 GROUP BY lower(subject), lower(chapter) ORDER BY pct ASC")
    fun chapterScores(): Flow<List<ChapterScore>>

    @Query("SELECT subject, chapter, 100.0 * SUM(marks) / SUM(maxMarks) AS pct, COUNT(*) AS n FROM results WHERE chapter != '' AND maxMarks > 0 GROUP BY lower(subject), lower(chapter) ORDER BY pct ASC")
    suspend fun chapterScoreList(): List<ChapterScore>

    @Query("SELECT subject, 100.0 * SUM(marks) / SUM(maxMarks) AS pct, COUNT(*) AS n FROM results WHERE maxMarks > 0 GROUP BY lower(subject) ORDER BY pct ASC")
    fun subjectScores(): Flow<List<SubjectScore>>

    @Query("SELECT examId, 100.0 * SUM(marks) / SUM(maxMarks) AS pct FROM results WHERE maxMarks > 0 GROUP BY examId")
    fun examScores(): Flow<List<ExamScore>>

    @Query("SELECT results.* FROM results JOIN results_fts ON results.id = results_fts.rowid WHERE results_fts MATCH :q LIMIT 100")
    suspend fun searchResults(q: String): List<ExamResult>
}

@Dao
interface DayDao {
    @Query("SELECT * FROM days WHERE day = :day") suspend fun get(day: Long): StudyDay?
    @Query("SELECT * FROM days WHERE day = :day") fun watch(day: Long): Flow<StudyDay?>
    @Query("SELECT * FROM days WHERE day >= :from ORDER BY day") fun since(from: Long): Flow<List<StudyDay>>
    @Query("SELECT * FROM days ORDER BY day DESC") suspend fun list(): List<StudyDay>
    @Query("SELECT * FROM days ORDER BY day DESC") fun all(): Flow<List<StudyDay>>
    @Upsert suspend fun put(d: StudyDay)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putAll(d: List<StudyDay>)
    @Query("DELETE FROM days") suspend fun clear()
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders ORDER BY at") fun all(): Flow<List<Reminder>>
    @Query("SELECT * FROM reminders") suspend fun list(): List<Reminder>
    @Query("SELECT * FROM reminders WHERE id = :id") suspend fun get(id: Long): Reminder?
    @Insert suspend fun insert(r: Reminder): Long
    @Update suspend fun update(r: Reminder)
    @Delete suspend fun delete(r: Reminder)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putAll(r: List<Reminder>)
    @Query("DELETE FROM reminders") suspend fun clear()
}

@Dao
interface PenaltyDao {
    @Query("SELECT * FROM penalties WHERE done = 0 ORDER BY due") fun open(): Flow<List<Penalty>>
    @Query("SELECT * FROM penalties WHERE done = 0 ORDER BY due") suspend fun openList(): List<Penalty>
    @Query("SELECT * FROM penalties ORDER BY created DESC") suspend fun list(): List<Penalty>
    @Insert suspend fun insert(p: Penalty): Long
    @Update suspend fun update(p: Penalty)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putAll(p: List<Penalty>)
    @Query("DELETE FROM penalties") suspend fun clear()
}

@Dao
interface TeacherDao {
    @Query("SELECT * FROM teacher ORDER BY id") fun all(): Flow<List<TeacherMsg>>
    @Query("SELECT * FROM (SELECT * FROM teacher WHERE role != 'tool' ORDER BY id DESC LIMIT :n) ORDER BY id") suspend fun recent(n: Int): List<TeacherMsg>
    @Insert suspend fun insert(m: TeacherMsg): Long
    @Query("DELETE FROM teacher") suspend fun clear()
}

@Dao
interface FocusDao {
    @Query("SELECT * FROM focus ORDER BY start DESC") suspend fun list(): List<FocusLog>
    @Query("SELECT COALESCE(SUM(minutes),0) FROM focus WHERE start >= :from") suspend fun minutesSince(from: Long): Int
    @Insert suspend fun insert(f: FocusLog): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putAll(f: List<FocusLog>)
    @Query("DELETE FROM focus") suspend fun clear()
}

@Database(
    entities = [Note::class, NoteFts::class, Attachment::class, Flashcard::class, Exam::class, ExamResult::class, ExamResultFts::class,
        StudyDay::class, Reminder::class, Penalty::class, TeacherMsg::class, FocusLog::class],
    version = 1, exportSchema = false,
)
abstract class StudyDb : RoomDatabase() {
    abstract fun notes(): NoteDao
    abstract fun attachments(): AttachmentDao
    abstract fun cards(): CardDao
    abstract fun exams(): ExamDao
    abstract fun days(): DayDao
    abstract fun reminders(): ReminderDao
    abstract fun penalties(): PenaltyDao
    abstract fun teacher(): TeacherDao
    abstract fun focus(): FocusDao

    companion object {
        @Volatile private var inst: StudyDb? = null
        fun get(ctx: Context): StudyDb = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(ctx.applicationContext, StudyDb::class.java, "study.db").build().also { inst = it }
        }
    }
}
