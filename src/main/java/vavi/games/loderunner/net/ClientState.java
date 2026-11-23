/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.net;


/**
 * Client side control state, kept in a common class so that common code can query it.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-23 nsano initial version <br>
 */
public final class ClientState {

    private ClientState() {}

    /** true while this client controls a runner */
    public static volatile boolean active;
}
