# Camera
A deliberately simple offline Android camera, built from scratch using CameraX. Requests the highest available standard JPEG capture size supported by the device, without resizing, filters, or uploads. Photos go directly into DCIM/Classicfoo Camera via MediaStore. Preview remains live after each capture; a bounded capture queue accommodates quick successive taps. Flash Off/Auto/On where supported, front/rear change, tap focus, pinch zoom, orientation-aware JPEGs, volume-key shutter and recent-photo thumbnail. Tap it to review the Camera-only roll, newest first; swipe left for older and right for newer photos, or use the labelled navigation buttons. Back resumes the viewfinder, and the grid icon opens the separate full-library app only when tapped. The viewer shows the capture date, supports pinch/double-tap zoom and a tap to hide controls, and offers share and safe Trash actions. On Android 10, Trash requires Classicfoo Gallery 0.1.9 or newer and uses its existing ten-day recovery bin; newer Android versions use the system Trash request. No permanent delete fallback. No network, location, microphone or storage permissions.

## Install
Add https://github.com/classicfoo/camera to Obtainium, or download app-debug.apk from the latest release. GitHub Actions builds and signs upgrades using a persistent debug key.

## Test on a phone
Grant camera permission; take three consecutive photos, check Gallery for uncropped original-size JPEGs, tap the thumbnail, swipe through the three photos, verify the position count and Back to camera, open Gallery from the roll, tap focus, pinch zoom and reset, switch rear/front, try flash, rotate the phone, lock/unlock and capture again. Multi-camera focal lengths and OEM-specific processing depend on device hardware support; not an OEM camera replacement.

## Icons
Interface icons are Lucide, adapted to Android vector drawables from the official lucide-icons/lucide repository (commit 3449ee2afce2965a33cfc4601446dc8572bb48d7). The bundled license is in app/src/main/assets/lucide-license.txt.
