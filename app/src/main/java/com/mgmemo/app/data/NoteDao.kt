package com.mgmemo.app.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface NoteDao {

    @Query("SELECT * FROM notes ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<Note>>

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun getById(id: Long): Note?

    @Query(
        "SELECT * FROM notes WHERE title LIKE '%' || :query || '%' " +
            "OR content LIKE '%' || :query || '%' ORDER BY updatedAt DESC"
    )
    fun search(query: String): Flow<List<Note>>

    @Insert
    suspend fun insert(note: Note): Long

    @Update
    suspend fun update(note: Note)

    @Delete
    suspend fun delete(note: Note)

    @Query("SELECT COUNT(*) FROM notes")
    suspend fun count(): Int

    @Query("SELECT * FROM notes ORDER BY updatedAt DESC LIMIT :limit")
    suspend fun getRecent(limit: Int): List<Note>

    /** AI 分类 / 标签建议需要一次性读取全部笔记 */
    @Query("SELECT * FROM notes ORDER BY updatedAt DESC")
    suspend fun getAll(): List<Note>

    /** 仅更新摘要（AI 摘要持久化） */
    @Query("UPDATE notes SET summary = :summary, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateSummary(id: Long, summary: String, updatedAt: Long)

    /** 仅更新标签 */
    @Query("UPDATE notes SET tags = :tags, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateTags(id: Long, tags: String, updatedAt: Long)

    /** 仅更新标题（AI 起标题 / 手动改标题） */
    @Query("UPDATE notes SET title = :title, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateTitle(id: Long, title: String, updatedAt: Long)

    /** 清空全部笔记（覆盖导入时使用） */
    @Query("DELETE FROM notes")
    suspend fun deleteAll()

    /** 置顶 / 取消置顶（不改 updatedAt，保持原有时间序） */
    @Query("UPDATE notes SET pinned = :pinned WHERE id = :id")
    suspend fun updatePinned(id: Long, pinned: Boolean)

    /** 星标 / 取消星标（不改 updatedAt） */
    @Query("UPDATE notes SET starred = :starred WHERE id = :id")
    suspend fun updateStarred(id: Long, starred: Boolean)

    /** 星标笔记（小部件与「星标」筛选使用） */
    @Query("SELECT * FROM notes WHERE starred = 1 ORDER BY pinned DESC, updatedAt DESC")
    suspend fun getStarred(): List<Note>
}
