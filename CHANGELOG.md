# Changelog

## 1.0.2 (2026-12-03)

### Fixed
- **`send` channel: a typed `\r` / `\n` / `\t` is now sent as CR / LF / tab**, the same escapes the
  `delimiter` parameter has always read. A Blockly text block, sitemap button or UI command `!VOL?\r`
  reached the device as a backslash and an `r` (7 bytes); the device ignored it. A command from a JS rule
  (`'!VOL?\r'`, already a real CR) is sent exactly as before. `\\` sends one backslash. On UDP each part of
  a compound comma sequence is read the same way; a plain sequence such as `KEY1,KEY2,KEYY` is unchanged.
  Reported on the openHAB community by Asher Waldfogel (Lyngdorf AV receiver).
- Tests: three new TCP cases (typed CR sent as CR, real CR unchanged, `\\` stays a backslash) and a new
  `UdpConnectionHandlerTest` (typed CR, compound parts, the Texecom key sequence unchanged). The typed-escape
  cases fail on 1.0.1.

### Note
- If you ever sent a literal backslash followed by `r`, `n`, `t` or `\\` on purpose, write `\\` for the backslash.

## 1.0.1 (2026-12-02)

### Fixed
- **TCP: a quiet device was reported lost every 2 seconds with the default `\n` delimiter.** The TCP
  reader uses a 2 s socket read timeout so it can notice when the thing is disposed. With `\n` it read
  with `BufferedReader.readLine()`, which let that timeout through as an error: a device that sent nothing
  for 2 s (e.g. an AV receiver that only answers when asked) went `ONLINE` -> `OFFLINE (COMMUNICATION_ERROR):
  Connection to <host>:<port> lost` and reconnected every `reconnectInterval`. `\n` now uses the same
  framing as the other delimiters, where a timeout simply means "no data yet". Reported on the openHAB
  community by Asher Waldfogel (Lyngdorf AV receiver, port 84).
- New JUnit test `TcpConnectionHandlerTest`: a local TCP peer that accepts and stays silent must leave the
  thing `ONLINE` (fails on 1.0.0), and lines sent after a silent spell arrive split and trimmed.

### Documentation
- README: the `send` channel adds no line terminator (include `\r` / `\n` yourself); compound
  comma sequences apply to UDP things.

## 1.0.0 (2026-03-08)

- Initial release: UDP (per-packet or delimiter framing, source filtering, compound key sequences) and an
  auto-reconnecting TCP client.
