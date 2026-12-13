package com.limelight.nvstream;

import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.PairingManager;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;

/**
 * A repair must never fall through to normal launch/quit logic, even if Apollo
 * restarted or the app changed while the old client was disconnecting.
 */
public final class ResumeOnly {
    private final String expectedHost;

    public ResumeOnly(String expectedHost) {
        this.expectedHost = expectedHost;
    }

    public boolean matches(ComputerDetails pc, int appId) {
        return appId > 0 && expectedHost != null && !expectedHost.trim().isEmpty()
                && pc != null && expectedHost.equals(pc.uuid)
                && pc.pairState == PairingManager.PairState.PAIRED
                && pc.runningGameId == appId;
    }

    public interface Sender {
        boolean resume(int id) throws IOException, XmlPullParserException;
    }

    public boolean send(ComputerDetails pc, int appId, Sender sender)
            throws IOException, XmlPullParserException {
        return matches(pc, appId) && sender.resume(appId);
    }
}
