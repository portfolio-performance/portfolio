package name.abuchen.portfolio.ui.dialogs;

import java.text.MessageFormat;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StyleRange;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;

import name.abuchen.portfolio.rest.spi.WriteConfirmation;
import name.abuchen.portfolio.rest.spi.WriteDetail;
import name.abuchen.portfolio.ui.Messages;
import name.abuchen.portfolio.util.TextUtil;

/**
 * Shows what a local program is about to change in an open portfolio file and
 * waits for the user: allow this once, allow the same kind of change for the
 * rest of the session, or deny it.
 *
 * The text is composed here rather than handed over by the caller, because the
 * language lives in the application: what travels across the interface are
 * facts - which operation, which file, which thing, where to - and names taken
 * from the model as they are.
 *
 * Every way out of this dialog except one of the two allow buttons is a denial,
 * the window close and ESC included. At the expiry of the request the dialog
 * closes without a decision, which the caller reports as unanswered - the change
 * was not made either way, and the difference is only whether the caller may ask
 * again.
 */
public class ModelWriteApprovalDialog extends Dialog
{
    private static final int SESSION_ID = IDialogConstants.CLIENT_ID + 1;
    private static final int ONCE_ID = IDialogConstants.CLIENT_ID + 2;
    private static final int MAX_DETAIL_LINES = 12;

    private final WriteConfirmation request;
    private boolean decided = false;

    public ModelWriteApprovalDialog(Shell parentShell, WriteConfirmation request)
    {
        super(parentShell);
        this.request = request;
    }

    @Override
    protected void configureShell(Shell newShell)
    {
        super.configureShell(newShell);
        newShell.setText(Messages.ApiWriteDialogTitle);
    }

    @Override
    public void create()
    {
        super.create();

        // pull the application forward; each OS applies its native policy
        getShell().forceActive();

        // the caller gave up, or the time is over: there is nothing left to decide
        var shell = getShell();
        request.whenOver(() -> {
            if (!shell.isDisposed() && !shell.getDisplay().isDisposed())
                shell.getDisplay().asyncExec(() -> closeUndecided(shell));
        });

        var remaining = Duration.between(Instant.now(), request.getExpiresAt()).toMillis();
        var display = getShell().getDisplay();
        display.timerExec((int) Math.max(0, remaining), () -> {
            // expired: the caller reports it as unanswered, and the change is not applied
            closeUndecided(shell);
        });
    }

    private void closeUndecided(Shell shell)
    {
        if (shell.isDisposed())
            return;
        decided = true;
        close();
    }

    @Override
    protected Control createDialogArea(Composite parent)
    {
        var container = (Composite) super.createDialogArea(parent);
        GridLayoutFactory.swtDefaults().margins(15, 15).applyTo(container);

        var message = new Label(container, SWT.WRAP);
        // who asks is part of it: "allow for this session" holds for this program
        // only, so the user has to know which one it is
        var client = isUsable(request.getClientName()) ? request.getClientName()
                        : Messages.ApiWriteDialogUnnamedClient;
        message.setText(TextUtil.tooltip(
                        MessageFormat.format(Messages.ApiWriteDialogMsg, client, request.getFileLabel())));
        GridDataFactory.fillDefaults().grab(true, false).hint(430, SWT.DEFAULT).applyTo(message);

        // what kind of change it is, in a row of its own rather than in the
        // sentence: an operation the application does not know has to be legible
        // too, and a sentence with a hole where a phrase should be is worse than
        // a label with an unfamiliar name on it
        if (isUsable(request.getOperation()))
            row(container, Messages.ApiWriteDialogChange, operationText());

        row(container, Messages.ApiWriteDialogWhat, subjectText());

        if (isUsable(request.getTargetName()))
            row(container, Messages.ApiWriteDialogWhere, request.getTargetName());

        var details = request.getDetails();
        if (!details.isEmpty())
            details(container, details);

        var note = noteText();
        if (note != null)
        {
            var text = new Label(container, SWT.WRAP);
            text.setText(note);
            GridDataFactory.fillDefaults().grab(true, false).hint(430, SWT.DEFAULT).applyTo(text);
        }

        return container;
    }

    /** everything the change does, in groups: a long list scrolls */
    private static void details(Composite parent, List<WriteDetail> details)
    {
        var name = new Label(parent, SWT.NONE);
        name.setText(Messages.ApiWriteDialogDetails);

        var content = new StyledText(parent, SWT.MULTI | SWT.READ_ONLY | SWT.WRAP | SWT.V_SCROLL);
        content.setAlwaysShowScrollBars(false);
        content.setCaret(null);
        content.setBackground(parent.getBackground());
        content.setForeground(parent.getForeground());

        // bold is what the application says, everything else comes from the file
        // or the client: no name can pass for a heading
        var text = new DetailText();
        for (var ii = 0; ii < details.size(); ii++)
        {
            var detail = details.get(ii);
            var heading = headingOf(detail.kind());
            if (heading != null && (ii == 0 || !heading.equals(headingOf(details.get(ii - 1).kind()))))
            {
                var count = details.stream().filter(d -> heading.equals(headingOf(d.kind()))).count();
                text.heading(MessageFormat.format("{0} ({1})", heading, count)); //$NON-NLS-1$
            }
            text.entry(detail, heading != null);
        }
        text.applyTo(content);

        var full = content.computeSize(400, SWT.DEFAULT).y;
        GridDataFactory.fillDefaults().grab(true, true).indent(10, 0)
                        .hint(400, Math.min(full, MAX_DETAIL_LINES * content.getLineHeight())).applyTo(content);
    }

    private static final class DetailText
    {
        private static final int INDENT = 12;

        private final StringBuilder text = new StringBuilder();
        private final List<StyleRange> bold = new ArrayList<>();
        private final List<Boolean> indented = new ArrayList<>();

        void heading(String heading)
        {
            line(false);
            bold(heading);
        }

        void entry(WriteDetail detail, boolean indent)
        {
            line(indent);
            switch (detail.kind())
            {
                case FIELD, ATTRIBUTE -> {
                    bold(labelOf(detail) + ": "); //$NON-NLS-1$
                    if (detail.value() == null)
                        bold(Messages.ApiWriteDetailEmpty);
                    changed(detail.value() == null ? "" : detail.value(), detail.previous()); //$NON-NLS-1$
                }
                case EXCESSIVE_WEIGHT -> bold(MessageFormat.format(Messages.ApiWriteDetailExcessiveWeight, detail.value()));
                case CREATED_ASSIGNMENT, CHANGED_ASSIGNMENT -> changed(MessageFormat.format(
                                Messages.ApiWriteDetailAssignment, detail.name(), detail.place(), detail.value()),
                                detail.previous());
                case DELETED_ASSIGNMENT -> text.append(MessageFormat.format(Messages.ApiWriteDetailAssignment,
                                detail.name(), detail.place(), detail.previous()));
                case LEFT_WATCHLIST -> {
                    bold(Messages.ApiWriteTypeWatchlist + ": "); //$NON-NLS-1$
                    text.append(detail.name());
                }
                case LEFT_CLASS -> {
                    bold(Messages.ApiWriteTypeClassification + ": "); //$NON-NLS-1$
                    text.append(detail.name());
                }
                default -> changed(detail.name(), detail.previous());
            }
        }

        private void changed(String value, String previous)
        {
            text.append(value);
            if (previous != null)
            {
                text.append(' ');
                bold("(" + Messages.ApiWriteDetailPrevious + ":"); //$NON-NLS-1$ //$NON-NLS-2$
                text.append(' ').append(previous);
                bold(")"); //$NON-NLS-1$
            }
        }

        private void line(boolean indent)
        {
            if (!indented.isEmpty())
                text.append('\n');
            indented.add(indent);
        }

        private void bold(String words)
        {
            bold.add(new StyleRange(text.length(), words.length(), null, null, SWT.BOLD));
            text.append(words);
        }

        void applyTo(StyledText control)
        {
            control.setText(text.toString());
            bold.forEach(control::setStyleRange);
            for (var ii = 0; ii < indented.size(); ii++)
            {
                var indent = Boolean.TRUE.equals(indented.get(ii)) ? INDENT : 0;
                control.setLineIndent(ii, 1, indent);
                control.setLineWrapIndent(ii, 1, indent + INDENT);
            }
        }
    }

    /** what a list of entries is about; null for an entry that speaks for itself */
    private static String headingOf(WriteDetail.Kind kind)
    {
        return switch (kind)
        {
            case ADDED_INSTRUMENT -> Messages.ApiWriteDetailAddedInstruments;
            case REMOVED_INSTRUMENT -> Messages.ApiWriteDetailRemovedInstruments;
            case CREATED_CLASS -> Messages.ApiWriteDetailCreatedClasses;
            case MOVED_CLASS -> Messages.ApiWriteDetailMovedClasses;
            case EDITED_CLASS -> Messages.ApiWriteDetailEditedClasses;
            case DELETED_CLASS -> Messages.ApiWriteDetailDeletedClasses;
            case CREATED_ASSIGNMENT -> Messages.ApiWriteDetailCreatedAssignments;
            case CHANGED_ASSIGNMENT -> Messages.ApiWriteDetailChangedAssignments;
            case DELETED_ASSIGNMENT -> Messages.ApiWriteDetailDeletedAssignments;
            case LEFT_WATCHLIST, LEFT_CLASS -> Messages.ApiWriteDetailLeaves;
            case FIELD, ATTRIBUTE, EXCESSIVE_WEIGHT -> null;
        };
    }

    /** a field in the words of the application; an unknown one shows as the API names it */
    private static String labelOf(WriteDetail detail)
    {
        if (detail.kind() == WriteDetail.Kind.ATTRIBUTE)
            return MessageFormat.format(Messages.ApiWriteDetailAttribute, detail.name());

        return switch (detail.name())
        {
            case "name" -> Messages.ColumnName; //$NON-NLS-1$
            case "note" -> Messages.ColumnNote; //$NON-NLS-1$
            case "isin" -> Messages.ColumnISIN; //$NON-NLS-1$
            case "wkn" -> Messages.ColumnWKN; //$NON-NLS-1$
            case "tickerSymbol" -> Messages.ColumnTicker; //$NON-NLS-1$
            case "currencyCode" -> Messages.ColumnCurrency; //$NON-NLS-1$
            case "quoteFeed" -> Messages.ColumnQuoteFeedHistoric; //$NON-NLS-1$
            case "latestQuoteFeed" -> Messages.ColumnQuoteFeedLatest; //$NON-NLS-1$
            case "weight" -> Messages.ColumnWeight; //$NON-NLS-1$
            case "targetWeight" -> Messages.ApiWriteDetailTargetWeight; //$NON-NLS-1$
            case "parent" -> Messages.ApiWriteDetailParent; //$NON-NLS-1$
            case "taxonomy" -> Messages.ApiWriteDetailTaxonomy; //$NON-NLS-1$
            default -> detail.name();
        };
    }

    /** what a deletion leaves alone, where its name could suggest otherwise */
    private String noteText()
    {
        var operation = request.getOperation();
        if ("pp_delete_watchlist".equals(operation)) //$NON-NLS-1$
            return Messages.ApiWriteNoteWatchlistKeeps;
        if ("pp_delete_class".equals(operation) //$NON-NLS-1$
                        || request.getDetails().stream().anyMatch(d -> d.kind() == WriteDetail.Kind.DELETED_CLASS))
            return Messages.ApiWriteNoteClassKeeps;
        return null;
    }

    private static void row(Composite parent, String label, String value)
    {
        var name = new Label(parent, SWT.NONE);
        name.setText(label);
        GridDataFactory.fillDefaults().align(SWT.FILL, SWT.CENTER).applyTo(name);

        var content = new Label(parent, SWT.WRAP);
        content.setText(TextUtil.tooltip(value));
        GridDataFactory.fillDefaults().grab(true, false).indent(10, 0).hint(300, SWT.DEFAULT).applyTo(content);
    }

    /** which kind of change, in the user's language; an unknown one shows as it is named */
    private String operationText()
    {
        // only reached when the operation is usable, which the caller checks, so
        // the switch needs no empty string of its own
        switch (request.getOperation())
        {
            case "pp_assign_vehicle": //$NON-NLS-1$
                return Messages.ApiWriteOpAssign;
            case "pp_create_instrument": //$NON-NLS-1$
                return Messages.ApiWriteOpCreateInstrument;
            case "pp_create_investment_account": //$NON-NLS-1$
                return Messages.ApiWriteOpCreateInvestmentAccount;
            case "pp_create_cash_account": //$NON-NLS-1$
                return Messages.ApiWriteOpCreateCashAccount;
            case "pp_create_class": //$NON-NLS-1$
                return Messages.ApiWriteOpCreateClass;
            case "pp_create_watchlist": //$NON-NLS-1$
                return Messages.ApiWriteOpCreateWatchlist;
            case "pp_unassign_vehicle": //$NON-NLS-1$
                return Messages.ApiWriteOpUnassign;
            case "pp_update_instrument": //$NON-NLS-1$
                return Messages.ApiWriteOpUpdate;
            case "pp_update_class": //$NON-NLS-1$
                return Messages.ApiWriteOpUpdateClass;
            case "pp_update_quotes": //$NON-NLS-1$
                return Messages.ApiWriteOpUpdateQuotes;
            case "pp_update_watchlist": //$NON-NLS-1$
                return Messages.ApiWriteOpUpdateWatchlist;
            case "pp_delete_instrument": //$NON-NLS-1$
                return Messages.ApiWriteOpDelete;
            case "pp_delete_watchlist": //$NON-NLS-1$
                return Messages.ApiWriteOpDeleteWatchlist;
            case "pp_delete_class": //$NON-NLS-1$
                return Messages.ApiWriteOpDeleteClass;
            case "pp_create_taxonomy": //$NON-NLS-1$
                return Messages.ApiWriteOpCreateTaxonomy;
            case "pp_import_taxonomy": //$NON-NLS-1$
                return Messages.ApiWriteOpImportTaxonomy;
            default:
                return request.getOperation();
        }
    }

    /** the thing changed, named as the model names it, with its kind beside it */
    private String subjectText()
    {
        // these name a scope, not a thing of the file
        if ("quote-update-all".equals(request.getSubjectType())) //$NON-NLS-1$
            return Messages.ApiWriteScopeAllQuotes;
        if ("quote-update-active".equals(request.getSubjectType())) //$NON-NLS-1$
            return Messages.ApiWriteScopeActiveQuotes;

        var name = request.getSubjectName();
        var kind = kindText();
        return kind == null ? name : MessageFormat.format("{0} ({1})", name, kind); //$NON-NLS-1$
    }

    /** which kind of vehicle, in the user's language; null when this API has no word for it */
    private String kindText()
    {
        var type = request.getSubjectType();
        if (type == null)
            return null;

        switch (type)
        {
            case "instrument": //$NON-NLS-1$
                return Messages.ApiWriteTypeInstrument;
            case "watchlist": //$NON-NLS-1$
                return Messages.ApiWriteTypeWatchlist;
            case "cash-account": //$NON-NLS-1$
                return Messages.ApiWriteTypeCashAccount;
            case "investment-account": //$NON-NLS-1$
                return Messages.ApiWriteTypeInvestmentAccount;
            case "classification": //$NON-NLS-1$
                return Messages.ApiWriteTypeClassification;
            case "taxonomy": //$NON-NLS-1$
                return Messages.ApiWriteTypeTaxonomy;
            case "quote-update": //$NON-NLS-1$
                return Messages.ApiWriteTypeQuoteUpdate;
            default:
                return null;
        }
    }

    private static boolean isUsable(String value)
    {
        return value != null && !value.isBlank();
    }

    @Override
    protected void createButtonsForButtonBar(Composite parent)
    {
        createButton(parent, ONCE_ID, Messages.ApiWriteBtnAllowThis, false);
        createButton(parent, SESSION_ID, Messages.ApiWriteBtnAllowSession, false);
        // the denial is the default: return and ESC both refuse, so that an
        // absent-minded keypress cannot change the file. The focus goes to it as
        // well, because space activates the focused button rather than the
        // default one, and the buttons are created left to right - which would
        // otherwise leave a thumb already on spacebar reading as consent
        var deny = createButton(parent, IDialogConstants.CANCEL_ID, Messages.ApiWriteBtnDeny, true);
        deny.setFocus();
    }

    @Override
    protected void buttonPressed(int buttonId)
    {
        switch (buttonId)
        {
            case ONCE_ID:
                decide(request::allowOnce);
                break;
            case SESSION_ID:
                decide(request::allowForSession);
                break;
            case IDialogConstants.CANCEL_ID:
                decide(request::decline);
                break;
            default:
                super.buttonPressed(buttonId);
        }
    }

    /** window close and ESC count as a denial, too */
    @Override
    protected void handleShellCloseEvent()
    {
        decide(request::decline);
    }

    private void decide(Runnable decision)
    {
        if (!decided)
        {
            decided = true;
            decision.run();
        }
        close();
    }
}
