package name.abuchen.portfolio.datatransfer.csv;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;

import java.io.File;

import org.junit.Test;
import org.mockito.Mockito;

import name.abuchen.portfolio.PortfolioLog;
import name.abuchen.portfolio.datatransfer.csv.CSVImporter.Column;
import name.abuchen.portfolio.datatransfer.csv.CSVImporter.EnumMapFormat;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.PortfolioTransaction;

@SuppressWarnings("nls")
public class CSVConfigTest
{
    @Test
    public void testTypeMappingIsKeptWhenSwitchingToPortfolioTransactions()
    {
        var importer = new CSVImporter(new Client(), new File("unused.csv"));
        var type = importer.getExtractor().getFields().stream().filter(f -> FieldCode.TYPE.equals(f.getCode()))
                        .findAny().orElseThrow();
        var column = new Column(0, "Type");
        column.setField(type);
        column.setFormat(type.textToFormat("BUY=Kauf;DEPOSIT=Einzahlung"));
        importer.setColumns(new Column[] { column });

        try (var log = Mockito.mockStatic(PortfolioLog.class))
        {
            // same steps as in the import wizard
            importer.setExtractor(importer.getExtractors().stream()
                            .filter(CSVPortfolioTransactionExtractor.class::isInstance).findAny().orElseThrow());
            var config = new CSVConfig();
            config.readFrom(importer);
            config.writeTo(importer);

            log.verifyNoInteractions();
        }

        var format = (EnumMapFormat<?>) importer.getColumns()[0].getFormat().getFormat();
        assertThat(format.map().get(PortfolioTransaction.Type.BUY), is("Kauf"));
        assertThat(format.map().size(), is(PortfolioTransaction.Type.values().length));
    }
}
