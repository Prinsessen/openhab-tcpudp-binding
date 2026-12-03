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

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;
import java.util.stream.Collectors;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.library.types.DateTimeType;
import org.openhab.core.library.types.OnOffType;
import org.openhab.core.library.types.StringType;
import org.openhab.core.thing.ChannelUID;
import org.openhab.core.thing.Thing;
import org.openhab.core.thing.ThingStatus;
import org.openhab.core.thing.ThingStatusDetail;
import org.openhab.core.thing.binding.BaseThingHandler;
import org.openhab.core.types.Command;
import org.openhab.core.types.RefreshType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The {@link UdpConnectionHandler} handles a UDP connection — sends and receives
 * raw datagrams with no protocol awareness.
 *
 * @author OpenHAB Community - Initial contribution
 */
@NonNullByDefault
public class UdpConnectionHandler extends BaseThingHandler {

    private final Logger logger = LoggerFactory.getLogger(UdpConnectionHandler.class);

    private @Nullable DatagramSocket socket;
    private @Nullable Thread receiverThread;
    private @Nullable ScheduledFuture<?> watchdogJob;

    // Configuration
    private @Nullable String remoteHost;
    private int remotePort;
    private int bindPort = -1;
    private String bindAddress = "0.0.0.0";
    private Charset charset = StandardCharsets.UTF_8;
    private @Nullable String delimiter;
    private Set<String> allowedSources = Collections.emptySet();

    private volatile boolean running;

    public UdpConnectionHandler(Thing thing) {
        super(thing);
    }

    @Override
    public void initialize() {
        logger.debug("Initializing UDP connection handler");

        // Read configuration
        var config = getThing().getConfiguration();

        Object hostObj = config.get("host");
        remoteHost = hostObj != null ? hostObj.toString() : null;

        Object portObj = config.get("port");
        remotePort = portObj != null ? ((Number) portObj).intValue() : 0;

        Object bindPortObj = config.get("bindPort");
        bindPort = bindPortObj != null ? ((Number) bindPortObj).intValue() : -1;

        Object bindAddrObj = config.get("bindAddress");
        if (bindAddrObj != null && !bindAddrObj.toString().isEmpty()) {
            bindAddress = bindAddrObj.toString();
        }

        Object charsetObj = config.get("charset");
        if (charsetObj != null && !charsetObj.toString().isEmpty()) {
            try {
                charset = Charset.forName(charsetObj.toString());
            } catch (Exception e) {
                logger.warn("Invalid charset '{}', using UTF-8", charsetObj);
                charset = StandardCharsets.UTF_8;
            }
        }

        Object delimObj = config.get("delimiter");
        if (delimObj != null) {
            String d = delimObj.toString();
            // Interpret escape sequences
            d = TcpUdpEscapes.unescape(d);
            delimiter = d.isEmpty() ? null : d;
            logger.debug("Delimiter configured: {} char(s)", d.length());
        } else {
            logger.debug("No delimiter configured — using per-packet mode");
        }

        Object allowedObj = config.get("allowedSources");
        if (allowedObj != null && !allowedObj.toString().isEmpty()) {
            allowedSources = Arrays.stream(allowedObj.toString().split(",")).map(String::trim).filter(s -> !s.isEmpty())
                    .collect(Collectors.toSet());
        }

        // Validate: must have at least send (host+port) or receive (bindPort) configured
        String rHost = remoteHost;
        boolean canSend = rHost != null && !rHost.isEmpty() && remotePort > 0;
        boolean canReceive = bindPort > 0;

        if (!canSend && !canReceive) {
            updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.CONFIGURATION_ERROR,
                    "Must configure either remote host+port (for sending) or bindPort (for receiving)");
            return;
        }

        // Start socket
        try {
            DatagramSocket ds;
            if (canReceive) {
                ds = new DatagramSocket(null);
                ds.setReuseAddress(true);
                ds.bind(new InetSocketAddress(bindAddress, bindPort));
                logger.info("UDP socket bound to {}:{}", bindAddress, bindPort);
            } else {
                ds = new DatagramSocket();
                logger.info("UDP socket opened (send-only)");
            }
            ds.setSoTimeout(2000); // 2s timeout for clean shutdown
            socket = ds;

            // Start receiver thread if listening
            if (canReceive) {
                running = true;
                Thread t = new Thread(this::receiveLoop, "tcpudp-udp-" + getThing().getUID().getId());
                t.setDaemon(true);
                t.start();
                receiverThread = t;
            }

            updateStatus(ThingStatus.ONLINE);
            updateState(TcpUdpBindingConstants.CHANNEL_CONNECTED, OnOffType.ON);

            logger.info("UDP handler online — send={} receive={}", canSend ? rHost + ":" + remotePort : "disabled",
                    canReceive ? bindAddress + ":" + bindPort : "disabled");

        } catch (SocketException e) {
            updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.COMMUNICATION_ERROR,
                    "Cannot open UDP socket: " + e.getMessage());
            logger.error("UDP socket error: {}", e.getMessage());
        }
    }

    @Override
    public void dispose() {
        running = false;

        ScheduledFuture<?> wdJob = watchdogJob;
        if (wdJob != null) {
            wdJob.cancel(true);
            watchdogJob = null;
        }

        DatagramSocket ds = socket;
        if (ds != null && !ds.isClosed()) {
            ds.close();
        }
        socket = null;

        Thread t = receiverThread;
        if (t != null) {
            t.interrupt();
            try {
                t.join(3000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            receiverThread = null;
        }

        updateState(TcpUdpBindingConstants.CHANNEL_CONNECTED, OnOffType.OFF);
        logger.debug("UDP handler disposed");
    }

    @Override
    public void handleCommand(ChannelUID channelUID, Command command) {
        logger.debug("handleCommand: channel={} command={}", channelUID.getId(), command);
        if (command instanceof RefreshType) {
            return;
        }

        if (TcpUdpBindingConstants.CHANNEL_SEND.equals(channelUID.getId())) {
            if (command instanceof StringType) {
                String msg = command.toString();

                // Detect compound comma-separated commands (e.g. "KEY1,KEY2,KEY7,KEY5,KEYY")
                // and send each part individually with 500ms inter-message delay.
                if (msg.contains(",")) {
                    String[] parts = msg.split(",");
                    logger.debug("Compound command: {} parts, sending with 500ms spacing", parts.length);
                    scheduler.execute(() -> {
                        for (int i = 0; i < parts.length; i++) {
                            String part = TcpUdpEscapes.unescape(parts[i].trim()); // trim first: keeps a typed \r
                            if (!part.isEmpty()) {
                                sendMessage(part);
                            }
                            if (i < parts.length - 1) {
                                try {
                                    Thread.sleep(500);
                                } catch (InterruptedException e) {
                                    Thread.currentThread().interrupt();
                                    break;
                                }
                            }
                        }
                        logger.debug("Compound sequence complete ({} parts)", parts.length);
                    });
                } else {
                    sendMessage(TcpUdpEscapes.unescape(msg));
                }
            }
        }
    }

    /**
     * Send a string message as a UDP datagram to the configured remote host:port.
     */
    private void sendMessage(String message) {
        DatagramSocket ds = socket;
        String host = remoteHost;
        if (ds == null || ds.isClosed()) {
            logger.warn("Cannot send — socket not open");
            return;
        }
        if (host == null || host.isEmpty() || remotePort <= 0) {
            logger.warn("Cannot send — remote host/port not configured");
            return;
        }

        try {
            byte[] data = message.getBytes(charset);
            InetAddress addr = InetAddress.getByName(host);
            DatagramPacket packet = new DatagramPacket(data, data.length, addr, remotePort);
            ds.send(packet);

            updateState(TcpUdpBindingConstants.CHANNEL_LAST_ACTIVITY, new DateTimeType(ZonedDateTime.now()));

            logger.debug("UDP TX → {}:{} ({} bytes)", host, remotePort, data.length);

        } catch (IOException e) {
            logger.error("UDP send failed: {}", e.getMessage());
        }
    }

    /**
     * Receive loop — runs in a dedicated thread, reads UDP datagrams and
     * updates the 'received' channel.
     */
    private void receiveLoop() {
        logger.debug("UDP receiver thread started");
        byte[] buffer = new byte[4096];
        StringBuilder lineBuffer = new StringBuilder();

        while (running) {
            DatagramSocket ds = socket;
            if (ds == null || ds.isClosed()) {
                break;
            }

            try {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                ds.receive(packet);

                String sourceIp = packet.getAddress().getHostAddress();

                // Filter by allowed sources if configured
                if (!allowedSources.isEmpty() && !allowedSources.contains(sourceIp)) {
                    logger.trace("UDP RX ignored from non-allowed source {}", sourceIp);
                    continue;
                }

                String rawData = new String(packet.getData(), packet.getOffset(), packet.getLength(), charset);

                logger.debug("UDP RX ← {}:{} ({} bytes)", sourceIp, packet.getPort(), packet.getLength());

                String delimStr = delimiter;
                if (delimStr == null || delimStr.isEmpty()) {
                    // Per-packet mode: each datagram is one message
                    String cleaned = rawData.trim();
                    if (!cleaned.isEmpty()) {
                        publishReceived(cleaned);
                    }
                } else {
                    // Delimiter mode: split on delimiter, handle partial messages
                    lineBuffer.append(rawData);
                    String buf = lineBuffer.toString();
                    int idx;
                    while ((idx = buf.indexOf(delimStr)) >= 0) {
                        String line = buf.substring(0, idx).trim();
                        buf = buf.substring(idx + delimStr.length());
                        if (!line.isEmpty()) {
                            publishReceived(line);
                        }
                    }
                    lineBuffer.setLength(0);
                    lineBuffer.append(buf);

                    // Safety: prevent unbounded buffer growth
                    if (lineBuffer.length() > 65536) {
                        logger.warn("UDP line buffer overflow (>64KB without delimiter), flushing");
                        String flushed = lineBuffer.toString().trim();
                        lineBuffer.setLength(0);
                        if (!flushed.isEmpty()) {
                            publishReceived(flushed);
                        }
                    }
                }

            } catch (SocketTimeoutException e) {
                // Normal — just loop back to check running flag
            } catch (SocketException e) {
                if (running) {
                    logger.error("UDP socket error in receiver: {}", e.getMessage());
                }
                break;
            } catch (IOException e) {
                if (running) {
                    logger.error("UDP receive error: {}", e.getMessage());
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        }
        logger.debug("UDP receiver thread stopped");
    }

    /**
     * Publish a received message to the 'received' channel and update activity timestamp.
     */
    private void publishReceived(String message) {
        logger.debug("Publishing received message: '{}'",
                message.length() > 200 ? message.substring(0, 200) + "..." : message);
        updateState(TcpUdpBindingConstants.CHANNEL_RECEIVED, new StringType(message));
        updateState(TcpUdpBindingConstants.CHANNEL_LAST_ACTIVITY, new DateTimeType(ZonedDateTime.now()));
    }
}
