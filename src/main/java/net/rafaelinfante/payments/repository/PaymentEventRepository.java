package net.rafaelinfante.payments.repository;

import java.util.List;
import java.util.UUID;
import net.rafaelinfante.payments.domain.PaymentEvent;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentEventRepository extends JpaRepository<PaymentEvent, Long> {

    List<PaymentEvent> findByPaymentIdOrderByCreatedAtAsc(UUID paymentId);
}
