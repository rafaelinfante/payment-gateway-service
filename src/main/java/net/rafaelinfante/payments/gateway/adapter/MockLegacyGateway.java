package net.rafaelinfante.payments.gateway.adapter;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.rafaelinfante.payments.config.GatewayProperties;
import net.rafaelinfante.payments.domain.CaptureMethod;
import net.rafaelinfante.payments.domain.Money;
import net.rafaelinfante.payments.gateway.CaptureCommand;
import net.rafaelinfante.payments.gateway.CardChargeCommand;
import net.rafaelinfante.payments.gateway.CardDetails;
import net.rafaelinfante.payments.gateway.CheckoutCommand;
import net.rafaelinfante.payments.gateway.CheckoutSession;
import net.rafaelinfante.payments.gateway.GatewayOutcome;
import net.rafaelinfante.payments.gateway.GatewayResult;
import net.rafaelinfante.payments.gateway.PaymentGateway;
import net.rafaelinfante.payments.gateway.RefundCommand;
import net.rafaelinfante.payments.gateway.TokenChargeCommand;
import org.springframework.stereotype.Component;

/**
 * Stand-in for an old in-house gateway, exercising the same hosted-checkout flow as the real ones
 * but with no credentials. {@link #startCheckout} returns a link to a small local checkout page
 * (served by {@code MockCheckoutController}); paying there posts a signed webhook back, so the
 * whole redirect &rarr; pay &rarr; webhook lifecycle runs end to end out of the box. A tiny ledger
 * keyed by reference backs status lookups and the reconciliation job.
 */
@Component
public class MockLegacyGateway implements PaymentGateway {

    static final String ID = "mock-legacy";

    public record Checkout(Money amount, CaptureMethod captureMethod, GatewayOutcome outcome) {
    }

    private final String baseUrl;
    private final Map<String, Checkout> ledger = new ConcurrentHashMap<>();

    public MockLegacyGateway(GatewayProperties properties) {
        this.baseUrl = properties.baseUrl();
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public CheckoutSession startCheckout(CheckoutCommand command) {
        String reference = newReference();
        ledger.put(reference, new Checkout(command.amount(), command.captureMethod(), GatewayOutcome.PENDING));
        return new CheckoutSession(reference, baseUrl + "/mock-checkout/" + reference);
    }

    @Override
    public GatewayResult chargeToken(TokenChargeCommand command) {
        boolean declined = command.token() != null && command.token().toLowerCase().contains("decline");
        return directCharge(command.captureMethod(), declined);
    }

    @Override
    public GatewayResult chargeCard(CardChargeCommand command) {
        return directCharge(command.captureMethod(), declined(command.card()));
    }

    private GatewayResult directCharge(CaptureMethod captureMethod, boolean declined) {
        String reference = newReference();
        if (declined) {
            ledger.put(reference, new Checkout(null, captureMethod, GatewayOutcome.FAILED));
            return GatewayResult.failed(reference, "DECLINED", "issuer declined the card");
        }
        GatewayOutcome outcome = captureMethod == CaptureMethod.AUTOMATIC
                ? GatewayOutcome.CAPTURED : GatewayOutcome.AUTHORIZED;
        ledger.put(reference, new Checkout(null, captureMethod, outcome));
        return GatewayResult.of(reference, outcome, outcome.name());
    }

    private static boolean declined(CardDetails card) {
        if (card == null) {
            return false;
        }
        String number = card.number() == null ? "" : card.number();
        String holder = card.holderName() == null ? "" : card.holderName().toLowerCase();
        return number.endsWith("0002") || holder.contains("decline");
    }

    private static String newReference() {
        return "LGY-" + UUID.randomUUID().toString().substring(0, 18).replace("-", "");
    }

    @Override
    public GatewayResult capture(CaptureCommand command) {
        setOutcome(command.gatewayReference(), GatewayOutcome.CAPTURED);
        return GatewayResult.of(command.gatewayReference(), GatewayOutcome.CAPTURED, "CAPTURED");
    }

    @Override
    public GatewayResult refund(RefundCommand command) {
        setOutcome(command.gatewayReference(), GatewayOutcome.REFUNDED);
        return GatewayResult.of(command.gatewayReference(), GatewayOutcome.REFUNDED, "REFUNDED");
    }

    @Override
    public GatewayResult fetchStatus(String gatewayReference) {
        GatewayOutcome outcome = Optional.ofNullable(ledger.get(gatewayReference))
                .map(Checkout::outcome).orElse(GatewayOutcome.PENDING);
        return GatewayResult.of(gatewayReference, outcome, outcome.name());
    }

    /** Used by the mock hosted-checkout page to render the amount and pick the right outcome. */
    public Optional<Checkout> lookup(String reference) {
        return Optional.ofNullable(ledger.get(reference));
    }

    /** Test seam: force a reference into a given state to simulate gateway-side drift. */
    public void forceState(String reference, GatewayOutcome outcome) {
        setOutcome(reference, outcome);
    }

    private void setOutcome(String reference, GatewayOutcome outcome) {
        ledger.merge(reference,
                new Checkout(null, CaptureMethod.AUTOMATIC, outcome),
                (existing, fresh) -> new Checkout(existing.amount(), existing.captureMethod(), outcome));
    }
}
