package net.rafaelinfante.payments.reconcile;

public record ReconciliationReport(int scanned, int matched, int mismatched, int skipped, int errors) {
}
