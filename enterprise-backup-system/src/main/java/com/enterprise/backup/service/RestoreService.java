package com.enterprise.backup.service;

import com.enterprise.backup.entity.BackupMetadata;
import com.enterprise.backup.entity.RestoreLog;
import com.enterprise.backup.entity.UserFile;
import com.enterprise.backup.repository.BackupMetadataRepository;
import com.enterprise.backup.repository.RestoreLogRepository;
import com.enterprise.backup.repository.UserFileRepository;
import com.enterprise.backup.util.CryptoUtils;
import com.enterprise.backup.util.HashUtils;
import com.enterprise.backup.util.CompressionUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import java.io.*;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.TimeUnit;

@Service
public class RestoreService {

    private static final Logger log = LoggerFactory.getLogger(RestoreService.class);

    @Autowired
    private BackupMetadataRepository backupMetadataRepository;

    @Autowired
    private RestoreLogRepository restoreLogRepository;

    @Autowired
    private UserFileRepository userFileRepository;

    @Value("${spring.datasource.username}")
    private String dbUsername;

    @Value("${spring.datasource.password}")
    private String dbPassword;

    @Value("${mysql.cli.path}")
    private String mysqlCliPath;

    @Value("${backup.storage.primary-dir}")
    private String primaryDir;

    @Value("${backup.security.encryption-key}")
    private String encryptionKey;

    @PostConstruct
    public void init() {
        File prim = new File(primaryDir);
        if (!prim.exists()) {
            prim.mkdirs();
        }
    }

    /**
     * Triggers backup restoration synchronously to ensure caller knows status.
     */
    public RestoreLog restoreBackup(String backupId) {
        log.info("Starting restoration request for backup ID: {}", backupId);
        
        RestoreLog restoreLog = new RestoreLog();
        restoreLog.setBackupId(backupId);
        restoreLog.setRestoreTime(LocalDateTime.now());
        restoreLog.setStatus("IN_PROGRESS");
        restoreLog.setDetails("Initializing restore operation...\n");
        restoreLog = restoreLogRepository.save(restoreLog);

        StringBuilder logDetails = new StringBuilder(restoreLog.getDetails());
        File tempDir = new File("C:/enterprise_backup/storage/temp", "restore_" + backupId);
        tempDir.mkdirs();

        try {
            // 1. Fetch target backup metadata
            Optional<BackupMetadata> backupOpt = backupMetadataRepository.findById(backupId);
            if (!backupOpt.isPresent()) {
                throw new IllegalArgumentException("Backup metadata not found for ID: " + backupId);
            }
            BackupMetadata targetBackup = backupOpt.get();
            if (!targetBackup.getStatus().equals("COMPLETED")) {
                throw new IllegalStateException("Cannot restore from a failed or incomplete backup.");
            }

            logDetails.append("Target backup found. Type: ").append(targetBackup.getType())
                      .append(", Timestamp: ").append(targetBackup.getTimestamp()).append("\n");

            // 2. Determine restoration chain for files
            List<BackupMetadata> restorationChain = getRestorationChain(targetBackup);
            logDetails.append("Computed restoration chain (size: ").append(restorationChain.size()).append("):\n");
            for (BackupMetadata b : restorationChain) {
                logDetails.append(" - ").append(b.getType()).append(" Backup: ").append(b.getId())
                          .append(" (").append(b.getTimestamp()).append(")\n");
            }

            // 3. Restore Database
            // The database is always restored to the SQL dump of the target backup directly, since we do full dumps.
            logDetails.append("Restoring database to point-in-time of target backup...\n");
            File targetBackupDir = new File(targetBackup.getLocation());
            File encDbDump = new File(targetBackupDir, "database.sql.gz.enc");
            
            if (!encDbDump.exists()) {
                throw new FileNotFoundException("Encrypted database backup file not found: " + encDbDump.getAbsolutePath());
            }

            File decryptedDbGzip = new File(tempDir, "database.sql.gz");
            File decompressedDbSql = new File(tempDir, "database.sql");

            logDetails.append("Decrypting database dump...\n");
            CryptoUtils.decryptFile(encDbDump, decryptedDbGzip, encryptionKey);

            logDetails.append("Decompressing database dump...\n");
            CompressionUtils.ungzipFile(decryptedDbGzip, decompressedDbSql);

            logDetails.append("Executing SQL restore on MySQL server...\n");
            executeSqlRestore(decompressedDbSql);
            logDetails.append("Database restoration completed successfully.\n");

            // 4. Restore Files
            logDetails.append("Restoring file storage. Clearing active primary directory...\n");
            clearDirectory(new File(primaryDir));

            for (BackupMetadata step : restorationChain) {
                logDetails.append("Applying files from backup: ").append(step.getId()).append("...\n");
                File stepBackupDir = new File(step.getLocation());
                File encFilesZip = new File(stepBackupDir, "files.zip.enc");
                
                if (!encFilesZip.exists()) {
                    throw new FileNotFoundException("Encrypted files ZIP archive not found: " + encFilesZip.getAbsolutePath());
                }

                File decZip = new File(tempDir, "files_" + step.getId() + ".zip");
                CryptoUtils.decryptFile(encFilesZip, decZip, encryptionKey);
                
                // Extract to primary directory (overlaying files)
                CompressionUtils.unzipDirectory(decZip, new File(primaryDir));
            }
            logDetails.append("File storage extraction completed.\n");

            // 5. Data Consistency Verification
            logDetails.append("Verifying data consistency between restored database and storage files...\n");
            List<UserFile> registeredFiles = userFileRepository.findByIsDeletedFalse();
            int matched = 0;
            int mismatched = 0;
            int missing = 0;

            for (UserFile userFile : registeredFiles) {
                File physicalFile = new File(primaryDir, userFile.getFilePath());
                if (!physicalFile.exists()) {
                    logDetails.append("[WARNING] File registry entry exists, but physical file is missing: ")
                              .append(userFile.getFilePath()).append(" (Owner: ").append(userFile.getOwnerName()).append(")\n");
                    missing++;
                } else {
                    String actualChecksum = HashUtils.calculateSHA256(physicalFile);
                    if (actualChecksum.equals(userFile.getChecksum())) {
                        matched++;
                    } else {
                        logDetails.append("[ERROR] File checksum mismatch: ")
                                  .append(userFile.getFilePath()).append(" (Owner: ").append(userFile.getOwnerName())
                                  .append("). Expected: ").append(userFile.getChecksum())
                                  .append(", Got: ").append(actualChecksum).append("\n");
                        mismatched++;
                    }
                }
            }

            logDetails.append("Consistency Validation Summary:\n")
                      .append(" - Total registered files: ").append(registeredFiles.size()).append("\n")
                      .append(" - Healthy files matched: ").append(matched).append("\n")
                      .append(" - Corrupted files (checksum mismatch): ").append(mismatched).append("\n")
                      .append(" - Missing files: ").append(missing).append("\n");

            if (mismatched == 0 && missing == 0) {
                logDetails.append("SUCCESS: Data consistency validation passed with 100% integrity.\n");
                restoreLog.setStatus("COMPLETED");
            } else {
                logDetails.append("WARNING: Restore finished, but with consistency validation warnings.\n");
                restoreLog.setStatus("COMPLETED_WITH_WARNINGS");
            }

        } catch (Exception e) {
            log.error("Restore process failed for backup ID: {}", backupId, e);
            logDetails.append("FATAL ERROR: Restoring failed: ").append(e.getMessage()).append("\n");
            restoreLog.setStatus("FAILED");
        } finally {
            // Clean up temp restore directory
            deleteDirectoryRecursive(tempDir);
            
            // Save final log details
            restoreLog.setDetails(logDetails.toString());
            restoreLog = restoreLogRepository.save(restoreLog);
        }

        return restoreLog;
    }

    /**
     * Resolves the list of backups needed to restore the storage files chronologically.
     */
    private List<BackupMetadata> getRestorationChain(BackupMetadata targetBackup) {
        List<BackupMetadata> chain = new ArrayList<>();
        
        if (targetBackup.getType().equalsIgnoreCase("FULL")) {
            chain.add(targetBackup);
            return chain;
        }

        if (targetBackup.getType().equalsIgnoreCase("DIFFERENTIAL")) {
            String parentId = targetBackup.getParentBackupId();
            if (parentId == null) {
                chain.add(targetBackup);
                return chain;
            }
            Optional<BackupMetadata> parentOpt = backupMetadataRepository.findById(parentId);
            if (parentOpt.isPresent()) {
                chain.add(parentOpt.get()); // Add the base FULL backup
            }
            chain.add(targetBackup); // Add the DIFFERENTIAL backup
            return chain;
        }

        // INCREMENTAL backup: we need the FULL base, plus all intermediate INCREMENTAL backups up to target
        if (targetBackup.getType().equalsIgnoreCase("INCREMENTAL")) {
            String parentId = targetBackup.getParentBackupId();
            if (parentId == null) {
                chain.add(targetBackup);
                return chain;
            }
            Optional<BackupMetadata> parentOpt = backupMetadataRepository.findById(parentId);
            if (!parentOpt.isPresent()) {
                chain.add(targetBackup);
                return chain;
            }
            
            BackupMetadata baseFull = parentOpt.get();
            chain.add(baseFull);

            // Fetch all backups completed between the base FULL and target INCREMENTAL, sorted chronologically
            List<BackupMetadata> allBackups = backupMetadataRepository.findAll();
            List<BackupMetadata> intermediates = new ArrayList<>();
            for (BackupMetadata b : allBackups) {
                if (b.getStatus().equals("COMPLETED") && 
                    b.getTimestamp().isAfter(baseFull.getTimestamp()) && 
                    b.getTimestamp().isBefore(targetBackup.getTimestamp())) {
                    
                    if (b.getType().equalsIgnoreCase("INCREMENTAL")) {
                        intermediates.add(b);
                    }
                }
            }
            
            // Sort chronologically
            intermediates.sort(Comparator.comparing(BackupMetadata::getTimestamp));
            chain.addAll(intermediates);
            chain.add(targetBackup);
        }

        return chain;
    }

    private void executeSqlRestore(File sqlFile) throws Exception {
        log.info("Executing MySQL CLI restore from: {}", sqlFile.getAbsolutePath());
        
        // Run mysql command using ProcessBuilder and pipe standard input
        List<String> command = new ArrayList<>();
        command.add(mysqlCliPath);
        command.add("-u" + dbUsername);
        command.add("-p" + dbPassword);
        command.add("disaster_recovery_db");

        ProcessBuilder processBuilder = new ProcessBuilder(command);
        Process process = processBuilder.start();

        // Feed sql commands into mysql stdin stream
        try (OutputStream os = process.getOutputStream();
             FileInputStream fis = new FileInputStream(sqlFile)) {
            
            byte[] buffer = new byte[8192];
            int len;
            while ((len = fis.read(buffer)) > 0) {
                os.write(buffer, 0, len);
            }
            os.flush();
        }

        boolean completed = process.waitFor(2, TimeUnit.MINUTES);
        if (!completed) {
            process.destroyForcibly();
            throw new RuntimeException("MySQL CLI database restore timed out.");
        }

        int exitCode = process.exitValue();
        if (exitCode != 0) {
            throw new RuntimeException("MySQL CLI database restore failed with exit code: " + exitCode);
        }
        log.info("MySQL CLI restore completed successfully.");
    }

    /**
     * Restores a single file from the latest completed backup that contains it.
     */
    public boolean restoreSingleFile(String relativeFilePath) {
        log.info("Partial restore requested for file path: {}", relativeFilePath);
        
        // Find latest completed backup
        Optional<BackupMetadata> latestBackupOpt = backupMetadataRepository
            .findFirstByStatusOrderByTimestampDesc("COMPLETED");
        if (!latestBackupOpt.isPresent()) {
            log.error("No backup found to restore file from.");
            return false;
        }

        // We search through the restoration chain of the latest backup to extract just this file
        List<BackupMetadata> chain = getRestorationChain(latestBackupOpt.get());
        Collections.reverse(chain); // Start searching from latest backup backwards to get the most recent version

        File tempDir = new File("C:/enterprise_backup/storage/temp", "partial_" + UUID.randomUUID());
        tempDir.mkdirs();

        try {
            for (BackupMetadata step : chain) {
                File stepBackupDir = new File(step.getLocation());
                File encFilesZip = new File(stepBackupDir, "files.zip.enc");
                
                if (!encFilesZip.exists()) continue;

                File decZip = new File(tempDir, "files.zip");
                CryptoUtils.decryptFile(encFilesZip, decZip, encryptionKey);
                
                // Inspect zip file and extract only our file
                boolean extracted = extractFileFromZip(decZip, relativeFilePath, new File(primaryDir, relativeFilePath));
                
                // If extracted successfully, we can delete the temp zip and stop
                decZip.delete();
                if (extracted) {
                    log.info("Successfully partially restored file {} from backup ID: {}", relativeFilePath, step.getId());
                    return true;
                }
            }
        } catch (Exception e) {
            log.error("Failed to partially restore file: {}", relativeFilePath, e);
        } finally {
            deleteDirectoryRecursive(tempDir);
        }

        log.warn("File {} could not be found in any backup archives.", relativeFilePath);
        return false;
    }

    private boolean extractFileFromZip(File zipFile, String zipEntryName, File targetFile) throws IOException {
        try (FileInputStream fis = new FileInputStream(zipFile);
             java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(fis)) {
            
            java.util.zip.ZipEntry entry = zis.getNextEntry();
            byte[] buffer = new byte[8192];
            while (entry != null) {
                // Check if this matches our entry
                if (entry.getName().replace("\\", "/").equals(zipEntryName.replace("\\", "/"))) {
                    targetFile.getParentFile().mkdirs();
                    try (FileOutputStream fos = new FileOutputStream(targetFile)) {
                        int len;
                        while ((len = zis.read(buffer)) > 0) {
                            fos.write(buffer, 0, len);
                        }
                    }
                    return true;
                }
                entry = zis.getNextEntry();
            }
        }
        return false;
    }

    private void clearDirectory(File dir) {
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isDirectory()) {
                    clearDirectory(f);
                    f.delete();
                } else {
                    f.delete();
                }
            }
        }
    }

    private boolean deleteDirectoryRecursive(File path) {
        File[] files = path.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isDirectory()) {
                    deleteDirectoryRecursive(f);
                } else {
                    f.delete();
                }
            }
        }
        return path.delete();
    }
}
