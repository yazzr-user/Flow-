package com.example

import com.example.sonicflow.data.db.ExecutionLogDao
import com.example.sonicflow.data.db.ExecutionLogEntity
import com.example.sonicflow.data.db.WorkflowDao
import com.example.sonicflow.data.db.WorkflowEntity
import com.example.sonicflow.data.repository.WorkflowRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class InMemoryWorkflowDao : WorkflowDao {
    private val store = MutableStateFlow<Map<String, WorkflowEntity>>(emptyMap())

    override fun observeAllWorkflows(): Flow<List<WorkflowEntity>> =
        store.map { it.values.sortedByDescending { e -> e.updatedAt } }

    override suspend fun getAllWorkflowsOnce(): List<WorkflowEntity> =
        store.value.values.sortedByDescending { it.updatedAt }

    override suspend fun getWorkflowById(id: String): WorkflowEntity? = store.value[id]

    override suspend fun upsertWorkflow(entity: WorkflowEntity) {
        store.value = store.value + (entity.id to entity)
    }

    override suspend fun setWorkflowEnabled(id: String, enabled: Boolean, updatedAt: Long) {
        val current = store.value[id] ?: return
        store.value = store.value + (id to current.copy(enabled = enabled, updatedAt = updatedAt))
    }

    override suspend fun recordWorkflowRun(id: String, lastRunAt: Long) {
        val current = store.value[id] ?: return
        store.value = store.value + (id to current.copy(lastRunAt = lastRunAt, runCount = current.runCount + 1))
    }

    override suspend fun deleteWorkflow(id: String) {
        store.value = store.value - id
    }

    override suspend fun countWorkflows(): Int = store.value.size
}

class InMemoryExecutionLogDao : ExecutionLogDao {
    private val logs = MutableStateFlow<List<ExecutionLogEntity>>(emptyList())
    private var nextId = 1L

    override fun observeRecentLogs(limit: Int): Flow<List<ExecutionLogEntity>> =
        logs.map { it.take(limit) }

    override fun observeLogsForWorkflow(workflowId: String, limit: Int): Flow<List<ExecutionLogEntity>> =
        logs.map { list -> list.filter { it.workflowId == workflowId }.take(limit) }

    override suspend fun insertLog(log: ExecutionLogEntity) {
        logs.value = listOf(log.copy(id = nextId++)) + logs.value
    }

    override suspend fun clearLogs() {
        logs.value = emptyList()
    }

    override suspend fun pruneOldLogs(keepCount: Int) {
        logs.value = logs.value.take(keepCount)
    }
}

class ExampleRobolectricTest {

    private lateinit var repository: WorkflowRepository

    @Before
    fun setUp() {
        repository = WorkflowRepository(InMemoryWorkflowDao(), InMemoryExecutionLogDao())
    }

    @Test
    fun `workflow save restore duplicate and JSON import export roundtrip`() = runTest {
        repository.ensureSeeded()
        val seeded = repository.getAllWorkflowsOnce()
        assertTrue(seeded.size >= 2)

        val fareFlow = repository.getWorkflow("example_offer_50_pellamedu")
        assertNotNull(fareFlow)
        assertEquals("Offer Match: ₹50 + Pellamedu", fareFlow!!.name)

        val duplicated = repository.duplicateWorkflow(fareFlow.id)
        assertNotNull(duplicated)
        assertTrue(duplicated!!.name.contains("(Copy)"))

        val json = repository.exportWorkflowJson(fareFlow.id)
        assertNotNull(json)
        val imported = repository.importWorkflowJson(json!!)
        assertTrue(imported.isSuccess)
        assertEquals(fareFlow.blocks.size, imported.getOrThrow().blocks.size)
    }
}
