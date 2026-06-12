package com.enterprise.backup.repository;

import com.enterprise.backup.entity.BackupMetadata;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface BackupMetadataRepository extends JpaRepository<BackupMetadata, String> {
    
    // Find latest completed backup
    Optional<BackupMetadata> findFirstByStatusOrderByTimestampDesc(String status);
    
    // Find latest completed backup of a specific type (e.g. FULL)
    Optional<BackupMetadata> findFirstByTypeAndStatusOrderByTimestampDesc(String type, String status);

    // List all backups by status
    List<BackupMetadata> findByStatus(String status);
}
