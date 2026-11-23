package com.payplatform.app.config;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.payplatform.core.merchant.MerchantDirectory;
import com.payplatform.core.merchant.MerchantSnapshot;
import com.payplatform.order.domain.CouponView;
import com.payplatform.order.domain.ProductView;
import com.payplatform.order.service.CatalogService;
import com.payplatform.order.service.CouponService;
import com.payplatform.order.service.TaxService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.cache.interceptor.LoggingCacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.Jackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import java.time.Duration;
import java.util.Map;

/**
 * Redis-backed caches.
 *
 * <ul>
 *   <li>Each cache has a typed JSON serializer (no polymorphic type info in Redis).</li>
 *   <li>The manager is transaction-aware: puts and evictions issued inside a transaction are
 *       applied only after commit, so an update that rolls back never evicts or overwrites, and
 *       readers cannot re-cache the old row between eviction and commit.</li>
 *   <li>Cache errors are logged and treated as a miss so a Redis outage degrades latency rather
 *       than availability. Trade-off: a failed eviction leaves a stale entry until its TTL.</li>
 * </ul>
 */
@Configuration
@EnableCaching
public class CacheConfig implements CachingConfigurer {

    @Bean
    public RedisCacheManager cacheManager(RedisConnectionFactory connectionFactory, ObjectMapper objectMapper,
                                          @Value("${platform.cache.default-ttl:PT10M}") Duration defaultTtl,
                                          @Value("${platform.cache.tax-rates-ttl:PT1H}") Duration taxTtl) {
        ObjectMapper mapper = objectMapper.copy().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        RedisCacheConfiguration base = RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(defaultTtl)
                .disableCachingNullValues()
                .prefixCacheNameWith("epp:")
                .serializeKeysWith(SerializationPair.fromSerializer(new StringRedisSerializer()));

        Map<String, RedisCacheConfiguration> caches = Map.of(
                CatalogService.CACHE, typed(base, mapper, ProductView.class),
                CouponService.CACHE, typed(base, mapper, CouponView.class),
                TaxService.CACHE, typed(base, mapper, TaxService.TaxRateTable.class).entryTtl(taxTtl),
                MerchantDirectory.CACHE, typed(base, mapper, MerchantSnapshot.class));

        return RedisCacheManager.builder(connectionFactory)
                .cacheDefaults(base)
                .withInitialCacheConfigurations(caches)
                .disableCreateOnMissingCache()
                .transactionAware()
                .build();
    }

    @Override
    public CacheErrorHandler errorHandler() {
        return new LoggingCacheErrorHandler(true);
    }

    private static <T> RedisCacheConfiguration typed(RedisCacheConfiguration base, ObjectMapper mapper, Class<T> type) {
        return base.serializeValuesWith(SerializationPair.fromSerializer(new Jackson2JsonRedisSerializer<>(mapper, type)));
    }
}
