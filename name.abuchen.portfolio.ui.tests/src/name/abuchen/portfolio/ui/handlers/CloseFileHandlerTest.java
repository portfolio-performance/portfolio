package name.abuchen.portfolio.ui.handlers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.eclipse.e4.ui.model.application.ui.basic.MPart;
import org.eclipse.e4.ui.workbench.modeling.EPartService;
import org.junit.Test;

public class CloseFileHandlerTest
{
    private final MPart part = mock(MPart.class);
    private final EPartService partService = mock(EPartService.class);

    @Test
    public void closesPartThatIsNotAPortfolioFile()
    {
        when(part.isCloseable()).thenReturn(true);
        when(partService.savePart(part, true)).thenReturn(true);

        new CloseFileHandler().execute(part, partService);

        verify(partService).hidePart(part);
    }

    @Test
    public void keepsPartOpenIfUserCancelsSaving()
    {
        when(part.isCloseable()).thenReturn(true);
        when(partService.savePart(part, true)).thenReturn(false);

        new CloseFileHandler().execute(part, partService);

        verify(partService, never()).hidePart(any());
    }

    @Test
    public void ignoresPartThatIsNotCloseable()
    {
        new CloseFileHandler().execute(part, partService);
        new CloseFileHandler().execute(null, partService);

        verify(partService, never()).savePart(any(), anyBoolean());
        verify(partService, never()).hidePart(any());
    }
}
