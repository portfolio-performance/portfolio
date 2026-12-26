package name.abuchen.portfolio.datatransfer.lightyear;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.MessageFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

import name.abuchen.portfolio.Messages;
import name.abuchen.portfolio.datatransfer.Extractor;
import name.abuchen.portfolio.datatransfer.SecurityCache;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.AccountTransferEntry;
import name.abuchen.portfolio.model.BuySellEntry;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.Transaction;
import name.abuchen.portfolio.model.Transaction.Unit;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.Values;

@SuppressWarnings("nls")
public class LightyearCSVExtractor implements Extractor
{
    private static final DateTimeFormatter DATE_FORMAT = new DateTimeFormatterBuilder().appendPattern("dd/MM/yyyy")
                    .optionalStart().appendPattern(" HH:mm[:ss]").optionalEnd()
                    .parseDefaulting(ChronoField.HOUR_OF_DAY, 0).parseDefaulting(ChronoField.MINUTE_OF_HOUR, 0)
                    .parseDefaulting(ChronoField.SECOND_OF_MINUTE, 0).toFormatter(Locale.ROOT);

    private static final Set<String> REQUIRED_HEADERS = Set.of("date", "type", "net amt.", "ccy", "reference");

    /** Creates a new Lightyear CSV extractor for the given client. */
    public LightyearCSVExtractor(Client client)
    {
        // Keep the constructor consistent with other broker extractors.
    }

    @Override
    public String getLabel()
    {
        return Messages.LightyearCSVLabel;
    }

    /**
     * Extracts transactions from a Lightyear CSV file.
     *
     * @param securityCache
     *                          cache used to reuse and create securities
     * @param inputFile
     *                          CSV file to import
     * @param errors
     *                          receives file-level and row-level parsing errors
     * @return the transactions successfully extracted from the file
     */
    @Override
    public List<Item> extract(SecurityCache securityCache, InputFile inputFile, List<Exception> errors)
    {
        var items = new ArrayList<Item>();
        var source = inputFile.getName();

        try
        {
            var content = Files.readString(inputFile.getFile().toPath(), StandardCharsets.UTF_8);
            if (content.startsWith("\uFEFF"))
                content = content.substring(1);

            if (!tryParse(content, securityCache, source, items, errors))
            {
                errors.add(new IllegalArgumentException(
                                MessageFormat.format(Messages.LightyearCSVMsgFileNotSupported, source)));
            }
        }
        catch (IOException | UncheckedIOException e)
        {
            errors.add(e);
        }

        return items;
    }

    /** Parses records using comma delimiter and processes them if headers match. */
    private boolean tryParse(String content, SecurityCache securityCache, String source, List<Item> items,
                    List<Exception> errors)
    {
        var format = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setIgnoreHeaderCase(true)
                        .setTrim(true).get();

        try (var reader = new StringReader(content); var parser = CSVParser.parse(reader, format))
        {
            var rawHeaders = parser.getHeaderMap();
            if (rawHeaders == null)
                return false;

            var headerMap = new HashMap<String, Integer>();
            rawHeaders.forEach((k, v) -> {
                if (k != null)
                    headerMap.put(k.trim().toLowerCase(Locale.ROOT), v);
            });

            if (!headerMap.keySet().containsAll(REQUIRED_HEADERS))
                return false;

            var records = parser.getRecords();
            var processedRecords = new HashSet<CSVRecord>();

            // Phase 1: Reconcile paired multi-currency conversions
            processConversions(records, headerMap, processedRecords, source, items, errors);

            // Phase 2: Process individual records
            for (CSVRecord record : records)
            {
                if (processedRecords.contains(record))
                    continue;

                try
                {
                    processRecord(record, headerMap, securityCache, source, items);
                }
                catch (Exception e)
                {
                    errors.add(new IllegalArgumentException(
                                    MessageFormat.format(Messages.LightyearCSVMsgLineError,
                                                    String.valueOf(record.getRecordNumber()), e.getMessage()),
                                    e));
                }
            }
            return true;
        }
        catch (IOException | UncheckedIOException e)
        {
            errors.add(e);
            return true;
        }
    }

    /**
     * Pairs conversion rows by reference and imports each complete pair
     * atomically. Invalid, incomplete, or unpaired conversion rows are reported
     * and marked as processed.
     */
    private void processConversions(List<CSVRecord> records, Map<String, Integer> headerMap,
                    Set<CSVRecord> processedRecords, String source, List<Item> items, List<Exception> errors)
    {
        var conversionGroups = new HashMap<String, List<CSVRecord>>();
        for (CSVRecord record : records)
        {
            try
            {
                var type = getField(record, headerMap, "Type");
                if ("Conversion".equalsIgnoreCase(type))
                {
                    var reference = getField(record, headerMap, "Reference");
                    if (reference.isBlank())
                        throw new IllegalArgumentException(Messages.LightyearCSVMsgMissingConversionReference);
                    conversionGroups.computeIfAbsent(reference, key -> new ArrayList<>()).add(record);
                }
            }
            catch (Exception exception)
            {
                processedRecords.add(record);
                errors.add(new IllegalArgumentException(
                                MessageFormat.format(Messages.LightyearCSVMsgLineError,
                                                String.valueOf(record.getRecordNumber()), exception.getMessage()),
                                exception));
            }
        }

        for (var entryGroup : conversionGroups.entrySet())
        {
            var group = entryGroup.getValue();
            if (group.size() != 2)
            {
                for (CSVRecord record : group)
                {
                    processedRecords.add(record);
                    var reason = MessageFormat.format(Messages.LightyearCSVMsgExpectedTwoConversionRows,
                                    entryGroup.getKey());
                    errors.add(new IllegalArgumentException(MessageFormat.format(Messages.LightyearCSVMsgLineError,
                                    String.valueOf(record.getRecordNumber()), reason)));
                }
                continue;
            }

            CSVRecord outRecord = null;
            CSVRecord inRecord = null;
            try
            {
                for (CSVRecord record : group)
                {
                    var grossAmountText = getField(record, headerMap, "Gross Amount");
                    var netAmountText = getField(record, headerMap, "Net Amt.");
                    if (grossAmountText.isBlank() || netAmountText.isBlank())
                        throw new IllegalArgumentException(Messages.LightyearCSVMsgMissingConversionAmount);

                    var grossAmount = parseSignedDecimal(record, headerMap, "Gross Amount", Values.Amount.factor());
                    var netAmount = parseSignedDecimal(record, headerMap, "Net Amt.", Values.Amount.factor());
                    if (grossAmount == 0 || netAmount == 0)
                        throw new IllegalArgumentException(Messages.LightyearCSVMsgZeroConversionAmount);

                    if ((grossAmount < 0) != (netAmount < 0))
                        throw new IllegalArgumentException(Messages.LightyearCSVMsgInvalidConversionLegs);

                    if (grossAmount < 0)
                        outRecord = record;
                    else
                        inRecord = record;
                }

                if (outRecord == null || inRecord == null)
                    throw new IllegalArgumentException(Messages.LightyearCSVMsgInvalidConversionLegs);

                var outCurrency = getField(outRecord, headerMap, "CCY");
                var inCurrency = getField(inRecord, headerMap, "CCY");
                if (outCurrency.isBlank() || inCurrency.isBlank())
                    throw new IllegalArgumentException(MessageFormat.format(Messages.LightyearCSVMsgMissingCurrency,
                                    getField(outRecord, headerMap, "Type")));

                var date = parseDate(getField(outRecord, headerMap, "Date"));
                var outAmount = -parseSignedDecimal(outRecord, headerMap, "Net Amt.", Values.Amount.factor());
                var inAmount = parseSignedDecimal(inRecord, headerMap, "Net Amt.", Values.Amount.factor());
                var exchangeRate = getField(inRecord, headerMap, "FX Rate");
                if (!outCurrency.equals(inCurrency) && exchangeRate.isBlank())
                    throw new IllegalArgumentException(MessageFormat.format(
                                    Messages.LightyearCSVMsgMissingConversionFXRate, outCurrency, inCurrency));

                BigDecimal rate = null;
                if (!exchangeRate.isBlank())
                {
                    rate = new BigDecimal(exchangeRate);
                    if (rate.compareTo(BigDecimal.ZERO) <= 0)
                        throw new IllegalArgumentException(
                                        MessageFormat.format(Messages.LightyearCSVMsgInvalidFXRate, exchangeRate));
                }

                var transferEntry = new AccountTransferEntry();
                transferEntry.getSourceTransaction().setCurrencyCode(outCurrency);
                transferEntry.getSourceTransaction().setAmount(outAmount);
                transferEntry.getSourceTransaction().setDateTime(date);
                transferEntry.getSourceTransaction().setSource(source);

                if (rate != null)
                {
                    transferEntry.getSourceTransaction().addUnit(new Unit(Unit.Type.GROSS_VALUE,
                                    Money.of(outCurrency, outAmount), Money.of(inCurrency, inAmount), rate));
                }

                transferEntry.getTargetTransaction().setCurrencyCode(inCurrency);
                transferEntry.getTargetTransaction().setAmount(inAmount);
                transferEntry.getTargetTransaction().setDateTime(parseDate(getField(inRecord, headerMap, "Date")));
                transferEntry.getTargetTransaction().setSource(source);

                transferEntry.setDate(date);
                var reference = entryGroup.getKey();
                transferEntry.setNote("Currency conversion Ref: " + reference);

                var transferItem = new AccountTransferItem(transferEntry, true);

                // Validate and stage the fee before adding either conversion
                // item.
                var inFee = parseSignedDecimal(inRecord, headerMap, "Fee", Values.Amount.factor());
                if (inFee != 0)
                    throw new IllegalArgumentException(MessageFormat.format(Messages.LightyearCSVMsgInvalidAmount,
                                    getField(inRecord, headerMap, "Type")));

                var fee = parseSignedDecimal(outRecord, headerMap, "Fee", Values.Amount.factor());
                if (fee < 0)
                    throw new IllegalArgumentException(MessageFormat.format(Messages.LightyearCSVMsgInvalidAmount,
                                    getField(outRecord, headerMap, "Type")));

                TransactionItem feeItem = null;
                if (fee > 0)
                {
                    var feeTransaction = new AccountTransaction();
                    feeTransaction.setType(AccountTransaction.Type.FEES);
                    feeTransaction.setDateTime(date);
                    feeTransaction.setCurrencyCode(outCurrency);
                    feeTransaction.setAmount(fee);
                    feeTransaction.setNote("Currency conversion fee Ref: " + reference);
                    feeTransaction.setSource(source);
                    feeItem = new TransactionItem(feeTransaction);
                }

                items.add(transferItem);
                if (feeItem != null)
                    items.add(feeItem);
            }
            catch (Exception exception)
            {
                var msg = MessageFormat.format(Messages.LightyearCSVMsgConversionPairFailed,
                                String.valueOf(group.get(0).getRecordNumber()),
                                String.valueOf(group.get(1).getRecordNumber()), entryGroup.getKey(),
                                exception.getMessage());
                errors.add(new IllegalArgumentException(msg, exception));
            }
            finally
            {
                processedRecords.addAll(group);
            }
        }
    }

    /** Dispatches a record to the transaction processor for its Lightyear type. */
    private void processRecord(CSVRecord record, Map<String, Integer> headerMap, SecurityCache securityCache,
                    String source, List<Item> items)
    {
        var type = getField(record, headerMap, "Type");
        switch (type.toLowerCase(Locale.ROOT))
        {
            case "buy":
            case "sell":
                processBuySell(record, headerMap, type, securityCache, source, items);
                break;
            case "dividend":
            case "distribution":
                processDividendOrDistribution(record, headerMap, type, securityCache, source, items);
                break;
            case "deposit":
            case "withdrawal":
                processDepositWithdrawal(record, headerMap, type, source, items);
                break;
            case "interest":
            case "reward":
                processInterestOrReward(record, headerMap, type, source, items);
                break;
            default:
                var item = createFailureItem(record, headerMap, type, source);
                item.setFailureMessage(MessageFormat.format(Messages.LightyearCSVMsgUnsupportedTransactionType, type));
                items.add(item);
                break;
        }
    }

    /** Creates a failure item for an unsupported transaction type to display in the import wizard. */
    private Item createFailureItem(CSVRecord record, Map<String, Integer> headerMap, String type, String source)
    {
        var date = parseDate(getField(record, headerMap, "Date"));
        var currency = getField(record, headerMap, "CCY");
        if (currency.isEmpty())
            currency = CurrencyUnit.EUR;

        long amount = 0;
        if (!getField(record, headerMap, "Net Amt.").isEmpty())
            amount = parseSignedDecimal(record, headerMap, "Net Amt.", Values.Amount.factor());
        else if (!getField(record, headerMap, "Gross Amount").isEmpty())
            amount = parseSignedDecimal(record, headerMap, "Gross Amount", Values.Amount.factor());

        var t = new AccountTransaction();
        t.setType(amount >= 0 ? AccountTransaction.Type.DEPOSIT : AccountTransaction.Type.REMOVAL);
        t.setDateTime(date);
        t.setCurrencyCode(currency);
        t.setAmount(amount < 0 ? -amount : amount);
        t.setNote(getField(record, headerMap, "Reference"));
        t.setSource(source);

        return new TransactionItem(t)
        {
            @Override
            public String getTypeInformation()
            {
                return type;
            }
        };
    }

    /** Validates and converts a buy or sell record, including fees and FX units. */
    private void processBuySell(CSVRecord record, Map<String, Integer> headerMap, String type,
                    SecurityCache securityCache, String source, List<Item> items)
    {
        var isBuy = "buy".equalsIgnoreCase(type);
        var date = parseDate(getField(record, headerMap, "Date"));
        var ccy = getField(record, headerMap, "CCY");
        if (ccy.isBlank())
            throw new IllegalArgumentException(MessageFormat.format(Messages.LightyearCSVMsgMissingCurrency, type));

        var quantityStr = getField(record, headerMap, "Quantity");
        if (quantityStr.isEmpty())
            throw new IllegalArgumentException(MessageFormat.format(Messages.LightyearCSVMsgMissingQuantity, type));
        var shares = parseSignedDecimal(record, headerMap, "Quantity", Values.Share.factor());
        if (shares <= 0)
            throw new IllegalArgumentException(MessageFormat.format(Messages.LightyearCSVMsgZeroQuantity, type));

        var netAmtStr = getField(record, headerMap, "Net Amt.");
        var grossAmtStr = getField(record, headerMap, "Gross Amount");
        if (netAmtStr.isEmpty() && grossAmtStr.isEmpty())
            throw new IllegalArgumentException(MessageFormat.format(Messages.LightyearCSVMsgMissingAmount, type));

        var fee = parseSignedDecimal(record, headerMap, "Fee", Values.Amount.factor());
        var netAmt = parseSignedDecimal(record, headerMap, "Net Amt.", Values.Amount.factor());
        var grossAmt = parseSignedDecimal(record, headerMap, "Gross Amount", Values.Amount.factor());

        if (fee < 0 || netAmt < 0 || grossAmt < 0)
            throw new IllegalArgumentException(MessageFormat.format(Messages.LightyearCSVMsgInvalidAmount, type));

        long totalAmount;
        if (isBuy)
        {
            if (grossAmt == 0 && netAmt == 0 && fee == 0)
            {
                totalAmount = 0;
            }
            // Lightyear Buy exports: Gross = trade + fee, Net = trade
            else if (grossAmt > 0 && grossAmt - fee == netAmt)
            {
                totalAmount = grossAmt;
            }
            else
            {
                throw new IllegalArgumentException(MessageFormat.format(Messages.LightyearCSVMsgInvalidAmount, type));
            }
        }
        else
        {
            if (netAmtStr.isEmpty())
                throw new IllegalArgumentException(MessageFormat.format(Messages.LightyearCSVMsgMissingAmount, type));
            totalAmount = netAmt;
        }

        if (totalAmount == 0)
        {
            var item = createFailureItem(record, headerMap, type, source);
            item.setFailureMessage(Messages.MsgErrorTransactionTypeNotSupportedOrRequired);
            items.add(item);
            return;
        }

        // Lookup security only after validation succeeds
        var security = lookupSecurity(record, headerMap, securityCache);

        var entry = new BuySellEntry();
        entry.setType(isBuy ? PortfolioTransaction.Type.BUY : PortfolioTransaction.Type.SELL);
        entry.setSecurity(security);
        entry.setDate(date);
        entry.setCurrencyCode(ccy);
        entry.setShares(shares);
        entry.setAmount(totalAmount);
        entry.setNote(getField(record, headerMap, "Reference"));
        entry.setSource(source);

        if (fee > 0)
            entry.getPortfolioTransaction().addUnit(new Unit(Unit.Type.FEE, Money.of(ccy, fee)));

        addFxUnitsIfNeeded(record, headerMap, entry.getPortfolioTransaction(), security, ccy,
                        entry.getPortfolioTransaction().getGrossValue().getAmount());

        items.add(new BuySellEntryItem(entry));
    }

    /** Validates and converts a dividend or fund distribution, including deductions and forex gross value. */
    private void processDividendOrDistribution(CSVRecord record, Map<String, Integer> headerMap, String type,
                    SecurityCache securityCache, String source, List<Item> items)
    {
        var isDistribution = "distribution".equalsIgnoreCase(type);
        var date = parseDate(getField(record, headerMap, "Date"));
        var ccy = getField(record, headerMap, "CCY");
        if (ccy.isBlank())
            throw new IllegalArgumentException(MessageFormat.format(Messages.LightyearCSVMsgMissingCurrency, type));

        var netAmtStr = getField(record, headerMap, "Net Amt.");
        var grossAmtStr = getField(record, headerMap, "Gross Amount");
        if (netAmtStr.isEmpty() && grossAmtStr.isEmpty())
            throw new IllegalArgumentException(MessageFormat.format(Messages.LightyearCSVMsgMissingAmount, type));

        var netAmount = parseSignedDecimal(record, headerMap, "Net Amt.", Values.Amount.factor());
        var grossAmount = parseSignedDecimal(record, headerMap, "Gross Amount", Values.Amount.factor());
        var shares = parseSignedDecimal(record, headerMap, "Quantity", Values.Share.factor());
        var reference = getField(record, headerMap, "Reference");

        var tax = parseSignedDecimal(record, headerMap, "Tax Amt.", Values.Amount.factor());
        var fee = parseSignedDecimal(record, headerMap, "Fee", Values.Amount.factor());

        if (netAmount < 0 || grossAmount < 0 || shares < 0 || tax < 0 || fee < 0)
            throw new IllegalArgumentException(MessageFormat.format(Messages.LightyearCSVMsgInvalidAmount, type));

        // Allow zero net amount only when deductions account for the full gross
        if (netAmount == 0 && grossAmount > 0 && (tax + fee) != grossAmount)
            throw new IllegalArgumentException(
                            MessageFormat.format(Messages.LightyearCSVMsgZeroNetAmountMismatch, type));
        if (netAmount == 0 && grossAmount == 0)
        {
            var item = createFailureItem(record, headerMap, type, source);
            item.setFailureMessage(Messages.MsgErrorTransactionTypeNotSupportedOrRequired);
            items.add(item);
            return;
        }

        // Lookup security only after validation succeeds
        var security = lookupSecurity(record, headerMap, securityCache);

        var t = new AccountTransaction();
        t.setType(AccountTransaction.Type.DIVIDENDS);
        t.setSecurity(security);
        t.setDateTime(date);
        t.setCurrencyCode(ccy);
        t.setShares(shares);
        t.setAmount(netAmount);
        t.setNote(isDistribution ? "Distribution " + getField(record, headerMap, "Ticker") + " REF: " + reference
                        : reference);
        t.setSource(source);

        if (tax > 0)
            t.addUnit(new Unit(Unit.Type.TAX, Money.of(ccy, tax)));
        if (fee > 0)
            t.addUnit(new Unit(Unit.Type.FEE, Money.of(ccy, fee)));

        addFxUnitsIfNeeded(record, headerMap, t, security, ccy, t.getGrossValue().getAmount());

        items.add(new TransactionItem(t));
    }

    /** Validates and converts a deposit or withdrawal record. */
    private void processDepositWithdrawal(CSVRecord record, Map<String, Integer> headerMap, String type, String source,
                    List<Item> items)
    {
        var isDeposit = "deposit".equalsIgnoreCase(type);
        var date = parseDate(getField(record, headerMap, "Date"));
        var ccy = getField(record, headerMap, "CCY");
        if (ccy.isBlank())
            throw new IllegalArgumentException(MessageFormat.format(Messages.LightyearCSVMsgMissingCurrency, type));

        var netAmtStr = getField(record, headerMap, "Net Amt.");
        if (netAmtStr.isEmpty())
            throw new IllegalArgumentException(MessageFormat.format(Messages.LightyearCSVMsgMissingAmount, type));
        var rawAmount = parseSignedDecimal(record, headerMap, "Net Amt.", Values.Amount.factor());
        if (rawAmount == 0)
        {
            var item = createFailureItem(record, headerMap, type, source);
            item.setFailureMessage(Messages.MsgErrorTransactionTypeNotSupportedOrRequired);
            items.add(item);
            return;
        }
        if ((isDeposit && rawAmount < 0) || (!isDeposit && rawAmount > 0))
            throw new IllegalArgumentException(MessageFormat.format(Messages.LightyearCSVMsgInvalidAmount, type));

        var t = new AccountTransaction();
        t.setType(isDeposit ? AccountTransaction.Type.DEPOSIT : AccountTransaction.Type.REMOVAL);
        t.setDateTime(date);
        t.setCurrencyCode(ccy);
        t.setAmount(isDeposit ? rawAmount : -rawAmount);
        t.setNote(getField(record, headerMap, "Reference"));
        t.setSource(source);

        items.add(new TransactionItem(t));
    }

    /** Validates and converts an interest or reward record, including tax withholding. */
    private void processInterestOrReward(CSVRecord record, Map<String, Integer> headerMap, String type, String source,
                    List<Item> items)
    {
        var isInterest = "interest".equalsIgnoreCase(type);
        var date = parseDate(getField(record, headerMap, "Date"));
        var ccy = getField(record, headerMap, "CCY");
        if (ccy.isBlank())
            throw new IllegalArgumentException(MessageFormat.format(Messages.LightyearCSVMsgMissingCurrency, type));

        var netAmtStr = getField(record, headerMap, "Net Amt.");
        if (netAmtStr.isEmpty())
            throw new IllegalArgumentException(MessageFormat.format(Messages.LightyearCSVMsgMissingAmount, type));
        var netAmount = parseSignedDecimal(record, headerMap, "Net Amt.", Values.Amount.factor());
        if (netAmount == 0)
        {
            var item = createFailureItem(record, headerMap, type, source);
            item.setFailureMessage(Messages.MsgErrorTransactionTypeNotSupportedOrRequired);
            items.add(item);
            return;
        }
        if (netAmount < 0)
            throw new IllegalArgumentException(MessageFormat.format(Messages.LightyearCSVMsgInvalidAmount, type));

        var tax = parseSignedDecimal(record, headerMap, "Tax Amt.", Values.Amount.factor());
        if (tax < 0)
            throw new IllegalArgumentException(MessageFormat.format(Messages.LightyearCSVMsgInvalidAmount, type));
        var reference = getField(record, headerMap, "Reference");

        var t = new AccountTransaction();
        t.setType(AccountTransaction.Type.INTEREST);
        t.setDateTime(date);
        t.setCurrencyCode(ccy);
        t.setAmount(netAmount);
        t.setNote((isInterest ? "Interest " : "Reward ") + reference);
        t.setSource(source);

        if (tax > 0)
            t.addUnit(new Unit(Unit.Type.TAX, Money.of(ccy, tax)));

        items.add(new TransactionItem(t));
    }

    /** Adds the forex gross-value unit required when a transaction and its security use different currencies. */
    private void addFxUnitsIfNeeded(CSVRecord record, Map<String, Integer> headerMap, Transaction t, Security security,
                    String transactionCurrency, long grossAmount)
    {
        var securityCurrency = security.getCurrencyCode();
        if (securityCurrency == null || securityCurrency.equals(transactionCurrency))
            return;

        var fxRateStr = getField(record, headerMap, "FX Rate");
        if (fxRateStr.isEmpty())
            throw new IllegalArgumentException(MessageFormat.format(Messages.LightyearCSVMsgMissingTransactionFXRate,
                            transactionCurrency, securityCurrency));

        try
        {
            var rate = new BigDecimal(fxRateStr);
            if (rate.compareTo(BigDecimal.ZERO) <= 0)
                throw new IllegalArgumentException(
                                MessageFormat.format(Messages.LightyearCSVMsgInvalidFXRate, fxRateStr));

            var fxGrossAmount = new BigDecimal(grossAmount).multiply(rate).setScale(0, RoundingMode.HALF_UP)
                            .longValue();
            var invertedRate = BigDecimal.ONE.divide(rate, 10, RoundingMode.HALF_UP);
            t.addUnit(new Unit(Unit.Type.GROSS_VALUE, //
                            Money.of(transactionCurrency, grossAmount), //
                            Money.of(securityCurrency, fxGrossAmount), //
                            invertedRate));
        }
        catch (NumberFormatException e)
        {
            throw new IllegalArgumentException(
                            MessageFormat.format(Messages.LightyearCSVMsgInvalidFXRate, fxRateStr), e);
        }
    }

    /** Resolves a security by ISIN/ticker and creates it using row currency if necessary. */
    private Security lookupSecurity(CSVRecord record, Map<String, Integer> headerMap, SecurityCache securityCache)
    {
        var isin = getField(record, headerMap, "ISIN");
        var ticker = getField(record, headerMap, "Ticker");
        var name = !ticker.isEmpty() ? ticker : isin;

        if (name.isEmpty())
            throw new IllegalArgumentException(Messages.LightyearCSVMsgMissingSecurityInfo);

        var ccy = getField(record, headerMap, "CCY");

        final var finalIsin = isin.isEmpty() ? null : isin;
        final var finalTicker = ticker.isEmpty() ? null : ticker;
        final var finalName = name;
        final var finalCcy = ccy;

        return securityCache.lookup(finalIsin, finalTicker, null, finalName, () -> {
            var s = new Security(finalName, finalCcy);
            if (finalIsin != null)
                s.setIsin(finalIsin);
            if (finalTicker != null)
                s.setTickerSymbol(finalTicker);
            return s;
        });
    }

    /** Parses a date/timestamp in the format used by Lightyear exports (`dd/MM/yyyy[ HH:mm[:ss]]`). */
    private LocalDateTime parseDate(String dateStr)
    {
        if (dateStr == null || dateStr.isBlank())
            throw new IllegalArgumentException(Messages.LightyearCSVMsgMissingDate);

        return LocalDateTime.parse(dateStr.trim(), DATE_FORMAT);
    }

    /** Retrieves trimmed CSV value by case-insensitive column name. */
    private String getField(CSVRecord record, Map<String, Integer> headerMap, String column)
    {
        var index = headerMap.get(column.toLowerCase(Locale.ROOT));
        if (index == null || index.intValue() >= record.size())
            return "";
        var val = record.get(index.intValue());
        return val != null ? val.trim() : "";
    }

    /** Parses signed decimal field and converts it to the model's integer scale. */
    private long parseSignedDecimal(CSVRecord record, Map<String, Integer> headerMap, String column, long factor)
    {
        var value = getField(record, headerMap, column);
        if (value.isEmpty())
            return 0;
        return new BigDecimal(value).multiply(BigDecimal.valueOf(factor)).setScale(0, RoundingMode.HALF_UP)
                        .longValueExact();
    }
}
