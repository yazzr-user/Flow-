package com.example.sonicflow.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.ControlPointDuplicate
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.sonicflow.model.BlockCategory
import com.example.sonicflow.model.BlockType
import com.example.sonicflow.model.BranchType
import com.example.sonicflow.model.ConditionDataType
import com.example.sonicflow.model.ConditionOperator
import com.example.sonicflow.model.FlowBlock
import com.example.sonicflow.model.NormalizedRegion
import com.example.sonicflow.model.SubConditionRule
import com.example.sonicflow.model.ValidationSeverity
import com.example.sonicflow.ui.FlowEditorState
import com.example.ui.theme.AmberVolt
import com.example.ui.theme.BranchLoopColor
import com.example.ui.theme.BranchNextColor
import com.example.ui.theme.BranchNoColor
import com.example.ui.theme.BranchYesColor
import com.example.ui.theme.EmeraldPulse
import com.example.ui.theme.SonicCyan
import kotlin.math.roundToInt

@Composable
fun FlowBuilderScreen(
    editorState: FlowEditorState,
    onSelectBlock: (String?) -> Unit,
    onMoveBlock: (String, Float, Float) -> Unit,
    onAddBlock: (BlockType) -> Unit,
    onUpdateBlock: (FlowBlock) -> Unit,
    onBeginConnection: (String, BranchType) -> Unit,
    onCancelConnection: () -> Unit,
    onRemoveConnection: (String) -> Unit,
    onCopyBlock: () -> Unit,
    onPasteBlock: () -> Unit,
    onDuplicateBlock: () -> Unit,
    onReorderBlock: (Boolean) -> Unit,
    onDeleteBlock: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onZoomBy: (Float) -> Unit,
    onPanBy: (Float, Float) -> Unit,
    onResetViewport: () -> Unit,
    onSaveWorkflow: () -> Unit,
    onRunWorkflow: (Boolean) -> Unit,
    onUpdateMetadata: (String, String, String, String) -> Unit
) {
    var showPalette by remember { mutableStateOf(false) }
    var editingBlock by remember { mutableStateOf<FlowBlock?>(null) }
    var showValidation by remember { mutableStateOf(false) }
    var showBranchPicker by remember { mutableStateOf(false) }
    var showMetadataEditor by remember { mutableStateOf(false) }

    val workflow = editorState.workflow
    val selectedBlock = workflow.blocks.firstOrNull { it.id == editorState.selectedBlockId }
    val errorCount = editorState.validation?.issues?.count { it.severity == ValidationSeverity.ERROR } ?: 0
    val warnCount = editorState.validation?.issues?.count { it.severity == ValidationSeverity.WARNING } ?: 0

    Column(modifier = Modifier.fillMaxSize()) {
        // Top Studio Toolbar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { showMetadataEditor = true },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = workflow.name,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${workflow.blocks.size} blocks • ${workflow.connections.size} links • Zoom ${(editorState.zoom * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            Icons.Filled.Edit,
                            contentDescription = "Edit workflow details",
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onUndo, enabled = editorState.canUndo) {
                            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
                        }
                        IconButton(onClick = onRedo, enabled = editorState.canRedo) {
                            Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo")
                        }
                        IconButton(
                            onClick = { showValidation = true },
                            modifier = Modifier.testTag("validate_flow_button")
                        ) {
                            Icon(
                                imageVector = if (errorCount > 0) Icons.Filled.Warning else Icons.Filled.CheckCircle,
                                contentDescription = "Validate workflow",
                                tint = when {
                                    errorCount > 0 -> MaterialTheme.colorScheme.error
                                    warnCount > 0 -> AmberVolt
                                    else -> EmeraldPulse
                                }
                            )
                        }
                        IconButton(
                            onClick = onSaveWorkflow,
                            modifier = Modifier.testTag("save_flow_button")
                        ) {
                            Icon(Icons.Filled.Save, contentDescription = "Save workflow", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { showPalette = true },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .height(38.dp)
                            .testTag("add_block_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add Block")
                    }
                    OutlinedButton(
                        onClick = { onRunWorkflow(true) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .height(38.dp)
                            .testTag("run_test_mode_button")
                    ) {
                        Icon(Icons.Filled.BugReport, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Test Run")
                    }
                    Button(
                        onClick = { onRunWorkflow(false) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .height(38.dp)
                            .testTag("run_live_flow_button")
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Run Live")
                    }
                    IconButton(onClick = { onZoomBy(1.15f) }) {
                        Icon(Icons.Filled.ZoomIn, contentDescription = "Zoom in")
                    }
                    IconButton(onClick = { onZoomBy(0.85f) }) {
                        Icon(Icons.Filled.ZoomOut, contentDescription = "Zoom out")
                    }
                    TextButton(onClick = onResetViewport) {
                        Text("Reset View")
                    }
                }
            }
        }

        // Status / Connecting Banner
        val banner = editorState.statusBanner
        if (banner != null || editorState.connectingFromBlockId != null) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = banner ?: "Tap target block to connect",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    if (editorState.connectingFromBlockId != null) {
                        TextButton(onClick = onCancelConnection) {
                            Text("Cancel")
                        }
                    }
                }
            }
        }

        // Interactive Drag-and-Drop Canvas
        val density = LocalDensity.current
        val nodeWidthDp = 210.dp
        val nodeHeightDp = 96.dp
        val nodeWidthPx = with(density) { nodeWidthDp.toPx() }
        val nodeHeightPx = with(density) { nodeHeightDp.toPx() }
        val gridLineColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.16f)

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
                .background(MaterialTheme.colorScheme.background)
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        onPanBy(dragAmount.x, dragAmount.y)
                    }
                }
        ) {
            val zoom = editorState.zoom
            val panX = editorState.panX
            val panY = editorState.panY

            // Draw grid + Bezier Connections
            Canvas(modifier = Modifier.fillMaxSize()) {
                val step = 48f * zoom
                var x = (panX % step)
                while (x < size.width) {
                    drawLine(gridLineColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    x += step
                }
                var y = (panY % step)
                while (y < size.height) {
                    drawLine(gridLineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    y += step
                }

                val blocksById = workflow.blocks.associateBy { it.id }
                workflow.connections.forEach { conn ->
                    val from = blocksById[conn.fromBlockId] ?: return@forEach
                    val to = blocksById[conn.toBlockId] ?: return@forEach

                    val start = Offset(
                        x = panX + (from.x * zoom) + (nodeWidthPx * zoom * 0.5f),
                        y = panY + (from.y * zoom) + (nodeHeightPx * zoom)
                    )
                    val end = Offset(
                        x = panX + (to.x * zoom) + (nodeWidthPx * zoom * 0.5f),
                        y = panY + (to.y * zoom)
                    )

                    val lineColor = when (conn.branch) {
                        BranchType.YES -> BranchYesColor
                        BranchType.NO -> BranchNoColor
                        BranchType.LOOP_BODY -> BranchLoopColor
                        BranchType.RETRY_FAIL -> AmberVolt
                        BranchType.NEXT -> BranchNextColor
                    }

                    val controlOffset = ((end.y - start.y).coerceAtLeast(60f)) * 0.5f
                    val path = Path().apply {
                        moveTo(start.x, start.y)
                        cubicTo(
                            start.x, start.y + controlOffset,
                            end.x, end.y - controlOffset,
                            end.x, end.y
                        )
                    }
                    drawPath(path, color = lineColor, style = Stroke(width = 3.5f * zoom))
                    drawCircle(color = lineColor, radius = 6f * zoom, center = end)
                }
            }

            // Draggable Flow Block Nodes
            workflow.blocks.forEach { block ->
                val isSelected = block.id == editorState.selectedBlockId
                val hasIssue = editorState.validation?.issues?.any { it.blockId == block.id } == true
                val categoryColor = when (block.type.category) {
                    BlockCategory.TRIGGER -> EmeraldPulse
                    BlockCategory.CONDITION -> AmberVolt
                    BlockCategory.ACTION -> SonicCyan
                    BlockCategory.FLOW_CONTROL -> Color(0xFFB388FF)
                }

                val screenX = (panX + block.x * zoom).roundToInt()
                val screenY = (panY + block.y * zoom).roundToInt()

                Surface(
                    modifier = Modifier
                        .offset { IntOffset(screenX, screenY) }
                        .width((nodeWidthDp * zoom).coerceIn(130.dp, 310.dp))
                        .height((nodeHeightDp * zoom).coerceIn(66.dp, 150.dp))
                        .pointerInput(block.id) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                onMoveBlock(block.id, dragAmount.x, dragAmount.y)
                            }
                        }
                        .clickable { onSelectBlock(block.id) },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = if (isSelected) 8.dp else 2.dp,
                    border = BorderStroke(
                        width = if (isSelected) 2.5.dp else 1.dp,
                        color = when {
                            isSelected -> MaterialTheme.colorScheme.primary
                            hasIssue -> MaterialTheme.colorScheme.error
                            else -> categoryColor.copy(alpha = 0.6f)
                        }
                    ),
                    shadowElevation = if (isSelected) 8.dp else 2.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = block.type.category.name,
                                style = MaterialTheme.typography.labelSmall,
                                color = categoryColor,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = block.type.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = block.label,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val detail = buildBlockPreviewSummary(block)
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Selected Block Contextual Action Bar
        if (selectedBlock != null) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 4.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { editingBlock = selectedBlock },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Configure")
                    }

                    Box {
                        OutlinedButton(
                            onClick = { showBranchPicker = true },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Filled.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Connect")
                        }
                        DropdownMenu(
                            expanded = showBranchPicker,
                            onDismissRequest = { showBranchPicker = false }
                        ) {
                            BranchType.entries.forEach { branch ->
                                DropdownMenuItem(
                                    text = { Text("Connect ${branch.label} branch →") },
                                    onClick = {
                                        showBranchPicker = false
                                        onBeginConnection(selectedBlock.id, branch)
                                    }
                                )
                            }
                        }
                    }

                    IconButton(onClick = onDuplicateBlock, modifier = Modifier.testTag("duplicate_block_button")) {
                        Icon(Icons.Filled.ControlPointDuplicate, contentDescription = "Duplicate block")
                    }
                    IconButton(onClick = { onReorderBlock(true) }, modifier = Modifier.testTag("move_block_up_button")) {
                        Icon(Icons.Filled.ArrowUpward, contentDescription = "Move block earlier")
                    }
                    IconButton(onClick = { onReorderBlock(false) }, modifier = Modifier.testTag("move_block_down_button")) {
                        Icon(Icons.Filled.ArrowDownward, contentDescription = "Move block later")
                    }
                    IconButton(onClick = onCopyBlock) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = "Copy block")
                    }
                    IconButton(onClick = onPasteBlock, enabled = editorState.copiedBlock != null) {
                        Icon(Icons.Filled.ContentPaste, contentDescription = "Paste block")
                    }
                    IconButton(onClick = onDeleteBlock) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete block", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }

    if (showPalette) {
        BlockPaletteSheet(
            onSelectType = { type ->
                onAddBlock(type)
                showPalette = false
            },
            onDismiss = { showPalette = false }
        )
    }

    editingBlock?.let { blk ->
        BlockConfigSheet(
            block = blk,
            allBlocks = workflow.blocks,
            outgoingConnections = workflow.connections.filter { it.fromBlockId == blk.id },
            onSave = { updated ->
                onUpdateBlock(updated)
                editingBlock = null
            },
            onRemoveConnection = onRemoveConnection,
            onDismiss = { editingBlock = null }
        )
    }

    if (showValidation) {
        ValidationSheet(
            issues = editorState.validation?.issues.orEmpty(),
            onFocusBlock = { blockId ->
                onSelectBlock(blockId)
                showValidation = false
            },
            onDismiss = { showValidation = false }
        )
    }

    if (showMetadataEditor) {
        WorkflowMetadataSheet(
            name = workflow.name,
            description = workflow.description,
            targetPkg = workflow.targetPackageName,
            targetApp = workflow.targetAppName,
            onSave = { n, d, p, a ->
                onUpdateMetadata(n, d, p, a)
                showMetadataEditor = false
            },
            onDismiss = { showMetadataEditor = false }
        )
    }
}

private fun buildBlockPreviewSummary(block: FlowBlock): String {
    val cfg = block.config
    return when (block.type.category) {
        BlockCategory.CONDITION -> when {
            block.type == BlockType.AND || block.type == BlockType.OR ->
                "${block.type.displayName} (${cfg.subConditions.size.coerceAtLeast(1)} rules)"
            cfg.textQuery.isNotBlank() ->
                "${cfg.dataType.displayName} ${cfg.conditionOperator.symbol} '${cfg.textQuery}'${if (cfg.requireSameContainer) " [Card]" else ""}"
            cfg.resourceIdQuery.isNotBlank() -> "ID: ${cfg.resourceIdQuery}"
            cfg.regexPattern.isNotBlank() -> "Regex: ${cfg.regexPattern}"
            cfg.conditionOperator == ConditionOperator.NUMBER_BETWEEN || cfg.conditionOperator == ConditionOperator.NUMBER_OUTSIDE_RANGE ->
                "${cfg.dataType.displayName} ${cfg.conditionOperator.symbol} [${cfg.numberA}..${cfg.numberB}]"
            cfg.conditionOperator.symbol in setOf(">", ">=", "<", "<=", "=", "!=") ->
                "${cfg.dataType.displayName} ${cfg.conditionOperator.symbol} ${cfg.numberA}"
            else -> block.type.summary
        }
        BlockCategory.ACTION -> when (block.type) {
            BlockType.CLICK_COORDINATE, BlockType.DOUBLE_CLICK, BlockType.LONG_PRESS ->
                "(${cfg.coordinateX.toInt()}, ${cfg.coordinateY.toInt()}) • ${cfg.durationMs}ms"
            BlockType.CLICK_TEXT, BlockType.CLICK_UI_BUTTON, BlockType.TYPE_TEXT, BlockType.VERIFY_RESULT ->
                "Target: '${cfg.textQuery.ifBlank { cfg.resourceIdQuery.ifBlank { "screen" } }}'"
            BlockType.WAIT -> "Delay ${cfg.delayMs}ms"
            BlockType.SWIPE, BlockType.DRAG_AND_DROP ->
                "(${cfg.coordinateX.toInt()},${cfg.coordinateY.toInt()})→(${cfg.endX.toInt()},${cfg.endY.toInt()})"
            BlockType.SCROLL -> if (cfg.scrollForward) "Scroll Forward" else "Scroll Backward"
            else -> block.type.summary
        }
        BlockCategory.FLOW_CONTROL -> when (block.type) {
            BlockType.LOOP -> if (cfg.unlimited) "Unlimited Loop" else "Repeat ${cfg.repeatCount}x"
            BlockType.RETRY -> "Retry up to ${cfg.retryCount}x"
            BlockType.GOTO -> "Jump → ${cfg.targetBlockId.ifBlank { "unset" }}"
            else -> block.type.summary
        }
        BlockCategory.TRIGGER -> when {
            block.type == BlockType.APP_OPENED -> "App: ${cfg.packageName.ifBlank { "Target App" }}"
            cfg.textQuery.isNotBlank() -> "Query: '${cfg.textQuery}'"
            else -> block.type.summary
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BlockPaletteSheet(
    onSelectType: (BlockType) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedTab by remember { mutableStateOf(0) }
    val categories = BlockCategory.entries
    val currentCategory = categories[selectedTab]
    val itemsForTab = BlockType.entries.filter { it.category == currentCategory }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
            Text(
                "Add Flow Block",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            TabRow(selectedTabIndex = selectedTab) {
                categories.forEachIndexed { idx, cat ->
                    Tab(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        text = { Text(cat.name.replace('_', ' '), maxLines = 1) }
                    )
                }
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(360.dp),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(itemsForTab) { type ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectType(type) },
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(type.displayName, style = MaterialTheme.typography.titleMedium)
                            Text(
                                type.summary,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun BlockConfigSheet(
    block: FlowBlock,
    allBlocks: List<FlowBlock>,
    outgoingConnections: List<com.example.sonicflow.model.FlowConnection>,
    onSave: (FlowBlock) -> Unit,
    onRemoveConnection: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var label by remember(block) { mutableStateOf(block.label) }
    var note by remember(block) { mutableStateOf(block.note) }
    var cfg by remember(block) { mutableStateOf(block.config) }
    var numAText by remember(block) { mutableStateOf(block.config.numberA.toString()) }
    var numBText by remember(block) { mutableStateOf(block.config.numberB.toString()) }

    val showConditionBuilder = block.type.category == BlockCategory.CONDITION ||
        block.type == BlockType.WHILE || block.type == BlockType.WAIT_UNTIL

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Configure ${block.type.displayName}", style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "Close") }
            }

            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text("Block Label") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            // Universal Reusable Condition Builder
            if (showConditionBuilder && block.type != BlockType.ELSE) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Universal Condition Builder", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                        Text("Data Type", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ConditionDataType.entries.forEach { dt ->
                                FilterChip(
                                    selected = cfg.dataType == dt,
                                    onClick = { cfg = cfg.copy(dataType = dt) },
                                    label = { Text(dt.displayName) }
                                )
                            }
                        }

                        Text("Operator", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ConditionOperator.entries.forEach { op ->
                                FilterChip(
                                    selected = cfg.conditionOperator == op,
                                    onClick = { cfg = cfg.copy(conditionOperator = op) },
                                    label = { Text("${op.displayName} (${op.symbol})") }
                                )
                            }
                        }

                        if (cfg.dataType == ConditionDataType.COST_FARE_PRICE) {
                            OutlinedTextField(
                                value = cfg.currencySymbol,
                                onValueChange = { cfg = cfg.copy(currencySymbol = it) },
                                label = { Text("Currency Filter (optional, e.g. ₹, $, Rs)") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                        }

                        if (cfg.dataType == ConditionDataType.UI_ELEMENT_PROPERTY) {
                            Text("UI Property", style = MaterialTheme.typography.labelLarge)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("clickable", "editable", "scrollable", "viewId").forEach { prop ->
                                    FilterChip(
                                        selected = cfg.uiPropertyName.equals(prop, ignoreCase = true),
                                        onClick = { cfg = cfg.copy(uiPropertyName = prop) },
                                        label = { Text(prop) }
                                    )
                                }
                            }
                        }

                        if (cfg.dataType == ConditionDataType.TIME || cfg.dataType == ConditionDataType.DATE) {
                            OutlinedTextField(
                                value = cfg.secondaryText,
                                onValueChange = { cfg = cfg.copy(secondaryText = it) },
                                label = {
                                    Text(if (cfg.dataType == ConditionDataType.TIME) "End Time (HH:mm for Between)" else "End Date (yyyy-MM-dd)")
                                },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                        }
                    }
                }
            }

            if (block.type == BlockType.AND || block.type == BlockType.OR) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Composite Sub-Rules (${cfg.subConditions.size})", style = MaterialTheme.typography.titleMedium)
                            OutlinedButton(
                                onClick = {
                                    val newRule = SubConditionRule(
                                        dataType = cfg.dataType,
                                        operator = cfg.conditionOperator,
                                        value = cfg.textQuery.ifBlank { numAText },
                                        secondaryValue = cfg.secondaryText.ifBlank { numBText },
                                        currencyFilter = cfg.currencySymbol,
                                        caseSensitive = cfg.caseSensitive
                                    )
                                    cfg = cfg.copy(subConditions = cfg.subConditions + newRule)
                                }
                            ) {
                                Text("+ Add Rule")
                            }
                        }
                        cfg.subConditions.forEachIndexed { idx, rule ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${idx + 1}. ${rule.dataType.displayName} ${rule.operator.symbol} '${rule.value}'" +
                                        if (rule.secondaryValue.isNotBlank()) " .. '${rule.secondaryValue}'" else "",
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = {
                                    cfg = cfg.copy(subConditions = cfg.subConditions.filterIndexed { i, _ -> i != idx })
                                }) {
                                    Text("Remove")
                                }
                            }
                        }
                    }
                }
            }

            if (block.type == BlockType.APP_OPENED) {
                OutlinedTextField(
                    value = cfg.packageName,
                    onValueChange = { cfg = cfg.copy(packageName = it) },
                    label = { Text("Target App Package (blank = uses selected target app)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }

            OutlinedTextField(
                value = cfg.textQuery,
                onValueChange = { cfg = cfg.copy(textQuery = it) },
                label = {
                    Text(
                        when (cfg.dataType) {
                            ConditionDataType.TIME -> "Target / Start Time (HH:mm) or Text"
                            ConditionDataType.DATE -> "Target / Start Date (yyyy-MM-dd) or Text"
                            else -> "Target Text / Button / Keyword"
                        }
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            OutlinedTextField(
                value = cfg.resourceIdQuery,
                onValueChange = { cfg = cfg.copy(resourceIdQuery = it) },
                label = { Text("Android Resource ID (viewId, optional)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            OutlinedTextField(
                value = cfg.regexPattern,
                onValueChange = { cfg = cfg.copy(regexPattern = it) },
                label = { Text("Regex Pattern (optional)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = numAText,
                    onValueChange = { s ->
                        numAText = s
                        s.toDoubleOrNull()?.let { cfg = cfg.copy(numberA = it) }
                    },
                    label = { Text("Number A / Min") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                OutlinedTextField(
                    value = numBText,
                    onValueChange = { s ->
                        numBText = s
                        s.toDoubleOrNull()?.let { cfg = cfg.copy(numberB = it) }
                    },
                    label = { Text("Number B / Max") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = cfg.coordinateX.toInt().toString(),
                    onValueChange = { s -> s.toFloatOrNull()?.let { cfg = cfg.copy(coordinateX = it) } },
                    label = { Text("X Coord") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                OutlinedTextField(
                    value = cfg.coordinateY.toInt().toString(),
                    onValueChange = { s -> s.toFloatOrNull()?.let { cfg = cfg.copy(coordinateY = it) } },
                    label = { Text("Y Coord") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                OutlinedTextField(
                    value = cfg.delayMs.toString(),
                    onValueChange = { s -> s.toLongOrNull()?.let { cfg = cfg.copy(delayMs = it.coerceIn(10L, 60_000L)) } },
                    label = { Text("Delay ms") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
            }

            if (block.type == BlockType.SWIPE || block.type == BlockType.DRAG_AND_DROP) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = cfg.endX.toInt().toString(),
                        onValueChange = { s -> s.toFloatOrNull()?.let { cfg = cfg.copy(endX = it) } },
                        label = { Text("End X") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = cfg.endY.toInt().toString(),
                        onValueChange = { s -> s.toFloatOrNull()?.let { cfg = cfg.copy(endY = it) } },
                        label = { Text("End Y") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = cfg.durationMs.toString(),
                        onValueChange = { s -> s.toLongOrNull()?.let { cfg = cfg.copy(durationMs = it.coerceIn(40L, 5000L)) } },
                        label = { Text("Duration ms") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = cfg.repeatCount.toString(),
                    onValueChange = { s -> s.toIntOrNull()?.let { cfg = cfg.copy(repeatCount = it.coerceIn(1, 10000)) } },
                    label = { Text("Repeat Count") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                OutlinedTextField(
                    value = cfg.retryCount.toString(),
                    onValueChange = { s -> s.toIntOrNull()?.let { cfg = cfg.copy(retryCount = it.coerceIn(0, 10)) } },
                    label = { Text("Retry Count") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
            }

            if (block.type == BlockType.SCROLL) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Scroll Forward (off = Backward)", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = cfg.scrollForward,
                        onCheckedChange = { cfg = cfg.copy(scrollForward = it) }
                    )
                }
            }

            if (block.type == BlockType.SHOW_NOTIFICATION) {
                OutlinedTextField(
                    value = cfg.notificationMessage,
                    onValueChange = { cfg = cfg.copy(notificationMessage = it) },
                    label = { Text("Notification Message") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }

            if (cfg.conditionOperator == ConditionOperator.SCREEN_REGION_MATCHES ||
                block.type == BlockType.SCREEN_REGION_MATCHES ||
                block.type == BlockType.IMAGE_EXISTS
            ) {
                Text("Screen Region: Top ${(cfg.region.top * 100).toInt()}% – Bottom ${(cfg.region.bottom * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = cfg.region.top,
                    onValueChange = { t -> cfg = cfg.copy(region = cfg.region.copy(top = t.coerceAtMost(cfg.region.bottom - 0.1f))) },
                    valueRange = 0f..0.85f
                )
                Slider(
                    value = cfg.region.bottom,
                    onValueChange = { b -> cfg = cfg.copy(region = cfg.region.copy(bottom = b.coerceAtLeast(cfg.region.top + 0.1f))) },
                    valueRange = 0.15f..1f
                )
                TextButton(onClick = { cfg = cfg.copy(region = NormalizedRegion()) }) {
                    Text("Reset Full Screen Region")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Require Same UI Container / Region", style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = cfg.requireSameContainer,
                    onCheckedChange = { cfg = cfg.copy(requireSameContainer = it) }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Case-Sensitive Matching", style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = cfg.caseSensitive,
                    onCheckedChange = { cfg = cfg.copy(caseSensitive = it) }
                )
            }

            if (block.type == BlockType.GOTO || block.type == BlockType.CONTINUE) {
                Text("Jump Target Block", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    allBlocks.filter { it.id != block.id }.forEach { candidate ->
                        FilterChip(
                            selected = cfg.targetBlockId == candidate.id,
                            onClick = { cfg = cfg.copy(targetBlockId = candidate.id) },
                            label = { Text(candidate.label) }
                        )
                    }
                }
            }

            if (outgoingConnections.isNotEmpty()) {
                Text("Outgoing Connections", style = MaterialTheme.typography.labelLarge)
                outgoingConnections.forEach { conn ->
                    val targetLabel = allBlocks.firstOrNull { it.id == conn.toBlockId }?.label ?: conn.toBlockId
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${conn.branch.label} → $targetLabel", style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { onRemoveConnection(conn.id) }) { Text("Unlink") }
                    }
                }
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Notes") },
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = { onSave(block.copy(label = label.ifBlank { block.type.displayName }, note = note, config = cfg)) },
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("Apply Block Configuration")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ValidationSheet(
    issues: List<com.example.sonicflow.model.ValidationIssue>,
    onFocusBlock: (String) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Workflow Validation", style = MaterialTheme.typography.titleLarge)
            if (issues.isEmpty()) {
                Text("All blocks are connected, paced, and valid.", color = EmeraldPulse)
            } else {
                issues.forEach { issue ->
                    val color = if (issue.severity == ValidationSeverity.ERROR) MaterialTheme.colorScheme.error else AmberVolt
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = issue.blockId != null) {
                                issue.blockId?.let(onFocusBlock)
                            },
                        color = color.copy(alpha = 0.12f),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(issue.severity.name, style = MaterialTheme.typography.labelSmall, color = color, fontWeight = FontWeight.Bold)
                            Text(issue.message, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkflowMetadataSheet(
    name: String,
    description: String,
    targetPkg: String,
    targetApp: String,
    onSave: (String, String, String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var wfName by remember { mutableStateOf(name) }
    var wfDesc by remember { mutableStateOf(description) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Workflow Details", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(value = wfName, onValueChange = { wfName = it }, label = { Text("Name") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = wfDesc, onValueChange = { wfDesc = it }, label = { Text("Description") }, modifier = Modifier.fillMaxWidth())
            Button(
                onClick = { onSave(wfName.ifBlank { "Untitled Flow" }, wfDesc, targetPkg, targetApp) },
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("Save Details")
            }
        }
    }
}
