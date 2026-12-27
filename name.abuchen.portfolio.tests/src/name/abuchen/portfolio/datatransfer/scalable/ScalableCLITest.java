package name.abuchen.portfolio.datatransfer.scalable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import org.junit.Test;

import name.abuchen.portfolio.datatransfer.scalable.ScalableCLI.Response;
import name.abuchen.portfolio.datatransfer.scalable.ScalableCLI.UnsafeSessionException;

@SuppressWarnings("nls")
public class ScalableCLITest
{
    private static final LocalDate FROM = LocalDate.of(2024, 7, 1);
    private static final Response MISSING = new Response(20, """
                    {"ok":false,"command":"whoami","error":{"code":"no_session"}}
                    """);
    private static final String LINK = "https://secure.scalable.capital/activate?user_code=TEST-CODE";
    private static final String BUY = """
                    {"id":"EXAMPLE1","type":"SECURITY_TRANSACTION","side":"BUY","currency":"EUR",
                    "last_event_datetime":"2024-06-30T22:30:00Z","status":"SETTLED","is_cancellation":false,
                    "isin":"DE0000000001","quantity":"1.2500","amount":-52.00}
                    """;
    private static final String DIVIDEND = """
                    {"id":"EXAMPLE2","type":"CASH_TRANSACTION","cash_transaction_type":"DISTRIBUTION","currency":"EUR",
                    "last_event_datetime":"2024-07-02T18:00:00Z","status":"SETTLED","is_cancellation":false,
                    "related_isin":"DE0000000001","amount":4.50}
                    """;
    private static final String TRADE = """
                    "id":"EXAMPLE1","currency":"EUR","is_pending":false,"is_cancellation":false,
                    "security":{"isin":"DE0000000001"},"security_trade":{"side":"BUY",
                    "number_of_shares":{"filled":1.25},"trade_transaction_amounts":{"market_valuation":50,
                    "transaction_fee":1.25,"venue_fee":0.75,"crypto_spread_fee":null,"tax_amount":null}}
                    """;
    private static final String CASH = """
                    "id":"EXAMPLE2","currency":"EUR","is_pending":false,"is_cancellation":false,
                    "cash":{"cash_transaction_type":"DISTRIBUTION","amount":"4.50",
                    "tax_details":{"gross_amount":"6.00","tax_amount":"1.50"}}
                    """;

    private static Response success(String command, String data)
    {
        return new Response(0, "{\"ok\":true,\"command\":\"" + command + "\",\"data\":{" + data + "}}");
    }

    private static String page(String items, String cursor)
    {
        return """
                        "count":1,"total":1,"cursor":%s,"items":[%s],"crypto":{"count":0,"cursor":null,"items":[]}
                        """.formatted(cursor == null ? "null" : "\"" + cursor + "\"", items);
    }

    private static final class Fixture implements ScalableCLI.Transport
    {
        private Response whoami = success("whoami", "\"session\":{\"local_read_only\":true}");
        private final List<List<String>> commands = new ArrayList<>();
        private String portfolio = "EXAMPLE";
        private String first = page(BUY, "PAGE2");
        private String second = page(DIVIDEND, null);
        private String trade = TRADE;
        private String cash = CASH;
        private String holdings = """
                        "security_count":1,"items":[{"isin":"DE0000000001","quantity":"1.2500"}],
                        "crypto_count":1,"crypto_items":[{"position":{"filled":0}}]
                        """;
        private final ScalableCLI cli = new ScalableCLI(this, () -> false);

        @Override
        public Response run(List<String> args, Consumer<String> device)
        {
            commands.add(args);
            if (args.equals(List.of("whoami", "--json")))
                return whoami;
            if (args.equals(List.of("login", "--local-read-only")))
            {
                device.accept("https://example.org/activate?user_code=TEST-CODE");
                device.accept(LINK + "&access=invalid");
                device.accept(LINK);
                whoami = success("whoami", "\"session\":{\"local_read_only\":true}");
                return new Response(0, "");
            }
            if (args.equals(List.of("broker", "portfolios", "--json")))
                return success("broker.portfolios", "\"portfolios\":[{\"portfolio_id\":\"EXAMPLE\"},{\"portfolio_id\":\"SECOND\"}]");

            assertEquals("broker", args.getFirst());
            assertEquals(List.of("--portfolio-id", "EXAMPLE", "--json"), args.subList(args.size() - 3, args.size()));
            var result = switch (args.get(1))
            {
                case "cash-breakdown" -> "\"cash_balance\":-22.50";
                case "holdings" -> holdings;
                case "transactions" ->
                {
                    assertEquals(List.of("--from-time", "2024-07-01T00:00:00+02:00", "--page-size", "100"),
                                    args.subList(2, 6));
                    if (!args.contains("--cursor"))
                        yield first;
                    assertEquals("PAGE2", args.get(args.indexOf("--cursor") + 1));
                    yield second;
                }
                case "transaction" ->
                {
                    assertEquals(List.of("details", "--transaction-id"), args.subList(2, 4));
                    yield switch (args.get(4))
                    {
                        case "EXAMPLE1" -> trade;
                        case "EXAMPLE2" -> cash;
                        default -> throw new AssertionError();
                    };
                }
                default -> throw new AssertionError();
            };
            var identity = "\"account_id\":\"OWNER\",\"portfolio_id\":\"" + portfolio + "\",";
            var command = args.contains("details") ? "broker.transaction.details" : "broker." + args.get(1);
            return success(command, identity + "\"result\":{" + identity + result + "}");
        }
    }

    @Test
    public void verifyEnvelopeBeforeDeviceLogin() throws Exception
    {
        var fixture = new Fixture();
        fixture.whoami = MISSING;
        assertFalse(fixture.cli.ready());
        var links = new ArrayList<String>();
        fixture.cli.login(links::add);
        assertEquals(List.of(LINK), links);
        assertTrue(fixture.cli.ready());
        fixture.cli.login(url -> fail());
        assertEquals(1, fixture.commands.stream().filter(a -> a.contains("login")).count());
    }

    @Test
    public void neverReplaceExistingUnrestrictedSession()
    {
        var fixture = new Fixture();
        fixture.whoami = success("whoami", "\"session\":{\"local_read_only\":false}");
        assertThrows(UnsafeSessionException.class, () -> fixture.cli.login(url -> fail()));
        assertThrows(UnsafeSessionException.class, fixture.cli::portfolios);
        assertThrows(UnsafeSessionException.class, () -> fixture.cli.load("EXAMPLE", FROM));
        assertTrue(fixture.commands.stream().allMatch(a -> a.equals(List.of("whoami", "--json"))));
    }

    @Test
    public void onlyExplicitNoSessionPermitsLogin()
    {
        var fixture = new Fixture();
        for (var response : List.of(new Response(20, "no_session"), new Response(0, MISSING.output()),
                        new Response(20, MISSING.output().replace("no_session", "device_locked")),
                        new Response(0, fixture.whoami.output() + " private"), success("whoami", "\"session\":{}")))
        {
            fixture.whoami = response;
            var failure = assertThrows(IOException.class, () -> fixture.cli.login(url -> fail()));
            assertNull(failure.getMessage());
            assertNull(failure.getCause());
        }
        assertTrue(fixture.commands.stream().noneMatch(a -> a.contains("login")));
    }

    @Test
    public void readBothPagesAndOnlySelectedPortfolio() throws Exception
    {
        var fixture = new Fixture();
        assertEquals(List.of("EXAMPLE", "SECOND"), fixture.cli.portfolios());
        var report = fixture.cli.load("EXAMPLE", FROM);
        assertEquals("EXAMPLE", report.portfolioId());
        assertEquals(FROM, report.since());
        assertEquals(new BigDecimal("-22.50"), report.cash());
        assertEquals(new BigDecimal("1.2500"), report.holdings().get("DE0000000001"));
        assertFalse(report.hasCrypto());
        assertEquals(2, report.movements().size());
        var buy = report.movements().getFirst();
        assertEquals(FROM, buy.date());
        assertEquals("BUY", buy.type());
        assertEquals("SETTLED", buy.status());
        assertEquals(new BigDecimal("-52.00"), buy.amount());
        assertEquals(new BigDecimal("1.2500"), buy.quantity());
        assertEquals(new BigDecimal("50"), buy.gross());
        assertEquals(new BigDecimal("2.00"), buy.fees());
        assertNull(buy.taxes());
        var cash = report.movements().getLast();
        assertEquals("DISTRIBUTION", cash.type());
        assertEquals(new BigDecimal("6.00"), cash.gross());
        assertEquals(new BigDecimal("1.50"), cash.taxes());
        assertNull(cash.fees());
        assertEquals("SETTLED", cash.status());
        assertFalse(cash.cancellation());
    }

    @Test
    public void cancelledAndPendingSummaryDoNotTriggerDetails() throws Exception
    {
        var fixture = new Fixture();
        fixture.first = fixture.first.replace("SETTLED", "PENDING");
        fixture.second = fixture.second.replace("false", "true");
        var result = fixture.cli.load("EXAMPLE", FROM);
        assertEquals("PENDING", result.movements().getFirst().status());
        assertTrue(result.movements().getLast().cancellation());
        assertTrue(fixture.commands.stream().noneMatch(c -> c.contains("details")));
    }

    @Test
    public void inconsistentTradeAndRefundRequireReview() throws Exception
    {
        var fixture = new Fixture();
        fixture.trade = TRADE.replace("1.25", "2");
        fixture.cash = CASH.replace("1.50", "-1.50");
        var report = fixture.cli.load("EXAMPLE", FROM);
        assertTrue(report.movements().stream().allMatch(m -> m.status().equals("REVIEW")));
    }

    @Test
    public void cryptoIsFlaggedAndNotIncludedInTransactions() throws Exception
    {
        var fixture = new Fixture();
        fixture.holdings = fixture.holdings.replace("\"filled\":0", "\"filled\":0.01");
        assertTrue(fixture.cli.load("EXAMPLE", FROM).hasCrypto());
        fixture = new Fixture();
        fixture.second = fixture.second.replace("\"count\":0,\"cursor\":null,\"items\":[]",
                        "\"count\":1,\"cursor\":\"NEXT\",\"items\":[{}]");
        var result = fixture.cli.load("EXAMPLE", FROM);
        assertTrue(result.hasCrypto());
        assertEquals(2, result.movements().size());
    }

    @Test
    public void rejectPartialAndMixedData()
    {
        var fixture = new Fixture();
        assertThrows(IOException.class, () -> fixture.cli.load("UNAVAILABLE", FROM));
        assertThrows(IOException.class, () -> fixture.cli.load("--other", FROM));
        fixture.portfolio = "WRONG";
        assertThrows(IOException.class, () -> fixture.cli.load("EXAMPLE", FROM));
        fixture.portfolio = "EXAMPLE";
        fixture.trade = TRADE.replace("EXAMPLE1", "EXAMPLE2");
        assertThrows(IOException.class, () -> fixture.cli.load("EXAMPLE", FROM));
        fixture.trade = TRADE;
        fixture.second = page(DIVIDEND, "PAGE2");
        assertThrows(IOException.class, () -> fixture.cli.load("EXAMPLE", FROM));
        fixture.second = page(BUY, null);
        assertThrows(IOException.class, () -> fixture.cli.load("EXAMPLE", FROM));
        fixture.second = page(DIVIDEND, null).replace("\"count\":1", "\"count\":2");
        assertThrows(IOException.class, () -> fixture.cli.load("EXAMPLE", FROM));
    }

    @Test
    public void stopOnCancellationAndHideProcessErrors()
    {
        var cancelled = new AtomicBoolean();
        var cli = new ScalableCLI((args, device) -> {
            cancelled.set(true);
            return MISSING;
        }, cancelled::get);
        assertThrows(InterruptedException.class, cli::ready);
        var broken = new ScalableCLI((args, device) -> {
            throw new IOException("private");
        }, () -> false);
        var error = assertThrows(IOException.class, broken::ready);
        assertNull(error.getMessage());
        assertNull(error.getCause());
    }

    @Test
    public void rejectWrongCommandResponse()
    {
        var fixture = new Fixture();
        fixture.whoami = success("broker.portfolios", "\"session\":{\"local_read_only\":true}");
        assertThrows(IOException.class, fixture.cli::ready);
    }
}
