package com.enterprise.backup.entity;

import javax.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "backup_metadata")
public class BackupMetadata {

    @Id
    private String id; // UUID for enterprise uniqueness

    @Column(nullable = false)
    private String type; // FULL, INCREMENTAL, DIFFERENTIAL

    @Column(nullable = false)
    private LocalDateTime timestamp;

    @Column(nullable = false, length = 512)
    private String location; // Primary backup file path

    @Column(nullable = false)
    private String status; // PENDING, IN_PROGRESS, COMPLETED, FAILED

    private String checksum; // SHA-256 hash of the backup archive

    @Column(name = "size_bytes")
    private Long sizeBytes;

    @Column(name = "parent_backup_id")
    private String parentBackupId; // Refers to the FULL backup this incremental/differential backup is based on

    public BackupMetadata() {}

    public BackupMetadata(String id, String type, LocalDateTime timestamp, String location, String status) {
        this.id = id;
        this.type = type;
        this.timestamp = timestamp;
        this.location = location;
        this.status = status;
    }

    // Getters and Setters
    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }

    public LocalDateTime getTimestamp() { return timestamp; }
    public void setTimestamp(LocalDateTime timestamp) { this.timestamp = timestamp; }

    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getChecksum() { return checksum; }
    public void setChecksum(String checksum) { this.checksum = checksum; }

    public Long getSizeBytes() { return sizeBytes; }
    public void setSizeBytes(Long sizeBytes) { this.sizeBytes = sizeBytes; }

    public String getParentBackupId() { return parentBackupId; }
    public void setParentBackupId(String parentBackupId) { this.parentBackupId = parentBackupId; }
}
