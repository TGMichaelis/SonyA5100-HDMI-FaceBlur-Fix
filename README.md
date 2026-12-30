# Sony a5100 Clean HDMI Face-Smoothing Fix

A safe, **100% RAM-only** fix for the well-known **Sony Alpha a5100 (ILCE-5100) v3.10** bug where Clean HDMI output in Movie Standby mode applies an unwanted skin-smoothing / beauty filter to faces — even when **Soft Skin Effect**, **Face Detection**, and **Smile Shutter** are all turned **OFF**.

![Before and After 100% crop in 1.0x Clean HDMI Standby](docs/before_after.png)
*100% crop from a 1080p Clean HDMI capture in Movie Standby (1.0× zoom, Face Detection OFF, Soft Skin OFF). Stock firmware blurs facial skin into plastic while keeping eyes/hair sharp; the patch restores natural skin texture.*

### What this fixes
- **Eliminates facial skin blurring at 1.0× zoom in Clean HDMI standby** without needing the 1.1× Clear Image Zoom crop or recording-to-SD workarounds.
- **Bonus:** You can now even enable **Face Detection / Face AF = ON** for sharp webcam autofocus without triggering facial skin smoothing!
- **Automatic on startup:** Survives both normal power switch OFF/ON (Suspend-to-RAM) and full battery pulls / AC dummy-battery power loss (via PlayMemories `BootReceiver` on WBI resume).
- **100% RAM-only & non-destructive:** Never writes to or reflashes any read-only firmware partition. Uninstalling the app or clicking **Disable (Stock)** restores 100% stock behavior immediately.

> **Supported hardware & firmware:** Sony **ILCE-5100 (a5100)** running official firmware **v3.10** (kernel `3.0.27_nl-rt106`). The module verifies exact `ORIL` header + instruction signatures before patching a single byte, and safely aborts (`-EINVAL`) on any unsupported model or firmware version.

---

## Quick Installation (No Coding Required)

1. Download **`A5100-NoFaceSmooth.apk`** from the [Releases page](https://github.com/TGMichaelis/SonyA5100-HDMI-FaceBlur-Fix/releases) (or [`release/A5100-NoFaceSmooth.apk`](release/A5100-NoFaceSmooth.apk)).
2. Download **[Sony-PMCA-RE (pmca-gui)](https://github.com/ma1co/Sony-PMCA-RE/releases)** for Windows / macOS / Linux.
3. On your Sony a5100:
   - Unplug the HDMI cable (Sony cameras stay out of USB Mass Storage while HDMI is plugged in).
   - Set **Menu → Setup → USB Connection → Mass Storage** and connect the camera to your PC via USB.
   - Open `pmca-gui` → **Install app** → **Select an apk** → choose `A5100-NoFaceSmooth.apk` → **Install**.
4. Disconnect USB, plug HDMI back in, and on the camera open **Application List → A5100 HDMI Fix**:
   - Press **Apply Fix** (status turns green: `STATUS: ACTIVE`).
   - Confirm **AutoStart: ON** and press **Exit** (`MENU`).

![A5100 HDMI Fix companion app running on Sony a5100](docs/app_screen.jpg)

That's it! From now on, even if you pull the battery or cut power to a dummy battery, the fix automatically re-applies within a few seconds of turning the camera on.

---

## How to Disable or Uninstall

- **Temporary toggle:** Open **Application List → A5100 HDMI Fix** → press **Disable (Stock)** to immediately unload the kernel module and restore the stock instruction in RAM, or toggle **AutoStart: OFF**.
- **Complete removal:** Delete **A5100 HDMI Fix** from the camera's **Application Management** menu and power-cycle (pull battery). Nothing remains modified in firmware.

---

## How It Works (Short Summary)

Through live RAM diffing across three states (`1.0× Standby [blurry]`, `1.1× Standby [sharp]`, `1.0× Recording [sharp]`) and static Thumb-2 disassembly of `av-cam.bin` (a5100 v3.10):

1. Even with user Face Detection (`LiroSeq+0x4bc = 0`) and Soft Skin Effect (`+0x4fc = 0`) disabled, Movie Standby at `1.0×` keeps an internal flag **`face_det_on_internal`** (`LiroSeq+0x4bd`) set to `1`. Both `1.1×` digital zoom and Movie Recording reset `+0x4bd` from `1 → 0`.
2. While `+0x4bd = 1`, background face boxes are copied to `0x43ed3f9a` and consumed exclusively by **`MARBLE: MOV`** (`0x4385bbb0..0x4385c95a`), which drives real-time per-face skin smoothing in the video pipeline.
3. The tiny 2.2 KB kernel module **`a5100_nofacesmooth.ko`** atomically patches **a single 4-byte Thumb-2 instruction** inside `av-cam.bin` (using Linux `stop_machine()` + ARMv7 `coherent_kern_range` + broadcast `ICIALLUIS`):
   - Address: `VA 0x4385bc00` (`PA 0x8385bc00`)
   - Stock:   `9d f8 26 a0` → `ldrb.w sl, [sp, #0x26]` (loads detected face count)
   - Patched: `4f f0 00 0a` → `mov.w  sl, #0` (always feeds 0 faces to the smoothing filter)
4. **`A5100-NoFaceSmooth.apk`** (Android 2.3.7 API 10) bundles `a5100_nofacesmooth.ko` + `autorun.sh` (with a 3-second real-NAND boot-loop dead-man guard) and triggers it as root via Sony's `bootin.elf` UIPC bridge (`libosal_uipc.so`) on boot / WBI hibernation resume.

For the full reverse-engineering breakdown, addresses, and disassembly notes, see [`docs/REVERSE_ENGINEERING.md`](docs/REVERSE_ENGINEERING.md).

---

## Building from Source

### 1. Kernel module (`a5100_nofacesmooth.ko`)
Requires Python 3 (and optionally `capstone` + `pyelftools` for offline disassembly & ELF verification):
```bash
python3 src/ko/build_ko.py
```

### 2. Autostart APK (`A5100-NoFaceSmooth.apk`)
Built inside an Ubuntu 24.04 Docker container (`binutils-arm-linux-gnueabi`, `openjdk-17-jdk-headless`, `aapt`, `dalvik-exchange`, `zipalign`, `apksigner`):
```bash
docker run --rm -v "$(pwd):/work" ubuntu:24.04 bash /work/src/apk/build_in_docker.sh
```
*(You can provide `FW_RES=/path/to/framework-res.apk` or `android.jar`; otherwise the script falls back to the container's `android-sdk` platform jar if installed.)*

---

## Credits & Acknowledgments

- **[ma1co/fwtool.py](https://github.com/ma1co/fwtool.py)** — firmware decryption & unpacking tool.
- **[ma1co/Sony-PMCA-RE](https://github.com/ma1co/Sony-PMCA-RE)** — USB PlayMemories Camera App installer.
- **[ma1co/OpenMemories-Tweak](https://github.com/ma1co/OpenMemories-Tweak)** — Telnet/ADB access on camera and pioneering work on Sony's `bootin.elf` UIPC interface.
- **[vasilylun/SonyA6000-MinSS-mod](https://github.com/vasilylun/SonyA6000-MinSS-mod)** — reference architecture for safe ARMv7 `stop_machine()` RAM kernel modules and persistent Android 2.3.7 WBI-resume autostart APKs on CXD90014 Sony Alpha cameras.

## Disclaimer

This mod is provided "as is", without warranty of any kind. While it is strictly RAM-only and verified on real Sony ILCE-5100 v3.10 hardware, use it at your own risk.
