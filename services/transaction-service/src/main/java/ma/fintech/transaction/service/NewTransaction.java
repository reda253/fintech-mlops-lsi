package ma.fintech.transaction.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** A transaction as received, before card resolution. {@code cardNumber} is never stored nor logged. */
public record NewTransaction(String transNum, String cardNumber, LocalDateTime transDateTime, BigDecimal amount,
                             String category, String merchant, double merchLat, double merchLong) {

    @Override
    public String toString() {
        return "NewTransaction[transNum=" + transNum + ", cardNumber=****, amount=" + amount + "]";
    }
}
