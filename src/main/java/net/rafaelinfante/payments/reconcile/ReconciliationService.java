package net.rafaelinfante.payments.reconcile;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import net.rafaelinfante.payments.config.GatewayProperties;
import net.rafaelinfante.payments.domain.EventSource;
import net.rafaelinfante.payments.domain.Payment;
import net.rafaelinfante.payments.domain.PaymentStatus;
import net.rafaelinfante.payments.gateway.GatewayCallExecutor;
import net.rafaelinfante.payments.gateway.GatewayResult;
import net.rafaelinfante.payments.gateway.PaymentGateway;
import net.rafaelinfante.payments.gateway.GatewayRegistry;
import net.rafaelinfante.payments.repository.PaymentRepository;
import net.rafaelinfante.payments.service.PaymentStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;

/**
 * Compares the stored state of in-flight payments against what each gateway reports, and
 * corrects drift (a capture or refund whose webhook we never received). Status lookups fan out
 * on virtual threads: the work is almost entirely waiting on the network, which is exactly what
 * virtual threads are good at, so a batch of a hundred runs in roughly the time of the slowest
 * single call.
 */
@Service
public class ReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);
    private static final Set<PaymentStatus> IN_FLIGHT =
            EnumSet.of(PaymentStatus.PENDING, PaymentStatus.AUTHORIZED, PaymentStatus.PARTIALLY_REFUNDED);

    private enum Outcome { MATCHED, MISMATCH, SKIPPED, ERROR }

    private final GatewayRegistry registry;
    private final GatewayCallExecutor executor;
    private final PaymentStore store;
    private final PaymentRepository payments;
    private final int batchSize;

    public ReconciliationService(GatewayRegistry registry, GatewayCallExecutor executor, PaymentStore store,
                                 PaymentRepository payments, GatewayProperties properties) {
        this.registry = registry;
        this.executor = executor;
        this.store = store;
        this.payments = payments;
        this.batchSize = properties.reconciliation().batchSize();
    }

    public ReconciliationReport reconcile() {
        List<Payment> candidates = payments.findByStatusInOrderByCreatedAtAsc(IN_FLIGHT, Limit.of(batchSize));
        if (candidates.isEmpty()) {
            return new ReconciliationReport(0, 0, 0, 0, 0);
        }

        List<Outcome> outcomes;
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Outcome>> futures = candidates.stream()
                    .map(payment -> pool.submit(() -> reconcileOne(payment)))
                    .toList();
            outcomes = futures.stream().map(ReconciliationService::join).toList();
        }

        return new ReconciliationReport(
                candidates.size(),
                count(outcomes, Outcome.MATCHED),
                count(outcomes, Outcome.MISMATCH),
                count(outcomes, Outcome.SKIPPED),
                count(outcomes, Outcome.ERROR));
    }

    private Outcome reconcileOne(Payment payment) {
        PaymentGateway gateway = registry.resolve(payment.getGateway());
        if (!gateway.supportsStatusQuery() || payment.getGatewayReference() == null) {
            return Outcome.SKIPPED;
        }
        try {
            GatewayResult result = executor.execute(gateway.id(), "status",
                    () -> gateway.fetchStatus(payment.getGatewayReference()));
            store.markReconciled(payment.getId());

            PaymentStatus reported = result.outcome().toPaymentStatus();
            if (reported != payment.getStatus()) {
                log.warn("reconciliation drift on payment {}: stored={} gateway={}",
                        payment.getId(), payment.getStatus(), reported);
                store.applyExternalOutcome(payment.getId(), result.outcome(), EventSource.RECONCILIATION,
                        "reconciled from " + payment.getStatus());
                return Outcome.MISMATCH;
            }
            return Outcome.MATCHED;
        } catch (RuntimeException e) {
            log.warn("reconciliation failed for payment {}: {}", payment.getId(), e.getMessage());
            return Outcome.ERROR;
        }
    }

    private static Outcome join(Future<Outcome> future) {
        try {
            return future.get();
        } catch (ExecutionException e) {
            return Outcome.ERROR;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Outcome.ERROR;
        }
    }

    private static int count(List<Outcome> outcomes, Outcome target) {
        return (int) outcomes.stream().filter(o -> o == target).count();
    }
}
