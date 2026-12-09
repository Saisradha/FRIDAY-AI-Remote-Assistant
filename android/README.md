# Android companion

Android 12 (API 31) or later. Voice requires a compatible Android on-device speech service and an offline English (India) model. If voice is unavailable, type the command. The app never sends speech to the cloud, runs a command without tapping Send, or saves your pairing code.

## Build

Open this folder in Android Studio and build the debug APK with JDK 17+, SDK Platform 36 and Gradle 8.11.1. There are no app runtime libraries. On Windows, with SDK Build-Tools 36.0.0 installed, you can use `powershell -ExecutionPolicy Bypass -File .\Build-Android.ps1` to build locally from SDK tools without Gradle or fetching dependencies. This produces a local debug-signed APK under `build\standalone`. Use only a build you trust; do not install it on someone else's phone.
