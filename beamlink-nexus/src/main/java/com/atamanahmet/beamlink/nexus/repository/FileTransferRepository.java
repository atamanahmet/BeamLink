package com.atamanahmet.beamlink.nexus.repository;

import com.atamanahmet.beamlink.nexus.domain.FileTransfer;
import com.atamanahmet.beamlink.common.domain.enums.PauseOwner;
import com.atamanahmet.beamlink.common.domain.enums.TransferStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface FileTransferRepository extends JpaRepository<FileTransfer, UUID> {

    Optional<FileTransfer> findByTransferId(UUID transferId);

    List<FileTransfer> findByStatus(TransferStatus status);

    boolean existsByStatus(TransferStatus status);

    long countByStatus(TransferStatus status);

    List<FileTransfer> findByStatusIn(Collection<TransferStatus> statuses);

    List<FileTransfer> findAllByOrderByCreatedAtDesc();

    List<FileTransfer> findByTargetDeviceIdAndStatus(UUID deviceId, TransferStatus transferStatus);

    List<FileTransfer> findByDirectoryTransferId(UUID directoryTransferId);

    List<FileTransfer> findByDirectoryTransferIdAndStatus(UUID directoryTransferId, TransferStatus status);

    List<FileTransfer> findByBatchTransferId(UUID batchTransferId);

    List<FileTransfer> findByBatchTransferIdAndStatus(UUID batchTransferId, TransferStatus status);

    @Query("SELECT ft.status FROM FileTransfer ft WHERE ft.transferId = :transferId")
    Optional<TransferStatus> findStatusByTransferId(@Param("transferId") UUID transferId);

    /**
     * Writes progress only. Never changes status. ACTIVE or PAUSED only.
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE FileTransfer ft
            SET ft.confirmedOffset = :offset,
                ft.lastChunkAt = :lastChunkAt,
                ft.activeTransferMs = :activeTransferMs,
                ft.idleMinutes = 0
            WHERE ft.transferId = :transferId
              AND ft.status IN (ACTIVE, PAUSED)
            """)
    int updateProgress(
            @Param("transferId") UUID transferId,
            @Param("offset") long offset,
            @Param("lastChunkAt") Instant lastChunkAt,
            @Param("activeTransferMs") long activeTransferMs);

    /**
     * Marks COMPLETED with final progress when the row is still ACTIVE or PAUSED.
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE FileTransfer ft
            SET ft.status = COMPLETED,
                ft.confirmedOffset = :offset,
                ft.lastChunkAt = :lastChunkAt,
                ft.activeTransferMs = :activeTransferMs,
                ft.idleMinutes = 0
            WHERE ft.transferId = :transferId
              AND ft.status IN (ACTIVE, PAUSED)
            """)
    int completeIfRunning(
            @Param("transferId") UUID transferId,
            @Param("offset") long offset,
            @Param("lastChunkAt") Instant lastChunkAt,
            @Param("activeTransferMs") long activeTransferMs);

    /**
     * Marks EXPIRED when the row is still ACTIVE, PAUSED or PENDING.
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE FileTransfer ft
            SET ft.status = EXPIRED
            WHERE ft.transferId = :transferId
              AND ft.status IN (ACTIVE, PAUSED, PENDING)
            """)
    int expireIfRunning(@Param("transferId") UUID transferId);

    /**
     * Marks a queued PENDING row ACTIVE.
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE FileTransfer ft
            SET ft.status = ACTIVE,
                ft.idleMinutes = 0
            WHERE ft.transferId = :transferId
              AND ft.status = PENDING
            """)
    int activateIfPending(@Param("transferId") UUID transferId);

    /**
     * Marks a PAUSED row ACTIVE and clears the pause owner.
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE FileTransfer ft
            SET ft.status = ACTIVE,
                ft.pausedBy = null,
                ft.stalledAt = null,
                ft.idleMinutes = 0
            WHERE ft.transferId = :transferId
              AND ft.status = PAUSED
            """)
    int resumeIfPaused(@Param("transferId") UUID transferId);

    /**
     * Marks CANCELLED with final offset when the row is still ACTIVE, PAUSED or PENDING.
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE FileTransfer ft
            SET ft.status = CANCELLED,
                ft.pausedBy = null,
                ft.confirmedOffset = :offset
            WHERE ft.transferId = :transferId
              AND ft.status IN (ACTIVE, PAUSED, PENDING)
            """)
    int cancelIfRunning(@Param("transferId") UUID transferId, @Param("offset") long offset);

    /**
     * Marks FAILED with reason and offset when the row is still ACTIVE, PAUSED or PENDING.
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE FileTransfer ft
            SET ft.status = FAILED,
                ft.failureReason = :reason,
                ft.confirmedOffset = :offset
            WHERE ft.transferId = :transferId
              AND ft.status IN (ACTIVE, PAUSED, PENDING)
            """)
    int failIfRunning(
            @Param("transferId") UUID transferId,
            @Param("reason") String reason,
            @Param("offset") long offset);

    /**
     * Marks FAILED a row that was completed but whose file could not be saved.
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE FileTransfer ft
            SET ft.status = FAILED,
                ft.failureReason = :reason
            WHERE ft.transferId = :transferId
              AND ft.status = COMPLETED
            """)
    int failIfCompleted(@Param("transferId") UUID transferId, @Param("reason") String reason);

    /**
     * Marks PAUSED with owner, reason and offset when the row is still ACTIVE or PAUSED.
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE FileTransfer ft
            SET ft.status = PAUSED,
                ft.pausedBy = :pausedBy,
                ft.failureReason = :reason,
                ft.confirmedOffset = :offset
            WHERE ft.transferId = :transferId
              AND ft.status IN (ACTIVE, PAUSED)
            """)
    int pauseIfRunning(
            @Param("transferId") UUID transferId,
            @Param("pausedBy") PauseOwner pausedBy,
            @Param("reason") String reason,
            @Param("offset") long offset);

    /**
     * Puts a PAUSED row back to PENDING and clears the pause owner.
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE FileTransfer ft
            SET ft.status = PENDING,
                ft.pausedBy = null,
                ft.stalledAt = null,
                ft.idleMinutes = 0
            WHERE ft.transferId = :transferId
              AND ft.status = PAUSED
            """)
    int requeueIfPaused(@Param("transferId") UUID transferId);

    /**
     * Marks PAUSED when the row is still ACTIVE, PAUSED or PENDING. A null reason keeps the old one.
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE FileTransfer ft
            SET ft.status = PAUSED,
                ft.pausedBy = :pausedBy,
                ft.failureReason = COALESCE(:reason, ft.failureReason)
            WHERE ft.transferId = :transferId
              AND ft.status IN (ACTIVE, PAUSED, PENDING)
            """)
    int pauseIfUnfinished(
            @Param("transferId") UUID transferId,
            @Param("pausedBy") PauseOwner pausedBy,
            @Param("reason") String reason);

    /**
     * Reopens a PAUSED receive as ACTIVE or PENDING and clears the pause owner and reason.
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE FileTransfer ft
            SET ft.status = :status,
                ft.pausedBy = null,
                ft.failureReason = null,
                ft.idleMinutes = 0
            WHERE ft.transferId = :transferId
              AND ft.status = PAUSED
            """)
    int reopenIfPaused(@Param("transferId") UUID transferId, @Param("status") TransferStatus status);

    @Modifying(clearAutomatically = true)
    @Query("UPDATE FileTransfer ft SET ft.speedLimitMbps = :limit WHERE ft.transferId = :transferId")
    int updateSpeedLimit(@Param("transferId") UUID transferId, @Param("limit") Double limit);

    /**
     * Marks the start of a stall. An earlier mark stays.
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE FileTransfer ft
            SET ft.stalledAt = :at
            WHERE ft.transferId = :transferId
              AND ft.stalledAt IS NULL
            """)
    int markStalled(@Param("transferId") UUID transferId, @Param("at") Instant at);

    @Modifying(clearAutomatically = true)
    @Query("UPDATE FileTransfer ft SET ft.stalledAt = null WHERE ft.transferId = :transferId")
    int clearStalled(@Param("transferId") UUID transferId);

    List<FileTransfer> findByStatusAndStalledAtIsNotNull(TransferStatus status);

    /**
     * Adds idle time to unfinished rows and to completed files of groups that are still running.
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE FileTransfer ft
            SET ft.idleMinutes = ft.idleMinutes + :minutes
            WHERE ft.status IN (ACTIVE, PAUSED, PENDING)
               OR (ft.status = COMPLETED AND (
                    ft.batchTransferId IN (
                        SELECT b.batchTransferId FROM FileTransfer b
                        WHERE b.status IN (ACTIVE, PAUSED, PENDING))
                    OR ft.directoryTransferId IN (
                        SELECT d.directoryTransferId FROM FileTransfer d
                        WHERE d.status IN (ACTIVE, PAUSED, PENDING))))
            """)
    int addIdleMinutes(@Param("minutes") int minutes);
}
