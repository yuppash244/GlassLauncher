GLASS LAUNCHER — LIQUID GLASS REDESIGN PATCH

Files in this patch:
- app/src/main/java/com/glass/launcher/MainActivity.java
- app/src/main/AndroidManifest.xml

This is an overlay patch for the current GlassLauncher repository. Copy these two files into the matching paths in your project, replacing the existing files.

Redesigned UI:
- Deep animated blue / indigo / teal ambient wallpaper
- Layered translucent glass cards with bright edges and rounded corners
- Large live clock and date widget
- Minimal battery capsule
- Frosted search field and four-column app grid
- Four-app dock with pin / unpin via long press
- Animated control center with flashlight, Wi-Fi settings, Bluetooth, display, system settings, media playback, and volume
- App info and uninstall actions retained
- Spring-like press feedback and entrance transitions

Compatibility:
- Java Android project, minSdk 28, compileSdk 35.
- The blur is a lightweight visual simulation using translucent layers and ambient gradients. It does not claim true system backdrop blur on Android 10.
- Camera permission is requested only when the user taps Flashlight.

Build:
Run your existing GitHub Actions workflow after copying the patch.
