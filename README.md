# Yamaha SDL PoC

Minimal Kotlin Android proof-of-concept for testing whether a Yamaha SmartDeviceLink
head unit accepts a navigation app using Garmin's observed SDL app id:

```text
7a5f3f25-8b82-4e0f-a173-80aefee79897
```

The app registers as `AppHMIType.NAVIGATION`, starts SDL video streaming with
`RAW` + `H264`, and renders a moving diagnostic test pattern through
`SdlRemoteDisplay`.

## Build

Open this directory in Android Studio:

```text
/Users/klonk/Downloads/garmin-reverse/yamaha-sdl-poc
```

Then build/install the `app` module.

This project depends on Maven Central:

```gradle
implementation "com.smartdevicelink:sdl_android:5.8.0"
```

## Test

Use this only with a Yamaha/SDL unit you own or have explicit permission to test.

1. Install the app on the phone.
2. Launch `Garmin Navi Test`.
3. For Wi-Fi, enter the head-unit IP and tap `Start TCP`.
4. For accessory/router testing, tap `Start USB`.
5. Watch the in-app log for SDL manager start, video manager start, display
   capability, and remote display stream messages.

Expected stream parameters mirror the decompiled Garmin app:

```text
port: 12345 for TCP
video protocol: RAW
video codec: H264
density: 240
fps: 20
bitrate: 850000
i-frame interval: 10
resolution: DISPLAY capability, fallback 800x480
```

If registration or the NAV service is rejected, the likely blocker is Yamaha SDL
policy/whitelist behavior rather than the video encoder itself.
