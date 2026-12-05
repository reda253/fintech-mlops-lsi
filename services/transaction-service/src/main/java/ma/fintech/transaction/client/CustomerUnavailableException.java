package ma.fintech.transaction.client;

/**
 * customer-service could not resolve the card (down, timeout, 5xx). Nothing is stored: without a
 * customer the transaction cannot even be saved {@code EN_ATTENTE} (D54), so the caller gets a 503
 * and retries with the same {@code transNum}.
 */
public class CustomerUnavailableException extends RuntimeException {

    public CustomerUnavailableException(Throwable cause) {
        super("customer-service unavailable", cause);
    }
}
