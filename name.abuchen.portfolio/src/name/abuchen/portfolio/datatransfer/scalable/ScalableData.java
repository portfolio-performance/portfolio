package name.abuchen.portfolio.datatransfer.scalable;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Broker amounts are decimal units in the stated currency, not PP minor units. */
public final class ScalableData
{
    private ScalableData()
    {
    }

    /**
     * The net amount carries the broker cash sign. Quantity, gross principal,
     * fees and taxes are unsigned. Absent details remain null.
     */
    public record Movement(String id, LocalDate date, String type, String currency, BigDecimal amount, String isin,
                    BigDecimal quantity, BigDecimal gross, BigDecimal fees, BigDecimal taxes, String status,
                    boolean cancellation)
    {
        public Movement
        {
            if (id == null || id.isBlank() || type == null || type.isBlank())
                throw new IllegalArgumentException();
            Objects.requireNonNull(date);
        }
    }

    /** Security holdings by ISIN. Crypto is flagged separately and never booked here. */
    public record Report(String portfolioId, LocalDate since, BigDecimal cash, Map<String, BigDecimal> holdings,
                    List<Movement> movements, boolean hasCrypto)
    {
        public Report
        {
            if (portfolioId == null || portfolioId.isBlank())
                throw new IllegalArgumentException();
            Objects.requireNonNull(since);
            Objects.requireNonNull(cash);
            holdings = Map.copyOf(holdings);
            movements = List.copyOf(movements);
        }
    }
}
