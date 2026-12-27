package name.abuchen.portfolio.datatransfer.scalable;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import name.abuchen.portfolio.datatransfer.scalable.ScalableData.Movement;
import name.abuchen.portfolio.datatransfer.scalable.ScalableData.Report;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.AccountTransaction.Type;
import name.abuchen.portfolio.model.BuySellEntry;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.Transaction;
import name.abuchen.portfolio.model.Transaction.Unit;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.util.Isin;

/** Compares settled broker movements against both sides of the selected PP portfolio. */
@SuppressWarnings("nls")
public final class ScalableImport
{
    public enum Status
    {
        READY, DUPLICATE, AMBIGUOUS, UNSUPPORTED, INCOMPLETE, UNKNOWN_SECURITY, CANCELLED, PENDING, CURRENCY
    }

    public record Row(Movement movement, Status status, String portfolioId, String accountId, String securityId,
                    String sourcePortfolioId)
    {
    }

    private record Key(LocalDate day, Type type, String currency, String isin)
    {
        boolean trade()
        {
            return type == Type.BUY || type == Type.SELL;
        }

        boolean related(Key other)
        {
            return type == other.type && currency.equals(other.currency) && Objects.equals(isin, other.isin)
                            && Math.abs(ChronoUnit.DAYS.between(day, other.day)) <= 7;
        }
    }

    private record Amount(long money, long shares)
    {
        Amount plus(Amount other)
        {
            return new Amount(Math.addExact(money, other.money), Math.addExact(shares, other.shares));
        }
    }

    private final Portfolio target;
    private final Account account;
    private final Report report;
    private final Map<String, List<Security>> securities = new HashMap<>();
    private final Map<Key, Amount> booked = new HashMap<>();
    private final Map<Key, Set<Amount>> bookedItems = new HashMap<>();
    private final Map<Key, Amount> incoming = new HashMap<>();
    private final Set<Key> conflicts = new HashSet<>();
    private final Set<String> matchedIds = new HashSet<>();
    private final Set<String> repeatedIds = new HashSet<>();

    private ScalableImport(Client client, Portfolio target, Report report)
    {
        if (target == null || target.isRetired() || !client.getPortfolios().contains(target))
            throw new IllegalArgumentException();
        this.target = target;
        this.account = target.getReferenceAccount();
        this.report = report;
        if (account == null || account.isRetired() || !client.getAccounts().contains(account))
            throw new IllegalArgumentException();

        for (var security : client.getSecurities())
            if (security.getIsin() != null)
                securities.computeIfAbsent(security.getIsin(), key -> new ArrayList<>()).add(security);

        var bySource = new HashMap<String, Movement>();
        for (var movement : report.movements())
            if (bySource.put(source(movement), movement) != null)
                repeatedIds.add(movement.id());

        var cashEntries = new HashSet<>(account.getTransactions());
        var trades = new HashSet<>(target.getTransactions());
        for (var owner : client.getAccounts())
            for (var entry : owner.getTransactions())
            {
                var candidate = bySource.get(entry.getSource());
                if (owner == account)
                    index(entry, trades, candidate);
                else if (candidate != null)
                    conflicts.add(key(candidate));
            }

        // A delivery or a trade against a different cash account may already account for the shares.
        for (var entry : target.getTransactions())
        {
            if (entry.getCrossEntry() instanceof BuySellEntry trade && trade.getAccount() == account
                            && cashEntries.contains(trade.getAccountTransaction()))
                continue;
            var type = entry.getType().isPurchase() ? Type.BUY : Type.SELL;
            conflicts.add(new Key(entry.getDateTime().toLocalDate(), type, account.getCurrencyCode(),
                            entry.getSecurity().getIsin()));
        }

        for (var movement : report.movements())
        {
            var key = key(movement);
            if (key == null || matchedIds.contains(movement.id()))
                continue;
            if (movement.cancellation() || !"SETTLED".equals(movement.status()))
            {
                if (movement.cancellation())
                    conflicts.add(key);
                continue;
            }
            try
            {
                incoming.merge(key, amount(movement, key), Amount::plus);
            }
            catch (ArithmeticException e)
            {
                conflicts.add(key);
            }
        }
    }

    private void index(AccountTransaction entry, Set<PortfolioTransaction> trades, Movement candidate)
    {
        var type = switch (entry.getType())
        {
            case TRANSFER_IN -> Type.DEPOSIT;
            case TRANSFER_OUT -> Type.REMOVAL;
            default -> entry.getType();
        };
        var key = new Key(entry.getDateTime().toLocalDate(), type, entry.getCurrencyCode(),
                        entry.getSecurity() == null ? null : entry.getSecurity().getIsin());
        long shares = 0;
        if (key.trade())
        {
            if (!(entry.getCrossEntry() instanceof BuySellEntry trade) || trade.getPortfolio() != target
                            || !trades.contains(trade.getPortfolioTransaction()))
            {
                conflicts.add(key);
                if (candidate != null)
                    conflicts.add(key(candidate));
                return;
            }
            shares = trade.getPortfolioTransaction().getShares();
        }
        var value = new Amount(entry.getAmount(), shares);
        // Remove exact source matches from both daily totals so partial imports can resume.
        if (candidate != null)
        {
            var expected = key(candidate);
            if (key.equals(expected) && !candidate.cancellation() && "SETTLED".equals(candidate.status()))
            {
                try
                {
                    if (value.equals(amount(candidate, key)) && matchedIds.add(candidate.id()))
                        return;
                }
                catch (ArithmeticException e)
                {
                    // Invalid or edited amounts need manual reconciliation.
                }
            }
            conflicts.add(expected);
            conflicts.add(key);
        }
        bookedItems.computeIfAbsent(key, k -> new HashSet<>()).add(value);
        booked.merge(key, value, Amount::plus);
    }

    private static Key key(Movement m)
    {
        var type = switch (m.type())
        {
            case "BUY" -> Type.BUY;
            case "SELL" -> Type.SELL;
            case "DISTRIBUTION" -> Type.DIVIDENDS;
            case "INTEREST" -> m.amount() != null && m.amount().signum() < 0 ? Type.INTEREST_CHARGE : Type.INTEREST;
            case "FEE" -> Type.FEES;
            case "DEPOSIT" -> Type.DEPOSIT;
            case "WITHDRAWAL" -> Type.REMOVAL;
            default -> null;
        };
        return type == null ? null : new Key(m.date(), type, m.currency(), m.isin());
    }

    private static long units(BigDecimal value, int scale)
    {
        if (value == null || value.signum() < 0 || value.precision() > 30 || value.scale() < -20 || value.scale() > 30)
            throw new ArithmeticException();
        return value.movePointRight(scale).longValueExact();
    }

    private static long money(BigDecimal value)
    {
        return units(value, Values.Money.precision());
    }

    private static Amount amount(Movement m, Key key)
    {
        if (m.amount() == null || m.amount().signum() != (key.type().isDebit() ? -1 : 1))
            throw new ArithmeticException();
        var quantity = key.trade() ? units(m.quantity(), Values.Share.precision()) : 0;
        if (key.trade() && quantity == 0)
            throw new ArithmeticException();
        return new Amount(money(m.amount().abs()), quantity);
    }

    // Only a reconciled gross amount can establish that missing cost fields stand for zero.
    private static boolean balanced(Movement m, Key key, Amount amount)
    {
        var fee = m.fees() == null ? 0 : money(m.fees());
        var tax = m.taxes() == null ? 0 : money(m.taxes());
        if (key.type() == Type.FEES)
            return fee == 0 && tax == 0 && (m.gross() == null || money(m.gross()) == amount.money());
        if (key.type() == Type.INTEREST_CHARGE && (fee != 0 || tax != 0))
            return false;
        if (key.type() == Type.INTEREST && fee != 0)
            return false;
        long cost = Math.addExact(fee, tax);
        long gross = Math.addExact(amount.money(), key.type().isDebit() ? -cost : cost);
        return gross > 0 && (m.gross() == null ? m.fees() != null && m.taxes() != null : money(m.gross()) == gross);
    }

    private String source(Movement m)
    {
        // Keep broker identifiers out of annotations and exported statements.
        var id = report.portfolioId() + "\n" + m.id();
        return "Scalable Capital #" + UUID.nameUUIDFromBytes(id.getBytes(StandardCharsets.UTF_8));
    }

    private Status status(Movement m, Security security)
    {
        if (m.cancellation() || "CANCELLED".equals(m.status()))
            return Status.CANCELLED;
        if (repeatedIds.contains(m.id()))
            return Status.AMBIGUOUS;
        if (m.status() == null || m.status().isBlank() || "REVIEW".equals(m.status()))
            return Status.INCOMPLETE;
        if (!"SETTLED".equals(m.status()))
            return Status.PENDING;
        var key = key(m);
        if (key == null)
            return Status.UNSUPPORTED;
        if (m.date().isBefore(report.since()) || m.date().isAfter(LocalDate.now()))
            return Status.INCOMPLETE;
        if (m.currency() == null || !m.currency().equals(account.getCurrencyCode())
                        || CurrencyUnit.getInstance(m.currency()) == null)
            return Status.CURRENCY;
        if ((key.trade() || key.type() == Type.DIVIDENDS || m.isin() != null)
                        && (security == null || !m.isin().matches(Isin.PATTERN) || !Isin.isValid(m.isin())))
            return Status.UNKNOWN_SECURITY;
        try
        {
            var value = amount(m, key);
            if (conflicts.contains(key))
                return Status.AMBIGUOUS;
            if (matchedIds.contains(m.id()))
                return Status.DUPLICATE;
            if (booked.containsKey(key))
            {
                // A single order may already be booked as several fills. Never select only the unmatched part.
                return booked.get(key).equals(incoming.get(key)) ? Status.DUPLICATE : Status.AMBIGUOUS;
            }
            if (booked.entrySet().stream().anyMatch(e -> key.related(e.getKey())
                            && (value.equals(e.getValue()) || e.getValue().equals(incoming.get(key))
                                            || bookedItems.get(e.getKey()).contains(value))))
                return Status.AMBIGUOUS;
            // A deposit or withdrawal may actually be one side of an internal transfer.
            if (key.type() == Type.DEPOSIT || key.type() == Type.REMOVAL)
                return Status.UNSUPPORTED;
            if (security != null && security.isRetired())
                return Status.UNKNOWN_SECURITY;
            if (security != null && !m.currency().equals(security.getCurrencyCode()))
                return Status.CURRENCY;
            if (security != null && (key.type() == Type.INTEREST || key.type() == Type.INTEREST_CHARGE))
                return Status.UNSUPPORTED;
            if (!key.trade() && m.quantity() != null && m.quantity().signum() != 0)
            {
                if (key.type() != Type.DIVIDENDS)
                    return Status.UNSUPPORTED;
                units(m.quantity(), Values.Share.precision());
            }
            return balanced(m, key, value) ? Status.READY : Status.INCOMPLETE;
        }
        catch (ArithmeticException e)
        {
            return Status.INCOMPLETE;
        }
    }

    private Security security(Movement m)
    {
        var found = securities.get(m.isin());
        return found != null && found.size() == 1 ? found.getFirst() : null;
    }

    private Row row(Movement m)
    {
        var security = security(m);
        return new Row(m, status(m, security), target.getUUID(), account.getUUID(),
                        security == null ? null : security.getUUID(), report.portfolioId());
    }

    public static List<Row> preview(Client client, Portfolio target, Report report)
    {
        var comparison = new ScalableImport(client, target, report);
        return report.movements().stream().map(comparison::row).toList();
    }

    private AccountTransaction prepare(Movement m)
    {
        var key = key(m);
        var value = amount(m, key);
        var security = security(m);
        AccountTransaction cash;
        Transaction detail;
        if (key.trade())
        {
            var pair = new BuySellEntry(target, account);
            pair.setType(key.type() == Type.BUY ? PortfolioTransaction.Type.BUY : PortfolioTransaction.Type.SELL);
            pair.setAmount(value.money());
            pair.setCurrencyCode(key.currency());
            pair.setDate(key.day().atStartOfDay());
            pair.setSecurity(security);
            pair.setShares(value.shares());
            pair.setSource(source(m));
            cash = pair.getAccountTransaction();
            detail = pair.getPortfolioTransaction();
        }
        else
        {
            cash = new AccountTransaction(key.day().atStartOfDay(), key.currency(), value.money(), security, key.type());
            cash.setSource(source(m));
            if (m.quantity() != null)
                cash.setShares(units(m.quantity(), Values.Share.precision()));
            detail = cash;
        }
        if (m.fees() != null && m.fees().signum() > 0)
            detail.addUnit(new Unit(Unit.Type.FEE, Money.of(m.currency(), money(m.fees()))));
        if (m.taxes() != null && m.taxes().signum() > 0)
            detail.addUnit(new Unit(Unit.Type.TAX, Money.of(m.currency(), money(m.taxes()))));
        return cash;
    }

    /** Call on the model thread and notify the editor once after a successful batch. */
    public static void apply(Client client, Portfolio target, Report report, List<Row> selected)
    {
        var comparison = new ScalableImport(client, target, report);
        var available = new HashSet<>(report.movements().stream().map(comparison::row).toList());
        var batch = new ArrayList<AccountTransaction>();
        for (var row : selected)
        {
            if (row.status() != Status.READY || !available.remove(row))
                throw new IllegalArgumentException();
            batch.add(comparison.prepare(row.movement()));
        }

        var account = target.getReferenceAccount();
        try
        {
            for (var cash : batch)
            {
                if (cash.getCrossEntry() instanceof BuySellEntry trade)
                    trade.insert();
                else
                    account.addTransaction(cash);
            }
        }
        catch (RuntimeException e)
        {
            // BuySellEntry inserts the cash side first and may fail before the second side.
            for (var cash : batch)
            {
                account.shallowDeleteTransaction(cash, client);
                if (cash.getCrossEntry() instanceof BuySellEntry trade)
                    target.shallowDeleteTransaction(trade.getPortfolioTransaction(), client);
            }
            throw e;
        }
    }
}
