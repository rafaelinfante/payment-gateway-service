package net.rafaelinfante.payments.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.rafaelinfante.payments.domain.Payment;
import net.rafaelinfante.payments.domain.PaymentStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    Optional<Payment> findByIdempotencyKey(String idempotencyKey);

    Optional<Payment> findByGatewayAndGatewayReference(String gateway, String gatewayReference);

    List<Payment> findByStatusInOrderByCreatedAtAsc(Collection<PaymentStatus> statuses, Limit limit);
}
