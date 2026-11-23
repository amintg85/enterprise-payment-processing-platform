package com.payplatform.core.money;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Arrays;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MoneyMathTest {

    @ParameterizedTest(name = "{0} * {1}bps = {2}")
    @CsvSource({
            "10000, 290, 290",   // exact
            "1, 5000, 1",        // 0.5 rounds half-up
            "1, 4999, 0",
            "333, 1500, 50",     // 49.95 -> 50
            "199, 725, 14",      // 14.4275 -> 14
            "0, 725, 0",
            "-1000, 1000, -100"
    })
    void basisPointsRoundHalfUp(long amount, long bps, long expected) {
        assertThat(MoneyMath.basisPoints(amount, bps)).isEqualTo(expected);
    }

    @Test
    void allocationAlwaysSumsToTotal() {
        Random random = new Random(42);
        for (int run = 0; run < 1_000; run++) {
            long[] weights = random.longs(1 + random.nextInt(8), 0, 10_000).toArray();
            long total = random.nextInt(100_000);
            long[] parts = MoneyMath.allocate(total, weights);
            long weightSum = Arrays.stream(weights).sum();
            assertThat(Arrays.stream(parts).sum()).isEqualTo(weightSum == 0 ? 0 : total);
            for (int i = 0; i < weights.length; i++) {
                if (weights[i] == 0) {
                    assertThat(parts[i]).isZero();
                }
            }
        }
    }

    @Test
    void allocationGivesRemainderToLargestFractionsAndBreaksTiesByIndex() {
        assertThat(MoneyMath.allocate(100, new long[]{1, 1, 1})).containsExactly(34, 33, 33);
        assertThat(MoneyMath.allocate(10, new long[]{3000, 1000})).containsExactly(8, 2);
        assertThat(MoneyMath.allocate(1, new long[]{1, 3})).containsExactly(0, 1);
    }

    @Test
    void allocationRejectsNegativeInput() {
        assertThatThrownBy(() -> MoneyMath.allocate(-1, new long[]{1})).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MoneyMath.allocate(1, new long[]{-1})).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void moneyRejectsMixedCurrencyArithmeticAndNormalizesCodes() {
        assertThat(Money.of(5, "usd").currency()).isEqualTo("USD");
        assertThatThrownBy(() -> Money.of(1, "USD").plus(Money.of(1, "EUR")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Currency mismatch");
        assertThatThrownBy(() -> Money.of(1, "XXZ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Money.of(Long.MAX_VALUE, "USD").plus(Money.of(1, "USD")))
                .isInstanceOf(ArithmeticException.class);
    }
}
