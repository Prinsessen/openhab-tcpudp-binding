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

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.openhab.core.thing.ThingTypeUID;

/**
 * The {@link TcpUdpBindingConstants} class defines common constants used across
 * the TCP/UDP binding.
 *
 * @author OpenHAB Community - Initial contribution
 */
@NonNullByDefault
public class TcpUdpBindingConstants {

    public static final String BINDING_ID = "tcpudp";

    // Thing Type UIDs
    public static final ThingTypeUID THING_TYPE_UDP = new ThingTypeUID(BINDING_ID, "udp");
    public static final ThingTypeUID THING_TYPE_TCP = new ThingTypeUID(BINDING_ID, "tcp");

    // Channel IDs
    public static final String CHANNEL_RECEIVED = "received";
    public static final String CHANNEL_SEND = "send";
    public static final String CHANNEL_LAST_ACTIVITY = "lastActivity";
    public static final String CHANNEL_CONNECTED = "connected";
}
