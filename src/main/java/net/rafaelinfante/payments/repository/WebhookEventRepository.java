package net.rafaelinfante.payments.repository;

import net.rafaelinfante.payments.domain.WebhookEvent;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WebhookEventRepository extends JpaRepository<WebhookEvent, Long> {

    boolean existsByGatewayAndExternalId(String gateway, String externalId);
}
