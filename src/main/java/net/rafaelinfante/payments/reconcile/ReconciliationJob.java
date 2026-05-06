package net.rafaelinfante.payments.reconcile;

import net.rafaelinfante.payments.config.GatewayProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class ReconciliationJob {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationJob.class);

    private final ReconciliationService reconciliationService;
    private final boolean enabled;

    ReconciliationJob(ReconciliationService reconciliationService, GatewayProperties properties) {
        this.reconciliationService = reconciliationService;
        this.enabled = properties.reconciliation().enabled();
    }

    @Scheduled(
            fixedDelayString = "${payments.reconciliation.fixed-delay}",
            initialDelayString = "${payments.reconciliation.fixed-delay}")
    void run() {
        if (!enabled) {
            return;
        }
        ReconciliationReport report = reconciliationService.reconcile();
        if (report.scanned() > 0) {
            log.info("reconciliation: scanned={} matched={} mismatched={} skipped={} errors={}",
                    report.scanned(), report.matched(), report.mismatched(),
                    report.skipped(), report.errors());
        }
    }
}
