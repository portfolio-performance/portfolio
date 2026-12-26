package name.abuchen.portfolio.ui.editor;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;

public class EditorActivationStateTest
{
    @Test
    public void testUpdateRunsOnceIfNoEditorIsActive()
    {
        var counter = new AtomicInteger();

        new EditorActivationState().deferUntilNotEditing(counter::incrementAndGet);

        assertThat(counter.get(), is(1));
    }
}
