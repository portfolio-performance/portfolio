package name.abuchen.portfolio.datatransfer.scalable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import name.abuchen.portfolio.datatransfer.scalable.ScalableData.Movement;
import name.abuchen.portfolio.datatransfer.scalable.ScalableData.Report;

/** Blocking read access through the official CLI. Run outside the display thread. */
@SuppressWarnings("nls")
public final class ScalableCLI
{
    public static final class UnsafeSessionException extends IOException
    {
        private static final long serialVersionUID = 1L;
    }

    private static final Pattern DEVICE = Pattern
                    .compile("https://secure[.]scalable[.]capital/activate[?]user_code=[A-Z0-9]{4}-[A-Z0-9]{4}");
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    /* package */ record Response(int exit, String output)
    {
        @Override
        public String toString()
        {
            return Integer.toString(exit);
        }
    }

    @FunctionalInterface
    /* package */ interface Transport
    {
        Response run(List<String> arguments, Consumer<String> device) throws IOException, InterruptedException;
    }

    private final Transport transport;
    private final BooleanSupplier cancelled;

    public ScalableCLI(Path executable, BooleanSupplier cancelled)
    {
        this((arguments, device) -> run(executable, arguments, device, cancelled), cancelled);
    }

    /* package */ ScalableCLI(Transport transport, BooleanSupplier cancelled)
    {
        this.transport = Objects.requireNonNull(transport);
        this.cancelled = Objects.requireNonNull(cancelled);
    }

    /** Only an explicit no-session response permits starting a new device login. */
    public boolean ready() throws IOException, InterruptedException
    {
        var who = query("whoami", List.of("whoami", "--json"));
        if (who == null)
            return false;
        if (!Boolean.TRUE.equals(flag(object(who, "session"), "local_read_only")))
            throw new UnsafeSessionException();
        return true;
    }

    /** The callback receives only the official activation link. The user must confirm in their browser. */
    public void login(Consumer<String> deviceUrl) throws IOException, InterruptedException
    {
        if (ready())
            return;

        var response = execute(List.of("login", "--local-read-only"), line -> {
            if (DEVICE.matcher(line).matches())
                deviceUrl.accept(line);
        });
        require(response.exit() == 0 && ready());
    }

    public List<String> portfolios() throws IOException, InterruptedException
    {
        require(ready());
        var data = query("broker.portfolios", List.of("broker", "portfolios", "--json"));
        var result = new ArrayList<String>();
        for (var item : array(data, "portfolios"))
        {
            var id = argument(field(asObject(item), "portfolio_id"));
            require(!result.contains(id));
            result.add(id);
        }
        return List.copyOf(result);
    }

    public Report load(String portfolioId, LocalDate since) throws IOException, InterruptedException
    {
        require(since != null && !since.isAfter(LocalDate.now(BERLIN)) && portfolios().contains(portfolioId));
        var cash = broker(portfolioId, null, "cash-breakdown");
        var account = field(cash, "account_id");
        var balance = number(cash, "cash_balance");
        require(balance != null);
        var inventory = broker(portfolioId, account, "holdings");
        var holdings = new HashMap<String, BigDecimal>();
        for (var item : counted(inventory, "items", "security_count"))
        {
            var row = asObject(item);
            var quantity = number(row, "quantity");
            require(quantity != null);
            if (quantity.signum() != 0)
                require(holdings.put(field(row, "isin"), quantity) == null);
        }
        boolean crypto = false;
        for (var coin : counted(inventory, "crypto_items", "crypto_count"))
        {
            var quantity = number(object(asObject(coin), "position"), "filled");
            crypto |= quantity == null || quantity.signum() != 0;
        }

        var movements = new ArrayList<Movement>();
        var ids = new HashSet<String>();
        var cursors = new HashSet<String>();
        var start = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(since.atStartOfDay(BERLIN));
        String cursor = null;
        do
        {
            var args = new ArrayList<>(List.of("transactions", "--from-time", start, "--page-size", "100"));
            if (cursor != null)
                args.addAll(List.of("--cursor", argument(cursor)));
            var page = broker(portfolioId, account, args.toArray(String[]::new));
            // Crypto has an independent cursor. Its presence is sufficient for a warning, never for a booking.
            var coins = object(page, "crypto");
            crypto |= !counted(coins, "items", "count").isEmpty() || optional(coins, "cursor") != null;
            for (var item : counted(page, "items", "count"))
            {
                var row = asObject(item);
                var id = argument(field(row, "id"));
                require(ids.size() < 2000 && ids.add(id));
                var entry = movement(row, id, portfolioId, account);
                require(!entry.date().isBefore(since));
                movements.add(entry);
            }
            require(page.has("cursor"));
            cursor = optional(page, "cursor");
            require(cursor == null || (cursors.size() < 100 && cursors.add(cursor)));
        }
        while (cursor != null);
        require(ready());
        return new Report(portfolioId, since, balance, holdings, movements, crypto);
    }

    private Movement movement(JsonObject row, String id, String portfolio, String account)
                    throws IOException, InterruptedException
    {
        LocalDate day;
        try
        {
            day = OffsetDateTime.parse(field(row, "last_event_datetime")).atZoneSameInstant(BERLIN).toLocalDate();
        }
        catch (RuntimeException e)
        {
            throw new IOException();
        }

        var family = field(row, "type");
        String type = switch (family)
        {
            case "SECURITY_TRANSACTION" -> optional(row, "side");
            case "CASH_TRANSACTION" -> optional(row, "cash_transaction_type");
            case "NON_TRADE_SECURITY_TRANSACTION" -> optional(row, "non_trade_security_transaction_type");
            default -> null;
        };
        var amount = number(row, "amount");
        var currency = optional(row, "currency");
        var quantity = number(row, "quantity");
        var status = field(row, "status");
        var cancellation = flag(row, "is_cancellation");
        var isin = optional(row, "isin");
        if (isin == null)
            isin = optional(row, "related_isin");
        if (type == null || cancellation == null || Boolean.TRUE.equals(flag(row, "unknown_summary_type")))
            status = "REVIEW";

        BigDecimal gross = null;
        BigDecimal fees = null;
        BigDecimal taxes = null;
        if ("SETTLED".equals(status) && Boolean.FALSE.equals(cancellation)
                        && ("SECURITY_TRANSACTION".equals(family) || "CASH_TRANSACTION".equals(family)))
        {
            var details = broker(portfolio, account, "transaction", "details", "--transaction-id", id);
            require(id.equals(field(details, "id")) && Objects.equals(currency, optional(details, "currency")));
            if (!Boolean.FALSE.equals(flag(details, "is_pending"))
                            || !Boolean.FALSE.equals(flag(details, "is_cancellation")))
                status = "REVIEW";
            var security = object(details, "security");
            var related = optional(security, "isin");
            if (isin != null && related != null)
                require(isin.equals(related));
            if (isin == null)
                isin = related;
            if ("SECURITY_TRANSACTION".equals(family))
            {
                if (!"BUY".equals(type) && !"SELL".equals(type))
                    status = "REVIEW";
                var trade = object(details, "security_trade");
                var filled = number(object(trade, "number_of_shares"), "filled");
                if (!Objects.equals(type, optional(trade, "side")) || quantity == null || filled == null
                                || quantity.compareTo(filled) != 0)
                    status = "REVIEW";
                var values = object(trade, "trade_transaction_amounts");
                var market = number(values, "market_valuation");
                gross = market == null ? null : market.abs();
                taxes = number(values, "tax_amount");
                fees = number(values, "transaction_fee");
                var venue = number(values, "venue_fee");
                var spread = number(values, "crypto_spread_fee");
                if (negative(venue) || negative(spread) || negative(fees))
                    status = "REVIEW";
                fees = sum(sum(fees, venue), spread);
            }
            else
            {
                if ("BUY".equals(type) || "SELL".equals(type))
                    status = "REVIEW";
                var cash = object(details, "cash");
                var net = number(cash, "amount");
                if (!Objects.equals(type, optional(cash, "cash_transaction_type")) || net == null || amount == null
                                || net.compareTo(amount) != 0)
                    status = "REVIEW";
                var values = object(cash, "tax_details");
                gross = number(values, "gross_amount");
                taxes = number(values, "tax_amount");
                fees = number(object(cash, "sddi_details"), "fee");
            }
        }
        if ("NON_TRADE_SECURITY_TRANSACTION".equals(family)
                        && ("BUY".equals(type) || "SELL".equals(type) || "FEE".equals(type)
                                        || "DISTRIBUTION".equals(type) || "INTEREST".equals(type)))
            status = "REVIEW";
        if (negative(taxes) || negative(fees) || negative(quantity) || negative(gross))
            status = "REVIEW";
        return new Movement(id, day, type == null ? family : type, currency, amount, isin, quantity, gross, fees, taxes,
                        status, Boolean.TRUE.equals(cancellation));
    }

    private static boolean negative(BigDecimal value)
    {
        return value != null && value.signum() < 0;
    }

    private static BigDecimal sum(BigDecimal a, BigDecimal b)
    {
        if (a == null)
            return b;
        return b == null ? a : a.add(b);
    }

    private JsonObject broker(String portfolio, String account, String... command) throws IOException, InterruptedException
    {
        var args = new ArrayList<String>();
        args.add("broker");
        args.addAll(List.of(command));
        args.addAll(List.of("--portfolio-id", portfolio, "--json"));
        var data = query("transaction".equals(command[0]) ? "broker.transaction.details" : "broker." + command[0], args);
        var result = object(data, "result");
        require(portfolio.equals(field(data, "portfolio_id")) && portfolio.equals(field(result, "portfolio_id")));
        require(field(data, "account_id").equals(field(result, "account_id")));
        require(account == null || account.equals(field(result, "account_id")));
        return result;
    }

    private JsonObject query(String command, List<String> args) throws IOException, InterruptedException
    {
        var response = execute(args, null);
        try (var reader = new JsonReader(new StringReader(response.output())))
        {
            reader.setStrictness(Strictness.STRICT);
            var json = asObject(JsonParser.parseReader(reader));
            require(reader.peek() == JsonToken.END_DOCUMENT && command.equals(field(json, "command")));
            var success = flag(json, "ok");
            if (response.exit() == 20 && Boolean.FALSE.equals(success) && args.getFirst().equals("whoami")
                            && "no_session".equals(optional(object(json, "error"), "code")))
                return null;
            require(response.exit() == 0 && Boolean.TRUE.equals(success));
            return asObject(json.get("data"));
        }
        catch (IOException | RuntimeException e)
        {
            throw new IOException();
        }
    }

    private Response execute(List<String> args, Consumer<String> device) throws IOException, InterruptedException
    {
        check(cancelled);
        try
        {
            var result = transport.run(List.copyOf(args), device);
            check(cancelled);
            return result;
        }
        catch (IOException | RuntimeException ex)
        {
            // Neither process errors nor raw JSON may end up in the application log.
            throw new IOException();
        }
    }

    private static String argument(String value) throws IOException
    {
        require(!value.startsWith("-") && value.length() <= 8192 && value.chars().noneMatch(Character::isISOControl));
        return value;
    }

    private static JsonObject asObject(JsonElement value) throws IOException
    {
        require(value != null && value.isJsonObject());
        return value.getAsJsonObject();
    }

    private static JsonObject object(JsonObject node, String key) throws IOException
    {
        var value = node.get(key);
        return value == null || value.isJsonNull() ? new JsonObject() : asObject(value);
    }

    private static JsonArray array(JsonObject node, String key) throws IOException
    {
        require(node.has(key) && node.get(key).isJsonArray());
        return node.getAsJsonArray(key);
    }

    private static JsonArray counted(JsonObject node, String key, String count) throws IOException
    {
        var values = array(node, key);
        var size = number(node, count);
        require(size != null && size.compareTo(BigDecimal.valueOf(values.size())) == 0);
        return values;
    }

    private static String field(JsonObject node, String key) throws IOException
    {
        var value = optional(node, key);
        require(value != null && !value.isBlank());
        return value;
    }

    private static String optional(JsonObject node, String key) throws IOException
    {
        var value = node.get(key);
        if (value == null || value.isJsonNull())
            return null;
        require(value.isJsonPrimitive() && value.getAsJsonPrimitive().isString());
        var text = value.getAsString();
        return text.isBlank() ? null : text;
    }

    private static Boolean flag(JsonObject node, String key) throws IOException
    {
        var value = node.get(key);
        if (value == null || value.isJsonNull())
            return null;
        require(value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean());
        return value.getAsBoolean();
    }

    private static BigDecimal number(JsonObject node, String key) throws IOException
    {
        var value = node.get(key);
        if (value == null || value.isJsonNull())
            return null;
        require(value.isJsonPrimitive() && !value.getAsJsonPrimitive().isBoolean());
        try
        {
            var decimal = value.getAsBigDecimal();
            require(decimal.precision() <= 36 && decimal.scale() >= -12 && decimal.scale() <= 18);
            return decimal;
        }
        catch (RuntimeException ex)
        {
            throw new IOException();
        }
    }

    private static void check(BooleanSupplier cancelled) throws InterruptedException
    {
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted())
            throw new InterruptedException();
    }

    private static void require(boolean valid) throws IOException
    {
        if (!valid)
            throw new IOException();
    }

    private static Response run(Path executable, List<String> args, Consumer<String> device, BooleanSupplier cancelled)
                    throws IOException, InterruptedException
    {
        require(executable.isAbsolute() && Files.isRegularFile(executable) && Files.isExecutable(executable));
        var command = new ArrayList<String>();
        command.add(executable.toString());
        command.addAll(args);
        var process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try
        {
            process.getOutputStream().close();
            var reader = new FutureTask<>(() -> read(process.getInputStream(), device));
            Thread.startVirtualThread(reader);
            var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(device == null ? 40 : 300);
            while (!process.waitFor(100, TimeUnit.MILLISECONDS))
            {
                check(cancelled);
                require(System.nanoTime() - deadline < 0);
                if (reader.isDone())
                    reader.get();
            }
            return new Response(process.exitValue(), reader.get(5, TimeUnit.SECONDS));
        }
        catch (ExecutionException | TimeoutException e)
        {
            throw new IOException();
        }
        finally
        {
            if (process.isAlive())
                process.destroyForcibly();
        }
    }

    private static String read(InputStream input, Consumer<String> device) throws IOException
    {
        try (input; var bytes = new ByteArrayOutputStream())
        {
            var buffer = new byte[8192];
            boolean sent = false;
            int count;
            while ((count = input.read(buffer)) != -1)
            {
                bytes.write(buffer, 0, count);
                require(bytes.size() <= (device == null ? 4 * 1024 * 1024 : 64 * 1024));
                if (device != null && !sent)
                {
                    var text = bytes.toString(StandardCharsets.UTF_8);
                    for (var line : text.substring(0, text.lastIndexOf('\n') + 1).lines().toList())
                    {
                        if (DEVICE.matcher(line).matches())
                        {
                            device.accept(line);
                            sent = true;
                            break;
                        }
                    }
                }
            }
            return device == null ? bytes.toString(StandardCharsets.UTF_8) : "";
        }
    }
}
