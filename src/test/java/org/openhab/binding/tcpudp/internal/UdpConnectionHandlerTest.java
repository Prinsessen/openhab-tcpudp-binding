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
import static org.mockito.Mockito.*;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openhab.core.config.core.Configuration;
import org.openhab.core.library.types.StringType;
import org.openhab.core.thing.ChannelUID;
import org.openhab.core.thing.Thing;
import org.openhab.core.thing.ThingUID;
import org.openhab.core.thing.binding.ThingHandlerCallback;

/**
 * The UDP send channel reads \r, \n and \t like the TCP one (1.0.2), also in each part of a compound command - and a
 * plain compound command (the Texecom keypad sequence) goes out exactly as before.
 *
 * @author Nanna Agesen - Initial contribution
 */
@NonNullByDefault
public class UdpConnectionHandlerTest {

    private static final ThingUID UID = new ThingUID("tcpudp", "udp", "test");

    private @Nullable DatagramSocket device;
    private @Nullable UdpConnectionHandler handler;
    private final ThingHandlerCallback callback = mock(ThingHandlerCallback.class);

    @BeforeEach
    public void setUp() throws Exception {
        DatagramSocket d = new DatagramSocket(0, InetAddress.getLoopbackAddress());
        d.setSoTimeout(2500);
        device = d;
        Map<String, Object> cfg = new HashMap<>();
        cfg.put("host", "127.0.0.1");
        cfg.put("port", d.getLocalPort());
        Thing thing = mock(Thing.class);
        when(thing.getUID()).thenReturn(UID);
        when(thing.getConfiguration()).thenReturn(new Configuration(cfg));
        UdpConnectionHandler h = new UdpConnectionHandler(thing);
        h.setCallback(callback);
        handler = h;
        h.initialize();
    }

    @AfterEach
    public void tearDown() {
        UdpConnectionHandler h = handler;
        if (h != null) {
            h.dispose();
        }
        DatagramSocket d = device;
        if (d != null) {
            d.close();
        }
    }

    private List<String> send(String command, int datagrams) throws Exception {
        UdpConnectionHandler h = handler;
        DatagramSocket d = device;
        assertNotNull(h);
        assertNotNull(d);
        h.handleCommand(new ChannelUID(UID, TcpUdpBindingConstants.CHANNEL_SEND), new StringType(command));
        List<String> got = new ArrayList<>();
        for (int i = 0; i < datagrams; i++) {
            DatagramPacket p = new DatagramPacket(new byte[256], 256);
            d.receive(p);
            got.add(new String(p.getData(), 0, p.getLength(), StandardCharsets.US_ASCII));
        }
        return got;
    }

    @Test
    public void typedCarriageReturnIsSentAsCr() throws Exception {
        assertEquals(List.of("!VOL?\r"), send("!VOL?\\r", 1));
    }

    @Test
    public void eachPartOfACompoundCommandIsUnescaped() throws Exception {
        assertEquals(List.of("A\r", "B\n"), send("A\\r, B\\n", 2));
    }

    @Test
    public void texecomKeySequenceIsUnchanged() throws Exception {
        assertEquals(List.of("KEY1", "KEY2", "KEYY"), send("KEY1,KEY2,KEYY", 3));
    }
}
