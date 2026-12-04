package com.example.sonicflow.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkflowDao {
    @Query("SELECT * FROM workflows ORDER BY updatedAt DESC")
    fun observeAllWorkflows(): Flow<List<WorkflowEntity>>

    @Query("SELECT * FROM workflows ORDER BY updatedAt DESC")
    suspend fun getAllWorkflowsOnce(): List<WorkflowEntity>

    @Query("SELECT * FROM workflows WHERE id = :id LIMIT 1")
    suspend fun getWorkflowById(id: String): WorkflowEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWorkflow(entity: WorkflowEntity)

    @Query("UPDATE workflows SET enabled = :enabled, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setWorkflowEnabled(id: String, enabled: Boolean, updatedAt: Long)

    @Query("UPDATE workflows SET lastRunAt = :lastRunAt, runCount = runCount + 1 WHERE id = :id")
    suspend fun recordWorkflowRun(id: String, lastRunAt: Long)

    @Query("DELETE FROM workflows WHERE id = :id")
    suspend fun deleteWorkflow(id: String)

    @Query("SELECT COUNT(*) FROM workflows")
    suspend fun countWorkflows(): Int
}

@Dao
interface ExecutionLogDao {
    @Query("SELECT * FROM execution_logs ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecentLogs(limit: Int = 200): Flow<List<ExecutionLogEntity>>

    @Query("SELECT * FROM execution_logs WHERE workflowId = :workflowId ORDER BY timestamp DESC LIMIT :limit")
    fun observeLogsForWorkflow(workflowId: String, limit: Int = 100): Flow<List<ExecutionLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: ExecutionLogEntity)

    @Query("DELETE FROM execution_logs")
    suspend fun clearLogs()

    @Query("DELETE FROM execution_logs WHERE id NOT IN (SELECT id FROM execution_logs ORDER BY timestamp DESC LIMIT :keepCount)")
    suspend fun pruneOldLogs(keepCount: Int = 500)
}
