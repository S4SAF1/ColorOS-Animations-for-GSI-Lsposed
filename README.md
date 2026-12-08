# ColorOS Animations LSPosed Module

An Android LSPosed module that brings ColorOS-style nonlinear animations to AOSP/Pixel-based ROMs (Android 12–15):

- **Lock Screen Unlock Icon Cascade (Top -> Bottom)**: Home screen icons and widgets start scaled up (`1.60x` by default) above their resting positions and fly downward while shrinking to `1.0x` row by row.
- **Wallpaper Zoom Effect**: Smoothly zooms the wallpaper during lock screen unlock and Quick Settings panel expansion.
- **Quick Panel Spring & Stagger**: Adds nonlinear scaling on `QSContainerImpl`, top-to-bottom staggered tile pop-in, and tactile press bounce on `QSTileViewImpl`.
- **Home Screen Icon Bounce**: Adds tactile press-shrink and spring-back feedback on `BubbleTextView` icons.

## Build Instructions
1. Open this folder in **Android Studio** (AGP 8.5+, JDK 17).
2. Let Gradle sync (`https://api.xposed.info/` is already configured in `settings.gradle.kts`).
3. Build -> **Build Bundle(s) / APK(s) -> Build APK(s)**.
4. Install the generated APK on your rooted device.
5. Open **LSPosed Manager**, enable **ColorOS Animations**, and ensure **System UI** (`com.android.systemui`) and your **Launcher** (`com.google.android.apps.nexuslauncher` / `com.android.launcher3`) are checked in Scope.
6. Reboot your device. Use the **ColorOS Animations** app icon to customize scales, durations, and stagger delays.
