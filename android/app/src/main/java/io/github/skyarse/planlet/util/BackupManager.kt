package io.github.skyarse.planlet.util

import io.github.skyarse.planlet.caldav.VtodoCodec
import io.github.skyarse.planlet.data.LocalIds
import io.github.skyarse.planlet.data.ProjectEntity
import io.github.skyarse.planlet.data.SectionEntity
import io.github.skyarse.planlet.data.TaskEntity
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

data class BackupPayload(
    val projects: List<ProjectEntity>,
    val sections: List<SectionEntity>,
    val tasks: List<TaskEntity>
)

/**
 * Exports and imports Planlet Android projects, sections, and tasks as clean UTF-8 JSON.
 * Imported items are created as local projects/tasks so they never clobber live CalDAV state.
 */
object BackupManager {
    private const val FORMAT_VERSION = 1

    fun exportToJson(
        projects: List<ProjectEntity>,
        sections: List<SectionEntity>,
        tasks: List<TaskEntity>
    ): String {
        val root = JSONObject()
        root.put("formatVersion", FORMAT_VERSION)
        root.put("exportedAtEpochMs", System.currentTimeMillis())

        val projArr = JSONArray()
        for (p in projects) {
            projArr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("description", p.description)
                    put("emoji", p.emoji)
                    put("colorHex", p.colorHex)
                    put("isLocal", p.isLocal)
                    put("sortOrder", p.sortOrder)
                }
            )
        }
        root.put("projects", projArr)

        val secArr = JSONArray()
        for (s in sections) {
            secArr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("projectId", s.projectId)
                    put("name", s.name)
                    put("sortOrder", s.sortOrder)
                }
            )
        }
        root.put("sections", secArr)

        val taskArr = JSONArray()
        for (t in tasks) {
            taskArr.put(
                JSONObject().apply {
                    put("id", t.id)
                    put("projectId", t.projectId)
                    put("sectionId", t.sectionId ?: JSONObject.NULL)
                    put("parentId", t.parentId ?: JSONObject.NULL)
                    put("title", t.title)
                    put("description", t.description)
                    put("dueDateIso", t.dueDateIso ?: JSONObject.NULL)
                    put("dueEpochMs", t.dueEpochMs ?: JSONObject.NULL)
                    put("dueHasTime", t.dueHasTime)
                    put("priority", t.priority)
                    put("checked", t.checked)
                    put("completedAtEpochMs", t.completedAtEpochMs ?: JSONObject.NULL)
                    put("pinned", t.pinned)
                    put("labelsCsv", t.labelsCsv)
                    put("rrule", t.rrule)
                    put("reminderMinutesBefore", t.reminderMinutesBefore ?: JSONObject.NULL)
                    put("sortOrder", t.sortOrder)
                    put("createdAtEpochMs", t.createdAtEpochMs)
                }
            )
        }
        root.put("tasks", taskArr)
        return root.toString(2)
    }

    fun parseBackupForLocalImport(json: String): BackupPayload {
        val root = JSONObject(json)
        require(root.opt("formatVersion") == FORMAT_VERSION)
        val projectIdMap = LinkedHashMap<String, String>()
        val sectionIdMap = LinkedHashMap<String, String>()
        val taskIdMap = LinkedHashMap<String, String>()

        val projects = mutableListOf<ProjectEntity>()
        val projArr = root.getJSONArray("projects")
        for (i in 0 until projArr.length()) {
            val obj = projArr.getJSONObject(i)
            val oldId = obj.optString("id")
            require(oldId.isNotBlank() && oldId !in projectIdMap && obj.opt("name") is String)
            if (oldId == LocalIds.INBOX_PROJECT_ID) {
                projectIdMap[oldId] = LocalIds.INBOX_PROJECT_ID
                continue
            }
            val newId = "local_${UUID.randomUUID()}"
            projectIdMap[oldId] = newId
            projects.add(
                ProjectEntity(
                    id = newId,
                    accountId = null,
                    name = obj.optString("name", "Imported"),
                    description = obj.optString("description", ""),
                    emoji = obj.optString("emoji", ""),
                    colorHex = obj.optString("colorHex", ""),
                    isLocal = true,
                    sortOrder = obj.optInt("sortOrder", i)
                )
            )
        }

        val sections = mutableListOf<SectionEntity>()
        val secArr = root.getJSONArray("sections")
        for (i in 0 until secArr.length()) {
            val obj = secArr.getJSONObject(i)
            val oldId = obj.optString("id")
            require(oldId.isNotBlank() && oldId !in sectionIdMap && obj.opt("name") is String)
            val mappedProj = requireNotNull(projectIdMap[obj.optString("projectId")])
            val newId = UUID.randomUUID().toString()
            sectionIdMap[oldId] = newId
            sections.add(
                SectionEntity(
                    id = newId,
                    projectId = mappedProj,
                    name = obj.optString("name", "Section"),
                    sortOrder = obj.optInt("sortOrder", i)
                )
            )
        }

        val taskArr = root.getJSONArray("tasks")
        for (i in 0 until taskArr.length()) {
            val oldId = taskArr.getJSONObject(i).optString("id")
            require(oldId.isNotBlank() && oldId !in taskIdMap)
            taskIdMap[oldId] = UUID.randomUUID().toString()
        }

        val tasks = mutableListOf<TaskEntity>()
        for (i in 0 until taskArr.length()) {
            val obj = taskArr.getJSONObject(i)
            val oldId = obj.optString("id")
            require(obj.opt("title") is String)
            val newId = taskIdMap.getValue(oldId)
            val mappedProj = requireNotNull(projectIdMap[obj.optString("projectId")])
            val mappedSec = obj.optString("sectionId").takeIf { it.isNotBlank() && it != "null" }?.let { requireNotNull(sectionIdMap[it]) }
            val mappedParent = obj.optString("parentId").takeIf { it.isNotBlank() && it != "null" }?.let { requireNotNull(taskIdMap[it]) }
            val rawDueDateIso = obj.optString("dueDateIso").takeIf { it.isNotBlank() && it != "null" }
            val validDueDateIso = rawDueDateIso?.takeIf { runCatching { LocalDate.parse(it) }.isSuccess }
            tasks.add(
                TaskEntity(
                    id = newId,
                    projectId = mappedProj,
                    sectionId = mappedSec,
                    parentId = mappedParent,
                    title = obj.optString("title", ""),
                    description = obj.optString("description", ""),
                    dueDateIso = validDueDateIso,
                    dueEpochMs = if (validDueDateIso == null || obj.isNull("dueEpochMs")) null else obj.optLong("dueEpochMs"),
                    dueHasTime = validDueDateIso != null && obj.optBoolean("dueHasTime", false),
                    priority = obj.optInt("priority", VtodoCodec.PRIORITY_4),
                    checked = obj.optBoolean("checked", false),
                    completedAtEpochMs = if (obj.isNull("completedAtEpochMs")) null else obj.optLong("completedAtEpochMs"),
                    pinned = obj.optBoolean("pinned", false),
                    labelsCsv = obj.optString("labelsCsv", ""),
                    rrule = obj.optString("rrule", ""),
                    reminderMinutesBefore = if (obj.isNull("reminderMinutesBefore")) null else obj.optInt("reminderMinutesBefore"),
                    sortOrder = obj.optInt("sortOrder", i),
                    createdAtEpochMs = obj.optLong("createdAtEpochMs", System.currentTimeMillis())
                )
            )
        }
        val parents = tasks.associate { it.id to it.parentId }
        val checked = mutableSetOf<String>()
        for (task in tasks) {
            var id: String? = task.id
            val path = mutableSetOf<String>()
            while (id != null && id !in checked) {
                require(path.add(id))
                id = parents[id]
            }
            checked.addAll(path)
        }
        return BackupPayload(projects = projects, sections = sections, tasks = tasks)
    }
}
