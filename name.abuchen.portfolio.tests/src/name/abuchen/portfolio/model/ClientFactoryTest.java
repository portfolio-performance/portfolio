package name.abuchen.portfolio.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.stream.Stream;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import name.abuchen.portfolio.Messages;
import name.abuchen.portfolio.junit.AccountBuilder;
import name.abuchen.portfolio.model.AccountTransaction.Type;
import name.abuchen.portfolio.model.Transaction.Unit;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.money.Values;

@SuppressWarnings("nls")
public class ClientFactoryTest
{
    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void testGetFlagsForZipFile() throws IOException
    {
        var zipFile = tempFolder.newFile("test.zip");
        var flags = ClientFactory.getFlags(zipFile);

        assertEquals(EnumSet.of(SaveFlag.XML, SaveFlag.COMPRESSED), flags);
    }

    @Test
    public void testGetFlagsForZipFileCaseInsensitive() throws IOException
    {
        var zipFile = tempFolder.newFile("test.ZIP");
        var flags = ClientFactory.getFlags(zipFile);

        assertEquals(EnumSet.of(SaveFlag.XML, SaveFlag.COMPRESSED), flags);
    }

    @Test
    public void testGetFlagsForEncryptedPortfolio() throws IOException
    {
        var encryptedFile = tempFolder.newFile("test.portfolio");

        // Write encrypted signature (PORTFOLIO in bytes)
        try (var out = new FileOutputStream(encryptedFile))
        {
            out.write(new byte[] { 80, 79, 82, 84, 70, 79, 76, 73, 79 });
        }

        var flags = ClientFactory.getFlags(encryptedFile);
        assertEquals(EnumSet.of(SaveFlag.ENCRYPTED), flags);
    }

    @Test
    public void testGetFlagsForCompressedPortfolio() throws IOException
    {
        var compressedFile = tempFolder.newFile("test.portfolio");

        // Write ZIP signature (PK\x03\x04)
        try (var out = new FileOutputStream(compressedFile))
        {
            out.write(new byte[] { 80, 75, 3, 4 });
        }

        var flags = ClientFactory.getFlags(compressedFile);
        assertEquals(EnumSet.of(SaveFlag.COMPRESSED), flags);
    }

    @Test
    public void testGetFlagsForAribitraryPortfolio() throws IOException
    {
        var compressedFile = tempFolder.newFile("arbitrary.portfolio");

        // Write ZIP signature (PK\x03\x04)
        try (var out = new FileOutputStream(compressedFile))
        {
            out.write(new byte[] { 44, 45, 43, 46 });
        }

        var flags = ClientFactory.getFlags(compressedFile);
        assertEquals(EnumSet.of(SaveFlag.XML), flags);
    }

    @Test
    public void testGetFlagsForXmlFileWithoutIdReferences() throws IOException
    {
        var xmlFile = tempFolder.newFile("test.xml");

        try (var out = new FileOutputStream(xmlFile))
        {
            out.write("<client><version>123</version>".getBytes(StandardCharsets.UTF_8));
        }

        var flags = ClientFactory.getFlags(xmlFile);
        assertEquals(EnumSet.of(SaveFlag.XML), flags);
    }

    @Test
    public void testGetFlagsForXmlFileWithIdReferences() throws IOException
    {
        var xmlFile = tempFolder.newFile("test.xml");

        try (var out = new FileOutputStream(xmlFile))
        {
            out.write("<client id=\"123\">".getBytes(StandardCharsets.UTF_8));
        }

        var flags = ClientFactory.getFlags(xmlFile);
        assertTrue(flags.contains(SaveFlag.XML));
        assertTrue(flags.contains(SaveFlag.ID_REFERENCES));
    }

    @Test
    public void testGetFlagsForEmptyFile() throws IOException
    {
        var emptyFile = tempFolder.newFile("empty.dat");

        var flags = ClientFactory.getFlags(emptyFile);
        assertEquals(EnumSet.of(SaveFlag.XML), flags);
    }

    @Test
    public void testGetFlagsForFileWithoutExtension() throws IOException
    {
        var file = tempFolder.newFile("noextension");

        try (var out = new FileOutputStream(file))
        {
            out.write("<client><version>123</version>".getBytes(StandardCharsets.UTF_8));
        }

        var flags = ClientFactory.getFlags(file);
        assertEquals(EnumSet.of(SaveFlag.XML), flags);
    }

    @Test
    public void testGetFlagsForEncryptedFileWithoutExtension() throws IOException
    {
        var file = tempFolder.newFile("encrypted");

        // Write encrypted signature
        try (var out = new FileOutputStream(file))
        {
            out.write(new byte[] { 80, 79, 82, 84, 70, 79, 76, 73, 79 });
        }

        var flags = ClientFactory.getFlags(file);
        assertEquals(EnumSet.of(SaveFlag.ENCRYPTED), flags);
    }

    @Test
    public void testGetFlagsForCompressedFileWithoutExtension() throws IOException
    {
        var file = tempFolder.newFile("compressed");

        // Write ZIP signature
        try (var out = new FileOutputStream(file))
        {
            out.write(new byte[] { 80, 75, 3, 4 });
        }

        var flags = ClientFactory.getFlags(file);
        assertEquals(EnumSet.of(SaveFlag.COMPRESSED), flags);
    }

    @Test
    public void testGetFlagsForUnknownFileContent() throws IOException
    {
        var file = tempFolder.newFile("unknown.dat");

        // Write some random content that doesn't match any signature
        try (var out = new FileOutputStream(file))
        {
            out.write(new byte[] { 1, 2, 3, 4, 5 });
        }

        var flags = ClientFactory.getFlags(file);
        assertEquals(EnumSet.of(SaveFlag.XML), flags);
    }

    @Test
    public void testGetFlagsForUnknownShortFileContent() throws IOException
    {
        var file = tempFolder.newFile("unknown.dat");

        // Write some random content that doesn't match any signature
        try (var out = new FileOutputStream(file))
        {
            out.write(new byte[] { 1 });
        }

        var flags = ClientFactory.getFlags(file);
        assertEquals(EnumSet.of(SaveFlag.XML), flags);
    }

    @Test
    public void testGetFlagsForXmlFileWithIdReferencesInFallback() throws IOException
    {
        var file = tempFolder.newFile("unknown.dat");

        try (var out = new FileOutputStream(file))
        {
            out.write("<client id=\"1\"><version>123</version>".getBytes(StandardCharsets.UTF_8));
        }

        var flags = ClientFactory.getFlags(file);
        assertTrue(flags.contains(SaveFlag.XML));
        assertTrue(flags.contains(SaveFlag.ID_REFERENCES));
    }

    @Test
    public void testSaveBinaryWithoutUpdatedAt() throws IOException
    {
        var client = new Client();
        var security = new Security();
        security.setName("Security");
        security.setUpdatedAt(null);
        client.addSecurity(security);

        var file = new File(tempFolder.getRoot(), "client.portfolio");
        ClientFactory.saveAs(client, file, null, EnumSet.of(SaveFlag.BINARY, SaveFlag.COMPRESSED));

        var reloaded = ClientFactory.load(file, null, new NullProgressMonitor());
        assertNull(reloaded.getSecurities().get(0).getUpdatedAt());
    }

    @Test
    public void testNewObjectsKeepUpdatedAtThroughXmlAndBinary() throws IOException
    {
        var client = new Client();
        client.addSecurity(new Security("Security", "EUR"));
        client.addAccount(new Account("Account"));
        client.addPortfolio(new Portfolio("Portfolio"));
        var expected = updatedAt(client);
        assertFalse(expected.contains(null));

        var xml = new File(tempFolder.getRoot(), "client.xml");
        ClientFactory.saveAs(client, xml, null, EnumSet.of(SaveFlag.XML));
        var fromXml = ClientFactory.load(xml, null, new NullProgressMonitor());
        assertEquals(expected, updatedAt(fromXml));

        var binary = new File(tempFolder.getRoot(), "client.portfolio");
        ClientFactory.saveAs(fromXml, binary, null, EnumSet.of(SaveFlag.BINARY, SaveFlag.COMPRESSED));
        assertEquals(expected, updatedAt(ClientFactory.load(binary, null, new NullProgressMonitor())));
    }

    @Test
    public void testOptionPremiumFileVersionAndRoundTrip() throws IOException
    {
        var client = new Client();
        var account = new AccountBuilder().interest("2023-02-01", 123).interest_charge("2023-02-02", 45).addTo(client);
        var date = LocalDate.of(2023, 2, 3).atTime(13, 30);
        var received = new AccountTransaction(date, "EUR", 7500, null, Type.OPTION_PREMIUM);
        received.setNote("Premium");
        received.addUnit(new Unit(Unit.Type.TAX, Money.of("EUR", 2500)));
        var paid = new AccountTransaction(date.plusDays(2), "EUR", 3500, null, Type.OPTION_PREMIUM_CHARGE);

        for (var flags : List.of(EnumSet.of(SaveFlag.XML), EnumSet.of(SaveFlag.XML, SaveFlag.ID_REFERENCES),
                        EnumSet.of(SaveFlag.XML, SaveFlag.COMPRESSED), EnumSet.of(SaveFlag.BINARY, SaveFlag.COMPRESSED),
                        EnumSet.of(SaveFlag.BINARY, SaveFlag.ENCRYPTED)))
        {
            var file = tempFolder.newFile();
            var password = flags.contains(SaveFlag.ENCRYPTED) ? "synthetic".toCharArray() : null;
            ClientFactory.saveAs(client, file, password, flags);
            var original = ClientFactory.load(file, password, new NullProgressMonitor());
            assertEquals(70, original.getFileVersionAfterRead());
            var originalAccount = original.getAccounts().getFirst();
            originalAccount.addTransaction(received);
            originalAccount.addTransaction(paid);

            ClientFactory.save(original, file);
            var restored = ClientFactory.load(file, password, new NullProgressMonitor());
            assertEquals(71, restored.getFileVersionAfterRead());
            var transactions = restored.getAccounts().getFirst().getTransactions();
            assertEquals(List.of(Type.INTEREST, Type.INTEREST_CHARGE, Type.OPTION_PREMIUM, Type.OPTION_PREMIUM_CHARGE),
                            transactions.stream().map(AccountTransaction::getType).toList());
            assertEquals(received.getUUID(), transactions.get(2).getUUID());
            assertEquals(received.getDateTime(), transactions.get(2).getDateTime());
            assertEquals(received.getNote(), transactions.get(2).getNote());
            assertEquals(7500, transactions.get(2).getAmount());
            assertEquals(10000, transactions.get(2).getGrossValueAmount());
            assertEquals(paid.getUUID(), transactions.get(3).getUUID());
            assertEquals(3500, transactions.get(3).getAmount());
            assertEquals(2, account.getTransactions().size());
        }
    }

    @Test
    public void testRejectFileFromNewerVersion() throws IOException
    {
        var newerVersion = Client.CURRENT_VERSION + 1;
        var expected = MessageFormat.format(Messages.MsgUnsupportedVersionClientFiled, newerVersion);
        var password = "secret".toCharArray();

        var flagsList = List.of(EnumSet.of(SaveFlag.XML), //
                        EnumSet.of(SaveFlag.XML, SaveFlag.COMPRESSED), //
                        EnumSet.of(SaveFlag.BINARY, SaveFlag.COMPRESSED), //
                        EnumSet.of(SaveFlag.BINARY, SaveFlag.ENCRYPTED));

        for (var flags : flagsList)
        {
            var client = new Client();
            client.setVersion(newerVersion);

            var encrypted = flags.contains(SaveFlag.ENCRYPTED);
            var file = new File(tempFolder.getRoot(), "client-" + flags.hashCode() + ".portfolio");
            ClientFactory.saveAs(client, file, encrypted ? password : null, flags);

            var exception = assertThrows(flags.toString(), IOException.class,
                            () -> ClientFactory.load(file, encrypted ? password : null, new NullProgressMonitor()));
            assertEquals(flags.toString(), expected, exception.getMessage());
        }
    }

    @Test
    public void testFailedSaveAsKeepsThePreviousPassword() throws IOException
    {
        var isDiskFull = new boolean[1];
        var client = new Client()
        {
            @Override
            int getVersion()
            {
                // called while the file is written
                if (isDiskFull[0])
                    throw new UncheckedIOException(new IOException("disk full"));
                return super.getVersion();
            }
        };
        var flags = EnumSet.of(SaveFlag.BINARY, SaveFlag.ENCRYPTED, SaveFlag.AES256);
        var file = tempFolder.newFile("test.portfolio");
        var other = tempFolder.newFile("other.portfolio");
        ClientFactory.saveAs(client, file, "old".toCharArray(), flags);

        isDiskFull[0] = true;
        assertThrows(UncheckedIOException.class,
                        () -> ClientFactory.saveAs(client, other, "new".toCharArray(), flags));

        isDiskFull[0] = false;
        ClientFactory.save(client, file);
        ClientFactory.load(file, "old".toCharArray(), new NullProgressMonitor());

        // the next save uses the new password only if the file has been written
        ClientFactory.saveAs(client, other, "new".toCharArray(), flags);
        ClientFactory.save(client, other);
        ClientFactory.load(other, "new".toCharArray(), new NullProgressMonitor());
    }

    @Test
    public void testSaveOverlappingSaveAsKeepsTheNewPassword() throws IOException
    {
        var client = new InterruptibleClient();
        var flags = EnumSet.of(SaveFlag.BINARY, SaveFlag.ENCRYPTED, SaveFlag.AES256);
        var file = tempFolder.newFile("test.portfolio");
        var autosave = tempFolder.newFile("test.autosave.portfolio");
        var other = tempFolder.newFile("other.portfolio");
        ClientFactory.saveAs(client, file, "old".toCharArray(), flags);

        client.whileWriting = () -> ClientFactory.saveAs(client, other, "new".toCharArray(), flags);
        ClientFactory.save(client, autosave);

        ClientFactory.save(client, other);
        ClientFactory.load(other, "new".toCharArray(), new NullProgressMonitor());
    }

    @Test
    public void testSaveOverlappingSaveAsKeepsTheNewFormat() throws IOException
    {
        var client = new InterruptibleClient();
        var encrypted = EnumSet.of(SaveFlag.BINARY, SaveFlag.ENCRYPTED, SaveFlag.AES256);
        var file = tempFolder.newFile("test.portfolio");
        var autosave = tempFolder.newFile("test.autosave.portfolio");
        var other = tempFolder.newFile("other.portfolio");
        ClientFactory.saveAs(client, file, null, EnumSet.of(SaveFlag.BINARY, SaveFlag.COMPRESSED));

        client.whileWriting = () -> ClientFactory.saveAs(client, other, "new".toCharArray(), encrypted);
        ClientFactory.save(client, autosave);

        ClientFactory.save(client, other);
        assertTrue(ClientFactory.isEncrypted(other));
        ClientFactory.load(other, "new".toCharArray(), new NullProgressMonitor());
    }

    @Test
    public void testCompressedAndEncryptedFilesRoundTrip() throws IOException
    {
        var password = "secret".toCharArray();

        var flagsList = List.of(EnumSet.of(SaveFlag.XML, SaveFlag.COMPRESSED), //
                        EnumSet.of(SaveFlag.BINARY, SaveFlag.COMPRESSED), //
                        EnumSet.of(SaveFlag.XML, SaveFlag.ENCRYPTED), //
                        EnumSet.of(SaveFlag.BINARY, SaveFlag.ENCRYPTED));

        var client = new Client();
        var security = new Security("Test", CurrencyUnit.EUR);
        var date = LocalDate.of(2020, 1, 1);
        for (int ii = 0; ii < 1000; ii++)
            security.addPrice(new SecurityPrice(date.plusDays(ii), Values.Quote.factorize(100 + ii * 0.01)));
        client.addSecurity(security);

        for (var flags : flagsList)
        {
            var encrypted = flags.contains(SaveFlag.ENCRYPTED);
            var file = new File(tempFolder.getRoot(), "client-" + flags.hashCode() + ".portfolio");
            ClientFactory.saveAs(client, file, encrypted ? password : null, EnumSet.copyOf(flags));

            var loaded = ClientFactory.load(file, encrypted ? password : null, new NullProgressMonitor());
            assertEquals(flags.toString(), security.getPrices(), loaded.getSecurities().get(0).getPrices());
        }
    }

    /**
     * Runs an action once in the middle of the next save, like a save on
     * another thread.
     */
    private static class InterruptibleClient extends Client
    {
        private interface Action
        {
            void run() throws IOException;
        }

        private transient Action whileWriting;

        @Override
        int getVersion()
        {
            // called while the file is written
            var action = whileWriting;
            whileWriting = null;
            if (action != null)
            {
                try
                {
                    action.run();
                }
                catch (IOException e)
                {
                    throw new UncheckedIOException(e);
                }
            }
            return super.getVersion();
        }
    }

    private static List<Instant> updatedAt(Client client)
    {
        return Stream.of(client.getSecurities().get(0).getUpdatedAt(), client.getAccounts().get(0).getUpdatedAt(),
                        client.getPortfolios().get(0).getUpdatedAt()).toList();
    }
}
