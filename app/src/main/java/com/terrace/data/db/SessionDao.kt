package com.terrace.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.terrace.data.model.ChatSession
import kotlinx.coroutines.flow.Flow

@Dao
interface SessionDao {

    @Query("SELECT * FROM sessions ORDER BY updatedAt DESC")
    fun getAllSessions(): Flow<List<ChatSession>>

    @Query("SELECT * FROM sessions WHERE id = :id")
    suspend fun getSession(id: String): ChatSession?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: ChatSession)

    @Query("UPDATE sessions SET updatedAt = :updatedAt, messageCount = :count WHERE id = :id")
    suspend fun updateStats(id: String, updatedAt: Long, count: Int)

    @Query("UPDATE sessions SET title = :title WHERE id = :id")
    suspend fun updateTitle(id: String, title: String)

    @Query("UPDATE sessions SET serverStarted = :started WHERE id = :id")
    suspend fun setServerStarted(id: String, started: Boolean)

    /**
     * 记下服务端会话 id：来自 SSE 的 `session` 事件（action=new/resume/saved）。
     * 后续消息用 `args: ["-s", id]` 指认它，不再依赖服务端全局的「当前会话」。
     */
    @Query("UPDATE sessions SET serverSessionId = :serverSessionId WHERE id = :id")
    suspend fun setServerSession(id: String, serverSessionId: String)

    /** 服务端会话已失效（换机器 / 清库）：清掉 id，下次重新用 -n 开 */
    @Query("UPDATE sessions SET serverSessionId = '' WHERE id = :id")
    suspend fun clearServerSession(id: String)

    /** 上下文水位：usage 事件带 context_* 时写入（旧版服务端不带，保持 0） */
    @Query(
        "UPDATE sessions SET contextUsed = :used, contextLimit = :limit, " +
            "contextPercent = :percent WHERE id = :id"
    )
    suspend fun setContext(id: String, used: Int, limit: Int, percent: Double)

    @Query(
        "UPDATE sessions SET totalHit = totalHit + :hit, totalMiss = totalMiss + :miss, " +
            "totalOut = totalOut + :out, totalCost = totalCost + :cost, " +
            "model = :model, balance = :balance, symbol = :symbol WHERE id = :id"
    )
    suspend fun addUsage(
        id: String,
        hit: Int,
        miss: Int,
        out: Int,
        cost: Double,
        model: String,
        balance: String,
        symbol: String
    )

    @Query("DELETE FROM sessions WHERE id = :id")
    suspend fun deleteById(id: String)
}
