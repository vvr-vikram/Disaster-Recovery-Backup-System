package com.enterprise.backup.entity;

import javax.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "user_files")
public class UserFile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "file_name", nullable = false)
    private String fileName;

    @Column(name = "file_path", nullable = false, unique = true)
    private String filePath; // Relative path or key of the file in the distributed storage

    @Column(nullable = false)
    private String checksum; // SHA-256 hash of the file contents

    @Column(name = "size_bytes", nullable = false)
    private Long sizeBytes;

    @Column(name = "owner_name", nullable = false)
    private String ownerName; // human user names for humans (e.g., Anbarasan, Elango, Mathi, Senuser, Selvi)

    @Column(name = "uploaded_at", nullable = false)
    private LocalDateTime uploadedAt;

    @Column(name = "is_deleted", nullable = false)
    private Boolean isDeleted = false;

    public UserFile() {}

    public UserFile(String fileName, String filePath, String checksum, Long sizeBytes, String ownerName, LocalDateTime uploadedAt) {
        this.fileName = fileName;
        this.filePath = filePath;
        this.checksum = checksum;
        this.sizeBytes = sizeBytes;
        this.ownerName = ownerName;
        this.uploadedAt = uploadedAt;
        this.isDeleted = false;
    }

    // Getters and Setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getFileName() { return fileName; }
    public void setFileName(String fileName) { this.fileName = fileName; }

    public String getFilePath() { return filePath; }
    public void setFilePath(String filePath) { this.filePath = filePath; }

    public String getChecksum() { return checksum; }
    public void setChecksum(String checksum) { this.checksum = checksum; }

    public Long getSizeBytes() { return sizeBytes; }
    public void setSizeBytes(Long sizeBytes) { this.sizeBytes = sizeBytes; }

    public String getOwnerName() { return ownerName; }
    public void setOwnerName(String ownerName) { this.ownerName = ownerName; }

    public LocalDateTime getUploadedAt() { return uploadedAt; }
    public void setUploadedAt(LocalDateTime uploadedAt) { this.uploadedAt = uploadedAt; }

    public Boolean getIsDeleted() { return isDeleted; }
    public void setIsDeleted(Boolean isDeleted) { this.isDeleted = isDeleted; }
}
