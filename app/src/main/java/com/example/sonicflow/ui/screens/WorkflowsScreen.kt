package com.example.sonicflow.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.sonicflow.data.repository.WorkflowSummary
import com.example.sonicflow.model.WorkflowDefinition
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun WorkflowsScreen(
    workflows: List<WorkflowSummary>,
    activeWorkflowId: String,
    onCreateNew: () -> Unit,
    onEditWorkflow: (WorkflowDefinition) -> Unit,
    onSelectAsActive: (String) -> Unit,
    onToggleEnabled: (String, Boolean) -> Unit,
    onDuplicate: (String) -> Unit,
    onDelete: (String) -> Unit,
    onExportJson: (WorkflowDefinition) -> Unit,
    onImportJson: () -> Unit,
    onRestoreExamples: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    val filtered = remember(workflows, search) {
        if (search.isBlank()) workflows
        else workflows.filter {
            it.definition.name.contains(search, ignoreCase = true) ||
                it.definition.description.contains(search, ignoreCase = true)
        }
    }
    val dateFormat = remember { SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onCreateNew,
                    modifier = Modifier.weight(1f).testTag("create_workflow_button")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("New Flow")
                }
                OutlinedButton(
                    onClick = onImportJson,
                    modifier = Modifier.weight(1f).testTag("import_workflow_button")
                ) {
                    Icon(Icons.Filled.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Import JSON")
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Search saved workflows...") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                IconButton(onClick = onRestoreExamples) {
                    Icon(Icons.Filled.Restore, contentDescription = "Restore example workflows")
                }
            }
        }

        items(filtered, key = { it.definition.id }) { summary ->
            val wf = summary.definition
            val isActive = wf.id == activeWorkflowId
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectAsActive(wf.id) },
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    width = if (isActive) 1.5.dp else 1.dp,
                    color = if (isActive) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                ),
                shape = MaterialTheme.shapes.medium
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = wf.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (isActive) {
                                    StatusBadge("Active", MaterialTheme.colorScheme.primary)
                                }
                            }
                            if (wf.description.isNotBlank()) {
                                Text(
                                    text = wf.description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Switch(
                            checked = wf.enabled,
                            onCheckedChange = { en -> onToggleEnabled(wf.id, en) }
                        )
                    }

                    Text(
                        text = "${wf.blocks.size} blocks • ${wf.connections.size} links • Target: ${wf.targetAppName} • Runs: ${summary.runCount}" +
                            (summary.lastRunAt?.let { " • Last: ${dateFormat.format(Date(it))}" } ?: ""),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { onEditWorkflow(wf) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Edit Graph")
                        }

                        Row {
                            IconButton(onClick = { onDuplicate(wf.id) }) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = "Duplicate workflow")
                            }
                            IconButton(onClick = { onExportJson(wf) }) {
                                Icon(Icons.Filled.FileDownload, contentDescription = "Export workflow JSON")
                            }
                            IconButton(onClick = { onDelete(wf.id) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete workflow", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
}
