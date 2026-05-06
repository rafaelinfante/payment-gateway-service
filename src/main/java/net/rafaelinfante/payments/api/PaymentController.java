package net.rafaelinfante.payments.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import net.rafaelinfante.payments.api.dto.AmountRequest;
import net.rafaelinfante.payments.api.dto.CreatePaymentRequest;
import net.rafaelinfante.payments.api.dto.PageResponse;
import net.rafaelinfante.payments.api.dto.PaymentEventResponse;
import net.rafaelinfante.payments.api.dto.PaymentResponse;
import net.rafaelinfante.payments.domain.CaptureMethod;
import net.rafaelinfante.payments.domain.Money;
import net.rafaelinfante.payments.domain.Payment;
import net.rafaelinfante.payments.gateway.CardDetails;
import net.rafaelinfante.payments.service.CreatePaymentSpec;
import net.rafaelinfante.payments.service.PaymentService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/payments")
@Tag(name = "Payments", description = "Create, capture, refund and query payments")
class PaymentController {

    private static final String IDEMPOTENCY_HEADER = "Idempotency-Key";

    private final PaymentService paymentService;
    private final PaymentMapper mapper;

    PaymentController(PaymentService paymentService, PaymentMapper mapper) {
        this.paymentService = paymentService;
        this.mapper = mapper;
    }

    @PostMapping
    @Operation(summary = "Create a payment", description = "Authorizes (and optionally captures) a payment "
            + "through the selected gateway. Pass an Idempotency-Key header to make retries safe.")
    ResponseEntity<PaymentResponse> create(
            @Valid @RequestBody CreatePaymentRequest request,
            @RequestHeader(value = IDEMPOTENCY_HEADER, required = false) String idempotencyKey) {

        CaptureMethod captureMethod = request.captureMethod() != null
                ? request.captureMethod()
                : CaptureMethod.AUTOMATIC;
        CardDetails card = request.card() == null ? null : new CardDetails(
                request.card().number(), request.card().expiryMonth(), request.card().expiryYear(),
                request.card().cvc(), request.card().holderName());
        CreatePaymentSpec spec = new CreatePaymentSpec(
                Money.of(request.amount(), request.currency()),
                request.gateway(),
                captureMethod,
                request.customerReference(),
                request.description(),
                request.returnUrl(),
                request.flow(),
                request.paymentMethodToken(),
                card);

        Payment payment = paymentService.createPayment(spec, idempotencyKey);
        return ResponseEntity
                .created(URI.create("/api/v1/payments/" + payment.getId()))
                .body(mapper.toResponse(payment));
    }

    @PostMapping("/{id}/capture")
    @Operation(summary = "Capture an authorized payment")
    PaymentResponse capture(
            @PathVariable UUID id,
            @RequestBody(required = false) AmountRequest body,
            @RequestHeader(value = IDEMPOTENCY_HEADER, required = false) String idempotencyKey) {
        Long amount = body != null ? body.amount() : null;
        return mapper.toResponse(paymentService.capturePayment(id, amount, idempotencyKey));
    }

    @PostMapping("/{id}/refund")
    @Operation(summary = "Refund a captured payment, fully or partially")
    PaymentResponse refund(
            @PathVariable UUID id,
            @RequestBody(required = false) AmountRequest body,
            @RequestHeader(value = IDEMPOTENCY_HEADER, required = false) String idempotencyKey) {
        Long amount = body != null ? body.amount() : null;
        return mapper.toResponse(paymentService.refundPayment(id, amount, idempotencyKey));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Fetch a payment by id")
    PaymentResponse get(@PathVariable UUID id) {
        return mapper.toResponse(paymentService.getPayment(id));
    }

    @GetMapping
    @Operation(summary = "List payments")
    PageResponse<PaymentResponse> list(Pageable pageable) {
        Page<Payment> page = paymentService.listPayments(pageable);
        return PageResponse.from(page, mapper.toResponses(page.getContent()));
    }

    @GetMapping("/{id}/events")
    @Operation(summary = "Return the audit trail of a payment")
    List<PaymentEventResponse> events(@PathVariable UUID id) {
        return mapper.toEventResponses(paymentService.history(id));
    }
}
