# OpenHAB TCP/UDP Binding

> **Binding ID:** `tcpudp`
> **OpenHAB:** 5.x (built against 5.2.0-SNAPSHOT parent POM)  
> **openHAB 5.3:** not affected by the move to Jetty 12 / Jakarta EE 10 - the binding uses no Jetty and no servlet API, and it passes its tests against openHAB 5.3.0. The same JAR is expected to start on 5.3 unchanged, but this has not yet been confirmed on a live 5.3; reports welcome.
> **License:** EPL-2.0

A generic TCP/UDP network binding for **OpenHAB 5** that provides bidirectional text-based communication with any TCP or UDP device.

Designed as a modern replacement for the deprecated OpenHAB 2 TCP/UDP binding and custom Python bridge scripts. Supports per-packet UDP mode, IP source filtering, compound command sequences, and auto-reconnecting TCP clients.

## Features

- **UDP** — Send and/or receive datagrams, per-packet or delimiter-based framing
- **TCP** — Auto-reconnecting client with configurable timeout and delimiter
- **Compound commands** — Comma-separated command strings are split and sent with 500ms spacing (e.g. `KEY1,KEY2,KEY7,KEY5,KEYY`)
- **Source filtering** — Restrict UDP receive to specific IP addresses
- **Per-packet mode** — Each UDP datagram = one message (no delimiter needed)
- **Charset support** — UTF-8, ASCII, ISO-8859-1, etc.

## Thing Types

### UDP Connection (`tcpudp:udp`)

| Parameter | Type | Required | Default | Description |
|-----------|------|----------|---------|-------------|
| `host` | text | No | — | Remote host/IP (required for sending) |
| `port` | integer | No | — | Remote UDP port (required for sending) |
| `bindPort` | integer | No | — | Local port to listen on (required for receiving) |
| `bindAddress` | text | No | `0.0.0.0` | Local bind address |
| `charset` | text | No | `UTF-8` | Character encoding |
| `delimiter` | text | No | *(empty)* | Line delimiter (`\n`, `\r\n`, or empty = per-packet) |
| `allowedSources` | text | No | *(empty)* | Comma-separated allowed source IPs |

### TCP Client Connection (`tcpudp:tcp`)

| Parameter | Type | Required | Default | Description |
|-----------|------|----------|---------|-------------|
| `host` | text | **Yes** | — | Remote host/IP |
| `port` | integer | **Yes** | — | Remote TCP port |
| `charset` | text | No | `UTF-8` | Character encoding |
| `delimiter` | text | No | `\n` | Line delimiter (`\n`, `\r\n`, or empty = fixed buffer) |
| `reconnectInterval` | integer | No | `30` | Seconds between reconnect attempts (0 = disabled) |
| `connectTimeout` | integer | No | `10` | Connection timeout in seconds |

## Channels

Both thing types provide the same 4 channels:

| Channel ID | Type | Direction | Description |
|------------|------|-----------|-------------|
| `received` | String | Read | Last received message. Updated on each incoming message. |
| `send` | String | Write | Send a message. Commands are transmitted immediately; `\r`, `\n`, `\t` and `\\` are read as escapes (1.0.2). |
| `lastActivity` | DateTime | Read | Timestamp of last send or receive. |
| `connected` | Switch | Read | `ON` when socket is active, `OFF` when disconnected. |

## Installation

Copy the JAR to OpenHAB's addon folder:

```bash
sudo cp org.openhab.binding.tcpudp-5.2.0-SNAPSHOT.jar /usr/share/openhab/addons/
```

The binding loads automatically — no restart required.

## Example: Bidirectional UDP (Alarm Panel via Moxa NPort)

```java
// things/tcpudp.things
Thing tcpudp:udp:alarm "Alarm UDP" [
    host="10.0.0.30",
    port=9999,
    bindPort=9999,
    charset="ASCII"
]
```

```java
// items/Alarm.items
String  Alarm_Receive  { channel="tcpudp:udp:alarm:received" }
String  Alarm_Send     { channel="tcpudp:udp:alarm:send" }
```

## Example: Receive-only UDP with Source Filtering

```java
// things/tcpudp.things
Thing tcpudp:udp:sensor "Sensor UDP" [
    bindPort=9898,
    charset="ASCII",
    allowedSources="10.0.5.23"
]
```

## Example: TCP Client with Auto-Reconnect

```java
// things/tcpudp.things
Thing tcpudp:tcp:gateway "Gateway TCP" [
    host="192.168.1.50",
    port=4001,
    charset="UTF-8",
    delimiter="\n",
    reconnectInterval=30
]
```

**Line endings:** the `delimiter` only frames what is *received*. The `send` channel adds no terminator of its
own, so put it in the command when the device expects one. Since 1.0.2 the `send` channel reads the same
escapes as `delimiter`, so this works the same from a JS rule, a Blockly text block, a sitemap button or the UI:

| Typed | Sent |
|-------|------|
| `\r` | carriage return (CR) |
| `\n` | line feed (LF) |
| `\t` | tab |
| `\\` | one backslash |

```javascript
items.getItem('Receiver_Send').sendCommand('!VOL?\r');   // JS: already a real CR - sent as is
```

In Blockly, type `!VOL?\r` in a plain text block. (Before 1.0.2 a text block sent the backslash and the
`r` as two characters.) To check what goes out, `log:set DEBUG org.openhab.binding.tcpudp` and look for
`TCP TX → host:port (N bytes)`: `!VOL?` plus CR is 6 bytes.

Devices that stay silent until asked (AV receivers and the like) keep their connection: an idle socket is
not a lost connection (fixed in 1.0.1 for the default `\n` delimiter).

## Compound Command Sequences (UDP)

When a command string sent to a **UDP** thing contains commas, the binding automatically splits it and sends each part with a 500ms delay. This is essential for devices that require timed key sequences:

```javascript
// JS rule example — send a 4-digit PIN + confirm
items.getItem('Alarm_Send').sendCommand('KEY1,KEY2,KEY7,KEY5,KEYY');
// Sends: KEY1 → (500ms) → KEY2 → (500ms) → KEY7 → (500ms) → KEY5 → (500ms) → KEYY
```

## Building from Source

This binding is built within the [openhab-addons](https://github.com/openhab/openhab-addons) repository:

```bash
# Clone openhab-addons (if not already done)
git clone https://github.com/openhab/openhab-addons.git
cd openhab-addons

# Copy binding source into the addons tree
cp -r <this-repo>/src bundles/org.openhab.binding.tcpudp/
cp <this-repo>/pom.xml bundles/org.openhab.binding.tcpudp/

# Build
cd bundles/org.openhab.binding.tcpudp
mvn clean package -DskipTests -pl .

# Deploy
sudo cp target/org.openhab.binding.tcpudp-*.jar /usr/share/openhab/addons/
```

## Source Files

```
src/main/java/org/openhab/binding/tcpudp/internal/
├── TcpUdpBindingConstants.java   — Binding ID, thing types, channel IDs
├── TcpUdpHandlerFactory.java     — OSGi component, dispatches UDP/TCP handlers
├── UdpConnectionHandler.java     — UDP send/receive, per-packet mode, compound keys
└── TcpConnectionHandler.java     — TCP client, auto-reconnect, delimiter framing

src/main/resources/OH-INF/
├── addon/addon.xml               — Binding metadata
└── thing/thing-types.xml         — Thing types, channels, config parameters
```

## Production Use

This binding is used in production for:

- **[Texecom Alarm](https://github.com/Prinsessen/openhab-texecom-bridge)** — Bidirectional UDP to Texecom Premier Elite via Moxa NPort 5110A serial gateway
- **RFID Access Control** — Receive-only UDP from Metavert serial-to-ethernet RFID reader

## Author

- **Nanna Agesen** — [Nanna@agesen.dk](mailto:Nanna@agesen.dk)
- **Agesen EL-Teknik** — [@Prinsessen](https://github.com/Prinsessen)

## License

[Eclipse Public License 2.0](LICENSE)
