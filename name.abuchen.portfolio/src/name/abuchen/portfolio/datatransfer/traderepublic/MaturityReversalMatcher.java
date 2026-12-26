package name.abuchen.portfolio.datatransfer.traderepublic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

import name.abuchen.portfolio.Messages;
import name.abuchen.portfolio.datatransfer.Extractor.BuySellEntryItem;
import name.abuchen.portfolio.datatransfer.Extractor.Item;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.BuySellEntry;
import name.abuchen.portfolio.model.PortfolioTransaction;

/**
 * Pairs the reversal of a cancelled final maturity with the maturity sale it
 * reverses within a single import (which may span multiple CSV files), as
 * {@link CashDividendCorrectionMatcher} pairs dividend corrections. A
 * reversal is a failure item of type REMOVAL carrying
 * {@link Messages#MsgErrorTransactionOrderCancellationUnsupported}; it pairs
 * with the earliest unpaired {@link BuySellEntryItem} of type SELL that has
 * the same security and amount and was booked no later than the reversal.
 * When the reversal carries shares, they must match the sale. The failure
 * item of the paired FINAL_MATURITY_CANCELLED row (same security and shares)
 * is removed with the pair. Unpaired reversals and cancellations keep their
 * failure message so the wizard surfaces them.
 */
final class MaturityReversalMatcher
{
    private MaturityReversalMatcher()
    {
    }

    static void reconcile(List<Item> items)
    {
        var reversals = new ArrayList<Item>();
        var cancellations = new ArrayList<Item>();
        var sales = new ArrayList<BuySellEntryItem>();

        for (var item : items)
        {
            if (item instanceof BuySellEntryItem entryItem)
            {
                if (!item.isFailure() && item.getSubject() instanceof BuySellEntry entry
                                && entry.getPortfolioTransaction().getType() == PortfolioTransaction.Type.SELL)
                    sales.add(entryItem);
            }
            else if (item.isFailure()
                            && Messages.MsgErrorTransactionOrderCancellationUnsupported
                                            .equals(item.getFailureMessage()))
            {
                if (item.getSubject() instanceof AccountTransaction at
                                && at.getType() == AccountTransaction.Type.REMOVAL)
                    reversals.add(item);
                else
                    cancellations.add(item);
            }
        }

        if (reversals.isEmpty() || sales.isEmpty())
            return;

        sales.sort(Comparator.comparing(Item::getDate));
        reversals.sort(Comparator.comparing(Item::getDate));

        var toRemove = new HashSet<Item>();

        for (var reversal : reversals)
        {
            BuySellEntryItem match = null;

            for (var sale : sales)
            {
                if (toRemove.contains(sale) || sale.getSecurity() != reversal.getSecurity()
                                || !sale.getAmount().equals(reversal.getAmount())
                                || sale.getDate().isAfter(reversal.getDate())
                                || (reversal.getShares() != 0 && reversal.getShares() != sale.getShares()))
                    continue;

                match = sale;
                break;
            }

            if (match == null)
                continue;

            toRemove.add(match);
            toRemove.add(reversal);

            for (var cancellation : cancellations)
                if (!toRemove.contains(cancellation) && cancellation.getSecurity() == match.getSecurity()
                                && cancellation.getShares() == match.getShares())
                    toRemove.add(cancellation);
        }

        if (!toRemove.isEmpty())
            items.removeIf(toRemove::contains);
    }
}