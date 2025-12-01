package com.destore.pricing.repository;

import com.destore.pricing.entity.CustomerTierView;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CustomerTierViewRepository extends JpaRepository<CustomerTierView, String> {
}
