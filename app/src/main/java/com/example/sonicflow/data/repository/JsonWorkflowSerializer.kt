package com.example.sonicflow.data.repository

import com.example.sonicflow.model.WorkflowDefinition
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object JsonWorkflowSerializer {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(workflow: WorkflowDefinition): String = json.encodeToString(workflow)

    fun decode(rawJson: String): Result<WorkflowDefinition> = runCatching {
        val parsed = json.decodeFromString<WorkflowDefinition>(rawJson)
        require(parsed.name.isNotBlank()) { "Workflow name cannot be blank" }
        require(parsed.blocks.isNotEmpty()) { "Workflow must contain at least one block" }
        parsed
    }
}
