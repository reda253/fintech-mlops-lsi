package ma.fintech.risk.client;

import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * The few retries §3.6 allows, done by hand: the pools have automatic retries off (D60), and each
 * caller says which failures are safe to repeat.
 */
final class Retries {

    private Retries() {
    }

    static <T> T withRetries(int retries, Predicate<RuntimeException> retryable, Supplier<T> call) {
        for (int attempt = 0; ; attempt++) {
            try {
                return call.get();
            } catch (RuntimeException e) {
                if (attempt >= retries || !retryable.test(e)) {
                    throw e;
                }
            }
        }
    }
}
