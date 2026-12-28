# Osmo Mobile 3 protocol

What this library uses, as seen on one Osmo Mobile 3 (OF100) over Bluetooth LE.

DUML packets on service `FFF0`, written whole to `FFF5`, reports on `FFF4`.

| Command (set `04`) | Payload |
|---|---|
| `0C` speed | yaw, roll, pitch (int16, 0.1°/s), `80`, time (0.1 s). Roll is ignored |
| `14` angle | yaw, roll, pitch (int16, 0.1°), `04` for relative, time (0.1 s) |
| `3A` orientation | int16, 0.1°: 0 landscape, 900 portrait |

| Report | Payload offsets |
|---|---|
| `04/05` attitude | int16 0.1°: 8 pan motor (opposite sign to yaw), 20 tilt motor, 22 roll motor |
| `04/27` status | 1: `04` motors protected; 4: `01` standby |
| `05/06` battery | 0: percent |

CRC16 covers the whole packet **including the header**, reflected `0x1021`, start `0x3692`. Some projects start from `0xDF0C` after the header, which is only right for 21-byte packets.

On Android, a phone that already holds the link announces the packet size unasked. Requesting it again collides with the next step and hangs the subscription.

## Packet

| Bytes | |
|---|---|
| 0 | `55` |
| 1 | length of the whole packet |
| 2 | `04`, version |
| 3 | CRC8 of bytes 0 to 2, reflected poly `8C`, start `77` |
| 4, 5 | sender, receiver. App to gimbal: `02 04` |
| 6, 7 | sequence number |
| 8 | type, `00` here |
| 9, 10 | command set, command |
| 11 on | payload, little endian |
| last 2 | CRC16, little endian |

Examples:

| | |
|---|---|
| turn to landscape | `55 0F 04 A2 02 04 01 00 00 04 3A 00 00 F0 91` |
| 15° right within 1 s | `55 15 04 A9 02 04 01 00 00 04 14 96 00 00 00 00 00 04 0A F5 A6` |
| status report, in standby | `55 12 04 C7 04 02 08 15 00 04 27 00 04 30 00 01 C0 72` |

## Seen on the real thing

- Position, battery and status reports arrive about once a second.
- Signs: yaw is positive to the right in both commands. Pitch is positive **down** in the speed command `0C`, but positive **up** in the angle command `14` and in the tilt report. The library turns the first one around, so up is positive everywhere.
- In standby, writes succeed and nothing moves. `04/0D` and `04/4C` with `02 00` did not wake it. The M button does.
- The "motors protected" bit was set while the gimbal was overloaded and in standby, and cleared later. What exactly sets it is not known.
