package com.destore.notification.service;

import com.destore.notification.entity.Notification;
import com.destore.notification.entity.NotificationType;
import com.destore.notification.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class NotificationService {

    private final NotificationRepository notificationRepository;

    /**
     * Persisting is the delivery: there is no mail server in the prototype, so the
     * notification table is the outbox a store manager reads.
     */
    @Transactional
    public Notification record(NotificationType type, String recipient, String subject, String body, String reference) {
        Notification notification = notificationRepository.save(Notification.builder()
                .type(type)
                .recipient(recipient)
                .subject(subject)
                .body(body)
                .reference(reference)
                .build());

        log.info("Notification [{}] to {}: {}", type, recipient, subject);
        return notification;
    }

    public List<Notification> recent() {
        return notificationRepository.findTop100ByOrderByIdDesc();
    }

    public List<Notification> byType(NotificationType type) {
        return notificationRepository.findByTypeOrderByIdDesc(type);
    }

    public List<Notification> byRecipient(String recipient) {
        return notificationRepository.findByRecipientOrderByIdDesc(recipient);
    }
}
