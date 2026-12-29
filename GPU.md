# ALinux-Pro Mesa GPU path

ALinux-Pro uses [`lfdevs/mesa-for-android-container`](https://github.com/lfdevs/mesa-for-android-container)
as its Mesa source and release channel. The default bundle is the ARM64 Ubuntu
Noble asset selected in the Overview screen. Replace the URL with a release
that matches the device's Adreno/KGSL ABI when necessary.

## Root/chroot wiring

1. `su -c` is used for every privileged operation.
2. The launcher prepares `proc`, `sys`, `dev`, `tmp`, and `run` in
   `/data/local/alinux/rootfs`.
3. The Mesa bundle is extracted under `/opt/mesa`.
4. Existing `/dev/dri`, `/dev/kgsl-3d0`, `/dev/mali0`, and `/dev/mali` nodes are
   bind-mounted into the rootfs.
5. `/etc/profile.d/alinux-gpu.sh` sets library and DRI paths, selects a
   Freedreno/Turnip Vulkan ICD when one is present, and enables the KGSL
   Gallium defaults when `/dev/kgsl-3d0` exists.
6. Terminal, MCP, Harness, and the Anland producer run in the same chroot and
   share the Android kernel and network namespace.

Use `vulkaninfo`, `eglinfo`, or the compositor diagnostics inside the rootfs to
confirm the actual renderer. Installing a Mesa archive alone cannot guarantee
hardware acceleration because kernel driver permissions and userspace ABI must
match.

## Anland GPU/display chain

```text
Android Surface / SurfaceFlinger
        ↓
ALinux-Pro AnlandDisplayActivity + upstream Anland Android consumer
        ↓  Unix V3 socket, SCM_RIGHTS, dma-buf, eventfd/fence
anland-daemon (host root module)
        ↓  /data/local/tmp/display_daemon.sock -> /run/display.sock
Anland-enabled Wayland producer (patched Weston/KWin or supplied wrapper)
        ↓
Mesa Freedreno / Turnip
        ↓
/dev/dri/renderD* and /dev/kgsl-3d0
        ↓
KGSL / Adreno GPU
```

The Activity requests the physical phone mode `3168×1440 @ 120Hz` and reports
Android's selected `Display.Mode`. The producer canvas defaults to `3840×2160`
and is transformed by the Android viewport, so desktop coordinates stay
independent of the phone's visible area. Single-finger panning and pinch zoom
are handled by the viewport. Power saving, thermal policy, and display
scheduling can still reduce the effective refresh rate on a real handset.
