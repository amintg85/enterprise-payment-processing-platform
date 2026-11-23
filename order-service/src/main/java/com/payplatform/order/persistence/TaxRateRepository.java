package com.payplatform.order.persistence;

import com.payplatform.order.domain.TaxCategory;
import com.payplatform.order.domain.TaxRate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TaxRateRepository extends JpaRepository<TaxRate, UUID> {

    List<TaxRate> findByRegion(String region);

    Optional<TaxRate> findByRegionAndTaxCategory(String region, TaxCategory taxCategory);

    List<TaxRate> findAllByOrderByRegionAscTaxCategoryAsc();
}
