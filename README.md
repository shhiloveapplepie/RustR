# RustR

Android screen recorder built with Kotlin + Jetpack Compose and a Rust native core.

## Build without installing Android SDK/NDK locally

RustR uses GitHub Actions to build the APK in the cloud. Push to `main` or run the **Build Android APK** workflow manually. Download the APK from the workflow run's Artifacts section.

## Stack
- Kotlin + Jetpack Compose for Android UI and platform integration
- Rust + JNI for native core logic
- Android MediaProjection / MediaCodec are planned for the actual capture pipeline
- ARM64 (`arm64-v8a`) starter target

## Current status
This is the project foundation. The dashboard and JNI bridge are included, but screen capture, audio capture, and MP4 encoding are not implemented yet. The app does not claim to record until those components are added.

## Local build (optional)
Requires JDK 17, Android SDK/NDK, Rust, and cargo-ndk. See `.github/workflows/android.yml` for the cloud build steps.
