package name.abuchen.portfolio.datatransfer.trading212;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.MessageFormat;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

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
public class Trading212CSVExtractor implements Extractor
{
    private static final DateTimeFormatter LOCAL_DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final Client client;

    public Trading212CSVExtractor(Client client)
    {
        this.client = client;
    }

    public Client getClient()
    {
        return client;
    }

    @Override
    public String getLabel()
    {
        return Messages.Trading212CSVLabel;
    }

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

            if (!tryParse(content, ',', securityCache, source, items, errors)
                            && !tryParse(content, ';', securityCache, source, items, errors))
            {
                errors.add(new IllegalArgumentException(
                                MessageFormat.format(Messages.Trading212CSVMsgFileNotSupported, source)));
            }
        }
        catch (IOException e)
        {
            errors.add(e);
        }

        return items;
    }

    private boolean tryParse(String content, char delimiter, SecurityCache securityCache, String source,
                    List<Item> items, List<Exception> errors)
    {
        var format = CSVFormat.DEFAULT.builder() //
                        .setDelimiter(delimiter) //
                        .setHeader() //
                        .setSkipHeaderRecord(true) //
                        .setIgnoreEmptyLines(true) //
                        .setTrim(true) //
                        .get();

        try (var reader = new StringReader(content); var parser = CSVParser.parse(reader, format))
        {
            var headerMap = parser.getHeaderMap();
            if (!isTrading212Header(headerMap))
                return false;

            for (CSVRecord csvRecord : parser)
            {
                try
                {
                    processRecord(csvRecord, headerMap, securityCache, source, items);
                }
                catch (Exception e)
                {
                    errors.add(new IllegalArgumentException(
                                    csvRecord.getRecordNumber() + " " + field(csvRecord, "Action") + ": " + e,
                                    e));
                }
            }
            return true;
        }
        catch (IOException e)
        {
            errors.add(e);
            return true;
        }
    }

    private boolean isTrading212Header(Map<String, Integer> headerMap)
    {
        if (headerMap == null || !headerMap.containsKey("Action"))
            return false;

        var hasTime = headerMap.containsKey("Time (UTC)") || headerMap.containsKey("Time");
        var hasTotal = headerMap.containsKey("Total") || headerMap.keySet().stream()
                        .anyMatch(name -> name.startsWith("Total (") && name.endsWith(")"));
        return hasTime && hasTotal;
    }

    private void processRecord(CSVRecord csvRecord, Map<String, Integer> headerMap, SecurityCache securityCache,
                    String source, List<Item> items)
    {
        var action = field(csvRecord, "Action");
        if (action.isEmpty())
            return;

        switch (action)
        {
            case "Market buy", "Limit buy", "Stop buy", "Stop limit buy":
                processBuySell(csvRecord, headerMap, PortfolioTransaction.Type.BUY, securityCache, source, items);
                break;
            case "Market sell", "Limit sell", "Stop sell", "Stop limit sell":
                processBuySell(csvRecord, headerMap, PortfolioTransaction.Type.SELL, securityCache, source, items);
                break;
            case "Deposit":
                items.add(cashItem(csvRecord, headerMap, AccountTransaction.Type.DEPOSIT, source));
                break;
            case "Withdrawal", "Card debit":
                items.add(cashItem(csvRecord, headerMap, AccountTransaction.Type.REMOVAL, source));
                break;
            case "Card credit", "Spending cashback":
                items.add(cashItem(csvRecord, headerMap, AccountTransaction.Type.DEPOSIT, source));
                break;
            case "Interest on cash", "Lending interest":
                items.add(cashItem(csvRecord, headerMap, AccountTransaction.Type.INTEREST, source));
                break;
            case "Dividend adjustment":
                processDividendAdjustment(csvRecord, headerMap, source, items);
                break;
            case "Currency conversion":
                processCurrencyConversion(csvRecord, headerMap, source, items);
                break;
            case "Stock distribution":
                processStockDistribution(csvRecord, headerMap, securityCache, source, items);
                break;
            default:
                if (action.startsWith("Dividend"))
                    processDividend(csvRecord, headerMap, securityCache, source, items);
                else
                    items.add(unsupportedItem(csvRecord, headerMap, securityCache, source, action));
                break;
        }
    }

    private void processBuySell(CSVRecord csvRecord, Map<String, Integer> headerMap, PortfolioTransaction.Type type,
                    SecurityCache securityCache, String source, List<Item> items)
    {
        var security = lookupSecurity(csvRecord, securityCache);
        var date = parseDate(csvRecord);
        var currency = totalCurrency(csvRecord, headerMap);
        var shares = parseShares(csvRecord);
        var total = Math.abs(parseAmount(totalValue(csvRecord, headerMap)));
        var fees = feeAmount(csvRecord, headerMap, currency, security);

        if (type == PortfolioTransaction.Type.SELL && fees > total)
        {
            var entry = new BuySellEntry();
            entry.setType(type);
            entry.setSecurity(security);
            entry.setDate(date);
            entry.setCurrencyCode(currency);
            entry.setShares(shares);
            entry.setAmount(total);
            entry.setNote(note(csvRecord));
            entry.setSource(source);
            addFx(csvRecord, entry.getPortfolioTransaction(), security, currency, total + fees, shares);
            items.add(new BuySellEntryItem(entry));

            var feeTx = new AccountTransaction();
            feeTx.setType(AccountTransaction.Type.FEES);
            feeTx.setSecurity(security);
            feeTx.setDateTime(date);
            feeTx.setCurrencyCode(currency);
            feeTx.setShares(shares);
            feeTx.setAmount(fees);
            feeTx.setNote(note(csvRecord));
            feeTx.setSource(source);
            items.add(new TransactionItem(feeTx));
            return;
        }

        var entry = new BuySellEntry();
        entry.setType(type);
        entry.setSecurity(security);
        entry.setDate(date);
        entry.setCurrencyCode(currency);
        entry.setShares(shares);
        entry.setAmount(total);
        entry.setNote(note(csvRecord));
        entry.setSource(source);

        if (fees > 0)
            entry.getPortfolioTransaction().addUnit(new Unit(Unit.Type.FEE, Money.of(currency, fees)));

        var gross = type == PortfolioTransaction.Type.BUY ? total - fees : total + fees;
        addFx(csvRecord, entry.getPortfolioTransaction(), security, currency, gross, shares);
        items.add(new BuySellEntryItem(entry));
    }

    private void processDividend(CSVRecord csvRecord, Map<String, Integer> headerMap, SecurityCache securityCache,
                    String source, List<Item> items)
    {
        var security = lookupSecurity(csvRecord, securityCache);
        var date = parseDate(csvRecord);
        var currency = totalCurrency(csvRecord, headerMap);
        var shares = parseShares(csvRecord);
        var net = Math.abs(parseAmount(totalValue(csvRecord, headerMap)));
        var tax = taxInAccountCurrency(csvRecord, headerMap, currency, security, shares, net);

        var t = new AccountTransaction();
        t.setType(AccountTransaction.Type.DIVIDENDS);
        t.setSecurity(security);
        t.setDateTime(date);
        t.setCurrencyCode(currency);
        t.setShares(shares);
        t.setAmount(net);
        t.setNote(note(csvRecord));
        t.setSource(source);

        if (tax > 0)
            t.addUnit(new Unit(Unit.Type.TAX, Money.of(currency, tax)));

        addFx(csvRecord, t, security, currency, net + tax, shares);
        items.add(new TransactionItem(t));
    }

    private void processDividendAdjustment(CSVRecord csvRecord, Map<String, Integer> headerMap, String source,
                    List<Item> items)
    {
        var amount = parseAmount(totalValue(csvRecord, headerMap));
        var type = amount >= 0 ? AccountTransaction.Type.TAX_REFUND : AccountTransaction.Type.TAXES;
        items.add(cashItem(csvRecord, headerMap, type, source));
    }

    private void processCurrencyConversion(CSVRecord csvRecord, Map<String, Integer> headerMap, String source,
                    List<Item> items)
    {
        var fromAmount = field(csvRecord, "Currency conversion from amount");
        var toAmount = field(csvRecord, "Currency conversion to amount");
        var fromCurrency = field(csvRecord, "Currency (Currency conversion from amount)");
        var toCurrency = field(csvRecord, "Currency (Currency conversion to amount)");

        if (!fromAmount.isEmpty() && !toAmount.isEmpty() && !fromCurrency.isEmpty() && !toCurrency.isEmpty())
        {
            var sourceAmount = Math.abs(parseAmount(fromAmount));
            var targetAmount = Math.abs(parseAmount(toAmount));

            var entry = new AccountTransferEntry();
            entry.setDate(parseDate(csvRecord));
            entry.setNote(note(csvRecord));
            entry.setSource(source);
            entry.getSourceTransaction().setCurrencyCode(fromCurrency);
            entry.getSourceTransaction().setAmount(sourceAmount);
            entry.getTargetTransaction().setCurrencyCode(toCurrency);
            entry.getTargetTransaction().setAmount(targetAmount);

            if (!fromCurrency.equals(toCurrency) && sourceAmount > 0 && targetAmount > 0)
            {
                var rate = BigDecimal.valueOf(sourceAmount).divide(BigDecimal.valueOf(targetAmount), Values.MC);
                entry.getSourceTransaction().addUnit(new Unit(Unit.Type.GROSS_VALUE, //
                                Money.of(fromCurrency, sourceAmount), //
                                Money.of(toCurrency, targetAmount), //
                                rate));
            }

            items.add(new AccountTransferItem(entry, true));
            return;
        }

        var fee = Math.abs(parseAmount(totalValue(csvRecord, headerMap)));
        if (fee == 0)
        {
            items.add(new SkippedItem(unsupportedItem(csvRecord, headerMap, new SecurityCache(client), source,
                            "Currency conversion"), Messages.Trading212CSVMsgSkippedEmptyConversion));
            return;
        }

        var t = new AccountTransaction();
        t.setType(AccountTransaction.Type.FEES);
        t.setDateTime(parseDate(csvRecord));
        t.setCurrencyCode(totalCurrency(csvRecord, headerMap));
        t.setAmount(fee);
        t.setNote(note(csvRecord));
        t.setSource(source);
        items.add(new TransactionItem(t));
    }

    private void processStockDistribution(CSVRecord csvRecord, Map<String, Integer> headerMap,
                    SecurityCache securityCache, String source, List<Item> items)
    {
        var security = lookupSecurity(csvRecord, securityCache);
        var t = new PortfolioTransaction();
        t.setType(PortfolioTransaction.Type.DELIVERY_INBOUND);
        t.setSecurity(security);
        t.setDateTime(parseDate(csvRecord));
        t.setCurrencyCode(totalCurrency(csvRecord, headerMap));
        t.setShares(parseShares(csvRecord));
        t.setAmount(Math.abs(parseAmount(totalValue(csvRecord, headerMap))));
        t.setNote(note(csvRecord));
        t.setSource(source);
        items.add(new TransactionItem(t));
    }

    private Item cashItem(CSVRecord csvRecord, Map<String, Integer> headerMap, AccountTransaction.Type type,
                    String source)
    {
        var t = new AccountTransaction();
        t.setType(type);
        t.setDateTime(parseDate(csvRecord));
        t.setCurrencyCode(totalCurrency(csvRecord, headerMap));
        t.setAmount(Math.abs(parseAmount(totalValue(csvRecord, headerMap))));
        t.setNote(note(csvRecord));
        t.setSource(source);
        return new TransactionItem(t);
    }

    private Item unsupportedItem(CSVRecord csvRecord, Map<String, Integer> headerMap, SecurityCache securityCache,
                    String source, String action)
    {
        var t = new AccountTransaction();
        t.setType(AccountTransaction.Type.DEPOSIT);
        t.setDateTime(parseDate(csvRecord));
        t.setCurrencyCode(totalCurrency(csvRecord, headerMap));
        t.setAmount(Math.abs(parseAmount(totalValue(csvRecord, headerMap))));
        t.setNote(note(csvRecord));
        t.setSource(source);

        var isin = field(csvRecord, "ISIN");
        if (!isin.isEmpty() || !field(csvRecord, "Name").isEmpty())
            t.setSecurity(lookupSecurity(csvRecord, securityCache));

        var item = new TransactionItem(t);
        item.setFailureMessage(MessageFormat.format(Messages.Trading212CSVMsgUnsupportedTransactionType, action));
        return item;
    }

    private Security lookupSecurity(CSVRecord csvRecord, SecurityCache securityCache)
    {
        var isin = field(csvRecord, "ISIN");
        var ticker = field(csvRecord, "Ticker");
        var name = field(csvRecord, "Name");
        var priceCurrency = normalizeCurrency(field(csvRecord, "Currency (Price / share)"));

        return securityCache.lookup(isin, ticker, null, name, () -> {
            var security = new Security(name.isEmpty() ? ticker : name, priceCurrency);
            if (!isin.isEmpty())
                security.setIsin(isin);
            if (!ticker.isEmpty())
                security.setTickerSymbol(ticker);
            return security;
        });
    }

    private void addFx(CSVRecord csvRecord, Transaction transaction, Security security, String accountCurrency,
                    long accountGross, long shares)
    {
        var priceCurrency = normalizeCurrency(field(csvRecord, "Currency (Price / share)"));
        if (priceCurrency.isEmpty() || priceCurrency.equals(accountCurrency) || shares == 0 || accountGross == 0)
            return;

        var price = parseDecimal(field(csvRecord, "Price / share"));
        if (price.compareTo(BigDecimal.ZERO) == 0)
            return;

        if ("GBX".equals(field(csvRecord, "Currency (Price / share)")))
            price = price.movePointLeft(2);

        var forexMajor = price.multiply(BigDecimal.valueOf(shares).divide(BigDecimal.valueOf(Values.Share.factor()),
                        Values.MC));
        var forexAmount = forexMajor.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValue();
        if (forexAmount == 0)
            return;

        var rate = BigDecimal.valueOf(accountGross).divide(BigDecimal.valueOf(forexAmount), Values.MC);
        transaction.addUnit(new Unit(Unit.Type.GROSS_VALUE, //
                        Money.of(accountCurrency, accountGross), //
                        Money.of(priceCurrency, forexAmount), //
                        rate));
    }

    private long taxInAccountCurrency(CSVRecord csvRecord, Map<String, Integer> headerMap, String accountCurrency,
                    Security security, long shares, long net)
    {
        var taxRaw = field(csvRecord, "Withholding tax");
        if (taxRaw.isEmpty())
            return 0;

        var tax = Math.abs(parseAmount(taxRaw));
        if (tax == 0)
            return 0;

        var taxCurrency = normalizeCurrency(field(csvRecord, "Currency (Withholding tax)"));
        if (taxCurrency.isEmpty() || taxCurrency.equals(accountCurrency))
            return tax;

        var priceCurrency = normalizeCurrency(field(csvRecord, "Currency (Price / share)"));
        var price = parseDecimal(field(csvRecord, "Price / share"));
        if ("GBX".equals(field(csvRecord, "Currency (Price / share)")))
            price = price.movePointLeft(2);

        if (!taxCurrency.equals(priceCurrency) || shares == 0 || price.compareTo(BigDecimal.ZERO) == 0)
            return tax;

        var forexMajor = price.multiply(BigDecimal.valueOf(shares).divide(BigDecimal.valueOf(Values.Share.factor()),
                        Values.MC));
        var forexAmount = forexMajor.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValue();
        var forexNet = forexAmount - tax;
        if (forexAmount == 0 || forexNet <= 0)
            return tax;

        // Total is the net cash received, so convert the foreign tax with the
        // net cash / net foreign ratio.
        return BigDecimal.valueOf(tax).multiply(BigDecimal.valueOf(net))
                        .divide(BigDecimal.valueOf(forexNet), 0, RoundingMode.HALF_UP).longValue();
    }

    private long feeAmount(CSVRecord csvRecord, Map<String, Integer> headerMap, String accountCurrency,
                    Security security)
    {
        long fees = 0;
        fees += feePart(csvRecord, "Currency conversion fee", "Currency (Currency conversion fee)", accountCurrency);
        fees += feePart(csvRecord, "Transaction fee", "Currency (Transaction fee)", accountCurrency);
        fees += feePart(csvRecord, "Finra fee", "Currency (Finra fee)", accountCurrency);
        return fees;
    }

    private long feePart(CSVRecord csvRecord, String amountColumn, String currencyColumn, String accountCurrency)
    {
        var raw = field(csvRecord, amountColumn);
        if (raw.isEmpty())
            return 0;

        var amount = Math.abs(parseAmount(raw));
        var currency = normalizeCurrency(field(csvRecord, currencyColumn));
        if (currency.isEmpty() || currency.equals(accountCurrency))
            return amount;
        return amount;
    }

    private String totalValue(CSVRecord csvRecord, Map<String, Integer> headerMap)
    {
        var total = field(csvRecord, "Total");
        if (!total.isEmpty())
            return total;

        for (var header : headerMap.keySet())
        {
            if (header.startsWith("Total (") && header.endsWith(")"))
                return field(csvRecord, header);
        }
        return "";
    }

    private String totalCurrency(CSVRecord csvRecord, Map<String, Integer> headerMap)
    {
        var currency = field(csvRecord, "Currency (Total)");
        if (!currency.isEmpty())
            return currency;

        for (var header : headerMap.keySet())
        {
            if (header.startsWith("Total (") && header.endsWith(")"))
                return header.substring(7, header.length() - 1);
        }
        return CurrencyUnit.EUR;
    }

    private LocalDateTime parseDate(CSVRecord csvRecord)
    {
        var raw = field(csvRecord, "Time (UTC)");
        if (raw.isEmpty())
            raw = field(csvRecord, "Time");
        if (raw.isEmpty())
            throw new IllegalArgumentException("Missing Trading 212 timestamp");

        try
        {
            return OffsetDateTime.parse(raw.replace(' ', 'T')).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
        }
        catch (DateTimeParseException ignored)
        {
            return LocalDateTime.parse(raw, LOCAL_DATE_TIME);
        }
    }

    private long parseShares(CSVRecord csvRecord)
    {
        var raw = field(csvRecord, "No. of shares");
        if (raw.isEmpty())
            return 0;
        return parseDecimal(raw).abs().multiply(BigDecimal.valueOf(Values.Share.factor()))
                        .setScale(0, RoundingMode.HALF_UP).longValue();
    }

    private long parseAmount(String raw)
    {
        if (raw == null || raw.isBlank())
            return 0;
        return parseDecimal(raw).movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValue();
    }

    private BigDecimal parseDecimal(String raw)
    {
        if (raw == null || raw.isBlank())
            return BigDecimal.ZERO;
        return new BigDecimal(raw.trim().replace(",", ""));
    }

    private String normalizeCurrency(String currency)
    {
        if (currency == null || currency.isBlank())
            return "";
        if ("GBX".equals(currency) || "GBp".equals(currency))
            return "GBP";
        return currency.toUpperCase(Locale.ROOT);
    }

    private String note(CSVRecord csvRecord)
    {
        var parts = new ArrayList<String>();
        addNote(parts, field(csvRecord, "Notes"));
        addNote(parts, field(csvRecord, "Merchant name"));
        addNote(parts, field(csvRecord, "ID"));
        return String.join(" · ", parts);
    }

    private void addNote(List<String> parts, String value)
    {
        if (!value.isEmpty() && !parts.contains(value))
            parts.add(value);
    }

    private String field(CSVRecord csvRecord, String column)
    {
        if (!csvRecord.isMapped(column) || !csvRecord.isSet(column))
            return "";
        var value = csvRecord.get(column);
        return value == null ? "" : value.trim();
    }
}
