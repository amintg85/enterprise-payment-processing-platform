package com.payplatform.payment.config;

import com.payplatform.core.support.BackoffPolicy;
import com.payplatform.core.support.RetryExecutor;
import com.payplatform.payment.integration.ProcessorUnavailableException;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(PaymentProperties.class)
public class PaymentConfig {

    @Bean
    public RetryExecutor processorRetryExecutor(PaymentProperties properties) {
        PaymentProperties.Retry retry = properties.getRetry();
        BackoffPolicy backoff = new BackoffPolicy(retry.getInitialBackoff(), retry.getMultiplier(),
                retry.getMaxBackoff(), 0.2);
        return new RetryExecutor(retry.getMaxAttempts(), backoff,
                e -> e instanceof ProcessorUnavailableException,
                d -> Thread.sleep(d.toMillis()));
    }
}
