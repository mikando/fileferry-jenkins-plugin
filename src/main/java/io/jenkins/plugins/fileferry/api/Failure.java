package io.jenkins.plugins.fileferry.api;

import java.io.IOException;

/** Only predefined, credential-free messages may cross the remoting boundary. */
public final class Failure extends IOException {
    private static final long serialVersionUID = 1L;

    public Failure(String message) {
        super(message);
    }
}
