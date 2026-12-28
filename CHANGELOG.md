# Changelog

## 2.0.0 (2026-12-28)

- **Changed:** positive pitch in `move` now goes up, like in `turn` and `attitude`. It went down before. If you use `move` with a pitch, turn its sign around
- `smooth`: 40 packets a second and not 20, over a faster Bluetooth connection
- `beforeSend`: called right before each packet, for motion that has to be on time

## 1.0.0 (2026-12-26)

First release: speed, relative angle and portrait/landscape commands, position, battery and standby reports, automatic reconnect.
