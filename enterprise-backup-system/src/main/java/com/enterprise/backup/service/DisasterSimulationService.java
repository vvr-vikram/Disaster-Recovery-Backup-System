package com.enterprise.backup.service;

import com.enterprise.backup.entity.UserFile;
import com.enterprise.backup.repository.UserFileRepository;
import com.enterprise.backup.util.HashUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.List;
import java.util.Optional;

@Service
public class DisasterSimulationService {

    private static final Logger log = LoggerFactory.getLogger(DisasterSimulationService.class);

    @Autowired
    private UserFileRepository userFileRepository;

    @Autowired
    private RestoreService restoreService;

    @Value("${backup.storage.primary-dir}")
    private String primaryDir;

    /**
     * Simulates a DB Crash by dropping or clearing file metadata records.
     */
    public String simulateDbCrash() {
        log.warn("Simulating Database Crash: deleting all file records from user_files table...");
        long count = userFileRepository.count();
        userFileRepository.deleteAll();
        String message = "Database Crash Simulated: Cleared " + count + " file catalog entries from 'user_files'.";
        log.info(message);
        return message;
    }

    /**
     * Simulates File Loss by physically deleting a file on disk.
     */
    public String simulateFileLoss(String relativePath) {
        log.warn("Simulating File Loss for: {}", relativePath);
        File file = new File(primaryDir, relativePath);
        if (file.exists()) {
            boolean deleted = file.delete();
            if (deleted) {
                String msg = "File Loss Simulated: Physically deleted file '" + relativePath + "' from primary storage.";
                log.info(msg);
                return msg;
            } else {
                return "Failed to delete file " + relativePath;
            }
        } else {
            return "File " + relativePath + " does not exist in primary storage.";
        }
    }

    /**
     * Simulates File Corruption by overwriting a file with random characters.
     */
    public String simulateFileCorruption(String relativePath) {
        log.warn("Simulating File Corruption for: {}", relativePath);
        File file = new File(primaryDir, relativePath);
        if (file.exists()) {
            try (FileWriter writer = new FileWriter(file, false)) {
                writer.write("CORRUPTED_DATA_TRASH_12345_BHARAT");
                String msg = "File Corruption Simulated: Overwrote contents of '" + relativePath + "' with garbage characters.";
                log.info(msg);
                return msg;
            } catch (IOException e) {
                log.error("Failed to corrupt file: {}", relativePath, e);
                return "Error writing corruption to file: " + e.getMessage();
            }
        } else {
            return "File " + relativePath + " does not exist in primary storage.";
        }
    }

    /**
     * Performs auto-recovery: scans the database, verifies existence and checksums, and restores missing/corrupted files.
     */
    public String runAutoRecovery() {
        log.info("Running automated integrity verification and auto-recovery cycle...");
        List<UserFile> registeredFiles = userFileRepository.findByIsDeletedFalse();
        
        int recoveredCount = 0;
        int checkedCount = 0;
        StringBuilder report = new StringBuilder("Auto-Recovery Run Report:\n");

        for (UserFile userFile : registeredFiles) {
            checkedCount++;
            File physicalFile = new File(primaryDir, userFile.getFilePath());
            boolean needsRecovery = false;
            String reason = "";

            if (!physicalFile.exists()) {
                needsRecovery = true;
                reason = "File was missing from primary storage";
            } else {
                String actualHash = HashUtils.calculateSHA256(physicalFile);
                if (!actualHash.equals(userFile.getChecksum())) {
                    needsRecovery = true;
                    reason = "File checksum corrupted (Expected: " + userFile.getChecksum() + ", Got: " + actualHash + ")";
                }
            }

            if (needsRecovery) {
                log.warn("Integrity issue detected for file: {}. Reason: {}. Triggering recovery...", userFile.getFilePath(), reason);
                report.append(" - Alert: ").append(userFile.getFilePath()).append(" (Owner: ").append(userFile.getOwnerName()).append(") - ").append(reason).append("\n");
                
                boolean restored = restoreService.restoreSingleFile(userFile.getFilePath());
                if (restored) {
                    recoveredCount++;
                    report.append("   Result: SUCCESS - File restored from backup.\n");
                    log.info("Auto-recovery successful for file: {}", userFile.getFilePath());
                } else {
                    report.append("   Result: FAILED - Could not restore file from backup.\n");
                    log.error("Auto-recovery failed for file: {}", userFile.getFilePath());
                }
            }
        }

        report.append("\nSummary: Checked ").append(checkedCount)
              .append(" file(s). Recovered ").append(recoveredCount).append(" file(s).");
        
        log.info("Auto-recovery cycle finished. Status: {} files recovered.", recoveredCount);
        return report.toString();
    }
}
