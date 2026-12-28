package com.jarvis.assistant.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jarvis.assistant.tools.TaskPlanManager
import com.jarvis.assistant.tools.TaskState
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

@Composable
fun TasksScreen(
    taskPlanManager: TaskPlanManager,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val palette = LocalJarvisPalette.current
    val tasks by taskPlanManager.tasks.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
            .padding(horizontal = 24.dp)
            .widthIn(max = 600.dp)
    ) {
        SettingsTopBar(title = "tasks", onBack = onBack)
        HorizontalDivider(thickness = 1.dp, color = palette.hairline)

        LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
            if (tasks.isEmpty()) {
                item {
                    Text(
                        "no saved task plans yet. ask jarvis to plan any multi-step task.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.secondary,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                }
            }
            items(tasks, key = { it.id }) { task ->
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(task.title, style = MaterialTheme.typography.bodyLarge, color = palette.foreground)
                        Text(task.state.label, style = MaterialTheme.typography.labelSmall, color = palette.secondary)
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    task.steps.forEach { step ->
                        val mark = if (step.done) "[x]" else "[ ]"
                        Text(
                            "$mark ${step.index}. ${step.description}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (step.done) palette.secondary else palette.foreground
                        )
                        if (step.evidence.isNotBlank()) {
                            Text(
                                "    verified: ${step.evidence}",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.secondary
                            )
                        }
                    }
                    if (task.optionsOffered.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "options: ${task.optionsOffered.joinToString(" | ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.secondary
                        )
                    }
                    if (task.recommendedOption.isNotBlank()) {
                        Text(
                            "recommended: ${task.recommendedOption}",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.foreground
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val toggleLabel = if (task.state == TaskState.PAUSED) "resume" else "pause"
                        ActionLink(label = toggleLabel, testTag = "task_toggle_${task.id}") {
                            taskPlanManager.setState(
                                task.id,
                                if (task.state == TaskState.PAUSED) TaskState.RUNNING else TaskState.PAUSED
                            )
                        }
                        ActionLink(label = "cancel", testTag = "task_cancel_${task.id}") {
                            taskPlanManager.setState(task.id, TaskState.CANCELLED)
                        }
                        ActionLink(label = "delete", testTag = "task_delete_${task.id}") {
                            taskPlanManager.deleteTask(task.id)
                        }
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = palette.hairline)
            }
        }
    }
}
