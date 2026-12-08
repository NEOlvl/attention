package dev.neolevel.attention.data

import androidx.room.Entity
import dev.neolevel.attention.domain.plan.DailyPlan
import dev.neolevel.attention.domain.plan.DraftEdits
import dev.neolevel.attention.domain.plan.PlanId
import dev.neolevel.attention.domain.plan.PlanItem
import dev.neolevel.attention.domain.plan.PlanItemOutcome
import dev.neolevel.attention.domain.plan.PlanRevision
import dev.neolevel.attention.domain.plan.RevisionId
import dev.neolevel.attention.domain.plan.RevisionState
import dev.neolevel.attention.domain.plan.RevisionTrigger
import dev.neolevel.attention.domain.planning.PlanningBlock
import dev.neolevel.attention.domain.planning.PlanningConflict
import dev.neolevel.attention.domain.planning.PlanningReason
import dev.neolevel.attention.domain.planning.PlanningResult
import dev.neolevel.attention.domain.planning.PlanningTaskPlacement
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

@Entity(
    tableName = "daily_plans",
    indices = [androidx.room.Index(value = ["date"], unique = true)],
)
data class DailyPlanEntity(
    @androidx.room.PrimaryKey val id: String,
    val date: String,
    val zoneId: String,
    val windowStartEpochMillis: Long,
    val windowEndEpochMillis: Long,
    val version: Long,
    val createdAtEpochMillis: Long,
)

@Entity(
    tableName = "plan_items",
    primaryKeys = ["planId", "taskId"],
    foreignKeys = [
        androidx.room.ForeignKey(
            entity = DailyPlanEntity::class,
            parentColumns = ["id"],
            childColumns = ["planId"],
            onDelete = androidx.room.ForeignKey.CASCADE,
        ),
        androidx.room.ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = androidx.room.ForeignKey.CASCADE,
        ),
    ],
    indices = [
        androidx.room.Index(value = ["taskId"]),
    ],
)
data class PlanItemEntity(
    val planId: String,
    val taskId: String,
    val startEpochMillis: Long?,
    val endEpochMillis: Long?,
    val manualPosition: Int?,
    val pinned: Boolean,
    val outcome: String,
    val deferredToLocalDate: String?,
)

@Entity(tableName = "plan_revisions")
data class PlanRevisionEntity(
    @androidx.room.PrimaryKey val id: String,
    val planId: String?,
    val date: String,
    val zoneId: String,
    val windowStartEpochMillis: Long,
    val windowEndEpochMillis: Long,
    val trigger: String,
    val basePlanVersion: Long,
    val inputVersion: Long,
    val settingsVersion: Long,
    val state: String,
    val resultJson: String,
    val createdAtEpochMillis: Long,
    val editsJson: String = "{}",
)

@Entity(tableName = "app_meta")
data class AppMetaEntity(
    @androidx.room.PrimaryKey val key: String,
    val value: Long,
)

@Entity(tableName = "app_settings")
data class AppSettingEntity(
    @androidx.room.PrimaryKey val key: String,
    val value: String,
)

fun DailyPlanEntity.toDomain(): DailyPlan = DailyPlan(
    id = PlanId(UUID.fromString(id)),
    date = LocalDate.parse(date),
    zoneId = ZoneId.of(zoneId),
    windowStart = Instant.ofEpochMilli(windowStartEpochMillis),
    windowEnd = Instant.ofEpochMilli(windowEndEpochMillis),
    version = version,
    createdAt = Instant.ofEpochMilli(createdAtEpochMillis),
)

fun DailyPlan.toEntity(): DailyPlanEntity = DailyPlanEntity(
    id = id.value.toString(),
    date = date.toString(),
    zoneId = zoneId.id,
    windowStartEpochMillis = windowStart.toEpochMilli(),
    windowEndEpochMillis = windowEnd.toEpochMilli(),
    version = version,
    createdAtEpochMillis = createdAt.toEpochMilli(),
)

fun PlanItemEntity.toDomain(): PlanItem = PlanItem(
    planId = PlanId(UUID.fromString(planId)),
    taskId = UUID.fromString(taskId),
    start = startEpochMillis?.let(Instant::ofEpochMilli),
    end = endEpochMillis?.let(Instant::ofEpochMilli),
    manualPosition = manualPosition,
    pinned = pinned,
    outcome = PlanItemOutcome.valueOf(outcome),
    deferredToDate = deferredToLocalDate?.let(LocalDate::parse),
)

fun PlanItem.toEntity(): PlanItemEntity = PlanItemEntity(
    planId = planId.value.toString(),
    taskId = taskId.toString(),
    startEpochMillis = start?.toEpochMilli(),
    endEpochMillis = end?.toEpochMilli(),
    manualPosition = manualPosition,
    pinned = pinned,
    outcome = outcome.name,
    deferredToLocalDate = deferredToDate?.toString(),
)

fun PlanRevisionEntity.toDomain(): PlanRevision {
    val draftMetadata = draftMetadataFromJson(editsJson)
    return PlanRevision(
        id = RevisionId(UUID.fromString(id)),
        planId = planId?.let { PlanId(UUID.fromString(it)) },
        date = LocalDate.parse(date),
        zoneId = ZoneId.of(zoneId),
        windowStart = Instant.ofEpochMilli(windowStartEpochMillis),
        windowEnd = Instant.ofEpochMilli(windowEndEpochMillis),
        trigger = RevisionTrigger.valueOf(trigger),
        basePlanVersion = basePlanVersion,
        inputVersion = inputVersion,
        settingsVersion = settingsVersion,
        result = planningResultFromJson(resultJson),
        state = RevisionState.valueOf(state),
        createdAt = Instant.ofEpochMilli(createdAtEpochMillis),
        edits = draftMetadata.edits,
        additionalTaskIds = draftMetadata.additionalTaskIds,
    )
}

fun PlanRevision.toEntity(): PlanRevisionEntity = PlanRevisionEntity(
    id = id.value.toString(),
    planId = planId?.value?.toString(),
    date = date.toString(),
    zoneId = zoneId.id,
    windowStartEpochMillis = windowStart.toEpochMilli(),
    windowEndEpochMillis = windowEnd.toEpochMilli(),
    trigger = trigger.name,
    basePlanVersion = basePlanVersion,
    inputVersion = inputVersion,
    settingsVersion = settingsVersion,
    state = state.name,
    resultJson = planningResultToJson(result),
    createdAtEpochMillis = createdAt.toEpochMilli(),
    editsJson = draftMetadataToJson(edits, additionalTaskIds),
)

private data class DraftMetadata(
    val edits: DraftEdits,
    val additionalTaskIds: Set<UUID>,
)

private fun draftMetadataToJson(edits: DraftEdits, additionalTaskIds: Set<UUID>): String = JSONObject()
    .put("order", JSONObject(edits.manualOrder.mapKeys { it.key.toString() }))
    .put("pins", JSONObject(edits.pins.mapValues { it.value.toEpochMilli() }.mapKeys { it.key.toString() }))
    .put("removed", JSONArray(edits.removedTaskIds.map { it.toString() }))
    .put("deferDates", JSONObject(edits.deferDates.mapValues { it.value.toString() }.mapKeys { it.key.toString() }))
    .put("additional", JSONArray(additionalTaskIds.map { it.toString() }))
    .toString()

private fun draftMetadataFromJson(json: String): DraftMetadata {
    val root = JSONObject(json)
    val order = root.optJSONObject("order")?.let { obj ->
        obj.keys().asSequence().associate { UUID.fromString(it) to obj.getInt(it) }
    }.orEmpty()
    val pins = root.optJSONObject("pins")?.let { obj ->
        obj.keys().asSequence().associate { UUID.fromString(it) to Instant.ofEpochMilli(obj.getLong(it)) }
    }.orEmpty()
    val removed = root.optJSONArray("removed")?.let { arr ->
        List(arr.length()) { UUID.fromString(arr.getString(it)) }.toSet()
    }.orEmpty()
    val deferDates = root.optJSONObject("deferDates")?.let { obj ->
        obj.keys().asSequence().associate { UUID.fromString(it) to LocalDate.parse(obj.getString(it)) }
    }.orEmpty()
    val additional = root.optJSONArray("additional")?.let { arr ->
        List(arr.length()) { UUID.fromString(arr.getString(it)) }.toSet()
    }.orEmpty()
    return DraftMetadata(
        edits = DraftEdits(
            manualOrder = order,
            pins = pins,
            removedTaskIds = removed,
            deferDates = deferDates,
        ),
        additionalTaskIds = additional,
    )
}

private fun planningResultToJson(result: PlanningResult): String = JSONObject()
    .put("date", result.date.toString())
    .put("windowStart", result.windowStart.toEpochMilli())
    .put("windowEnd", result.windowEnd.toEpochMilli())
    .put("reserveMinutes", result.reserveMinutes)
    .put("blocks", JSONArray(result.blocks.map { it.toJson() }))
    .put("withoutTime", JSONArray(result.withoutTime.map { it.toJson() }))
    .put("proposedToMove", JSONArray(result.proposedToMove.map { it.toJson() }))
    .put("conflicts", JSONArray(result.conflicts.map { it.toJson() }))
    .toString()

private fun planningResultFromJson(json: String): PlanningResult {
    val root = JSONObject(json)
    return PlanningResult(
        date = LocalDate.parse(root.getString("date")),
        windowStart = Instant.ofEpochMilli(root.getLong("windowStart")),
        windowEnd = Instant.ofEpochMilli(root.getLong("windowEnd")),
        reserveMinutes = root.getLong("reserveMinutes"),
        blocks = root.getJSONArray("blocks").objects().map { it.toBlock() },
        withoutTime = root.getJSONArray("withoutTime").objects().map { it.toPlacement() },
        proposedToMove = root.getJSONArray("proposedToMove").objects().map { it.toPlacement() },
        conflicts = root.getJSONArray("conflicts").objects().map { it.toConflict() },
    )
}

private fun PlanningBlock.toJson(): JSONObject = JSONObject()
    .put("taskId", taskId.toString())
    .put("start", start.toEpochMilli())
    .put("end", end.toEpochMilli())
    .put("pinned", pinned)
    .put("warnings", JSONArray(warnings.map { it.name }))

private fun PlanningTaskPlacement.toJson(): JSONObject = JSONObject()
    .put("taskId", taskId.toString())
    .put("reason", reason.name)

private fun PlanningConflict.toJson(): JSONObject = JSONObject()
    .put("taskIds", JSONArray(taskIds.map { it.toString() }))
    .put("reason", reason.name)

private fun JSONObject.toBlock(): PlanningBlock = PlanningBlock(
    taskId = UUID.fromString(getString("taskId")),
    start = Instant.ofEpochMilli(getLong("start")),
    end = Instant.ofEpochMilli(getLong("end")),
    pinned = getBoolean("pinned"),
    warnings = getJSONArray("warnings").strings().map(PlanningReason::valueOf),
)

private fun JSONObject.toPlacement(): PlanningTaskPlacement = PlanningTaskPlacement(
    taskId = UUID.fromString(getString("taskId")),
    reason = PlanningReason.valueOf(getString("reason")),
)

private fun JSONObject.toConflict(): PlanningConflict = PlanningConflict(
    taskIds = getJSONArray("taskIds").strings().map(UUID::fromString).toSet(),
    reason = PlanningReason.valueOf(getString("reason")),
)

private fun JSONArray.objects(): List<JSONObject> = List(length()) { index -> getJSONObject(index) }
private fun JSONArray.strings(): List<String> = List(length()) { index -> getString(index) }