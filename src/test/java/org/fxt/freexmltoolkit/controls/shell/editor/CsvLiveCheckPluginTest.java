package org.fxt.freexmltoolkit.controls.shell.editor;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.stage.Stage;

import org.fxt.freexmltoolkit.di.ServiceRegistry;
import org.fxt.freexmltoolkit.plugin.PluginManager;
import org.fxt.freexmltoolkit.plugins.findatex.FinDatExPlugin;
import org.fxt.freexmltoolkit.service.PropertiesService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

/**
 * The CSV check while typing guesses a kind per column; in a TPT file the issuer code column holds LEIs, but a row
 * whose type column says 9 holds an internal code. With the FinDatEx extension on, its check owns the values and the
 * guess is not reported; without it the guess is.
 */
@ExtendWith(ApplicationExtension.class)
class CsvLiveCheckPluginTest {

    private static final long TIMEOUT = 10_000;
    private static final String KEY = "plugin.findatex.enabled";

    /** A TPT V7.0 file: three issuers with an LEI (type 1), one with an internal code (type 9). */
    private static final String TPT = """
            1_Portfolio_identifying_data;2_Type_of_identification_code_for_the_fund_share_or_portfolio;12_CIC_code_of_the_instrument;14_Identification_code_of_the_instrument;15_Type_of_identification_code_for_the_instrument;47_Issuer_identification_code;48_Type_of_identification_code_for_issuer;1000_TPT_Version
            LU0000000001;9;DE31;DE0007164600;1;894500E5C4WFVIHJEX74;1;V7.0
            LU0000000001;9;DE31;DE0005557508;1;529900D6BF99LW9R2E68;1;V7.0
            LU0000000001;9;DE31;US0378331005;1;969500TJ5KRTCJQSU990;1;V7.0
            LU0000000001;9;XT79;CASH_EUR;99;666003695;9;V7.0
            """;

    private EditorHost host;

    @Start
    void start(Stage stage) {
        host = new EditorHost();
        stage.setScene(new Scene(host, 1000, 600));
        stage.show();
    }

    @AfterEach
    void reset() {
        ServiceRegistry.get(PropertiesService.class).set(KEY, "false");
        PluginManager.getInstance().resetForTesting();
    }

    private <T> T fx(Callable<T> action) {
        T result = WaitForAsyncUtils.waitForAsyncFx(TIMEOUT, action);
        WaitForAsyncUtils.waitForFxEvents();
        return result;
    }

    private List<String> csvProblems() {
        return fx(() -> host.getActiveProblems().stream().filter(p -> CsvLiveCheck.SOURCE.equals(p.source()))
                .map(ValidationProblem::message).toList());
    }

    private boolean guessed() {
        return csvProblems().stream().anyMatch(m -> m.contains("666003695") && m.contains("LEI"));
    }

    @Test
    void withoutTheExtensionTheColumnGuessIsReported() throws Exception {
        PluginManager.getInstance().resetForTesting();
        fx(() -> host.openGeneratedDocument(TPT, EditorFileType.OTHER, "tpt.csv"));
        WaitForAsyncUtils.waitFor(TIMEOUT, TimeUnit.MILLISECONDS, this::guessed);
    }

    @Test
    void theFinDatExExtensionOwnsTheValues() throws Exception {
        ServiceRegistry.get(PropertiesService.class).set(KEY, "true");
        PluginManager.getInstance().resetForTesting();
        PluginManager.getInstance().registerForTesting(new FinDatExPlugin());
        assertTrue(PluginManager.getInstance().hasValidatorFor(TPT, "tpt.csv"), "the extension recognises the file");
        fx(() -> host.openGeneratedDocument(TPT, EditorFileType.OTHER, "tpt.csv"));
        // the check ran: wait for a pause after typing and the worker
        Thread.sleep((long) CsvLiveCheck.DELAY.toMillis() + 1500);
        WaitForAsyncUtils.waitForFxEvents();
        assertTrue(!guessed(), csvProblems().toString());
    }
}
