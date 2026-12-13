package name.abuchen.portfolio.datatransfer.traderepublic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

import name.abuchen.portfolio.Messages;
import name.abuchen.portfolio.datatransfer.Extractor.BuySellEntryItem;
import name.abuchen.portfolio.datatransfer.Extractor.Item;
import name.abuchen.portfolio.datatransfer.ImportAction.Status;
import name.abuchen.portfolio.datatransfer.actions.DetectDuplicatesAction;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.BuySellEntry;
import name.abuchen.portfolio.model.Client;

/**
 * Pairs the reversal of a cancelled final maturity with the maturity sale it
 * reverses within a single import (which may span multiple CSV files), as
 * {@link CashDividendCorrectionMatcher} pairs dividend corrections. A
 * reversal is a failure item of type REMOVAL carrying
 * {@link Messages#MsgErrorTransactionOrderCancellationUnsupported}; it pairs
 * with the latest unpaired {@link MaturitySaleItem} that has the same
 * security and amount and was booked no later than the reversal. When the
 * reversal carries shares, they must match the sale. The failure item of the
 * paired FINAL_MATURITY_CANCELLED row (same security and shares) is removed
 * with the pair. If the sale was already imported earlier, nothing is removed
 * because the user has to delete the stored sale. Unpaired reversals and
 * cancellations keep their failure message so the wizard surfaces them.
 */
final class MaturityReversalMatcher
{
    /** The sale of a bond at maturity, as opposed to an ordinary sale. */
    static final class MaturitySaleItem extends BuySellEntryItem
    {
        private final BuySellEntry entry;

        MaturitySaleItem(BuySellEntry entry)
        {
            super(entry);
            this.entry = entry;
        }

        private boolean isStoredIn(Client client)
        {
            var action = new DetectDuplicatesAction(client);
            return client.getPortfolios().stream().anyMatch(
                            p -> action.process(entry.getPortfolioTransaction(), p).getCode() != Status.Code.OK);
        }
    }

    private MaturityReversalMatcher()
    {
    }

    static void reconcile(Client client, List<Item> items)
    {
        var reversals = new ArrayList<Item>();
        var cancellations = new ArrayList<Item>();
        var sales = new ArrayList<MaturitySaleItem>();

        for (var item : items)
        {
            if (item instanceof MaturitySaleItem sale)
            {
                if (!item.isFailure())
                    sales.add(sale);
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

        sales.sort(Comparator.comparing(Item::getDate, Comparator.reverseOrder()));
        reversals.sort(Comparator.comparing(Item::getDate));

        var toRemove = new HashSet<Item>();

        for (var reversal : reversals)
        {
            MaturitySaleItem match = null;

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

            if (match == null || match.isStoredIn(client))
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