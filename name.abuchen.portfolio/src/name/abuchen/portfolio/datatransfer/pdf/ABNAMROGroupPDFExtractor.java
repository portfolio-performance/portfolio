package name.abuchen.portfolio.datatransfer.pdf;

import static name.abuchen.portfolio.util.TextUtil.trim;

import java.util.List;

import name.abuchen.portfolio.datatransfer.pdf.PDFParser.Block;
import name.abuchen.portfolio.datatransfer.pdf.PDFParser.DocumentType;
import name.abuchen.portfolio.datatransfer.pdf.PDFParser.Transaction;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Transaction.Unit;
import name.abuchen.portfolio.money.Money;

@SuppressWarnings("nls")
public class ABNAMROGroupPDFExtractor extends AbstractPDFExtractor
{
    public ABNAMROGroupPDFExtractor(Client client)
    {
        super(client);

        addBankIdentifier("ABN AMRO Bank N.V.");

        addAccountStatementTransaction();
    }

    @Override
    public String getLabel()
    {
        return "ABN AMRO Group / MoneYou";
    }

    private void addAccountStatementTransaction()
    {
        final var type = new DocumentType("Kontoauszug", //
                        documentContext -> documentContext //
                                        .oneOf( //
                                                        // @formatter:off
                                                        // Tagesgeldkonto (alle Betra¨ge in EUR) 63,28 28.06.2019 85.288,02
                                                        // @formatter:on
                                                        section -> section //
                                                                        .attributes("currency") //
                                                                        .match("^Tagesgeldkonto \\(alle Betr.* in (?<currency>[A-Z]{3})\\).*$") //
                                                                        .assign((ctx, v) -> ctx.put("currency", asCurrencyCode(v.get("currency")))),
                                                        // @formatter:off
                                                        // Tagesgeldkonto 100,00 24.10.2011 100,00
                                                        // @formatter:on
                                                        section -> section //
                                                                        .attributes("currency") //
                                                                        .match("^Tagesgeldkonto (?<currency>.*)$") //
                                                                        .assign((ctx, v) -> ctx.put("currency", asCurrencyCode("EUR"))))

                                        .optionalOneOf( //
                                                        // @formatter:off
                                                        // 31.12.2012 01.01.2013 5000510765 Abgeltungssteuer 49,74
                                                        // @formatter:on
                                                        section -> section //
                                                                        .attributes("taxDate", "tax").multipleTimes() //
                                                                        .match("^[\\d]{2}\\.[\\d]{2}\\.[\\d]{4} (?<taxDate>[\\d]{2}\\.[\\d]{2}\\.[\\d]{4}) .* Abgeltungssteuer[\\s]{1,}(?<tax>[\\.,\\d]+)$") //
                                                                        .assign((ctx, v) -> ctx.put("Abgeltungssteuer" + v.get("taxDate"), v.get("tax"))))

                                        .optionalOneOf( //
                                                        // @formatter:off
                                                        // 31.12.2012 01.01.2013 5000510765 Solidarita¨tszuschlag 2,73
                                                        // @formatter:on
                                                        section -> section //
                                                                        .attributes("taxDate", "tax").multipleTimes() //
                                                                        .match("^[\\d]{2}\\.[\\d]{2}\\.[\\d]{4} (?<taxDate>[\\d]{2}\\.[\\d]{2}\\.[\\d]{4}) .* Solidarit.*tszuschlag[\\s]{1,}(?<tax>[\\.,\\d]+)$") //
                                                                        .assign((ctx, v) -> ctx.put("Solidaritätszuschlag" + v.get("taxDate"), v.get("tax"))))

                                        .optionalOneOf( //
                                                        // @formatter:off
                                                        // 31.12.2012 01.01.2013 5000510765 Kirchensteuer X,XX
                                                        // @formatter:on
                                                        section -> section //
                                                                        .attributes("taxDate", "tax").multipleTimes() //
                                                                        .match("^[\\d]{2}\\.[\\d]{2}\\.[\\d]{4} (?<taxDate>[\\d]{2}\\.[\\d]{2}\\.[\\d]{4}) .* Kirchensteuer[\\s]{1,}(?<tax>[\\.,\\d]+)$") //
                                                                        .assign((ctx, v) -> ctx.put("Kirchensteuer" + v.get("taxDate"), v.get("tax")))));

        this.addDocumentTyp(type);

        // @formatter:off
        // 24.10.2011 19.10.2011 12030000-001 Zahlungseingang 100,00
        // 11.10.2012 11.10.2012 B2D11BI5S00A Ru¨ckzahlung Ihres Festgeldes 50.000,00
        // @formatter:on
        var depositBlock = new Block("^[\\d]{2}\\.[\\d]{2}\\.[\\d]{4} [\\d]{2}\\.[\\d]{2}\\.[\\d]{4} .* (Zahlungseingang|Ru.ckzahlung Ihres Festgeldes)[\\s]{1,}[\\.,\\d]+$");
        type.addBlock(depositBlock);
        depositBlock.set(new Transaction<AccountTransaction>()

                        .subject(() -> new AccountTransaction(AccountTransaction.Type.DEPOSIT))

                        .section("date", "note", "amount") //
                        .documentContext("currency") //
                        .match("^[\\d]{2}\\.[\\d]{2}\\.[\\d]{4} " //
                                        + "(?<date>[\\d]{2}\\.[\\d]{2}\\.[\\d]{4}) .* " //
                                        + "(?<note>Zahlungseingang" //
                                        + "|Ru.ckzahlung Ihres Festgeldes)[\\s]{1,}" //
                                        + "(?<amount>[\\.,\\d]+)$")
                        .assign((t, v) -> {
                            t.setDateTime(asDate(v.get("date")));
                            t.setAmount(asAmount(v.get("amount")));
                            t.setCurrencyCode(v.get("currency"));

                            // The PDF text contains a broken umlaut, e.g.
                            // "Ru¨ckzahlung" instead of "Rückzahlung"
                            t.setNote(trim(v.get("note")).replace("u¨", "ü"));
                        })

                        .wrap(TransactionItem::new));

        // @formatter:off
        // 16.12.2011 16.12.2011 12030000-001 Zahlungsausgang 2.000,00
        // 11.04.2012 11.04.2012 B2D11BI5S00A Abschluss eines Festgeldes 50.000,0
        // @formatter:on
        var removalBlock = new Block("^[\\d]{2}\\.[\\d]{2}\\.[\\d]{4} [\\d]{2}\\.[\\d]{2}\\.[\\d]{4} .* (Zahlungsausgang|Abschluss eines Festgeldes)[\\s]{1,}[\\.,\\d]+$");
        type.addBlock(removalBlock);
        removalBlock.set(new Transaction<AccountTransaction>()

                        .subject(() -> new AccountTransaction(AccountTransaction.Type.REMOVAL))

                        .section("date", "note", "amount") //
                        .documentContext("currency") //
                        .match("^[\\d]{2}\\.[\\d]{2}\\.[\\d]{4} (?<date>[\\d]{2}\\.[\\d]{2}\\.[\\d]{4}) .* " //
                                        + "(?<note>Zahlungsausgang" //
                                        + "|Abschluss eines Festgeldes)[\\s]{1,}" //
                                        + "(?<amount>[\\.,\\d]+)$")
                        .assign((t, v) -> {
                            t.setDateTime(asDate(v.get("date")));
                            t.setAmount(asAmount(v.get("amount")));
                            t.setCurrencyCode(v.get("currency"));
                            t.setNote(trim(v.get("note")));
                        })

                        .wrap(TransactionItem::new));

        // @formatter:off
        // 28.06.2019 01.07.2019 DE5050324040 Ihre Zinsabrechnung 63,28
        // 30.12.2011 01.01.2012 5000510765 Ihre Tagesgeldzinsen 114,34
        // 11.10.2012 11.10.2012 B2D11BI5S00A Zinszahlung Festgeld 596,33
        //
        // 31.12.2012 01.01.2013 5000510765 Abgeltungssteuer 49,74
        // 31.12.2012 01.01.2013 5000510765 Solidarita¨tszuschlag 2,73
        // 31.12.2012 01.01.2013 5000510765 Ihre Tagesgeldzinsen 198,97
        // @formatter:on

        // The interest is credited gross; taxes are debited in separate lines.
        // Therefore the taxes are deducted from the credited amount.
        var interestBlock = new Block("^[\\d]{2}\\.[\\d]{2}\\.[\\d]{4} [\\d]{2}\\.[\\d]{2}\\.[\\d]{4} .* (Ihre (Zinsabrechnung|Tagesgeldzinsen)|Zinszahlung Festgeld)[\\s]{1,}[\\.,\\d]+$");
        type.addBlock(interestBlock);
        interestBlock.set(new Transaction<AccountTransaction>()

                        .subject(() -> new AccountTransaction(AccountTransaction.Type.INTEREST))

                        .section("date", "note", "amount") //
                        .documentContext("currency") //
                        .match("^[\\d]{2}\\.[\\d]{2}\\.[\\d]{4} (?<date>[\\d]{2}\\.[\\d]{2}\\.[\\d]{4}) .* " //
                                        + "(?<note>Ihre (Zinsabrechnung|Tagesgeldzinsen)" //
                                        + "|Zinszahlung Festgeld)[\\s]{1,}" //
                                        + "(?<amount>[\\.,\\d]+)$")
                        .assign((t, v) -> {
                            t.setDateTime(asDate(v.get("date")));
                            t.setAmount(asAmount(v.get("amount")));
                            t.setCurrencyCode(v.get("currency"));
                            t.setNote(trim(v.get("note")));

                            // A statement can contain several interest dates,
                            // therefore the taxes are stored by date
                            for (var label : List.of("Abgeltungssteuer", "Solidaritätszuschlag", "Kirchensteuer"))
                            {
                                var amount = type.getCurrentContext().get(label + v.get("date"));
                                if (amount == null)
                                    continue;

                                var tax = Money.of(v.get("currency"), asAmount(amount));
                                t.addUnit(new Unit(Unit.Type.TAX, tax));
                                t.setMonetaryAmount(t.getMonetaryAmount().subtract(tax));
                            }
                        })

                        .wrap(TransactionItem::new));
    }
}
