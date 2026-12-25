package name.abuchen.portfolio.datatransfer.xtb;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.MessageFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVRecord;

import name.abuchen.portfolio.Messages;
import name.abuchen.portfolio.datatransfer.Extractor;
import name.abuchen.portfolio.datatransfer.SecurityCache;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.BuySellEntry;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.Transaction.Unit;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.Values;

@SuppressWarnings("nls")
public class XTBCSVExtractor implements Extractor
{
    private static final String[] HEADER = { "Type", "Instrument", "Ticker", "Category", "Time", "Amount", "ID",
                    "Comment", "Product", "Position ID" };
    private static final String[] ACCOUNT_HEADER = { "Type", "Ticker", "Instrument", "Time", "Amount", "ID",
                    "Comment", "Product" };
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Pattern CURRENCY = Pattern.compile("^([A-Z]{3})_.*\\.csv$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SHARES = Pattern
                    .compile("^(?:OPEN BUY|CLOSE (?:BUY|SELL)) (\\d+(?:\\.\\d+)?)(?:/\\d+(?:\\.\\d+)?)? @ .*$");

    private record Columns(int instrument, int ticker, int time, int amount, int id, int comment, int product)
    {
    }

    public XTBCSVExtractor(Client client)
    {
        // Keep the constructor consistent with other broker extractors.
    }

    @Override
    public String getLabel()
    {
        return Messages.XTBCSVLabel;
    }

    @Override
    public List<Item> extract(SecurityCache securityCache, InputFile inputFile, List<Exception> errors)
    {
        var items = new ArrayList<Item>();
        var currencyMatcher = CURRENCY.matcher(inputFile.getName());
        if (!currencyMatcher.matches() || CurrencyUnit.getInstance(currencyMatcher.group(1).toUpperCase()) == null)
        {
            errors.add(new IllegalArgumentException(
                            MessageFormat.format(Messages.XTBCSVMsgCurrencyMissing, inputFile.getName())));
            return items;
        }
        var currency = currencyMatcher.group(1).toUpperCase();

        String content;
        try
        {
            content = readContent(inputFile);
        }
        catch (IOException e)
        {
            errors.add(e);
            return items;
        }

        try (var reader = new StringReader(content);
                        var parser = CSVFormat.DEFAULT.builder().setDelimiter(detectDelimiter(content)).get()
                                        .parse(reader))
        {
            var records = parser.getRecords();
            var columns = records.size() >= 5 ? columnsFor(records.get(4)) : null;
            if (records.size() < 5 || !"Account number".equals(value(records.get(0), 0))
                            || !"Cash Operations".equals(value(records.get(1), 0))
                            || columns == null)
            {
                errors.add(new IllegalArgumentException(
                                MessageFormat.format(Messages.XTBCSVMsgFileNotSupported, inputFile.getName())));
                return items;
            }

            var taxes = matchInterestTaxes(records, columns);
            taxes.putAll(matchWithholdingTaxes(records, columns));
            var matchedTaxes = new HashSet<>(taxes.values());
            var internalTransfers = matchInternalTransfers(records, columns);
            for (int index = 5; index < records.size(); index++)
            {
                var record = records.get(index);
                if ("Total".equals(value(record, 0)) || matchedTaxes.contains(record)
                                || internalTransfers.contains(record))
                    continue;
                var tax = taxes.get(record);
                var processed = tryProcess(record, tax, columns, currency, securityCache, inputFile.getName(), items,
                                errors);

                // the paired tax must not get lost if its dividend or interest
                // cannot be imported
                if (!processed && tax != null)
                    tryProcess(tax, null, columns, currency, securityCache, inputFile.getName(), items, errors);
            }
        }
        catch (IOException e)
        {
            errors.add(e);
        }
        catch (UncheckedIOException e)
        {
            // commons-csv reports malformed content (e.g. an unclosed quote)
            // while reading the records
            errors.add(new IllegalArgumentException(
                            MessageFormat.format(Messages.XTBCSVMsgFileNotSupported, inputFile.getName()), e));
        }

        return items;
    }

    private boolean tryProcess(CSVRecord record, CSVRecord matchedTax, Columns columns, String currency,
                    SecurityCache securityCache, String source, List<Item> items, List<Exception> errors)
    {
        try
        {
            process(record, matchedTax, columns, currency, securityCache, source, items);
            return true;
        }
        catch (RuntimeException e)
        {
            errors.add(new IllegalArgumentException(MessageFormat.format(Messages.XTBCSVMsgErrorInLine,
                            String.valueOf(record.getRecordNumber()), e.getMessage()), e));
            return false;
        }
    }

    private Map<CSVRecord, CSVRecord> matchInterestTaxes(List<CSVRecord> records, Columns columns)
    {
        var matches = new HashMap<CSVRecord, CSVRecord>();
        var matchedTaxes = new HashSet<CSVRecord>();
        for (int index = 5; index < records.size(); index++)
        {
            var interest = records.get(index);
            if (!"Free funds interest".equals(value(interest, 0)))
                continue;

            var taxComment = value(interest, columns.comment()).replace("Interest ", "Interest Tax ");
            for (int taxIndex = 5; taxIndex < records.size(); taxIndex++)
            {
                var tax = records.get(taxIndex);
                if (matchedTaxes.contains(tax) || !"Free funds interest tax".equals(value(tax, 0))
                                || !taxComment.equals(value(tax, columns.comment())))
                    continue;

                try
                {
                    var interestDate = parseDate(interest, columns);
                    var taxDate = parseDate(tax, columns);
                    if (interestDate.toLocalDate().equals(taxDate.toLocalDate()) && parseAmount(interest, columns) > 0
                                    && parseAmount(tax, columns) < 0)
                    {
                        matches.put(interest, tax);
                        matchedTaxes.add(tax);
                        break;
                    }
                }
                catch (RuntimeException e)
                {
                    // Malformed rows are reported while processing the individual record.
                }
            }
        }
        return matches;
    }

    /**
     * Pairs a dividend with the withholding tax of the same instrument and
     * product (e.g. "My Trades" or "Investment Plans") booked at the same time,
     * so that the tax becomes a unit of the dividend (as for the interest tax).
     * Unpaired taxes are booked as separate transactions.
     */
    private Map<CSVRecord, CSVRecord> matchWithholdingTaxes(List<CSVRecord> records, Columns columns)
    {
        var matches = new HashMap<CSVRecord, CSVRecord>();
        var matchedTaxes = new HashSet<CSVRecord>();
        for (int index = 5; index < records.size(); index++)
        {
            var dividend = records.get(index);
            if (!"Dividend".equals(value(dividend, 0)))
                continue;

            for (int taxIndex = 5; taxIndex < records.size(); taxIndex++)
            {
                var tax = records.get(taxIndex);
                if (matchedTaxes.contains(tax) || !"Withholding tax".equals(value(tax, 0))
                                || !value(dividend, columns.ticker()).equals(value(tax, columns.ticker()))
                                || !value(dividend, columns.product()).equals(value(tax, columns.product()))
                                || !value(dividend, columns.time()).equals(value(tax, columns.time())))
                    continue;

                try
                {
                    var gross = parseAmount(dividend, columns);
                    var withheld = -parseAmount(tax, columns);
                    if (withheld > 0 && withheld <= gross)
                    {
                        matches.put(dividend, tax);
                        matchedTaxes.add(tax);
                        break;
                    }
                }
                catch (RuntimeException e)
                {
                    // Malformed rows are reported while processing the individual record.
                }
            }
        }
        return matches;
    }

    private HashSet<CSVRecord> matchInternalTransfers(List<CSVRecord> records, Columns columns)
    {
        var paired = new HashSet<CSVRecord>();
        for (int index = 5; index < records.size(); index++)
        {
            var outgoing = records.get(index);
            var type = value(outgoing, 0);
            if (!"Transfer".equals(type) && !"Subaccount transfer".equals(type))
                continue;

            try
            {
                var amount = parseAmount(outgoing, columns);
                if (amount >= 0 || paired.contains(outgoing))
                    continue;

                for (int candidateIndex = 5; candidateIndex < records.size(); candidateIndex++)
                {
                    var incoming = records.get(candidateIndex);
                    if (!type.equals(value(incoming, 0)) || paired.contains(incoming)
                                    || !value(outgoing, columns.time()).equals(value(incoming, columns.time()))
                                    || !value(outgoing, columns.comment()).equals(value(incoming, columns.comment())))
                        continue;

                    var incomingAmount = parseAmount(incoming, columns);
                    if (incomingAmount == -amount)
                    {
                        paired.add(outgoing);
                        paired.add(incoming);
                        break;
                    }
                }
            }
            catch (RuntimeException e)
            {
                // Malformed or unmatched transfers are reported while processing the row.
            }
        }
        return paired;
    }

    /**
     * Excel saves a CSV file with the list separator of the regional settings,
     * e.g. ";" in German and "," in English.
     */
    private static char detectDelimiter(String content)
    {
        return content.startsWith("Account number,") ? ',' : ';';
    }

    private String readContent(InputFile inputFile) throws IOException
    {
        var bytes = Files.readAllBytes(inputFile.getFile().toPath());
        try
        {
            var content = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            // Excel's "CSV UTF-8" starts with a byte order mark, which the
            // decoder keeps as a leading character
            return content.startsWith("\uFEFF") ? content.substring(1) : content;
        }
        catch (CharacterCodingException e)
        {
            return Charset.forName("windows-1250").decode(ByteBuffer.wrap(bytes)).toString();
        }
    }

    private Columns columnsFor(CSVRecord record)
    {
        if (matchesHeader(record, HEADER))
            return new Columns(1, 2, 4, 5, 6, 7, 8);
        if (matchesHeader(record, ACCOUNT_HEADER))
            return new Columns(2, 1, 3, 4, 5, 6, 7);
        return null;
    }

    private boolean matchesHeader(CSVRecord record, String[] header)
    {
        if (record.size() != header.length)
            return false;
        for (int index = 0; index < header.length; index++)
            if (!header[index].equals(value(record, index)))
                return false;
        return true;
    }

    private void process(CSVRecord record, CSVRecord matchedTax, Columns columns, String currency,
                    SecurityCache securityCache, String source, List<Item> items)
    {
        var type = value(record, 0);
        var date = parseDate(record, columns);
        var signedAmount = parseAmount(record, columns);
        var amount = Math.abs(signedAmount);
        var comment = value(record, columns.comment());
        var id = value(record, columns.id());
        var note = id.isEmpty() ? comment : comment + " (XTB ID: " + id + ")";

        var failureMessage = checkAmount(type, signedAmount);
        if (failureMessage != null)
        {
            items.add(createFailureItem(type, date, currency, signedAmount, note, source, failureMessage));
            return;
        }

        switch (type)
        {
            case "Stock purchase", "Stock sale", "Stock sell":
                var security = lookupSecurity(record, columns, currency, securityCache);
                var sharesMatcher = SHARES.matcher(comment);
                if (!sharesMatcher.matches())
                    throw new IllegalArgumentException(MessageFormat.format(Messages.XTBCSVMsgSharesNotFound, comment));
                var entry = new BuySellEntry();
                entry.setType("Stock purchase".equals(type) ? PortfolioTransaction.Type.BUY
                                : PortfolioTransaction.Type.SELL);
                entry.setSecurity(security);
                entry.setDate(date);
                entry.setCurrencyCode(currency);
                entry.setShares(parseDecimal(sharesMatcher.group(1), Values.Share.factor()));
                entry.setAmount(amount);
                entry.setNote(note);
                entry.setSource(source);
                items.add(new BuySellEntryItem(entry));
                break;
            case "Deposit", "Withdrawal", "Dividend", "Spinoff", "Withholding tax", "Tax IFTT", "Swap",
                            "Close trade", "Free funds interest", "Free funds interest tax":
                var transaction = new AccountTransaction();
                transaction.setType(switch (type)
                {
                    case "Deposit" -> AccountTransaction.Type.DEPOSIT;
                    case "Withdrawal" -> AccountTransaction.Type.REMOVAL;
                    case "Dividend", "Spinoff" -> AccountTransaction.Type.DIVIDENDS;
                    case "Free funds interest" -> AccountTransaction.Type.INTEREST;
                    case "Swap", "Close trade" -> signedAmount > 0 ? AccountTransaction.Type.INTEREST
                                    : AccountTransaction.Type.INTEREST_CHARGE;
                    default -> AccountTransaction.Type.TAXES;
                });
                if ("Dividend".equals(type) || "Spinoff".equals(type) || "Withholding tax".equals(type)
                                || "Tax IFTT".equals(type))
                    transaction.setSecurity(lookupSecurity(record, columns, currency, securityCache));
                // A CFD position settles in cash only: the realised result
                // ("Close trade") and the accumulated overnight financing
                // ("Swap") are booked without a security because the CFD
                // shares its ticker with the real instrument
                if ("Swap".equals(type) || "Close trade".equals(type))
                    note = value(record, columns.instrument()) + ": " + note;
                transaction.setDateTime(date);
                transaction.setCurrencyCode(currency);
                transaction.setAmount(amount);
                if (matchedTax != null)
                {
                    var tax = Math.abs(parseAmount(matchedTax, columns));
                    if (tax > amount)
                        throw new IllegalArgumentException(Messages.XTBCSVMsgInterestTaxExceedsInterest);
                    transaction.setAmount(amount - tax);
                    transaction.addUnit(new Unit(Unit.Type.TAX, Money.of(currency, tax)));
                }
                transaction.setNote(note);
                transaction.setSource(source);
                items.add(new TransactionItem(transaction));
                break;
            default:
                // show the row in the import wizard instead of dropping it
                items.add(createFailureItem(type, date, currency, signedAmount, note, source,
                                MessageFormat.format(Messages.XTBCSVMsgUnsupportedTransactionType, type)));
                break;
        }
    }

    /**
     * Returns the reason why a row of a supported type cannot be booked: the
     * amount is zero or has the opposite sign, i.e. the row reverses an earlier
     * booking. Returns null if the row can be booked.
     */
    private String checkAmount(String type, long signedAmount)
    {
        return switch (type)
        {
            case "Deposit", "Dividend", "Spinoff", "Free funds interest" ->
                checkSign(signedAmount, Messages.MsgErrorTransactionOrderCancellationUnsupported);
            case "Withdrawal", "Stock purchase" ->
                checkSign(-signedAmount, Messages.MsgErrorTransactionOrderCancellationUnsupported);
            case "Withholding tax", "Tax IFTT", "Free funds interest tax" ->
                checkSign(-signedAmount, Messages.MsgErrorTransactionTaxCorrectionUnsupported);
            // a sale without proceeds is a total loss
            case "Stock sale", "Stock sell" ->
                signedAmount < 0 ? Messages.MsgErrorTransactionOrderCancellationUnsupported : null;
            // the result and the financing of a CFD can have either sign
            case "Swap", "Close trade" ->
                signedAmount == 0 ? Messages.MsgErrorTransactionTypeNotSupportedOrRequired : null;
            default -> null;
        };
    }

    private String checkSign(long amount, String reversalMessage)
    {
        if (amount == 0)
            return Messages.MsgErrorTransactionTypeNotSupportedOrRequired;
        return amount < 0 ? reversalMessage : null;
    }

    private Item createFailureItem(String type, LocalDateTime date, String currency, long signedAmount, String note,
                    String source, String message)
    {
        var transaction = new AccountTransaction();
        transaction.setType(signedAmount >= 0 ? AccountTransaction.Type.DEPOSIT : AccountTransaction.Type.REMOVAL);
        transaction.setDateTime(date);
        transaction.setCurrencyCode(currency);
        transaction.setAmount(Math.abs(signedAmount));
        transaction.setNote(note);
        transaction.setSource(source);
        var item = new TransactionItem(transaction)
        {
            @Override
            public String getTypeInformation()
            {
                return type;
            }
        };
        item.setFailureMessage(message);
        return item;
    }

    private Security lookupSecurity(CSVRecord record, Columns columns, String currency, SecurityCache securityCache)
    {
        var ticker = value(record, columns.ticker());
        var name = value(record, columns.instrument());
        if (ticker.isEmpty() || name.isEmpty())
            throw new IllegalArgumentException(Messages.XTBCSVMsgInstrumentMissing);
        return securityCache.lookup(null, ticker, null, name, () -> new Security(name, currency));
    }

    private String value(CSVRecord record, int index)
    {
        return index < record.size() ? record.get(index).trim() : "";
    }

    private LocalDateTime parseDate(CSVRecord record, Columns columns)
    {
        var value = value(record, columns.time());
        try
        {
            return LocalDateTime.parse(value, DATE_FORMAT);
        }
        catch (DateTimeParseException e)
        {
            throw new IllegalArgumentException(MessageFormat.format(Messages.CSVFormatInvalid, "Time", value), e);
        }
    }

    private long parseAmount(CSVRecord record, Columns columns)
    {
        var value = value(record, columns.amount());
        try
        {
            return parseDecimal(value.replace(',', '.'), Values.Amount.factor());
        }
        catch (NumberFormatException e)
        {
            throw new IllegalArgumentException(MessageFormat.format(Messages.CSVFormatInvalid, "Amount", value), e);
        }
    }

    private long parseDecimal(String value, long factor)
    {
        return new BigDecimal(value).multiply(BigDecimal.valueOf(factor)).setScale(0, RoundingMode.HALF_UP)
                        .longValueExact();
    }
}
