package com.jarvis.assistant.tools

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class TaskState(val label: String) {
    QUEUED("queued"),
    RUNNING("running"),
    WAITING_FOR_OWNER("waiting for owner"),
    PAUSED("paused"),
    FAILED("failed"),
    COMPLETED("completed"),
    CANCELLED("cancelled")
}

data class TaskStep(
    val index: Int,
    val description: String,
    val done: Boolean = false,
    val evidence: String = ""
)

data class TaskPlan(
    val id: String,
    val title: String,
    val state: TaskState,
    val permissionsNeeded: List<String>,
    val optionsOffered: List<String>,
    val recommendedOption: String,
    val steps: List<TaskStep>,
    val updatedAtMs: Long
) {
    fun nextPendingStep(): TaskStep? = steps.firstOrNull { !it.done }
}

/**
 * Stage 4 persistent task planner and completion verifier.
 * Saves step progress to disk so safe tasks can resume without repeating completed actions.
 */
class TaskPlanManager(context: Context) {
    private val file = File(context.applicationContext.filesDir, FILE_NAME)

    private val _tasks = MutableStateFlow<List<TaskPlan>>(load())
    val tasks: StateFlow<List<TaskPlan>> = _tasks.asStateFlow()

    fun createPlan(
        title: String,
        stepDescriptions: List<String>,
        permissionsNeeded: List<String> = emptyList(),
        optionsOffered: List<String> = emptyList(),
        recommendedOption: String = ""
    ): TaskPlan {
        val cleanSteps = stepDescriptions
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(MAX_STEPS_PER_PLAN)
            .mapIndexed { idx, desc -> TaskStep(index = idx + 1, description = desc) }

        val plan = TaskPlan(
            id = UUID.randomUUID().toString().take(8),
            title = title.trim().ifEmpty { "task" }.take(80),
            state = if (optionsOffered.isNotEmpty()) TaskState.WAITING_FOR_OWNER else TaskState.QUEUED,
            permissionsNeeded = permissionsNeeded.map { it.trim() }.filter { it.isNotEmpty() },
            optionsOffered = optionsOffered.map { it.trim() }.filter { it.isNotEmpty() },
            recommendedOption = recommendedOption.trim(),
            steps = cleanSteps,
            updatedAtMs = System.currentTimeMillis()
        )
        persist(listOf(plan) + _tasks.value.take(MAX_PLANS - 1))
        return plan
    }

    /**
     * Marks a step complete ONLY when non-blank verification evidence is provided.
     */
    fun updateStep(
        taskId: String,
        stepIndex: Int,
        markDone: Boolean,
        evidence: String,
        newState: TaskState? = null
    ): Result<TaskPlan> {
        val target = _tasks.value.firstOrNull { it.id == taskId }
            ?: return Result.failure(IllegalArgumentException("task not found"))
        if (markDone && evidence.trim().isEmpty()) {
            return Result.failure(IllegalArgumentException("verification evidence required before marking done"))
        }
        val updatedSteps = target.steps.map { step ->
            if (step.index == stepIndex) {
                step.copy(done = markDone, evidence = evidence.trim().take(160))
            } else {
                step
            }
        }
        val allDone = updatedSteps.isNotEmpty() && updatedSteps.all { it.done }
        val resolvedState = when {
            newState != null -> newState
            allDone -> TaskState.COMPLETED
            else -> TaskState.RUNNING
        }
        val revised = target.copy(
            steps = updatedSteps,
            state = resolvedState,
            updatedAtMs = System.currentTimeMillis()
        )
        persist(_tasks.value.map { if (it.id == taskId) revised else it })
        return Result.success(revised)
    }

    fun setState(taskId: String, state: TaskState): Boolean {
        val target = _tasks.value.firstOrNull { it.id == taskId } ?: return false
        val revised = target.copy(state = state, updatedAtMs = System.currentTimeMillis())
        persist(_tasks.value.map { if (it.id == taskId) revised else it })
        return true
    }

    fun deleteTask(taskId: String) {
        persist(_tasks.value.filterNot { it.id == taskId })
    }

    private fun load(): List<TaskPlan> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val state = TaskState.entries.firstOrNull {
                        it.name == o.optString("state")
                    } ?: TaskState.PAUSED
                    val perms = jsonStringList(o.optJSONArray("permissionsNeeded"))
                    val opts = jsonStringList(o.optJSONArray("optionsOffered"))
                    val stepsArr = o.optJSONArray("steps") ?: JSONArray()
                    val steps = buildList {
                        for (s in 0 until stepsArr.length()) {
                            val so = stepsArr.optJSONObject(s) ?: continue
                            add(
                                TaskStep(
                                    index = so.optInt("index", s + 1),
                                    description = so.optString("description"),
                                    done = so.optBoolean("done", false),
                                    evidence = so.optString("evidence", "")
                                )
                            )
                        }
                    }
                    add(
                        TaskPlan(
                            id = o.optString("id"),
                            title = o.optString("title"),
                            state = state,
                            permissionsNeeded = perms,
                            optionsOffered = opts,
                            recommendedOption = o.optString("recommendedOption", ""),
                            steps = steps,
                            updatedAtMs = o.optLong("updatedAtMs", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persist(list: List<TaskPlan>) {
        _tasks.value = list
        runCatching {
            val arr = JSONArray()
            for (t in list) {
                val stepsArr = JSONArray()
                for (s in t.steps) {
                    stepsArr.put(
                        JSONObject()
                            .put("index", s.index)
                            .put("description", s.description)
                            .put("done", s.done)
                            .put("evidence", s.evidence)
                    )
                }
                arr.put(
                    JSONObject()
                        .put("id", t.id)
                        .put("title", t.title)
                        .put("state", t.state.name)
                        .put("permissionsNeeded", JSONArray(t.permissionsNeeded))
                        .put("optionsOffered", JSONArray(t.optionsOffered))
                        .put("recommendedOption", t.recommendedOption)
                        .put("steps", stepsArr)
                        .put("updatedAtMs", t.updatedAtMs)
                )
            }
            file.writeText(arr.toString(), Charsets.UTF_8)
        }
    }

    private fun jsonStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i)
                if (s.isNotBlank()) add(s)
            }
        }
    }

    companion object {
        private const val FILE_NAME = "jarvis_tasks.json"
        private const val MAX_STEPS_PER_PLAN = 15
        private const val MAX_PLANS = 30
    }
}
