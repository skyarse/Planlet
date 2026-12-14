package io.github.skyarse.planlet.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.skyarse.planlet.caldav.VtodoCodec

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey val id: String,
    val serverUrl: String,
    val calendarHomeUrl: String,
    val username: String,
    val displayName: String,
    val lastSyncEpochMs: Long = 0L,
    val lastError: String = ""
)

@Entity(
    tableName = "projects",
    indices = [Index("accountId"), Index("calendarUrl")]
)
data class ProjectEntity(
    @PrimaryKey val id: String,
    val accountId: String?,
    val name: String,
    val description: String = "",
    val emoji: String = "",
    val colorHex: String = "",
    val calendarUrl: String = "",
    val syncToken: String = "",
    val sortOrder: Int = 0,
    val isLocal: Boolean = false
)

@Entity(
    tableName = "sections",
    indices = [Index("projectId"), Index("icalUrl")]
)
data class SectionEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val name: String,
    val icalUrl: String = "",
    val etag: String = "",
    val rawVtodo: String = "",
    val sortOrder: Int = 0
)

@Entity(
    tableName = "tasks",
    indices = [
        Index("projectId"),
        Index("sectionId"),
        Index("parentId"),
        Index("dueDateIso"),
        Index("checked"),
        Index("icalUrl")
    ]
)
data class TaskEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val sectionId: String? = null,
    val parentId: String? = null,
    val title: String,
    val description: String = "",
    val dueDateIso: String? = null,
    val dueEpochMs: Long? = null,
    val dueHasTime: Boolean = false,
    val priority: Int = VtodoCodec.PRIORITY_4,
    val checked: Boolean = false,
    val completedAtEpochMs: Long? = null,
    val pinned: Boolean = false,
    val labelsCsv: String = "",
    val rrule: String = "",
    val reminderMinutesBefore: Int? = null,
    val icalUrl: String = "",
    val etag: String = "",
    val rawVtodo: String = "",
    val sortOrder: Int = 0,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
    val pendingSync: Boolean = false
) {
    fun labelsList(): List<String> =
        labelsCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
}

object PendingOpType {
    const val UPSERT_TASK = "UPSERT_TASK"
    const val DELETE_TASK = "DELETE_TASK"
    const val MOVE_TASK = "MOVE_TASK"
    const val UPSERT_SECTION = "UPSERT_SECTION"
    const val DELETE_SECTION = "DELETE_SECTION"
    const val CREATE_PROJECT = "CREATE_PROJECT"
    const val UPDATE_PROJECT = "UPDATE_PROJECT"
    const val DELETE_PROJECT = "DELETE_PROJECT"
}

@Entity(
    tableName = "pending_ops",
    indices = [Index("accountId"), Index("entityId")]
)
data class PendingOpEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val accountId: String,
    val opType: String,
    val entityId: String,
    val targetProjectId: String = "",
    val icalUrl: String = "",
    val etag: String = "",
    val payload: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val retryCount: Int = 0,
    val lastError: String = ""
)

object LocalIds {
    const val INBOX_PROJECT_ID = "local_inbox"
}
