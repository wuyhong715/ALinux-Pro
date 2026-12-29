# ALinux-Pro Anland display path

ALinux-Pro requests the target Android display mode from `SurfaceFlinger` and
starts the Linux side only after its hardware-accelerated `SurfaceView` exists.
The physical phone viewport targets `3168×1440 @ 120Hz`. The Linux desktop is a
separate virtual canvas, `3840×2160` by default, so it can extend beyond the
phone edges. The Activity keeps the physical display mode selected by
`Display.Mode`, requests the same frame rate with `Surface.setFrameRate`, and
reports the actual mode when Android chooses a fallback.

The Android viewport applies scale and translation to the virtual desktop
surface. A single finger pans the canvas, a two-finger gesture zooms around its
focus point, and a double tap restores 100% centered view. The surface buffer
and Wayland output remain at virtual-desktop dimensions while the phone display
continues to run at its physical mode.

## Runtime contract

The runtime follows the upstream [SuperTurtleDev/anland](https://github.com/SuperTurtleDev/anland)
chroot layout and its Anland Display Protocol V3. The daemon socket is created
by the Anland Android/root module at:

```text
/data/local/tmp/display_daemon.sock
```

Before launching a producer, ALinux-Pro performs the equivalent of the upstream
chroot setup and bind-mounts that socket into the rootfs:

```text
/data/local/tmp/display_daemon.sock -> /run/display.sock
```

The producer receives:

```text
ANLAND=1
ANLAND_SOCKET=/run/display.sock
ANLAND_DRM_DEVICE=/dev/dri/<render node>
```

The V3 implementation uses Unix socket file-descriptor passing (`SCM_RIGHTS`),
dma-buf handles, eventfd/fence synchronization, and shared memory for control
messages. The Android consumer owns the `ANativeWindow` buffers and the
SurfaceFlinger queue. The producer renders into the consumer-provided buffers.

## Producer requirement

The rootfs must contain one of the following from a matching Anland build.

- `/usr/local/bin/start-anland`
- `/usr/local/sbin/start-anland`
- `/opt/anland/startup.sh`
- `/etc/alinux/anland-producer.sh`
- Weston with an installed `backend-anland.so` or `anland-backend.so`
- Patched KWin whose help output advertises Anland support

A stock Weston headless backend or an unpatched KWin is deliberately rejected.
Those programs render a separate Wayland target and do not implement the Anland
V3 consumer handshake. Producer output is logged under
`/tmp/alinux-gui/` inside the rootfs.

## Required components outside this APK

ALinux-Pro contains the Android mode selector, root/chroot orchestration, and
configuration generation. It does not vendor the upstream native Android
consumer or the Magisk daemon module. A complete device deployment therefore
needs:

1. The upstream Anland Android consumer APK/native library for the selected
   protocol version.
2. The matching `anland-daemon` root module, with
   `/data/local/tmp/display_daemon.sock` available.
3. A patched Anland producer in the rootfs.
4. Mesa Freedreno/Turnip userspace and accessible Adreno KGSL/DRM nodes.

Without those pieces the launcher reports a diagnostic error instead of
claiming that a dma-buf path is active. This workspace has no rooted Android
handset, so SurfaceFlinger scheduling, fd exchange, fences, and 120 Hz pacing
remain to be verified on the target device.
