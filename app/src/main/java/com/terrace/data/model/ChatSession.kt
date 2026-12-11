package com.terrace.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 本地对话会话。对话历史仅存本地 SQLite，用于在安卓端查看。
 */
@Entity(tableName = "sessions")
data class ChatSession(
    @PrimaryKey
    val id: String,
    val title: String = "新对话",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val messageCount: Int = 0,
    /** 首条消息是否已用 -n 通知服务端新建会话 */
    val serverStarted: Boolean = false,
    /**
     * 服务端会话 id（来自 SSE 的 `session` 事件）。
     *
     * 拿到之后后续消息都用 `args: ["-s", id]` 指认它，而不是靠服务端的「当前会话」——
     * 那个是全局的，手机和电脑同时用会互相把上下文顶掉。
     */
    val serverSessionId: String = "",
    // 服务端 usage 事件累计的用量
    val totalHit: Int = 0,
    val totalMiss: Int = 0,
    val totalOut: Int = 0,
    val totalCost: Double = 0.0,
    val model: String = "",
    val balance: String = "",
    val symbol: String = "¥",
    // 最近一次 usage 的上下文占用（服务端带了 context_* 才有值，旧版服务端为 0）
    val contextUsed: Int = 0,
    val contextLimit: Int = 0,
    val contextPercent: Double = 0.0
)
