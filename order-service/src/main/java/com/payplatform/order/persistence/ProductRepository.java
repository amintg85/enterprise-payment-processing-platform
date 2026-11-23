package com.payplatform.order.persistence;

import com.payplatform.order.domain.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.UUID;

public interface ProductRepository extends JpaRepository<Product, UUID> {

    Page<Product> findByMerchantId(UUID merchantId, Pageable pageable);

    boolean existsByMerchantIdAndSku(UUID merchantId, String sku);

    /**
     * Atomically reserves stock. Returns 0 when there is not enough stock (or the product is
     * inactive), so concurrent checkouts can never oversell.
     */
    @Modifying(flushAutomatically = true)
    @Query(value = """
            UPDATE products
            SET stock_quantity = stock_quantity - :qty, version = version + 1, updated_at = :now
            WHERE id = :id AND active AND stock_quantity >= :qty
            """, nativeQuery = true)
    int reserveStock(@Param("id") UUID id, @Param("qty") int qty, @Param("now") Instant now);

    @Modifying(flushAutomatically = true)
    @Query(value = """
            UPDATE products
            SET stock_quantity = stock_quantity + :qty, version = version + 1, updated_at = :now
            WHERE id = :id
            """, nativeQuery = true)
    int releaseStock(@Param("id") UUID id, @Param("qty") int qty, @Param("now") Instant now);

    @Modifying(flushAutomatically = true)
    @Query(value = """
            UPDATE products
            SET stock_quantity = stock_quantity + :delta, version = version + 1, updated_at = :now
            WHERE id = :id AND stock_quantity + :delta >= 0
            """, nativeQuery = true)
    int adjustStock(@Param("id") UUID id, @Param("delta") int delta, @Param("now") Instant now);
}
