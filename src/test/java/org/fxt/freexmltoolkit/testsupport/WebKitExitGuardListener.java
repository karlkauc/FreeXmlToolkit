package org.fxt.freexmltoolkit.testsupport;

import org.fxt.freexmltoolkit.app.WebKitExitGuard;
import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.LauncherSessionListener;

/**
 * Gives every test JVM the application's {@link WebKitExitGuard}: without it a JVM whose tests have all passed
 * sometimes ends with exit value 134, which Gradle reports only at the end of the suite. Registered in
 * {@code META-INF/services}.
 */
public final class WebKitExitGuardListener implements LauncherSessionListener {

    @Override
    public void launcherSessionOpened(LauncherSession session) {
        WebKitExitGuard.install();
    }
}
