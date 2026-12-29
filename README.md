# Camera
A deliberately simple offline Android camera, built from scratch using CameraX. Requests the highest available standard JPEG capture size supported by the device, without resizing, filters, or uploads. Photos go directly into DCIM/Classicfoo Camera via MediaStore. Preview remains live after each capture; a bounded capture queue accommodates quick successive taps. Flash Off/Auto/On where supported, front/rear change, tap focus, pinch zoom, orientation-aware JPEGs, volume-key shutter and recent-photo thumbnail. No network, location, microphone or storage permissions.

## Install
Add https://github.com/classicfoo/camera to Obtainium, or download app-debug.apk from the latest release. GitHub Actions builds and signs upgrades using a persistent debug key.

## Test on a phone
Grant camera permission; take three consecutive photos, check Gallery for uncropped original-size JPEGs, tap focus, pinch zoom and reset, switch rear/front, try flash, rotate the phone, lock/unlock and capture again. Multi-camera focal lengths and OEM-specific processing depend on device hardware support; not an OEM camera replacement.
