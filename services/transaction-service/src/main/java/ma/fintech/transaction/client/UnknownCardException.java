package ma.fintech.transaction.client;

/** customer-service has no customer for this card ({@code 404} on lookup, {@code 422} for our caller). */
public class UnknownCardException extends RuntimeException {

    public UnknownCardException() {
        super("Unknown card (no customer for this card number)");
    }
}
