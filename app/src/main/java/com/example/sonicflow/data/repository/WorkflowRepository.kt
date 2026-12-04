package com.example.sonicflow.data.repository

import com.example.sonicflow.data.db.ExecutionLogDao
import com.example.sonicflow.data.db.ExecutionLogEntity
import com.example.sonicflow.data.db.WorkflowDao
import com.example.sonicflow.data.db.WorkflowEntity
import com.example.sonicflow.model.WorkflowDefinition
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

data class WorkflowSummary(
    val definition: WorkflowDefinition,
    val lastRunAt: Long?,
    val runCount: Int
)

class WorkflowRepository(
    private val workflowDao: WorkflowDao,
    private val executionLogDao: ExecutionLogDao
) {
    val workflows: Flow<List<WorkflowSummary>> = workflowDao.observeAllWorkflows().map { list ->
        list.mapNotNull { entity ->
            JsonWorkflowSerializer.decode(entity.graphJson).getOrNull()?.let { def ->
                WorkflowSummary(
                    definition = def.copy(
                        id = entity.id,
                        name = entity.name,
                        description = entity.description,
                        targetPackageName = entity.targetPackageName,
                        targetAppName = entity.targetAppName,
                        enabled = entity.enabled,
                        createdAt = entity.createdAt,
                        updatedAt = entity.updatedAt
                    ),
                    lastRunAt = entity.lastRunAt,
                    runCount = entity.runCount
                )
            }
        }
    }

    val recentLogs: Flow<List<ExecutionLogEntity>> = executionLogDao.observeRecentLogs(250)

    suspend fun ensureSeeded() {
        if (workflowDao.countWorkflows() == 0) {
            ExampleWorkflows.allSeeded().forEach { saveWorkflow(it) }
        }
    }

    suspend fun getWorkflow(id: String): WorkflowDefinition? {
        val entity = workflowDao.getWorkflowById(id) ?: return null
        return JsonWorkflowSerializer.decode(entity.graphJson).getOrNull()?.copy(
            id = entity.id,
            name = entity.name,
            description = entity.description,
            targetPackageName = entity.targetPackageName,
            targetAppName = entity.targetAppName,
            enabled = entity.enabled,
            createdAt = entity.createdAt,
            updatedAt = entity.updatedAt
        )
    }

    suspend fun getAllWorkflowsOnce(): List<WorkflowDefinition> {
        return workflowDao.getAllWorkflowsOnce().mapNotNull { entity ->
            JsonWorkflowSerializer.decode(entity.graphJson).getOrNull()?.copy(
                id = entity.id,
                name = entity.name,
                description = entity.description,
                targetPackageName = entity.targetPackageName,
                targetAppName = entity.targetAppName,
                enabled = entity.enabled,
                createdAt = entity.createdAt,
                updatedAt = entity.updatedAt
            )
        }
    }

    suspend fun saveWorkflow(workflow: WorkflowDefinition) {
        val now = System.currentTimeMillis()
        val updated = workflow.copy(updatedAt = now)
        val existing = workflowDao.getWorkflowById(updated.id)
        val entity = WorkflowEntity(
            id = updated.id,
            name = updated.name.ifBlank { "Untitled Flow" },
            description = updated.description,
            targetPackageName = updated.targetPackageName,
            targetAppName = updated.targetAppName.ifBlank { "Any Active App" },
            enabled = updated.enabled,
            graphJson = JsonWorkflowSerializer.encode(updated),
            createdAt = updated.createdAt,
            updatedAt = now,
            lastRunAt = existing?.lastRunAt,
            runCount = existing?.runCount ?: 0
        )
        workflowDao.upsertWorkflow(entity)
    }

    suspend fun duplicateWorkflow(id: String): WorkflowDefinition? {
        val source = getWorkflow(id) ?: return null
        val now = System.currentTimeMillis()
        val copy = source.copy(
            id = "wf_${UUID.randomUUID().toString().take(8)}",
            name = "${source.name} (Copy)",
            createdAt = now,
            updatedAt = now
        )
        saveWorkflow(copy)
        return copy
    }

    suspend fun setEnabled(id: String, enabled: Boolean) {
        workflowDao.setWorkflowEnabled(id, enabled, System.currentTimeMillis())
    }

    suspend fun deleteWorkflow(id: String) {
        workflowDao.deleteWorkflow(id)
    }

    suspend fun exportWorkflowJson(id: String): String? {
        val def = getWorkflow(id) ?: return null
        return JsonWorkflowSerializer.encode(def)
    }

    suspend fun importWorkflowJson(rawJson: String): Result<WorkflowDefinition> {
        return JsonWorkflowSerializer.decode(rawJson).mapCatching { parsed ->
            val now = System.currentTimeMillis()
            val imported = parsed.copy(
                id = "wf_${UUID.randomUUID().toString().take(8)}",
                createdAt = now,
                updatedAt = now
            )
            saveWorkflow(imported)
            imported
        }
    }

    suspend fun recordRun(workflowId: String) {
        workflowDao.recordWorkflowRun(workflowId, System.currentTimeMillis())
    }

    suspend fun logStep(
        workflowId: String,
        workflowName: String,
        blockId: String,
        blockLabel: String,
        status: String,
        message: String,
        durationMs: Long
    ) {
        executionLogDao.insertLog(
            ExecutionLogEntity(
                workflowId = workflowId,
                workflowName = workflowName,
                blockId = blockId,
                blockLabel = blockLabel,
                status = status,
                message = message,
                durationMs = durationMs
            )
        )
        executionLogDao.pruneOldLogs(500)
    }

    suspend fun clearLogs() {
        executionLogDao.clearLogs()
    }
}
