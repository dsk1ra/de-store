package com.destore.notification.repository;

import com.destore.notification.entity.Notification;
import com.destore.notification.entity.NotificationType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    List<Notification> findTop100ByOrderByIdDesc();

    List<Notification> findByTypeOrderByIdDesc(NotificationType type);

    List<Notification> findByRecipientOrderByIdDesc(String recipient);
}
