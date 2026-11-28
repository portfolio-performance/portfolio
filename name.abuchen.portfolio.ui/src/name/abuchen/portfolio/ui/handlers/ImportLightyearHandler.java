package name.abuchen.portfolio.ui.handlers;

import name.abuchen.portfolio.datatransfer.Extractor;
import name.abuchen.portfolio.datatransfer.lightyear.LightyearCSVExtractor;
import name.abuchen.portfolio.model.Client;

public class ImportLightyearHandler extends AbstractBrokerCSVImportHandler
{
    @Override
    protected Extractor createExtractor(Client client)
    {
        return new LightyearCSVExtractor(client);
    }
}
