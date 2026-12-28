# rea-osmo-mobile-3

Drive a DJI Osmo Mobile 3 from an Android app over Bluetooth. No DJI app, SDK or account. Kotlin, no dependencies.

```kotlin
val gimbal = OsmoMobile(context, "AA:BB:CC:DD:EE:FF") { gimbal -> show(gimbal.attitude) }

gimbal.open()                                 // connects, and reconnects by itself
gimbal.move(yaw = 20f)                        // keeps turning, degrees per second
gimbal.stop()
gimbal.turn(yaw = 15f, pitch = -5f, seconds = 1f)
gimbal.roll(Orientation.LANDSCAPE)            // flips the phone, leaves pan and tilt alone
gimbal.close()

gimbal.attitude   // pan, tilt, orientation; null while disconnected
gimbal.battery    // percent
gimbal.standby    // motors off

gimbal.smooth = true              // 40 packets a second and not 20
gimbal.beforeSend = { ... }       // a move() in here leaves at once, for motion that must be on time
```

Right and up are positive everywhere: in `move`, in `turn` and in `attitude`. Right is as seen by the front camera, and up is the screen leaning back.

Call it from the main thread. The app has to hold `BLUETOOTH_CONNECT` on Android 12 and up.

## Add it to a project

As a submodule, for now. It is not on Maven.

```sh
git submodule add https://github.com/akshatnerella/rea-osmo-mobile-3 osmo
```

```kotlin
// settings.gradle.kts
include(":osmo")
// app/build.gradle.kts
implementation(project(":osmo"))
```

The root project has to declare the `com.android.library` and `kotlin("android")` plugin versions. The gimbal's address shows up in any Bluetooth scanner app, under a name starting with `OM3` or `Osmo`.

## Good to know

- One controller at a time. Quit DJI Mimo, and disconnect any computer.
- In `standby` the gimbal still answers but ignores every command. Someone has to press M on the handle.
- Position reports come about once a second. Plan motion around that.
- Tested on one Osmo Mobile 3 (OF100) with an LG G8X on Android 12.
- DJI rates it for a phone of 200 ± 30 g, at most 9.5 mm thick. With 331 g on it, the motors gave up and the phone swung face down.
- Pan is not limited here. If a cable runs to the phone, keep count of the turns yourself.

## Build and test

JDK 21 and the Android SDK.

```sh
./gradlew testDebugUnitTest assembleRelease
```

The packets themselves are described in [docs/PROTOCOL.md](docs/PROTOCOL.md).

## Credits

Learned from [om-research](https://github.com/alkersan/om-research) (MIT) and [dji-firmware-tools](https://github.com/o-gs/dji-firmware-tools) (GPL-3.0), then checked on the real gimbal. The code here was written from scratch. MIT license. Not affiliated with DJI.
