package net.rafaelinfante.payments.api;

import java.util.List;
import net.rafaelinfante.payments.api.dto.PaymentEventResponse;
import net.rafaelinfante.payments.api.dto.PaymentResponse;
import net.rafaelinfante.payments.domain.Payment;
import net.rafaelinfante.payments.domain.PaymentEvent;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper
public interface PaymentMapper {

    @Mapping(target = "redirectUrl", source = "checkoutUrl")
    PaymentResponse toResponse(Payment payment);

    PaymentEventResponse toResponse(PaymentEvent event);

    List<PaymentResponse> toResponses(List<Payment> payments);

    List<PaymentEventResponse> toEventResponses(List<PaymentEvent> events);
}
