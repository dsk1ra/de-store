package com.destore.analytics.repository;

import com.destore.analytics.entity.StoreSalesDaily;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface StoreSalesDailyRepository extends JpaRepository<StoreSalesDaily, Long> {

    Optional<StoreSalesDaily> findBySalesDateAndStoreId(LocalDate salesDate, String storeId);

    List<StoreSalesDaily> findByStoreIdOrderBySalesDateDesc(String storeId);

    List<StoreSalesDaily> findBySalesDateBetweenOrderBySalesDateDesc(LocalDate from, LocalDate to);
}
