package com.enterprise.backup.service;

import com.enterprise.backup.entity.BackupMetadata;
import com.enterprise.backup.repository.BackupMetadataRepository;
import com.enterprise.backup.util.CryptoUtils;
import com.enterprise.backup.util.HashUtils;
import com.enterprise.backup.util.CompressionUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.*;

@Service
public class BackupService {

    private static final Logger log = LoggerFactory.getLogger(BackupService.class);

    @Autowired
    private BackupMetadataRepository backupMetadataRepository;

    @Value("${spring.datasource.username}")
    private String dbUsername;

    @Value("${spring.datasource.password}")
    private String dbPassword;

    @Value("${mysql.dump.path}")
    private String mysqlDumpPath;

    @Value("${backup.storage.primary-dir}")
    private String primaryDir;

    @Value("${backup.storage.backup-dir}")
    private String backupDir;

    @Value("${backup.storage.s3-region-1-dir}")
    private String s3Region1Dir;

    @Value("${backup.storage.s3-region-2-dir}")
    private String s3Region2Dir;

    @Value("${backup.security.encryption-key}")
    private String encryptionKey;

    @Value("${backup.retention.days}")
    private int retentionDays;

    private ExecutorService executorService;

    @PostConstruct
    public void init() {
        // Create storage directories if they do not exist
        createDirectory(primaryDir);
        createDirectory(backupDir);
        createDirectory(s3Region1Dir);
        createDirectory(s3Region2Dir);
        createDirectory("C:/enterprise_backup/storage/temp");
        
        // Setup fixed thread pool for parallel backup executions
        this.executorService = Executors.newFixedThreadPool(4);
        log.info("Backup Service initialized successfully. Storage directories set up.");
    }

    private void createDirectory(String path) {
        File dir = new File(path);
        if (!dir.exists()) {
            boolean created = dir.mkdirs();
            if (created) {
                log.info("Created directory: {}", path);
            }
        }
    }

    /**
     * Entry point to trigger backup asynchronously or synchronously.
     */
    public BackupMetadata triggerBackup(String type) {
        String backupId = UUID.randomUUID().toString();
        LocalDateTime now = LocalDateTime.now();
        String timestampStr = now.format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
        
        // Define destination file name pattern
        String backupSubDirName = "backup_" + type + "_" + timestampStr + "_" + backupId.substring(0, 8);
        File destSubDir = new File(backupDir, backupSubDirName);
        destSubDir.mkdirs();

        BackupMetadata metadata = new BackupMetadata(
            backupId, 
            type.toUpperCase(), 
            now, 
            destSubDir.getAbsolutePath(), 
            "PENDING"
        );
        
        // Find parent FULL backup if incremental or differential
        if (!type.equalsIgnoreCase("FULL")) {
            Optional<BackupMetadata> parentOpt = backupMetadataRepository
                .findFirstByTypeAndStatusOrderByTimestampDesc("FULL", "COMPLETED");
            if (parentOpt.isPresent()) {
                metadata.setParentBackupId(parentOpt.get().getId());
            } else {
                log.warn("No parent FULL backup found. Promoting this backup to FULL.");
                metadata.setType("FULL");
            }
        }

        metadata = backupMetadataRepository.save(metadata);
        
        final BackupMetadata finalMetadata = metadata;
        
        // Process the backup asynchronously
        CompletableFuture.runAsync(() -> executeBackupProcess(finalMetadata, destSubDir), executorService)
            .exceptionally(throwable -> {
                log.error("Asynchronous backup failed for ID: {}", backupId, throwable);
                finalMetadata.setStatus("FAILED");
                backupMetadataRepository.save(finalMetadata);
                return null;
            });

        return metadata;
    }

    private void executeBackupProcess(BackupMetadata metadata, File destSubDir) {
        log.info("Starting backup process for ID: {}, Type: {}", metadata.getId(), metadata.getType());
        metadata.setStatus("IN_PROGRESS");
        backupMetadataRepository.save(metadata);

        File tempDir = new File("C:/enterprise_backup/storage/temp", metadata.getId());
        tempDir.mkdirs();

        try {
            // Define intermediate files
            File tempDbDump = new File(tempDir, "database.sql");
            File tempFilesArchive = new File(tempDir, "files.zip");

            // Define final secure output files
            File finalDbEncryptedFile = new File(destSubDir, "database.sql.gz.enc");
            File finalFilesEncryptedFile = new File(destSubDir, "files.zip.enc");

            // Execute DB backup and File storage backup in parallel
            Callable<Boolean> dbBackupTask = () -> {
                backupDatabase(tempDbDump);
                // Compress DB SQL dump
                File tempDbGzip = new File(tempDir, "database.sql.gz");
                CompressionUtils.gzipFile(tempDbDump, tempDbGzip);
                // Encrypt DB Gzipped dump
                CryptoUtils.encryptFile(tempDbGzip, finalDbEncryptedFile, encryptionKey);
                return true;
            };

            Callable<Boolean> filesBackupTask = () -> {
                backupFiles(tempFilesArchive, metadata);
                // Encrypt files ZIP archive
                CryptoUtils.encryptFile(tempFilesArchive, finalFilesEncryptedFile, encryptionKey);
                return true;
            };

            List<Callable<Boolean>> tasks = new ArrayList<>();
            tasks.add(dbBackupTask);
            tasks.add(filesBackupTask);

            // Execute parallel tasks and wait
            List<Future<Boolean>> results = executorService.invokeAll(tasks);
            for (Future<Boolean> result : results) {
                result.get(); // Will throw exception if execution failed
            }

            // Compute sizes and checksums of the final encrypted files
            long dbSize = finalDbEncryptedFile.length();
            long filesSize = finalFilesEncryptedFile.length();
            long totalSize = dbSize + filesSize;

            // Compute aggregate hash based on both archive hashes
            String dbHash = HashUtils.calculateSHA256(finalDbEncryptedFile);
            String filesHash = HashUtils.calculateSHA256(finalFilesEncryptedFile);
            String combinedHash = HashUtils.calculateSHA256(dbHash + filesHash);

            // Replicate backups to secondary regions (Mumbai & Hyderabad)
            replicateToRegions(destSubDir);

            // Update Metadata
            metadata.setStatus("COMPLETED");
            metadata.setSizeBytes(totalSize);
            metadata.setChecksum(combinedHash);
            backupMetadataRepository.save(metadata);
            
            log.info("Backup successfully completed for ID: {}. Combined Checksum: {}", metadata.getId(), combinedHash);

        } catch (Exception e) {
            log.error("Failed to execute backup sequence for ID: {}", metadata.getId(), e);
            metadata.setStatus("FAILED");
            backupMetadataRepository.save(metadata);
        } finally {
            // Clean up temporary workspace directory
            deleteDirectoryRecursive(tempDir);
        }
    }

    private void backupDatabase(File outputFile) throws Exception {
        log.info("Running mysqldump for database: disaster_recovery_db");
        
        // Build mysqldump command line for Windows
        List<String> command = new ArrayList<>();
        command.add(mysqlDumpPath);
        command.add("-u" + dbUsername);
        command.add("-p" + dbPassword);
        command.add("--databases");
        command.add("disaster_recovery_db");
        command.add("--ignore-table=disaster_recovery_db.backup_metadata");
        command.add("--ignore-table=disaster_recovery_db.restore_logs");
        command.add("--result-file=" + outputFile.getAbsolutePath().replace("\\", "/"));

        ProcessBuilder processBuilder = new ProcessBuilder(command);
        Process process = processBuilder.start();

        boolean completed = process.waitFor(2, TimeUnit.MINUTES);
        if (!completed) {
            process.destroyForcibly();
            throw new RuntimeException("mysqldump execution timed out.");
        }

        int exitCode = process.exitValue();
        if (exitCode != 0) {
            throw new RuntimeException("mysqldump failed with exit code: " + exitCode);
        }
        log.info("mysqldump completed successfully. Output size: {} bytes", outputFile.length());
    }

    private void backupFiles(File outputZipFile, BackupMetadata metadata) throws IOException {
        log.info("Running files backup for storage directory. Type: {}", metadata.getType());
        File primaryStorage = new File(primaryDir);
        
        if (metadata.getType().equalsIgnoreCase("FULL")) {
            // Full backup: zip everything in the primary storage directory
            CompressionUtils.zipDirectory(primaryStorage, outputZipFile);
        } else {
            // Incremental / Differential Backup
            // Find base backup timestamp
            LocalDateTime sinceTime = LocalDateTime.MIN;
            if (metadata.getType().equalsIgnoreCase("INCREMENTAL")) {
                // Find latest completed backup timestamp
                Optional<BackupMetadata> lastOpt = backupMetadataRepository
                    .findFirstByStatusOrderByTimestampDesc("COMPLETED");
                if (lastOpt.isPresent()) {
                    sinceTime = lastOpt.get().getTimestamp();
                }
            } else if (metadata.getType().equalsIgnoreCase("DIFFERENTIAL")) {
                // Find latest completed FULL backup timestamp
                Optional<BackupMetadata> lastFullOpt = backupMetadataRepository
                    .findFirstByTypeAndStatusOrderByTimestampDesc("FULL", "COMPLETED");
                if (lastFullOpt.isPresent()) {
                    sinceTime = lastFullOpt.get().getTimestamp();
                }
            }
            
            // Collect files modified/created after sinceTime
            File tempIncrementalDir = new File("C:/enterprise_backup/storage/temp/inc_" + metadata.getId());
            tempIncrementalDir.mkdirs();

            collectModifiedFiles(primaryStorage, primaryStorage, tempIncrementalDir, sinceTime);

            // Zip the collected modified files
            CompressionUtils.zipDirectory(tempIncrementalDir, outputZipFile);
            
            // Clean up temporary incremental directory
            deleteDirectoryRecursive(tempIncrementalDir);
        }
        log.info("Files backup zipped successfully. Output size: {} bytes", outputZipFile.length());
    }

    private void collectModifiedFiles(File rootDir, File currentDir, File tempIncDir, LocalDateTime sinceTime) throws IOException {
        File[] files = currentDir.listFiles();
        if (files == null) return;

        for (File file : files) {
            if (file.isDirectory()) {
                collectModifiedFiles(rootDir, file, tempIncDir, sinceTime);
            } else {
                long lastModifiedMillis = file.lastModified();
                LocalDateTime lastModifiedTime = LocalDateTime.ofInstant(
                    java.time.Instant.ofEpochMilli(lastModifiedMillis),
                    java.time.ZoneId.systemDefault()
                );
                
                // If file is modified or created after the last backup timestamp, copy it
                if (lastModifiedTime.isAfter(sinceTime)) {
                    String relativePath = rootDir.toURI().relativize(file.toURI()).getPath();
                    File copyTarget = new File(tempIncDir, relativePath);
                    copyTarget.getParentFile().mkdirs();
                    Files.copy(file.toPath(), copyTarget.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    log.info("Incremental backup adding changed file: {}", relativePath);
                }
            }
        }
    }

    private void replicateToRegions(File localBackupDir) throws IOException {
        log.info("Replicating backup files to multi-region storage (ap-south-1 Mumbai & ap-south-2 Hyderabad)...");
        
        File region1Dest = new File(s3Region1Dir, localBackupDir.getName());
        File region2Dest = new File(s3Region2Dir, localBackupDir.getName());
        
        region1Dest.mkdirs();
        region2Dest.mkdirs();

        File[] files = localBackupDir.listFiles();
        if (files == null) return;

        for (File file : files) {
            // Copy to Region 1 (Mumbai)
            Files.copy(
                file.toPath(), 
                new File(region1Dest, file.getName()).toPath(), 
                StandardCopyOption.REPLACE_EXISTING
            );
            // Copy to Region 2 (Hyderabad)
            Files.copy(
                file.toPath(), 
                new File(region2Dest, file.getName()).toPath(), 
                StandardCopyOption.REPLACE_EXISTING
            );
        }
        log.info("Multi-region replication completed successfully.");
    }

    /**
     * Scheduled job to run retention policy and delete backups older than configuration.
     */
    public void runRetentionPolicy() {
        log.info("Executing backup retention policy. Removing backups older than {} days...", retentionDays);
        LocalDateTime cutoffDate = LocalDateTime.now().minusDays(retentionDays);
        
        List<BackupMetadata> allBackups = backupMetadataRepository.findAll();
        for (BackupMetadata backup : allBackups) {
            if (backup.getTimestamp().isBefore(cutoffDate)) {
                log.info("Deleting expired backup ID: {}, Date: {}", backup.getId(), backup.getTimestamp());
                
                // Delete physical files
                deleteBackupDirectory(new File(backup.getLocation()));
                // Delete replicas in Region 1 and Region 2
                String folderName = new File(backup.getLocation()).getName();
                deleteBackupDirectory(new File(s3Region1Dir, folderName));
                deleteBackupDirectory(new File(s3Region2Dir, folderName));

                // Delete DB record
                backupMetadataRepository.delete(backup);
            }
        }
        log.info("Retention policy execution completed.");
    }

    private void deleteBackupDirectory(File dir) {
        if (dir.exists()) {
            deleteDirectoryRecursive(dir);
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
