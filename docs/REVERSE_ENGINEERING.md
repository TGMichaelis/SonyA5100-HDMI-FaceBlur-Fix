# Reverse Engineering Notes — Sony a5100 (ILCE-5100 v3.10) Clean HDMI Face Smoothing

## Target Environment
- **Model:** Sony ILCE-5100 (a5100), BIONZ X (CXD90014)
- **Firmware:** Official v3.10
- **Linux Kernel:** `3.0.27_nl-rt106 #1 SMP PREEMPT RT Fri Feb 19 01:52:50 JST 2016 armv7l`
- **Camera RTOS (`av-cam.bin`, `ORIL` magic):** Mapped at `VA 0x43541000` (`PA 0x83541000`, offset `PA = VA + 0x40000000`), compiled as Thumb-2 PIC.

---

## 1. Eliminating False Leads (`Stage_KKNR`)
Static analysis initially pointed to `Stage_KKNR` (`0x438a04c8` / `0x438a0508`, `sa_func_KKNR_*`, controlled by `LiroSeq+0x4fc` `SET_KKNR_LEVEL`). However, `Stage_KKNR` runs only during still capture (writing EXIF MakerNote metadata) and `kknr_level` was confirmed `0` in live RAM while the HDMI video blur was visibly active.

---

## 2. Live RAM Differential Analysis
Using live `/dev/mem` snapshots over Wi-Fi Telnet (via `OpenMemories: Tweak`) with a face in frame on Clean HDMI in Movie mode (Face Detection = OFF, Soft Skin Effect = OFF, Smile Shutter = OFF), we captured `LiroSeq` (`VA 0x43e67020`, `0x600` bytes) and APL face-info structures (`VA 0x43ed3f60`, `0xc0` bytes) across three states:

| State | HDMI Image | `LiroSeq+0x06c` (`cap_mode`) | `LiroSeq+0x4bc` (`face_det`) | `LiroSeq+0x4bd` (`face_det_on_internal`) | `0x43ed3f9a` (`face_num`) |
| :--- | :--- | :---: | :---: | :---: | :---: |
| **1. Movie Standby, 1.0× zoom** | **Skin blurred** | `0` | `0` | **`1`** | **`1`** (live face box at `0x43ed3f9c..0x43ed3fa4`) |
| **2. Movie Standby, 1.1× zoom** | **Sharp** | `0` | `0` | **`0`** | **`0`** |
| **3. Movie Recording, 1.0× zoom** | **Sharp** | `6` | `0` | **`0`** | **`0`** |

**Key observation:** Between State 1 (1.0× blurry) and State 2 (1.1× sharp), across the entire 1,536-byte `LiroSeq` parameter block, **literally only 1 single byte changed**: `+0x4bd` (`face_det_on_internal`, set by `SET_INTERNAL_FACE_DETECTION_MODE` @ `0x43787d56`) dropped from `1` to `0`.

---

## 3. Tracing the Video Face-Smoothing Consumer (`MARBLE: MOV`)
1. At `0x43ac73fa`, `av-cam.bin` checks `LiroSeq + 0x4bd` (`face_det_on_internal`). When `1`, `SequenceMonFace` runs face detection in the background regardless of the user menu setting (`+0x4bc`).
2. `0x438bf3bc..0x438bf3e8` writes `face_num` to `0x43ed3f9a` and up to 8 × 12-byte face boxes to `0x43ed3f9c..0x43ed3ffb` (base struct `0x43ed3f98`, size `0x74`).
3. `0x438bff88` (`GetAplFaceInfo`) copies those `0x74` bytes to its caller's stack buffer. Its **only caller** in `av-cam.bin` is `0x4385bbf0`, inside **`MARBLE: MOV`** (`0x4385bbb0..0x4385c95a`):

```asm
0x4385bbee: add      r0, sp, #0x24
0x4385bbf0: bl       #0x438bff88          ; GetAplFaceInfo(sp + 0x24)
0x4385bbf4: ldrb.w   r3, [sp, #0x94]
0x4385bbf8: ldrh.w   r0, [sp, #0x24]
0x4385bbfc: ldr      r1, [sp, #0x8c]      ; 23 99
0x4385bbfe: cmp      r3, #0x15            ; 15 2b
0x4385bc00: ldrb.w   sl, [sp, #0x26]      ; 9d f8 26 a0  <-- face_num -> sl (r10)
0x4385bc04: str      r0, [sp, #0x10]      ; 04 90
0x4385bc06: str      r1, [sp, #0x18]      ; 06 91
```

4. Down at `0x4385c58c..0x4385c958`, `MARBLE: MOV` maintains an 8-slot temporal face tracker at `0x43ed29ac` (`8 * 0x18` bytes) with smooth fade-in (`0x4385c5e8`) and fade-out (`0x4385c92a`), populates per-face smoothing regions/gains in `r4` (`[r4+0xbc]` = face count, `[r4+0xbe/0xce/0xde]` = coordinates, `[r4+0x76/0xac]` = gain), and submits `r4` via `bl #0x436baaac` at `0x4385c920`.

---

## 4. The Single-Instruction Patch (`VA 0x4385bc00`)
Replacing the single 4-byte-aligned Thumb-2 instruction at `0x4385bc00`:

| | Address | Raw Bytes | Little-Endian Word | Instruction |
| :--- | :--- | :--- | :--- | :--- |
| **Stock** | `0x4385bc00` | `9d f8 26 a0` | `0xa026f89d` | `ldrb.w sl, [sp, #0x26]` |
| **Patched** | `0x4385bc00` | `4f f0 00 0a` | `0x0a00f04f` | `mov.w  sl, #0` |

### Why patching `MARBLE: MOV` is superior to patching `face_det_on_internal`
- **No trampoline or code cave needed:** One atomic 32-bit word write inside `stop_machine()`, trivially reversible on `rmmod` with zero in-flight thread race conditions.
- **Clean fade-out on live load:** In both `[r3+0x548] != 0` (tracked fade) and `[r3+0x548] == 0` (direct copy) paths, `sl = 0` cleanly drains any active tracker slots to 0 and outputs `[r4 + 0xbc] = 0`.
- **Preserves Face AF / AE:** Background face detection and user-enabled **Face Detection / Face AF** continue to work normally while facial skin smoothing remains completely disabled.

---

## 5. Kernel ABI & Persistence on a5100 v3.10
Verified against unpacked `liro.ko`, `vmlinux.bin`, `bootin.elf`, `libosal_uipc.so`, `services.odex`, and live `/proc/kallsyms`:
- `vermagic`: `"3.0.27_nl-rt106 SMP preempt mod_unload ARMv7 "`
- `struct module` (`__this_module`): size `0x12c`, `name` @ `+0x00c`, `init_module` @ `+0x0bc`, `cleanup_module` @ `+0x124`
- Exported kernel symbols used: `stop_machine`, `cpu_cache` (`+0x10` = `v7_coherent_kern_range`), `printk`
- ARMv7 SMP cache coherency sequence inside `stop_machine()`:
  `str` → `dsb sy` → `cpu_cache->coherent_kern_range(0x4385bc00, 0x4385bc04)` → `mcr p15, 0, r0, c7, c1, 0` (`ICIALLUIS`) → `dsb sy` → `isb sy`
- Autostart IPC (`bootin.elf` UIPC via `libosal_uipc.so`): Queue `0x0094020a`, Command `0x00940005`
- WBI hibernation resume broadcast (battery pull recovery): `PackageManagerService.intent.action.ACTION_PACKAGE_LIST_ADDED` + `android.intent.action.BOOT_COMPLETED`
