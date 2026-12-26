package name.abuchen.portfolio.datatransfer.pdf;

import static name.abuchen.portfolio.datatransfer.ExtractorUtils.checkAndSetFee;
import static name.abuchen.portfolio.datatransfer.ExtractorUtils.checkAndSetTax;
import static name.abuchen.portfolio.util.TextUtil.trim;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import name.abuchen.portfolio.Messages;
import name.abuchen.portfolio.datatransfer.DocumentContext;
import name.abuchen.portfolio.datatransfer.ExtractorUtils;
import name.abuchen.portfolio.datatransfer.pdf.PDFParser.Block;
import name.abuchen.portfolio.datatransfer.pdf.PDFParser.DocumentType;
import name.abuchen.portfolio.datatransfer.pdf.PDFParser.Transaction;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.BuySellEntry;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.Values;
import name.abuchen.portfolio.util.AdditionalLocales;

/**
 * @formatter:off
 * @implNote GBM (Grupo Bursátil Mexicano, GBM+) is a Mexican broker.
 *           The currency is MXN (Mexican Peso).
 *
 * @implSpec The statement provides neither ISIN nor WKN. The security name is the EMISORA followed by the series,
 *           the ticker symbol is both concatenated (e.g. "GBMF2BF"), following the BMV listing convention.
 *           The series "*" marks securities of the international quotation system (SIC) and is left out.
 *
 *           The rows only contain the days of the operation and the settlement (FECHA OPER/LIQ).
 *           The settlement day is the transaction date, month and year are taken from the statement period.
 *
 *           Overnight repurchase agreements (Reporto) are imported as buy and sell transactions. All rows of an
 *           issuer (e.g. "BI" = CETES) share one security, because the series changes with every roll-over.
 *
 *           Since 2022 the text extraction interleaves overlapping description columns,
 *           e.g. "Abono efectivo" and "Distribuido" become "ADbisotnriob eufiedcotivo".
 * @formatter:on
 */
@SuppressWarnings("nls")
public class GBMPDFExtractor extends AbstractPDFExtractor
{
    private static final String MXN = "MXN";

    public GBMPDFExtractor(Client client)
    {
        super(client);

        addBankIdentifier("GRUPO BURSATIL MEXICANO S.A. DE C.V., CASA DE BOLSA");
        addBankIdentifier("gbm.com.mx");

        addAccountStatementTransaction();
    }

    @Override
    public String getLabel()
    {
        return "GBM (Grupo Bursátil Mexicano)";
    }

    private void addAccountStatementTransaction()
    {
        final var type = new DocumentType("DESGLOSE DE MOVIMIENTOS", this::parseDocumentContext);
        this.addDocumentTyp(type);

        addBuySellBlock(type);
        addReportoBlock(type);
        addDividendBlock(type);
        addDepositAndInterestBlock(type);
        addDeliveryBlock(type);
    }

    private void addBuySellBlock(DocumentType type)
    {
        var pdfTransaction = new Transaction<BuySellEntry>();

        var firstRelevantLine = new Block("^[\\s]*[\\d]{2}\\/[\\d]{2} [\\d]+ Compra Soc\\. de Inv\\. \\- Cliente .*$");
        firstRelevantLine.setMaxSize(1);
        type.addBlock(firstRelevantLine);
        firstRelevantLine.set(pdfTransaction);

        pdfTransaction //

                        .subject(() -> new BuySellEntry(PortfolioTransaction.Type.BUY))

                        // @formatter:off
                        // 04/04 52898941 Compra Soc. de Inv. - Cliente GBMF2 BF 2 37.159019 0.00 0.00 0.00 74.32 26.72
                        // @formatter:on
                        .section("date", "note", "name", "serie", "shares", "fee", "tax", "amount") //
                        .documentContext("month", "year") //
                        .match("^[\\s]*[\\d]{2}\\/(?<date>[\\d]{2}) (?<note>[\\d]+) " //
                                        + "Compra Soc\\. de Inv\\. \\- Cliente " //
                                        + "(?<name>[A-Z0-9]+) (?<serie>[A-Z0-9\\*]+) " //
                                        + "(?<shares>[\\.,\\d]+) [\\.,\\d]+ (?<fee>[\\.,\\d]+) [\\.,\\d]+ (?<tax>[\\.,\\d]+) " //
                                        + "(?<amount>[\\.,\\d]+) (\\-)?[\\.,\\d]+$") //
                        .assign((t, v) -> {
                            v.put("currency", asCurrencyCode(MXN));
                            v.put("tickerSymbol", getSecurityTickerSymbol(v.get("name"), v.get("serie")));
                            v.put("name", getSecurityName(v.get("name"), v.get("serie")));
                            t.setSecurity(getOrCreateSecurity(v));

                            t.setDate(asTransactionDate(v.get("date"), v.get("month"), v.get("year")));
                            t.setShares(asShares(v.get("shares")));
                            t.setCurrencyCode(asCurrencyCode(MXN));
                            t.setAmount(asAmount(v.get("amount")));
                            t.setNote("Folio: " + v.get("note"));

                            var fee = Money.of(asCurrencyCode(MXN), asAmount(v.get("fee")));
                            if (fee.isPositive())
                                checkAndSetFee(fee, t.getPortfolioTransaction(), type.getCurrentContext());

                            var tax = Money.of(asCurrencyCode(MXN), asAmount(v.get("tax")));
                            if (tax.isPositive())
                                checkAndSetTax(tax, t.getPortfolioTransaction(), type.getCurrentContext());
                        })

                        .wrap(BuySellEntryItem::new);
    }

    private void addReportoBlock(DocumentType type)
    {
        var pdfTransaction = new Transaction<BuySellEntry>();

        var firstRelevantLine = new Block("^[\\s]*[\\d]{2}\\/[\\d]{2} [\\d]+ (Compra en Reporto|Vencimiento de Reporto) .*$");
        firstRelevantLine.setMaxSize(1);
        type.addBlock(firstRelevantLine);
        firstRelevantLine.set(pdfTransaction);

        pdfTransaction //

                        .subject(() -> new BuySellEntry(PortfolioTransaction.Type.BUY))

                        // @formatter:off
                        // 04/04 90565309 Compra en Reporto LD 260806 1 99.412030 1.00 1 0.00 0.00 0.00 99.41 61.25
                        // 05/05 90565310 Vencimiento de Reporto LD 260806 1 99.414800 1.00 1 0.00 0.00 0.00 99.41 160.66
                        // 11/11 93153110 Vencimiento de Reporto BI 211104 16 9.964150 1.00 3 0.00 0.01 0.01 159.41 160.66
                        //  29/29 241220673 Compra en Reporto BI 220630 107 9.872545 0.10 3 0.00 0.00 0.00 1,056.36 3.62
                        // @formatter:on
                        .section("date", "note", "type", "name", "serie", "shares", "fee", "tax", "amount") //
                        .documentContext("month", "year") //
                        .match("^[\\s]*[\\d]{2}\\/(?<date>[\\d]{2}) (?<note>[\\d]+) " //
                                        + "(?<type>Compra en Reporto|Vencimiento de Reporto) " //
                                        + "(?<name>[A-Z0-9]+) (?<serie>[A-Z0-9\\*]+) " //
                                        + "(?<shares>[\\.,\\d]+) [\\.,\\d]+ [\\.,\\d]+ [\\d]+ (?<fee>[\\.,\\d]+) [\\.,\\d]+ " //
                                        + "(?<tax>[\\.,\\d]+) (?<amount>[\\.,\\d]+) (\\-)?[\\.,\\d]+$") //
                        .assign((t, v) -> {
                            // Is type --> "Vencimiento de Reporto" change from BUY to SELL
                            if ("Vencimiento de Reporto".equals(v.get("type")))
                                t.setType(PortfolioTransaction.Type.SELL);

                            // No ticker symbol, the EMISORA of a reporto could match an unrelated security.
                            v.put("currency", asCurrencyCode(MXN));
                            v.put("name", trim(v.get("name")));
                            t.setSecurity(getOrCreateSecurity(v));

                            t.setDate(asTransactionDate(v.get("date"), v.get("month"), v.get("year")));
                            t.setShares(asShares(v.get("shares")));
                            t.setCurrencyCode(asCurrencyCode(MXN));
                            t.setAmount(asAmount(v.get("amount")));
                            t.setNote("Folio: " + v.get("note") + " | " + v.get("name") + " " + trim(v.get("serie")));

                            var fee = Money.of(asCurrencyCode(MXN), asAmount(v.get("fee")));
                            if (fee.isPositive())
                                checkAndSetFee(fee, t.getPortfolioTransaction(), type.getCurrentContext());

                            var tax = Money.of(asCurrencyCode(MXN), asAmount(v.get("tax")));
                            if (tax.isPositive())
                                checkAndSetTax(tax, t.getPortfolioTransaction(), type.getCurrentContext());
                        })

                        .wrap(BuySellEntryItem::new);
    }

    private void addDividendBlock(DocumentType type)
    {
        var pdfTransaction = new Transaction<AccountTransaction>();

        var firstRelevantLine = new Block("^[\\s]*[\\d]{2}\\/[\\d]{2} [\\d]+ " //
                        + "(Abono efectivo Resultado Fiscal Distribuido" //
                        + "|ADbisotnriob eufiedcotivo Resultado Fiscal" //
                        + "|Abono Reembolso de Capital, Cust\\. Normal" //
                        + "|ABONO DIVIDENDO EMISORA EXTRANJERA" //
                        + "|AEXBTORNAON DJEIVRIADENDO EMISORA) .*$");
        firstRelevantLine.setMaxSize(1);
        type.addBlock(firstRelevantLine);
        firstRelevantLine.set(pdfTransaction);

        pdfTransaction //

                        .subject(() -> new AccountTransaction(AccountTransaction.Type.DIVIDENDS))

                        // @formatter:off
                        // 06/10 1671315 Abono efectivo Resultado Fiscal Distribuido FUNO 11 0 0.000000 0.00 0.00 0.00 47.61 74.33
                        // 06/10 1689408 Abono Reembolso de Capital, Cust. Normal FUNO 11 0 0.000000 0.00 0.00 0.00 24.63 98.96
                        // 23/24 30895065 ABONO DIVIDENDO EMISORA EXTRANJERA VWO * 0 0.000000 0.00 0.00 0.00 19.77 24.52
                        //  27/29 3978837 ADbisotnriob eufiedcotivo Resultado Fiscal FIBRAPL 14 0 0.000000 0.00 0.00 0.00 128.93 131.44
                        //  24/27 93960162 AEXBTORNAON DJEIVRIADENDO EMISORA VWO * 0 0.000000 0.00 0.00 0.00 21.22 22.88
                        // @formatter:on
                        .section("date", "note", "type", "name", "serie", "fee", "tax", "amount") //
                        .documentContext("month", "year") //
                        .match("^[\\s]*[\\d]{2}\\/(?<date>[\\d]{2}) (?<note>[\\d]+) " //
                                        + "(?<type>Abono efectivo Resultado Fiscal Distribuido" //
                                        + "|ADbisotnriob eufiedcotivo Resultado Fiscal" //
                                        + "|Abono Reembolso de Capital, Cust\\. Normal" //
                                        + "|ABONO DIVIDENDO EMISORA EXTRANJERA" //
                                        + "|AEXBTORNAON DJEIVRIADENDO EMISORA) " //
                                        + "(?<name>[A-Z0-9]+) (?<serie>[A-Z0-9\\*]+) " //
                                        + "[\\.,\\d]+ [\\.,\\d]+ (?<fee>[\\.,\\d]+) [\\.,\\d]+ (?<tax>[\\.,\\d]+) " //
                                        + "(?<amount>[\\.,\\d]+) (\\-)?[\\.,\\d]+$") //
                        .assign((t, v) -> {
                            var context = type.getCurrentContext();
                            var security = v.get("name") + " " + v.get("serie");

                            v.put("currency", asCurrencyCode(MXN));
                            v.put("tickerSymbol", getSecurityTickerSymbol(v.get("name"), v.get("serie")));
                            v.put("name", getSecurityName(v.get("name"), v.get("serie")));
                            t.setSecurity(getOrCreateSecurity(v));

                            t.setDateTime(asTransactionDate(v.get("date"), v.get("month"), v.get("year")));
                            t.setCurrencyCode(asCurrencyCode(MXN));
                            t.setAmount(asAmount(v.get("amount")));
                            t.setNote("Folio: " + v.get("note"));

                            var fee = Money.of(asCurrencyCode(MXN), asAmount(v.get("fee")));
                            if (fee.isPositive())
                                checkAndSetFee(fee, t, context);

                            var tax = Money.of(asCurrencyCode(MXN), asAmount(v.get("tax")));
                            if (tax.isPositive())
                                checkAndSetTax(tax, t, context);

                            // The statement books the withholding tax of the dividend as a separate row.
                            var taxType = getTaxType(v.get("type"));

                            if (taxType != null)
                            {
                                var item = context.getType(TaxAmountTransactionHelper.class) //
                                                .orElseGet(TaxAmountTransactionHelper::new) //
                                                .findItem(v.getStartLineNumber(), t.getDateTime(), security, taxType);

                                if (item.isPresent())
                                {
                                    var withholdingTax = Money.of(asCurrencyCode(MXN), item.get().tax);
                                    t.setMonetaryAmount(t.getMonetaryAmount().subtract(withholdingTax));

                                    checkAndSetTax(withholdingTax, t, context);
                                }
                            }
                        })

                        .wrap(TransactionItem::new);
    }

    private void addDepositAndInterestBlock(DocumentType type)
    {
        var firstRelevantLine = new Block("^[\\s]*[\\d]{2}\\/[\\d]{2} [\\d]+ (DEPOSITO DE EFECTIVO|INTERESES) Efec \\* .*$");
        firstRelevantLine.setMaxSize(1);
        type.addBlock(firstRelevantLine);
        firstRelevantLine.set(new Transaction<AccountTransaction>()

                        .subject(() -> new AccountTransaction(AccountTransaction.Type.DEPOSIT))

                        // @formatter:off
                        //  05/05 209452300 DEPOSITO DE EFECTIVO Efec * 0 0.000000 0.00 0.00 0.00 1,129.94 1,138.91
                        //  29/29 218952286 INTERESES Efec * 0 0.000000 0.00 0.00 0.00 0.05 20.40
                        // @formatter:on
                        .section("date", "note", "type", "amount") //
                        .documentContext("month", "year") //
                        .match("^[\\s]*[\\d]{2}\\/(?<date>[\\d]{2}) (?<note>[\\d]+) " //
                                        + "(?<type>DEPOSITO DE EFECTIVO|INTERESES) Efec \\* " //
                                        + "[\\.,\\d]+ [\\.,\\d]+ [\\.,\\d]+ [\\.,\\d]+ [\\.,\\d]+ " //
                                        + "(?<amount>[\\.,\\d]+) (\\-)?[\\.,\\d]+$") //
                        .assign((t, v) -> {
                            // Is type --> "INTERESES" change from DEPOSIT to INTEREST
                            if ("INTERESES".equals(v.get("type")))
                                t.setType(AccountTransaction.Type.INTEREST);

                            t.setDateTime(asTransactionDate(v.get("date"), v.get("month"), v.get("year")));
                            t.setCurrencyCode(asCurrencyCode(MXN));
                            t.setAmount(asAmount(v.get("amount")));
                            t.setNote("Folio: " + v.get("note"));
                        })

                        .wrap(TransactionItem::new));
    }

    private void addDeliveryBlock(DocumentType type)
    {
        var firstRelevantLine = new Block("^[\\s]*[\\d]{2}\\/[\\d]{2} [\\d]+ DDeisptorsibituoi ddoe CBFIs por Resultado Fiscal .*$");
        firstRelevantLine.setMaxSize(1);
        type.addBlock(firstRelevantLine);
        firstRelevantLine.set(new Transaction<PortfolioTransaction>()

                        .subject(() -> new PortfolioTransaction(PortfolioTransaction.Type.DELIVERY_INBOUND))

                        // @formatter:off
                        //  01/01 10799687 DDeisptorsibituoi ddoe CBFIs por Resultado Fiscal FIBRAPL 14 4 0.000000 0.00 0.00 0.00 0.00 99.32
                        // @formatter:on
                        .section("date", "note", "name", "serie", "shares") //
                        .documentContext("month", "year") //
                        .match("^[\\s]*[\\d]{2}\\/(?<date>[\\d]{2}) (?<note>[\\d]+) " //
                                        + "DDeisptorsibituoi ddoe CBFIs por Resultado Fiscal " //
                                        + "(?<name>[A-Z0-9]+) (?<serie>[A-Z0-9\\*]+) " //
                                        + "(?<shares>[\\.,\\d]+) [\\.,\\d]+ [\\.,\\d]+ [\\.,\\d]+ [\\.,\\d]+ " //
                                        + "[\\.,\\d]+ (\\-)?[\\.,\\d]+$") //
                        .assign((t, v) -> {
                            v.put("currency", asCurrencyCode(MXN));
                            v.put("tickerSymbol", getSecurityTickerSymbol(v.get("name"), v.get("serie")));
                            v.put("name", getSecurityName(v.get("name"), v.get("serie")));
                            t.setSecurity(getOrCreateSecurity(v));

                            t.setDateTime(asTransactionDate(v.get("date"), v.get("month"), v.get("year")));
                            t.setShares(asShares(v.get("shares")));
                            t.setCurrencyCode(asCurrencyCode(MXN));
                            t.setAmount(0L);
                            t.setNote("Folio: " + v.get("note"));
                        })

                        // CBFIs are distributed without a value, but an inbound delivery needs an amount.
                        .wrap(t -> {
                            if (t.getCurrencyCode() != null && t.getAmount() == 0)
                                return new SkippedItem(new TransactionItem(t),
                                                Messages.MsgErrorTransactionTypeNotSupportedOrRequired);

                            return new TransactionItem(t);
                        }));
    }

    private void parseDocumentContext(DocumentContext context, String[] lines)
    {
        // @formatter:off
        // DEL 1 AL 31 DE MAYO DE 2021
        // RFC:XXXXXXXXXXXXXX DEL 1 AL 30 DE ABRIL DE 2022
        // @formatter:on
        var pPeriod = Pattern.compile("^.*DEL [\\d]{1,2} AL [\\d]{1,2} DE (?<month>[A-Z]+) DE (?<year>[\\d]{4}).*$");

        // @formatter:off
        // 06/10 26674354 RETENCION ISR POR RESULTADO FISCAL FUNO 11 0 0.000000 0.00 0.00 0.00 14.28 84.67
        // 23/24 30895067 ISR 10 % POR DIVIDENDOS SIC VWO * 0 0.000000 0.00 0.00 0.00 1.98 22.55
        //  27/29 81561904 RETENCION ISR POR RESULTADO FISCAL FIBRAPL 14 0 0.000000 0.00 0.00 0.00 38.68 92.76
        //  07/09 287391275 RDEISTTE.NCION ISR POR RESULTADO FISCAL FUNO 11 0 0.000000 0.00 0.00 0.00 39.98 96.47
        // @formatter:on
        var pTaxAmountTransaction = Pattern.compile("^[\\s]*[\\d]{2}\\/(?<date>[\\d]{2}) [\\d]+ " //
                        + "(?<type>RETENCION ISR POR RESULTADO FISCAL" //
                        + "|RDEISTTE\\.NCION ISR POR RESULTADO FISCAL" //
                        + "|ISR 10 % POR DIVIDENDOS SIC) " //
                        + "(?<name>[A-Z0-9]+) (?<serie>[A-Z0-9\\*]+) " //
                        + "[\\.,\\d]+ [\\.,\\d]+ [\\.,\\d]+ [\\.,\\d]+ [\\.,\\d]+ " //
                        + "(?<tax>[\\.,\\d]+) (\\-)?[\\.,\\d]+$");

        var taxAmountTransactionHelper = new TaxAmountTransactionHelper();
        context.putType(taxAmountTransactionHelper);

        // The dates of the withholding rows need the statement period, so it is searched first.
        for (String line : lines)
        {
            var mPeriod = pPeriod.matcher(line);
            if (mPeriod.matches())
            {
                context.put("month", mPeriod.group("month"));
                context.put("year", mPeriod.group("year"));
                break;
            }
        }

        if (!context.containsKey("month"))
            return;

        for (var i = 0; i < lines.length; i++)
        {
            var m = pTaxAmountTransaction.matcher(lines[i]);
            if (m.matches())
            {
                // The text extraction interleaves "RETENCION" with the wrapped "DIST." of the description column.
                var taxType = m.group("type");
                if ("RDEISTTE.NCION ISR POR RESULTADO FISCAL".equals(taxType))
                    taxType = "RETENCION ISR POR RESULTADO FISCAL";

                var item = new TaxAmountTransactionItem();
                item.line = i;
                item.dateTime = asTransactionDate(m.group("date"), context.get("month"), context.get("year"));
                item.type = taxType;
                item.security = m.group("name") + " " + m.group("serie");
                item.tax = asAmount(m.group("tax"));

                taxAmountTransactionHelper.items.add(item);
            }
        }
    }

    private LocalDateTime asTransactionDate(String day, String month, String year)
    {
        return asDate(day + " " + month + " " + year, AdditionalLocales.MEXICO);
    }

    private static String getSecurityName(String name, String serie)
    {
        return "*".equals(serie) ? trim(name) : trim(name) + " " + trim(serie);
    }

    private static String getSecurityTickerSymbol(String name, String serie)
    {
        return "*".equals(serie) ? trim(name) : trim(name) + trim(serie);
    }

    private static String getTaxType(String dividendType)
    {
        if ("Abono efectivo Resultado Fiscal Distribuido".equals(dividendType)
                        || "ADbisotnriob eufiedcotivo Resultado Fiscal".equals(dividendType))
            return "RETENCION ISR POR RESULTADO FISCAL";

        if ("ABONO DIVIDENDO EMISORA EXTRANJERA".equals(dividendType)
                        || "AEXBTORNAON DJEIVRIADENDO EMISORA".equals(dividendType))
            return "ISR 10 % POR DIVIDENDOS SIC";

        return null;
    }

    private static class TaxAmountTransactionHelper
    {
        private List<TaxAmountTransactionItem> items = new ArrayList<>();

        public Optional<TaxAmountTransactionItem> findItem(int line, LocalDateTime dateTime, String security,
                        String type)
        {
            // The withholding row follows its dividend row.
            var match = items.stream() //
                            .filter(item -> item.line >= line) //
                            .filter(item -> item.dateTime.equals(dateTime)) //
                            .filter(item -> item.security.equals(security)) //
                            .filter(item -> item.type.equals(type)) //
                            .findFirst();

            // A withholding row belongs to exactly one dividend row.
            match.ifPresent(items::remove);

            return match;
        }
    }

    private static class TaxAmountTransactionItem
    {
        int line;

        LocalDateTime dateTime;
        String type;
        String security;
        long tax;

        @Override
        public String toString()
        {
            return "TaxAmountTransactionItem [line=" + line + ", dateTime=" + dateTime + ", type=" + type
                            + ", security=" + security + ", tax=" + tax + "]";
        }
    }

    @Override
    protected long asAmount(String value)
    {
        return ExtractorUtils.convertToNumberLong(value, Values.Amount, "es", "MX");
    }

    @Override
    protected long asShares(String value)
    {
        return ExtractorUtils.convertToNumberLong(value, Values.Share, "es", "MX");
    }
}
