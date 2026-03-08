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

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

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
 * The {@link TcpConnectionHandler} handles a TCP connection — connects to a remote host,
 * sends and receives string data with automatic reconnection.
 *
 * @author OpenHAB Community - Initial contribution
 */
@NonNullByDefault
public class TcpConnectionHandler extends BaseThingHandler {

    private final Logger logger = LoggerFactory.getLogger(TcpConnectionHandler.class);

    private @Nullable Socket socket;
    private @Nullable OutputStream outputStream;
    private @Nullable Thread readerThread;
    private @Nullable ScheduledFuture<?> reconnectJob;

    // Configuration
    private String host = "";
    private int port;
    private Charset charset = StandardCharsets.UTF_8;
    private @Nullable String delimiter;
    private int reconnectInterval = 30;
    private int connectTimeout = 5;

    private volatile boolean running;
    private volatile boolean connected;

    public TcpConnectionHandler(Thing thing) {
        super(thing);
    }

    @Override
    public void initialize() {
        logger.debug("Initializing TCP connection handler");

        // Read configuration
        var config = getThing().getConfiguration();

        Object hostObj = config.get("host");
        if (hostObj == null || hostObj.toString().isEmpty()) {
            updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.CONFIGURATION_ERROR, "Host is required");
            return;
        }
        host = hostObj.toString();

        Object portObj = config.get("port");
        if (portObj == null) {
            updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.CONFIGURATION_ERROR, "Port is required");
            return;
        }
        port = ((Number) portObj).intValue();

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
            d = d.replace("\\n", "\n").replace("\\r", "\r").replace("\\t", "\t");
            delimiter = d.isEmpty() ? null : d;
        }

        Object reconnObj = config.get("reconnectInterval");
        if (reconnObj != null) {
            reconnectInterval = ((Number) reconnObj).intValue();
        }

        Object timeoutObj = config.get("connectTimeout");
        if (timeoutObj != null) {
            connectTimeout = ((Number) timeoutObj).intValue();
        }

        // Connect
        running = true;
        connect();
    }

    @Override
    public void dispose() {
        running = false;

        ScheduledFuture<?> rj = reconnectJob;
        if (rj != null) {
            rj.cancel(true);
            reconnectJob = null;
        }

        disconnect();
        logger.debug("TCP handler disposed");
    }

    @Override
    public void handleCommand(ChannelUID channelUID, Command command) {
        if (command instanceof RefreshType) {
            return;
        }

        if (TcpUdpBindingConstants.CHANNEL_SEND.equals(channelUID.getId())) {
            if (command instanceof StringType) {
                sendMessage(command.toString());
            }
        }
    }

    /**
     * Attempt to connect to the remote TCP host.
     */
    private void connect() {
        try {
            Socket s = new Socket();
            s.setKeepAlive(true);
            s.setSoTimeout(2000); // For read timeout to check running flag
            s.connect(new InetSocketAddress(host, port), connectTimeout * 1000);

            socket = s;
            outputStream = s.getOutputStream();
            connected = true;

            updateStatus(ThingStatus.ONLINE);
            updateState(TcpUdpBindingConstants.CHANNEL_CONNECTED, OnOffType.ON);

            logger.info("TCP connected to {}:{}", host, port);

            // Start reader thread
            Thread t = new Thread(this::readLoop, "tcpudp-tcp-" + getThing().getUID().getId());
            t.setDaemon(true);
            t.start();
            readerThread = t;

            // Cancel any pending reconnect
            ScheduledFuture<?> rj = reconnectJob;
            if (rj != null) {
                rj.cancel(false);
                reconnectJob = null;
            }

        } catch (IOException e) {
            logger.warn("TCP connection to {}:{} failed: {}", host, port, e.getMessage());
            updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.COMMUNICATION_ERROR,
                    "Connection failed: " + e.getMessage());
            updateState(TcpUdpBindingConstants.CHANNEL_CONNECTED, OnOffType.OFF);
            connected = false;
            scheduleReconnect();
        }
    }

    /**
     * Disconnect and clean up the TCP socket.
     */
    private void disconnect() {
        connected = false;
        updateState(TcpUdpBindingConstants.CHANNEL_CONNECTED, OnOffType.OFF);

        OutputStream os = outputStream;
        if (os != null) {
            try {
                os.close();
            } catch (IOException e) {
                // ignore
            }
            outputStream = null;
        }

        Socket s = socket;
        if (s != null && !s.isClosed()) {
            try {
                s.close();
            } catch (IOException e) {
                // ignore
            }
            socket = null;
        }

        Thread t = readerThread;
        if (t != null) {
            t.interrupt();
            try {
                t.join(3000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            readerThread = null;
        }
    }

    /**
     * Schedule a reconnection attempt.
     */
    private void scheduleReconnect() {
        if (!running || reconnectInterval <= 0) {
            return;
        }
        ScheduledFuture<?> rj = reconnectJob;
        if (rj != null && !rj.isDone()) {
            return; // Already scheduled
        }
        reconnectJob = scheduler.schedule(() -> {
            if (running && !connected) {
                logger.debug("TCP reconnecting to {}:{}", host, port);
                connect();
            }
        }, reconnectInterval, TimeUnit.SECONDS);
    }

    /**
     * Send a string message over the TCP connection.
     */
    private void sendMessage(String message) {
        OutputStream os = outputStream;
        if (os == null || !connected) {
            logger.warn("Cannot send — TCP not connected to {}:{}", host, port);
            return;
        }

        try {
            byte[] data = message.getBytes(charset);
            os.write(data);
            os.flush();

            updateState(TcpUdpBindingConstants.CHANNEL_LAST_ACTIVITY, new DateTimeType(ZonedDateTime.now()));

            logger.debug("TCP TX → {}:{} ({} bytes): {}", host, port, data.length,
                    message.length() > 200 ? message.substring(0, 200) + "..." : message);

        } catch (IOException e) {
            logger.error("TCP send failed: {}", e.getMessage());
            handleDisconnect();
        }
    }

    /**
     * Read loop — runs in a dedicated thread, reads data from the TCP socket.
     */
    private void readLoop() {
        logger.debug("TCP reader thread started");

        try {
            Socket s = socket;
            if (s == null) {
                return;
            }

            BufferedReader reader = new BufferedReader(new InputStreamReader(s.getInputStream(), charset));

            String delimStr = delimiter;
            if (delimStr != null && delimStr.equals("\n")) {
                // Line-based reading (common case, use BufferedReader.readLine)
                readLines(reader);
            } else if (delimStr != null) {
                // Custom delimiter reading
                readWithDelimiter(reader, delimStr);
            } else {
                // Raw character reading — publish each read chunk
                readRaw(reader);
            }

        } catch (IOException e) {
            if (running) {
                logger.debug("TCP read loop error: {}", e.getMessage());
            }
        }

        if (running) {
            handleDisconnect();
        }
        logger.debug("TCP reader thread stopped");
    }

    /**
     * Read line-by-line (delimiter = \n).
     */
    private void readLines(BufferedReader reader) throws IOException {
        String line;
        while (running && (line = reader.readLine()) != null) {
            line = line.trim();
            if (!line.isEmpty()) {
                publishReceived(line);
            }
        }
    }

    /**
     * Read with a custom delimiter.
     */
    private void readWithDelimiter(BufferedReader reader, String delim) throws IOException {
        StringBuilder buffer = new StringBuilder();
        char[] cbuf = new char[1024];
        int read;

        while (running) {
            try {
                read = reader.read(cbuf);
            } catch (SocketTimeoutException e) {
                continue; // Check running flag and try again
            }

            if (read == -1) {
                break; // Connection closed
            }

            buffer.append(cbuf, 0, read);
            String buf = buffer.toString();
            int idx;
            while ((idx = buf.indexOf(delim)) >= 0) {
                String msg = buf.substring(0, idx).trim();
                buf = buf.substring(idx + delim.length());
                if (!msg.isEmpty()) {
                    publishReceived(msg);
                }
            }
            buffer.setLength(0);
            buffer.append(buf);

            // Safety: prevent unbounded buffer
            if (buffer.length() > 65536) {
                logger.warn("TCP buffer overflow (>64KB without delimiter), flushing");
                String flushed = buffer.toString().trim();
                buffer.setLength(0);
                if (!flushed.isEmpty()) {
                    publishReceived(flushed);
                }
            }
        }

        // Flush remaining
        String remaining = buffer.toString().trim();
        if (!remaining.isEmpty()) {
            publishReceived(remaining);
        }
    }

    /**
     * Read raw chunks — each read() call produces a message.
     */
    private void readRaw(BufferedReader reader) throws IOException {
        char[] cbuf = new char[4096];
        int read;

        while (running) {
            try {
                read = reader.read(cbuf);
            } catch (SocketTimeoutException e) {
                continue;
            }

            if (read == -1) {
                break;
            }

            String data = new String(cbuf, 0, read).trim();
            if (!data.isEmpty()) {
                publishReceived(data);
            }
        }
    }

    /**
     * Handle a disconnection event — update status and schedule reconnect.
     */
    private void handleDisconnect() {
        if (!connected) {
            return;
        }
        connected = false;
        updateState(TcpUdpBindingConstants.CHANNEL_CONNECTED, OnOffType.OFF);
        updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.COMMUNICATION_ERROR,
                "Connection to " + host + ":" + port + " lost");
        logger.warn("TCP connection to {}:{} lost — will reconnect in {}s", host, port, reconnectInterval);

        disconnect();
        scheduleReconnect();
    }

    /**
     * Publish a received message to the 'received' channel.
     */
    private void publishReceived(String message) {
        updateState(TcpUdpBindingConstants.CHANNEL_RECEIVED, new StringType(message));
        updateState(TcpUdpBindingConstants.CHANNEL_LAST_ACTIVITY, new DateTimeType(ZonedDateTime.now()));
    }
}
