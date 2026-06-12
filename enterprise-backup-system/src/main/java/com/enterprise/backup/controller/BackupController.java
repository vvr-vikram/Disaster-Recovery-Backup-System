package com.enterprise.backup.controller;

import com.enterprise.backup.entity.BackupMetadata;
import com.enterprise.backup.entity.RestoreLog;
import com.enterprise.backup.entity.UserFile;
import com.enterprise.backup.repository.BackupMetadataRepository;
import com.enterprise.backup.repository.RestoreLogRepository;
import com.enterprise.backup.repository.UserFileRepository;
import com.enterprise.backup.service.BackupService;
import com.enterprise.backup.service.DisasterSimulationService;
import com.enterprise.backup.service.RestoreService;
import com.enterprise.backup.util.HashUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.File;
import java.io.FileWriter;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api")
public class BackupController {

    @Autowired
    private BackupService backupService;

    @Autowired
    private RestoreService restoreService;

    @Autowired
    private DisasterSimulationService disasterSimulationService;

    @Autowired
    private BackupMetadataRepository backupMetadataRepository;

    @Autowired
    private RestoreLogRepository restoreLogRepository;

    @Autowired
    private UserFileRepository userFileRepository;

    @Value("${backup.storage.primary-dir}")
    private String primaryDir;

    /**
     * Start a database + file backup.
     * POST /api/backup/start?type=FULL
     */
    @PostMapping("/backup/start")
    public ResponseEntity<BackupMetadata> startBackup(@RequestParam(defaultValue = "FULL") String type) {
        if (!type.equalsIgnoreCase("FULL") && 
            !type.equalsIgnoreCase("INCREMENTAL") && 
            !type.equalsIgnoreCase("DIFFERENTIAL")) {
            return ResponseEntity.badRequest().build();
        }
        BackupMetadata metadata = backupService.triggerBackup(type);
        return ResponseEntity.ok(metadata);
    }

    /**
     * Get backup job status.
     * GET /api/backup/status/{id}
     */
    @GetMapping("/backup/status/{id}")
    public ResponseEntity<BackupMetadata> getBackupStatus(@PathVariable String id) {
        Optional<BackupMetadata> metadata = backupMetadataRepository.findById(id);
        return metadata.map(ResponseEntity::ok)
                       .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * List all backups.
     * GET /api/backups
     */
    @GetMapping("/backups")
    public ResponseEntity<List<BackupMetadata>> getAllBackups() {
        return ResponseEntity.ok(backupMetadataRepository.findAll());
    }

    /**
     * Restore from a specific backup ID.
     * POST /api/restore/{backupId}
     */
    @PostMapping("/restore/{backupId}")
    public ResponseEntity<RestoreLog> startRestore(@PathVariable String backupId) {
        RestoreLog restoreLog = restoreService.restoreBackup(backupId);
        if (restoreLog.getStatus().equals("FAILED")) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(restoreLog);
        }
        return ResponseEntity.ok(restoreLog);
    }

    /**
     * Get restore job status.
     * GET /api/restore/status/{id}
     */
    @GetMapping("/restore/status/{id}")
    public ResponseEntity<RestoreLog> getRestoreStatus(@PathVariable Long id) {
        Optional<RestoreLog> logRecord = restoreLogRepository.findById(id);
        return logRecord.map(ResponseEntity::ok)
                        .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * List all restore logs.
     * GET /api/restores
     */
    @GetMapping("/restores")
    public ResponseEntity<List<RestoreLog>> getAllRestoreLogs() {
        return ResponseEntity.ok(restoreLogRepository.findAll());
    }

    /**
     * Helper API to upload a file and register it in the database.
     * Uses human user names for the file owner.
     */
    @PostMapping("/files/upload")
    public ResponseEntity<UserFile> uploadFile(
            @RequestParam String fileName,
            @RequestParam String content,
            @RequestParam String ownerName) {
        try {
            // Write to primary directory
            File primDir = new File(primaryDir);
            if (!primDir.exists()) primDir.mkdirs();

            File file = new File(primDir, fileName);
            try (FileWriter writer = new FileWriter(file, false)) {
                writer.write(content);
            }

            // Calculate checksum and size
            String checksum = HashUtils.calculateSHA256(file);
            long sizeBytes = file.length();

            // Register in Database
            UserFile userFile = new UserFile(fileName, fileName, checksum, sizeBytes, ownerName, LocalDateTime.now());
            userFile = userFileRepository.save(userFile);

            return ResponseEntity.ok(userFile);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    /**
     * List all active registered files in the system.
     * GET /api/files
     */
    @GetMapping("/files")
    public ResponseEntity<List<UserFile>> getFiles() {
        return ResponseEntity.ok(userFileRepository.findByIsDeletedFalse());
    }

    /**
     * Simulate system failure modes.
     * POST /api/disaster/simulate?mode=db_crash
     */
    @PostMapping("/disaster/simulate")
    public ResponseEntity<Map<String, String>> simulateDisaster(
            @RequestParam String mode,
            @RequestParam(required = false) String filePath) {
        
        Map<String, String> response = new HashMap<>();
        String result;
        
        switch (mode.toLowerCase()) {
            case "db_crash":
                result = disasterSimulationService.simulateDbCrash();
                break;
            case "file_loss":
                if (filePath == null || filePath.isEmpty()) {
                    return ResponseEntity.badRequest().body(Map.of("error", "filePath parameter is required for file_loss simulation."));
                }
                result = disasterSimulationService.simulateFileLoss(filePath);
                break;
            case "file_corruption":
                if (filePath == null || filePath.isEmpty()) {
                    return ResponseEntity.badRequest().body(Map.of("error", "filePath parameter is required for file_corruption simulation."));
                }
                result = disasterSimulationService.simulateFileCorruption(filePath);
                break;
            default:
                return ResponseEntity.badRequest().body(Map.of("error", "Invalid simulation mode. Options: db_crash, file_loss, file_corruption."));
        }

        response.put("mode", mode);
        response.put("result", result);
        return ResponseEntity.ok(response);
    }

    /**
     * Manually trigger the auto-recovery cycle.
     * POST /api/disaster/recover
     */
    @PostMapping("/disaster/recover")
    public ResponseEntity<Map<String, String>> triggerRecovery() {
        String report = disasterSimulationService.runAutoRecovery();
        Map<String, String> response = new HashMap<>();
        response.put("status", "Auto-recovery process executed");
        response.put("report", report);
        return ResponseEntity.ok(response);
    }
}
