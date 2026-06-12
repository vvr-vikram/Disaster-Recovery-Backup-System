package com.enterprise.backup.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@EnableScheduling
public class ScheduledBackupService {

    private static final Logger log = LoggerFactory.getLogger(ScheduledBackupService.class);

    @Autowired
    private BackupService backupService;

    @Autowired
    private DisasterSimulationService disasterSimulationService;

    /**
     * Triggers a scheduled backup. Configured in application.properties.
     * Default: Every 5 minutes (0_slash_5_asterisk_asterisk_asterisk_asterisk).
     */
    @Scheduled(cron = "${backup.schedule.cron}")
    public void runScheduledBackup() {
        log.info("Cron Triggered: Executing scheduled Incremental Backup...");
        try {
            backupService.triggerBackup("INCREMENTAL");
        } catch (Exception e) {
            log.error("Failed to run scheduled backup", e);
        }
    }

    /**
     * Runs auto-recovery scan. Configured in application.properties.
     * Default: Every 30 seconds.
     */
    @Scheduled(cron = "${backup.auto-recovery.cron}")
    public void runScheduledAutoRecovery() {
        log.debug("Cron Triggered: Checking file storage integrity...");
        try {
            disasterSimulationService.runAutoRecovery();
        } catch (Exception e) {
            log.error("Failed to run scheduled auto-recovery check", e);
        }
    }

    /**
     * Daily retention cleanup at midnight.
     */
    @Scheduled(cron = "0 0 0 * * *")
    public void runScheduledRetentionPolicy() {
        log.info("Cron Triggered: Running backup retention policy...");
        try {
            backupService.runRetentionPolicy();
        } catch (Exception e) {
            log.error("Failed to run scheduled retention policy", e);
        }
    }
}
