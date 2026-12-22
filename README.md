# RustR

Android screen recorder using Kotlin + Jetpack Compose, Android MediaProjection / MediaCodec, and a Rust JNI configuration core.

## Features in this build
- User-consented screen capture through MediaProjection.
- Hardware H.264 video encoding and MP4 muxing.
- AAC audio capture with selectable source: internal audio, microphone, both (mixed), or none.
- Resolution presets: 360p, 480p, 720p, 1080p.
- Frame rates: 30, 45, 60 FPS.
- Video bitrates: 4, 8, 10, 12 Mbps.
- Foreground notification with a Stop action.
- Rust JNI validation for recording configuration.

## Platform notes
- Minimum Android version: Android 8.0 (API 26).
- Internal audio capture requires Android 10 (API 29) or newer and is limited by Android playback-capture policy and the source app's capture settings.
- Microphone and playback capture require runtime audio permission.
- Output is written to the app-specific Movies directory. It is not yet exported to the public Gallery automatically.
- ARM64 (arm64-v8a) is the current native build target.

## Cloud build
No Android SDK/NDK is needed on the development device. Push to main or run Build Android APK in GitHub Actions, then download RustR-debug-apk from the successful run's Artifacts section.

## Current status
This is an early recording-engine implementation. The capture and encoding pipeline is wired, but device testing is still required for encoder compatibility, audio routing, synchronization, and long-session stability. Do not treat the first APK as production-ready until those tests pass.
