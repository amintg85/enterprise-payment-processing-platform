package com.payplatform.core.money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.Comparator;
import java.util.stream.IntStream;

/**
 * Exact helpers for basis-point percentages and proportional allocation of minor-unit amounts.
 */
public final class MoneyMath {

    private static final BigDecimal TEN_THOUSAND = BigDecimal.valueOf(10_000);

    private MoneyMath() {
    }

    /**
     * Returns {@code amountMinor * bps / 10_000}, rounded half-up to a whole minor unit.
     */
    public static long basisPoints(long amountMinor, long bps) {
        return BigDecimal.valueOf(amountMinor)
                .multiply(BigDecimal.valueOf(bps))
                .divide(TEN_THOUSAND, 0, RoundingMode.HALF_UP)
                .longValueExact();
    }

    /**
     * Splits {@code total} across buckets proportionally to {@code weights} using the
     * largest-remainder method, so the parts always sum exactly to {@code total}.
     * Ties on remainder are broken by bucket index to keep the result deterministic.
     */
    public static long[] allocate(long total, long[] weights) {
        if (total < 0) {
            throw new IllegalArgumentException("total must be >= 0");
        }
        long weightSum = Arrays.stream(weights).peek(w -> {
            if (w < 0) {
                throw new IllegalArgumentException("weights must be >= 0");
            }
        }).sum();
        long[] parts = new long[weights.length];
        if (total == 0 || weightSum == 0) {
            return parts;
        }
        BigDecimal[] remainders = new BigDecimal[weights.length];
        long allocated = 0;
        for (int i = 0; i < weights.length; i++) {
            BigDecimal exact = BigDecimal.valueOf(total).multiply(BigDecimal.valueOf(weights[i]));
            BigDecimal[] qr = exact.divideAndRemainder(BigDecimal.valueOf(weightSum));
            parts[i] = qr[0].longValueExact();
            remainders[i] = qr[1];
            allocated += parts[i];
        }
        long leftover = total - allocated;
        int[] order = IntStream.range(0, weights.length).boxed()
                .sorted(Comparator.<Integer, BigDecimal>comparing(i -> remainders[i]).reversed()
                        .thenComparing(i -> i))
                .mapToInt(Integer::intValue)
                .toArray();
        for (int k = 0; k < leftover; k++) {
            parts[order[k]]++;
        }
        return parts;
    }
}
