/*
 * Copyright (c) 2010-2026 Contributors to the openHAB project
 *
 * See the NOTICE file(s) distributed with this work for additional
 * information.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.openhab.binding.tcpudp.internal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.openhab.core.config.core.Configuration;
import org.openhab.core.library.types.StringType;
import org.openhab.core.thing.ChannelUID;
import org.openhab.core.thing.Thing;
import org.openhab.core.thing.ThingStatus;
import org.openhab.core.thing.ThingStatusInfo;
import org.openhab.core.thing.ThingUID;
import org.openhab.core.thing.binding.ThingHandlerCallback;
import org.openhab.core.types.State;

/**
 * A quiet TCP device must stay ONLINE (community report 2026-12-02: a Lyngdorf AV receiver on port 84
 * flashed ONLINE for ~2 s every 30 s, then "Connection to ...:84 lost", with the default delimiter \n).
 *
 * @author Nanna Agesen - Initial contribution
 */
@NonNullByDefault
public class TcpConnectionHandlerTest {

    private static final ThingUID UID = new ThingUID("tcpudp", "tcp", "test");

    private @Nullable ServerSocket server;
    private @Nullable Socket peer;
    private @Nullable TcpConnectionHandler handler;
    private final ThingHandlerCallback callback = mock(ThingHandlerCallback.class);

    @BeforeEach
    public void setUp() throws IOException {
        ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        server = s;
        Thread accept = new Thread(() -> {
            try {
                peer = s.accept(); // accept and say nothing - like the Lyngdorf until it is asked
            } catch (IOException e) {
                // closed in tearDown
            }
        });
        accept.setDaemon(true);
        accept.start();
    }

    @AfterEach
    public void tearDown() throws IOException {
        TcpConnectionHandler h = handler;
        if (h != null) {
            h.dispose();
        }
        Socket p = peer;
        if (p != null) {
            p.close();
        }
        ServerSocket s = server;
        if (s != null) {
            s.close();
        }
    }

    private TcpConnectionHandler start(String delimiter) {
        ServerSocket s = server;
        assertNotNull(s);
        Map<String, Object> cfg = new HashMap<>();
        cfg.put("host", "127.0.0.1");
        cfg.put("port", s.getLocalPort());
        cfg.put("delimiter", delimiter); // as typed in the UI / .things: backslash escapes
        cfg.put("reconnectInterval", 30);
        Thing thing = mock(Thing.class);
        when(thing.getUID()).thenReturn(UID);
        when(thing.getConfiguration()).thenReturn(new Configuration(cfg));
        TcpConnectionHandler h = new TcpConnectionHandler(thing);
        h.setCallback(callback);
        handler = h;
        h.initialize();
        return h;
    }

    private List<ThingStatus> statuses() {
        ArgumentCaptor<ThingStatusInfo> info = ArgumentCaptor.forClass(ThingStatusInfo.class);
        verify(callback, atLeast(0)).statusUpdated(any(), info.capture());
        return info.getAllValues().stream().map(ThingStatusInfo::getStatus).toList();
    }

    private void waitForPeer() throws InterruptedException {
        for (int i = 0; i < 50 && peer == null; i++) {
            Thread.sleep(100);
        }
        assertNotNull(peer, "the handler never connected");
    }

    @Test
    public void quietDeviceStaysOnlineWithDefaultNewlineDelimiter() throws Exception {
        start("\\n");
        waitForPeer();
        Thread.sleep(3500); // longer than the handler's 2 s socket read timeout
        List<ThingStatus> s = statuses();
        assertTrue(s.contains(ThingStatus.ONLINE), "never ONLINE: " + s);
        assertFalse(s.contains(ThingStatus.OFFLINE), "a quiet device was reported lost: " + s);
    }

    @Test
    public void quietDeviceStaysOnlineWithCarriageReturnDelimiter() throws Exception {
        start("\\r");
        waitForPeer();
        Thread.sleep(3500);
        assertFalse(statuses().contains(ThingStatus.OFFLINE));
    }

    @Test
    public void linesAfterSilenceArriveWithNewlineDelimiter() throws Exception {
        start("\\n");
        waitForPeer();
        Thread.sleep(2500); // a read timeout first, then data
        Socket p = peer;
        assertNotNull(p);
        OutputStream out = p.getOutputStream();
        out.write("!VOL(-25.0)\r\n!MUTEOFF\n".getBytes(StandardCharsets.US_ASCII));
        out.flush();
        Thread.sleep(500);
        ArgumentCaptor<State> state = ArgumentCaptor.forClass(State.class);
        verify(callback, atLeast(1)).stateUpdated(eq(new ChannelUID(UID, TcpUdpBindingConstants.CHANNEL_RECEIVED)),
                state.capture());
        assertEquals(List.of(new StringType("!VOL(-25.0)"), new StringType("!MUTEOFF")), state.getAllValues());
        assertFalse(statuses().contains(ThingStatus.OFFLINE));
    }

    private byte[] sendAndRead(String command, int expected) throws Exception {
        TcpConnectionHandler h = start("\\r");
        waitForPeer();
        Thread.sleep(300); // the handler sets up its streams after the connect
        h.handleCommand(new ChannelUID(UID, TcpUdpBindingConstants.CHANNEL_SEND), new StringType(command));
        Socket p = peer;
        assertNotNull(p);
        p.setSoTimeout(1500);
        InputStream in = p.getInputStream();
        byte[] buf = new byte[64];
        int n = 0;
        try {
            while (n < buf.length) {
                int r = in.read(buf, n, buf.length - n);
                if (r < 0) {
                    break;
                }
                n += r;
                if (n >= expected) {
                    Thread.sleep(200); // anything extra would show up here
                    if (in.available() == 0) {
                        break;
                    }
                }
            }
        } catch (java.net.SocketTimeoutException e) {
            // all that came
        }
        return java.util.Arrays.copyOf(buf, n);
    }

    /**
     * Community report 2026-12-03: a Blockly text block "!VOL?\r" reaches the binding as a backslash and an "r"
     * (Blockly does not translate escapes); the Lyngdorf ignored the 7 bytes. The send channel now reads \r, \n and
     * \t the same way the delimiter parameter always has.
     */
    @Test
    public void typedCarriageReturnInACommandIsSentAsCr() throws Exception {
        assertArrayEquals("!VOL?\r".getBytes(StandardCharsets.US_ASCII), sendAndRead("!VOL?\\r", 6));
    }

    @Test
    public void realCarriageReturnFromJavaScriptIsUnchanged() throws Exception {
        assertArrayEquals("!VOL?\r".getBytes(StandardCharsets.US_ASCII), sendAndRead("!VOL?\r", 6));
    }

    @Test
    public void doubleBackslashSendsALiteralBackslash() throws Exception {
        assertArrayEquals("C:\\r\n".getBytes(StandardCharsets.US_ASCII), sendAndRead("C:\\\\r\\n", 5));
    }
}
