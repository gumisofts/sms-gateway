package com.smsgateway.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

private const val NEXT = "ORDER BY nextAttemptAt, createdAt LIMIT 1"

/** Rows of one SIM lane: its subscription id, else its slot, else (if default) no SIM choice at all. */
private const val ON_SIM = "(subscriptionId = :subscriptionId " +
    "OR (subscriptionId IS NULL AND simSlot = :slot) " +
    "OR (subscriptionId IS NULL AND simSlot IS NULL AND :isDefault))"

/** Rows no SIM lane takes (every branch is NULL-safe, so NOT is exact). */
private const val ON_NO_SIM = "NOT ((subscriptionId IS NOT NULL AND subscriptionId IN (:subscriptionIds)) " +
    "OR (subscriptionId IS NULL AND simSlot IS NOT NULL AND simSlot IN (:slots)) " +
    "OR (subscriptionId IS NULL AND simSlot IS NULL AND :hasDefault))"

@Dao
interface MessageDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(message: OutboundMessage): Long

    @Update
    suspend fun update(message: OutboundMessage)

    @Query("SELECT * FROM outbound_messages WHERE id = :id")
    suspend fun get(id: String): OutboundMessage?

    // Per-SIM lanes (see SendLane). The predicates must stay disjoint and together cover every row.

    @Query("SELECT * FROM outbound_messages WHERE status = 'QUEUED' AND nextAttemptAt <= :now AND $ON_SIM $NEXT")
    suspend fun nextDueOnSim(now: Long, subscriptionId: Int, slot: Int, isDefault: Boolean): OutboundMessage?

    /** Emits whenever the table changes; used to schedule the lane's next send wake-up. */
    @Query("SELECT MIN(nextAttemptAt) FROM outbound_messages WHERE status = 'QUEUED' AND $ON_SIM")
    fun observeEarliestQueuedOnSim(subscriptionId: Int, slot: Int, isDefault: Boolean): Flow<Long?>

    @Query("SELECT * FROM outbound_messages WHERE status = 'QUEUED' AND nextAttemptAt <= :now AND $ON_NO_SIM $NEXT")
    suspend fun nextDueOnNoSim(now: Long, subscriptionIds: List<Int>, slots: List<Int>, hasDefault: Boolean): OutboundMessage?

    @Query("SELECT MIN(nextAttemptAt) FROM outbound_messages WHERE status = 'QUEUED' AND $ON_NO_SIM")
    fun observeEarliestQueuedOnNoSim(subscriptionIds: List<Int>, slots: List<Int>, hasDefault: Boolean): Flow<Long?>

    /** Atomic QUEUED -> SENDING transition; returns rows changed (0 if someone else got it). */
    @Query(
        "UPDATE outbound_messages SET status = 'SENDING', attempts = attempts + 1, errorCode = NULL, " +
            "errorMessage = NULL, partsTotal = 0, partsReported = 0, partsOk = 0, partsDelivered = 0, " +
            "updatedAt = :now WHERE id = :id AND status = 'QUEUED'",
    )
    suspend fun claim(id: String, now: Long): Int

    @Query("SELECT * FROM outbound_messages ORDER BY createdAt DESC, id LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<OutboundMessage>>

    @Query(
        "SELECT * FROM outbound_messages WHERE reportable = 1 AND (reportedStatus IS NULL OR reportedStatus != status) " +
            "ORDER BY updatedAt LIMIT 50",
    )
    fun observeUnreported(): Flow<List<OutboundMessage>>

    @Query("UPDATE outbound_messages SET reportedStatus = :status WHERE id = :id")
    suspend fun markReported(id: String, status: MessageStatus)

    // Only QUEUED counts: messages already handed to the platform must not block new jobs while
    // their results are slow or lost (SENDING is bounded by expireSending anyway).
    @Query("SELECT COUNT(*) FROM outbound_messages WHERE status = 'QUEUED'")
    fun observeQueueDepth(): Flow<Int>

    @Query("SELECT COUNT(*) FROM outbound_messages WHERE status = 'QUEUED'")
    suspend fun queueDepth(): Int

    @Query("SELECT * FROM outbound_messages WHERE status = 'SENDING' AND updatedAt < :before")
    suspend fun staleSending(before: Long): List<OutboundMessage>

    /** Housekeeping: drop old finished rows that have been reported. */
    @Query(
        "DELETE FROM outbound_messages WHERE status IN ('SENT', 'SENT_UNCONFIRMED', 'DELIVERED', 'FAILED') AND updatedAt < :before " +
            "AND (reportable = 0 OR reportedStatus = status)",
    )
    suspend fun deleteFinishedBefore(before: Long): Int
}
