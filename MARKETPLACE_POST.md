| Key | Value |
|----|----|
| uid | tcpudp |
| type | binding |
| author | Nanna Agesen |
| version range | \[5.0.0;6.0.0) |
| download | [org.openhab.binding.tcpudp-1.0.2.jar](https://github.com/Prinsessen/openhab-tcpudp-binding/releases/download/v1.0.2/org.openhab.binding.tcpudp-1.0.2.jar) |

# TCP/UDP Binding

A generic TCP/UDP network binding for openHAB that provides bidirectional text-based communication with any TCP or UDP device.

Designed as a modern replacement for the deprecated openHAB 2 TCP/UDP binding, it supports per-packet UDP mode, IP source filtering, compound command sequences, and auto-reconnecting TCP clients.

## What is new in 1.0.2

* **`\r`, `\n` and `\t` in a command are sent as CR, LF and tab**, the same escapes the `delimiter` parameter already reads. A Blockly text block or a UI/sitemap command `!VOL?\r` used to reach the device as a backslash and an `r`. Commands from JS rules (`'!VOL?\r'`, already a real CR) are sent as before; `\\` sends one backslash. Thanks again to Asher Waldfogel (Lyngdorf).
* New tests for TCP and UDP sending, including the unchanged UDP compound key sequence.

## What is new in 1.0.1

* **TCP: quiet devices stay connected.** With the default delimiter `\n`, a device that sent nothing for 2 seconds was reported `OFFLINE (COMMUNICATION_ERROR): Connection to <host>:<port> lost` and reconnected every `reconnectInterval` (30 s). AV receivers and other devices that only answer when asked were affected. The TCP reader now treats its internal read timeout as "no data yet" for every delimiter. Thanks to Asher Waldfogel for the report (Lyngdorf AV receiver, port 84).
* **First JUnit test** (`TcpConnectionHandlerTest`): a local TCP peer that accepts and stays silent must leave the thing `ONLINE`. It fails on 1.0.0 and passes on 1.0.1.
* **README:** the `send` channel adds no line terminator, so include `\r` or `\n` yourself (e.g. `'!VOL?\r'`). Compound comma sequences apply to UDP things.

## Supported Things

* **UDP Connection (`tcpudp:udp`):** For connectionless communication. Supports per-packet or delimiter-based framing and source IP filtering.
* **TCP Client Connection (`tcpudp:tcp`):** For persistent stream-based communication. Supports auto-reconnect and configurable timeouts.

## Features

* **Compound Commands (UDP):** Comma-separated command strings (e.g. `KEY1,KEY2,ENTER`) are automatically split and sent with 500 ms spacing.
* **Source Filtering:** Restrict UDP receive to specific IP addresses.
* **Per-packet mode:** Each UDP datagram = one message (no delimiter needed).
* **Status Monitoring:** Includes `connected` and `lastActivity` channels.

## Requirements

* openHAB 5.x. Built against 5.2. **openHAB 5.3:** the binding uses no Jetty and no servlet API and builds against openHAB 5.3; it is expected to start there unchanged, but this has not yet been confirmed on a live 5.3 - reports welcome.

## Configuration

Please refer to the [README](https://github.com/Prinsessen/openhab-tcpudp-binding/blob/main/README.md) for detailed parameters for both TCP and UDP Thing types.

## Installation

Download the JAR above and place it in `/usr/share/openhab/addons/` (or `$OPENHAB_ADDONS`). openHAB picks it up automatically. When upgrading, remove the old `org.openhab.binding.tcpudp-*.jar` first.

## Changelog

See [CHANGELOG.md](https://github.com/Prinsessen/openhab-tcpudp-binding/blob/main/CHANGELOG.md).

## Links

* Release 1.0.2: https://github.com/Prinsessen/openhab-tcpudp-binding/releases/tag/v1.0.2
* Direct download: https://github.com/Prinsessen/openhab-tcpudp-binding/releases/download/v1.0.2/org.openhab.binding.tcpudp-1.0.2.jar
* Source and README: https://github.com/Prinsessen/openhab-tcpudp-binding
* Changelog: https://github.com/Prinsessen/openhab-tcpudp-binding/blob/main/CHANGELOG.md
* Issues: https://github.com/Prinsessen/openhab-tcpudp-binding/issues
