/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package io.mosip.registration.controller;

import org.junit.Test;

import java.io.IOException;
import java.net.UnknownHostException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Operator messages for an application-root file that cannot be restored (Case A, offline). */
public class InitializationMessagesTest {

    @Test
    public void unrecoverableRootFileMessageAbortsAndAsksToGoOnline() {
        String message = Initialization.rootFileUnrecoverableMessage(
                "run.bat is corrupt (integrity check failed)", "upgrade.example.org");
        assertTrue(message.startsWith("run.bat is corrupt (integrity check failed) and could not be restored "
                + "from the upgrade server: upgrade.example.org."));
        assertTrue(message.contains("Startup aborted."));
        assertTrue(message.contains("Connect the client to the network"));
    }

    @Test
    public void reasonFallsBackToTheExceptionTypeWithoutAMessage() {
        assertEquals("host unreachable", Initialization.reason(new IOException("host unreachable")));
        assertEquals("UnknownHostException", Initialization.reason(new UnknownHostException()));
        assertEquals("IOException", Initialization.reason(new IOException(" ")));
    }

    @Test
    public void unknownJreIsNeitherJava11NorJava21() {
        assertTrue(Initialization.UNKNOWN_JRE != 11 && Initialization.UNKNOWN_JRE < 21);
    }
}
