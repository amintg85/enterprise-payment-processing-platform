package com.payplatform.notification.persistence;

import com.payplatform.notification.domain.DeliveryStatus;
import com.payplatform.notification.domain.WebhookDelivery;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface WebhookDeliveryRepository extends JpaRepository<WebhookDelivery, UUID> {

    Page<WebhookDelivery> findByMerchantIdOrderByCreatedAtDesc(UUID merchantId, Pageable pageable);

    Page<WebhookDelivery> findByMerchantIdAndStatusOrderByCreatedAtDesc(UUID merchantId, DeliveryStatus status,
                                                                        Pageable pageable);

    List<WebhookDelivery> findByEventId(UUID eventId);

    long countByStatus(DeliveryStatus status);
}