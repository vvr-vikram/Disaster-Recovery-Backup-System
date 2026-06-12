package com.enterprise.backup.entity;

import javax.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "restore_logs")
public class RestoreLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "backup_id", nullable = false)
    private String backupId;

    @Column(nullable = false)
    private String status; // PENDING, IN_PROGRESS, COMPLETED, FAILED

    @Column(name = "restore_time", nullable = false)
    private LocalDateTime restoreTime;

    @Column(columnDefinition = "TEXT")
    private String details; // Detailed log output of the restore steps

    public RestoreLog() {}

    public RestoreLog(String backupId, String status, LocalDateTime restoreTime, String details) {
        this.backupId = backupId;
        this.status = status;
        this.restoreTime = restoreTime;
        this.details = details;
    }

    // Getters and Setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getBackupId() { return backupId; }
    public void setBackupId(String backupId) { this.backupId = backupId; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public LocalDateTime getRestoreTime() { return restoreTime; }
    public void setRestoreTime(LocalDateTime restoreTime) { this.restoreTime = restoreTime; }

    public String getDetails() { return details; }
    public void setDetails(String details) { this.details = details; }
}
