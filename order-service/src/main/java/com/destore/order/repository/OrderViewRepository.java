package com.destore.order.repository;

import com.destore.order.entity.OrderView;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OrderViewRepository extends JpaRepository<OrderView, String> {
    List<OrderView> findByCustomerIdOrderByPlacedAtDesc(String customerId);

    List<OrderView> findByStatusOrderByPlacedAtDesc(String status);
}
