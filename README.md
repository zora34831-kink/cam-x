# CAM X

CAM X is an Android camera app built with Kotlin, Jetpack Compose and CameraX.

## Included in the first build
- Live camera preview
- High-quality JPEG capture
- FHD video recording (with automatic fallback on supported devices)
- Live Photo workflow: still photo plus a short companion video
- 0.6x / 1x / 2x zoom controls, limited by the camera's reported zoom range
- Liquid-glass inspired controls and developer/app information sheet
- Stabilization request on the camera preview when supported by the device

## Build
The GitHub Actions workflow builds a debug APK with JDK 17 and Gradle 8.9.

APK artifact: `CAM-X-APK`.

Output path: `app/build/outputs/apk/debug/app-debug.apk`.

## Device compatibility
Ultra-wide zoom, video stabilization, recording quality and audio depend on device hardware and Android camera support. The app does not fabricate unsupported camera capabilities.
