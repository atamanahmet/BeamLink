package com.atamanahmet.beamlink.peer.repository;

import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import com.atamanahmet.beamlink.common.domain.enums.PauseOwner;
import java.time.Instant;
import com.atamanahmet.beamlink.peer.domain.BatchTransfer;
import com.atamanahmet.beamlink.peer.domain.DirectoryTransfer;
import com.atamanahmet.beamlink.common.domain.enums.GroupTransferStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface DirectoryTransferRepository extends JpaRepository<DirectoryTransfer, UUID> {
    Optional<DirectoryTransfer> findByDirectoryTransferId(UUID directoryTransferId);
    List<DirectoryTransfer> findAllByOrderByCreatedAtDesc();
    boolean existsByStatus(GroupTransferStatus status);

    long countByStatus(GroupTransferStatus status);

    /**
     * Writes the status when the group is still PENDING, ACTIVE or PAUSED. A null time keeps the old one.
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE DirectoryTransfer g
            SET g.status = :status,
                g.completedAt = COALESCE(:completedAt, g.completedAt)
            WHERE g.directoryTransferId = :id
              AND g.status IN (PENDING, ACTIVE, PAUSED)
            """)
    int updateStatusIfUnfinished(
            @Param("id") UUID id,
            @Param("status") GroupTransferStatus status,
            @Param("completedAt") Instant completedAt);

    /**
     * Writes the pause owner when the group is still PENDING, ACTIVE or PAUSED.
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE DirectoryTransfer g
            SET g.pausedBy = :pausedBy
            WHERE g.directoryTransferId = :id
              AND g.status IN (PENDING, ACTIVE, PAUSED)
            """)
    int updatePausedByIfUnfinished(@Param("id") UUID id, @Param("pausedBy") PauseOwner pausedBy);
}
