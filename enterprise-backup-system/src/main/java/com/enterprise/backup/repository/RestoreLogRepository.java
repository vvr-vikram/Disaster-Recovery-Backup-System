package com.enterprise.backup.repository;

import com.enterprise.backup.entity.RestoreLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface RestoreLogRepository extends JpaRepository<RestoreLog, Long> {
    List<RestoreLog> findByBackupId(String backupId);
}
