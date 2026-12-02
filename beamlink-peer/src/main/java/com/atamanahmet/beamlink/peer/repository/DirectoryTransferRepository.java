package com.atamanahmet.beamlink.peer.repository;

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
}
