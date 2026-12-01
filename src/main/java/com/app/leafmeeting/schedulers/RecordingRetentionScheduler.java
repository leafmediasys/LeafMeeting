package com.app.leafmeeting.schedulers;

import com.app.leafmeeting.services.RecordingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled background task that purges expired meeting recordings from object storage
 * and updates their status to DELETED according to retention policies.
 */
@Component
public class RecordingRetentionScheduler {

    private static final Logger log = LoggerFactory.getLogger(RecordingRetentionScheduler.class);

    private final RecordingService recordingService;

    public RecordingRetentionScheduler(RecordingService recordingService) {
        this.recordingService = recordingService;
    }

    /**
     * Runs hourly to purge expired recordings.
     */
    @Scheduled(cron = "${app.recordings.retention-cron}")
    public void purgeExpiredRecordings() {
        try {
            int purged = recordingService.cleanupExpiredRecordings();
            if (purged > 0) {
                log.info("Purged {} expired meeting recordings from storage", purged);
            }
        } catch (Exception ex) {
            log.error("Failed to run recording retention cleanup job", ex);
        }
    }
}
