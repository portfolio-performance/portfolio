package name.abuchen.portfolio.ui.handlers;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import name.abuchen.portfolio.datatransfer.scalable.ScalableData.Report;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.money.Values;

/** Compare the entire current inventory, independently of the transaction lookback. */
record ScalableBalances(BigDecimal cash, List<Holding> holdings)
{
    record Holding(String isin, String security, BigDecimal broker, BigDecimal local)
    {
        BigDecimal difference()
        {
            return broker.subtract(local);
        }
    }

    static List<Portfolio> targets(Client client)
    {
        return client.getPortfolios().stream().filter(p -> !p.isRetired() && p.getReferenceAccount() != null
                        && !p.getReferenceAccount().isRetired() && client.getAccounts().contains(p.getReferenceAccount())
                        && "EUR".equals(p.getReferenceAccount().getCurrencyCode())) //$NON-NLS-1$
                        .sorted(new Portfolio.ByName()).toList();
    }

    static ScalableBalances compare(Portfolio target, Report data, LocalDate today)
    {
        var quantities = new TreeMap<String, BigDecimal>();
        var names = new TreeMap<String, String>();
        for (var tx : target.getTransactions())
        {
            if (tx.getDateTime().toLocalDate().isAfter(today))
                continue;
            Security security = tx.getSecurity();
            var id = security.getIsin();
            if (id == null || id.isBlank())
                id = "#" + security.getUUID(); //$NON-NLS-1$
            names.put(id, security.getName());
            var shares = BigDecimal.valueOf(tx.getShares(), Values.Share.precision());
            quantities.merge(id, tx.getType().isPurchase() ? shares : shares.negate(), BigDecimal::add);
        }
        var result = new ArrayList<Holding>();
        var ids = new TreeSet<>(quantities.keySet());
        Map<String, BigDecimal> broker = data.holdings();
        ids.addAll(broker.keySet());
        for (var id : ids)
        {
            var local = quantities.getOrDefault(id, BigDecimal.ZERO);
            var reported = broker.getOrDefault(id, BigDecimal.ZERO);
            if (local.signum() != 0 || reported.signum() != 0)
                result.add(new Holding(id.startsWith("#") ? "" : id, names.getOrDefault(id, ""), reported, local)); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        }
        result.sort(Comparator.comparing((Holding h) -> h.difference().signum() == 0).thenComparing(Holding::isin));
        long cash = target.getReferenceAccount().getCurrentAmount(today.plusDays(1).atStartOfDay());
        return new ScalableBalances(BigDecimal.valueOf(cash, Values.Money.precision()), List.copyOf(result));
    }

    boolean noOverlap()
    {
        return holdings.stream().anyMatch(h -> h.local().signum() != 0)
                        && holdings.stream().anyMatch(h -> h.broker().signum() != 0)
                        && holdings.stream().noneMatch(h -> h.local().signum() != 0 && h.broker().signum() != 0);
    }
}
