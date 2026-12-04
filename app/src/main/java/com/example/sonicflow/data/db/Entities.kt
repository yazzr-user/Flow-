package com.example.sonicflow.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "workflows")
data class WorkflowEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val targetPackageName: String,
    val targetAppName: String,
    val enabled: Boolean,
    val graphJson: String,
    val createdAt: Long,
    val updatedAt: Long,
    val lastRunAt: Long? = null,
    val runCount: Int = 0
)

@Entity(tableName = "execution_logs")
data class ExecutionLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val workflowId: String,
    val workflowName: String,
    val blockId: String,
    val blockLabel: String,
    val status: String, // SUCCESS, FAILED, SKIPPED, TEST_SIMULATED, STOPPED
    val message: String,
    val durationMs: Long,
    val timestamp: Long = System.currentTimeMillis()
)
