package com.example.todolist.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.todolist.ui.state.TaskItem

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TaskItemCard(
    task: TaskItem,
    onToggle: () -> Unit,
    onTogglePriority: () -> Unit,
    onToggleSnooze: () -> Unit,
    onEdit: () -> Unit,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onLongClick: () -> Unit = {},
    onSelect: () -> Unit = {},
    compact: Boolean = false
) {
    val rowModifier = Modifier
        .fillMaxWidth()
        .alpha(if (task.isSnoozed) 0.45f else 1f)
        .combinedClickable(
            onClick = { if (selectionMode) onSelect() else onEdit() },
            onLongClick = { if (selectionMode) onSelect() else onLongClick() }
        )
        .padding(if (compact) 8.dp else 12.dp)

    val content: @Composable RowScope.() -> Unit = {
        TaskRowContent(
            task = task,
            selectionMode = selectionMode,
            selected = selected,
            onToggle = onToggle,
            onSelect = onSelect,
            onTogglePriority = onTogglePriority,
            onToggleSnooze = onToggleSnooze
        )
    }

    if (compact) {
        Row(modifier = rowModifier, verticalAlignment = Alignment.CenterVertically, content = content)
    } else {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(12.dp)),
            colors = CardDefaults.cardColors(
                containerColor = if (selected) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                }
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Row(
                modifier = rowModifier,
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }
    }
}

@Composable
private fun RowScope.TaskRowContent(
    task: TaskItem,
    selectionMode: Boolean,
    selected: Boolean,
    onToggle: () -> Unit,
    onSelect: () -> Unit,
    onTogglePriority: () -> Unit,
    onToggleSnooze: () -> Unit
) {
    Checkbox(
        checked = if (selectionMode) selected else task.completed,
        onCheckedChange = { if (selectionMode) onSelect() else onToggle() },
        modifier = Modifier.padding(end = 12.dp)
    )

    Column(modifier = Modifier.weight(1f)) {
        Text(
            text = task.title,
            style = MaterialTheme.typography.bodyLarge,
            textDecoration = if (task.completed) TextDecoration.LineThrough else TextDecoration.None,
            color = if (task.completed) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurface
            }
        )

        Text(
            text = buildString {
                append(task.time)
                task.recurrenceLabel?.let { append(" · ").append(it) }
                task.reminderLabel?.let { append(" · 🔔").append(if (it.isNotEmpty()) " $it" else "") }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        task.note?.let { note ->
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }

    if (!selectionMode) {
        PriorityButton(isPriority = task.isPriority, onClick = onTogglePriority)
        SnoozeButton(isSnoozed = task.isSnoozed, onClick = onToggleSnooze)
    }
}

@Composable
fun PriorityButton(isPriority: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(40.dp)) {
        Icon(
            imageVector = if (isPriority) Icons.Filled.Star else Icons.Filled.StarBorder,
            contentDescription = if (isPriority) "Снять приоритет" else "Пометить приоритетной",
            tint = if (isPriority) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
    }
}

@Composable
fun SnoozeButton(isSnoozed: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(40.dp)) {
        if (isSnoozed) {
            SleepingEyeIcon(
                tint = MaterialTheme.colorScheme.primary,
                description = "Вернуть в список",
                modifier = Modifier.size(24.dp)
            )
        } else {
            Icon(
                imageVector = Icons.Filled.Visibility,
                contentDescription = "Отложить на потом",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SleepingEyeIcon(tint: Color, description: String, modifier: Modifier = Modifier) {
    Canvas(
        modifier = modifier.semantics { contentDescription = description }
    ) {
        val strokeWidth = 1.8.dp.toPx()
        val w = size.width
        val h = size.height
        val lid = Path().apply {
            moveTo(w * 0.12f, h * 0.40f)
            quadraticTo(w * 0.5f, h * 0.82f, w * 0.88f, h * 0.40f)
        }
        drawPath(lid, color = tint, style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
        drawLine(
            tint,
            Offset(w * 0.22f, h * 0.50f),
            Offset(w * 0.17f, h * 0.65f),
            strokeWidth,
            StrokeCap.Round
        )
        drawLine(
            tint,
            Offset(w * 0.50f, h * 0.61f),
            Offset(w * 0.50f, h * 0.78f),
            strokeWidth,
            StrokeCap.Round
        )
        drawLine(
            tint,
            Offset(w * 0.78f, h * 0.50f),
            Offset(w * 0.83f, h * 0.65f),
            strokeWidth,
            StrokeCap.Round
        )
    }
}
