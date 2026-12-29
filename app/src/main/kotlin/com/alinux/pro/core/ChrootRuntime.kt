package com.alinux.pro.core

import android.content.Context
import android.opengl.GLES20
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Rootfs lifecycle and command execution for the Android host. */
class ChrootRuntime(private val context: Context, private val rootShell: RootShell = RootShell()) {
  companion object {
    const val DEFAULT_ROOTFS = "/data/local/alinux/rootfs"
    const val DEFAULT_HARNESS_PORT = 8089
    const val MESA_SOURCE = "https://github.com/lfdevs/mesa-for-android-container.git"
    const val MESA_BRANCH = "test/panvk-kbase-26.3.1"
    const val DEFAULT_MESA_BUNDLE = "https://github.com/lfdevs/mesa-for-android-container/releases/download/mesa-27.0.0-devel-20261129-r2/mesa-for-android-container_27.0.0-devel-20261129-r2_ubuntu_noble_arm64.tar.gz"
  }

  data class Status(
    val rootAvailable: Boolean = false,
    val chrootReady: Boolean = false,
    val mesaReady: Boolean = false,
    val gpuDriver: String = "检测中",
    val rootfs: String = DEFAULT_ROOTFS,
    val detail: String = "尚未检测"
  )

  suspend fun inspect(rootfs: String = DEFAULT_ROOTFS): Status {
    val root = rootShell.isRootAvailable()
    if (!root) return Status(detail = "未获得 root。请先在 Magisk 或其他 root 管理器中授权 ALinux-Pro。", rootfs = rootfs)
    val rootfsReady = rootShell.execute("test -x ${rootShell.quote(rootfs + "/bin/sh")}").isSuccess
    val mesaReady = rootShell.execute("test -f ${rootShell.quote(rootfs + "/etc/profile.d/alinux-gpu.sh")} && find ${rootShell.quote(rootfs + "/usr/lib")} -type f -name 'libvulkan*' -print -quit | grep -q .").isSuccess
    val gpu = withContext(Dispatchers.Default) {
      runCatching { GLES20.glGetString(GLES20.GL_RENDERER).orEmpty() }.getOrDefault("").ifBlank { "Android GLES" }
    }
    val props = rootShell.execute("getprop ro.hardware.egl; getprop ro.hardware.vulkan").output
      .lineSequence().filter { it.isNotBlank() }.joinToString(" / ")
    val gpuLabel = listOf(gpu, props).filter { it.isNotBlank() }.joinToString(" · ").take(96)
    return Status(
      rootAvailable = true,
      chrootReady = rootfsReady,
      mesaReady = mesaReady,
      gpuDriver = gpuLabel.ifBlank { "EGL/Vulkan 驱动已可查询" },
      rootfs = rootfs,
      detail = when {
        mesaReady && rootfsReady -> "rootfs 与 Mesa GPU 用户空间已就绪"
        rootfsReady -> "rootfs 已就绪，点击准备 chroot 以启用 Mesa GPU 通道"
        else -> "root 已授权，等待部署 rootfs"
      }
    )
  }

  suspend fun prepare(rootfs: String = DEFAULT_ROOTFS): RootShell.Result {
    val q = rootShell.quote(rootfs)
    val command = """
      set -e
      mkdir -p $q/proc $q/sys $q/dev $q/tmp $q/run $q/etc/profile.d
      mountpoint -q $q/proc || mount -t proc proc $q/proc || true
      mountpoint -q $q/sys || mount --rbind /sys $q/sys || true
      mountpoint -q $q/dev || mount --rbind /dev $q/dev || true
      chmod 1777 $q/tmp || true
      test -x $q/bin/sh
    """.trimIndent()
    return rootShell.execute(command)
  }

  /**
   * Wires the device GPU nodes into the chroot and configures Mesa's Android userspace.
   * The Mesa libraries themselves are intentionally supplied by the selected rootfs image.
   */
  suspend fun enableMesaGpu(rootfs: String = DEFAULT_ROOTFS): RootShell.Result {
    val q = rootShell.quote(rootfs)
    val profile = """
      # ALinux-Pro Mesa bridge, source: $MESA_SOURCE ($MESA_BRANCH)
      export LD_LIBRARY_PATH=/opt/mesa/lib:/opt/mesa/lib64:/usr/lib:/usr/lib64:${'$'}{LD_LIBRARY_PATH:-}
      export LIBGL_DRIVERS_PATH=/opt/mesa/lib/dri:/opt/mesa/lib64/dri
      export MESA_LOADER_DRIVER_OVERRIDE=${'$'}{MESA_LOADER_DRIVER_OVERRIDE:-}
      export MESA_VK_WSI_PRESENT_MODE=${'$'}{MESA_VK_WSI_PRESENT_MODE:-fifo}
      if [ -e /dev/kgsl-3d0 ]; then
        export GALLIUM_DRIVER=${'$'}{GALLIUM_DRIVER:-kgsl}
        export FD_FORCE_KGSL=${'$'}{FD_FORCE_KGSL:-1}
      fi
      if [ -z "${'$'}{VK_ICD_FILENAMES:-}" ]; then
        for icd in \
          /opt/mesa/share/vulkan/icd.d/freedreno_icd*.json \
          /opt/mesa/share/vulkan/icd.d/turnip_icd*.json \
          /opt/mesa/share/vulkan/icd.d/*.json \
          /usr/share/vulkan/icd.d/freedreno_icd*.json \
          /usr/share/vulkan/icd.d/turnip_icd*.json \
          /usr/share/vulkan/icd.d/*.json; do
          if [ -f "${'$'}icd" ]; then export VK_ICD_FILENAMES="${'$'}icd"; break; fi
        done
      fi
    """.trimIndent()
    val qProfile = rootShell.quote(profile)
    val command = """
      set -e
      mkdir -p $q/opt/mesa $q/etc/profile.d
      for node in /dev/dri /dev/kgsl-3d0 /dev/mali0 /dev/mali; do
        if [ -e "${'$'}node" ]; then
          target=$q${'$'}node
          if [ -d "${'$'}node" ]; then
            mkdir -p "${'$'}target"
            mountpoint -q "${'$'}target" || mount --rbind "${'$'}node" "${'$'}target" || true
          else
            mkdir -p "$(dirname "${'$'}target")" 2>/dev/null || true
            [ -e "${'$'}target" ] || : > "${'$'}target"
            mountpoint -q "${'$'}target" || mount --bind "${'$'}node" "${'$'}target" || true
          fi
        fi
      done
      printf %s $qProfile > $q/etc/profile.d/alinux-gpu.sh
      chmod 755 $q/etc/profile.d/alinux-gpu.sh
      if [ -d $q/opt/mesa ]; then echo "Mesa bridge configured from $MESA_SOURCE#$MESA_BRANCH"; fi
    """.trimIndent()
    return rootShell.execute(command)
  }

  suspend fun installMesaBundle(url: String = DEFAULT_MESA_BUNDLE, rootfs: String = DEFAULT_ROOTFS): RootShell.Result {
    if (!url.startsWith("https://") && !url.startsWith("http://")) {
      return RootShell.Result(2, "Mesa bundle 地址必须以 http:// 或 https:// 开头")
    }
    val qRoot = rootShell.quote(rootfs)
    val qUrl = rootShell.quote(url)
    val qArchive = rootShell.quote("$rootfs/tmp/alinux-mesa.tar.gz")
    val command = """
      set -e
      mkdir -p $qRoot/tmp $qRoot/opt/mesa
      if command -v curl >/dev/null 2>&1; then curl -L --fail --retry 2 --connect-timeout 20 $qUrl -o $qArchive;
      elif command -v wget >/dev/null 2>&1; then wget -O $qArchive $qUrl;
      else toybox wget -O $qArchive $qUrl; fi
      tar -xzf $qArchive -C $qRoot
      if [ -d $qRoot/usr/lib/aarch64-linux-gnu ]; then ln -sfn /usr/lib/aarch64-linux-gnu $qRoot/opt/mesa/lib; fi
      if [ -d $qRoot/usr/lib/arm-linux-gnueabihf ]; then ln -sfn /usr/lib/arm-linux-gnueabihf $qRoot/opt/mesa/lib32; fi
      rm -f $qArchive
      echo "Mesa bundle installed from $url"
    """.trimIndent()
    val downloaded = rootShell.execute(command, timeoutSeconds = 300)
    if (!downloaded.isSuccess) return downloaded
    val bridge = enableMesaGpu(rootfs)
    return if (bridge.isSuccess) RootShell.Result(0, downloaded.output + "\n" + bridge.output) else bridge
  }

  /**
   * Mounts the host Anland V3 daemon socket into the chroot and starts an
   * Anland-enabled Wayland producer. Stock Weston/KWin binaries are rejected.
   * The Android consumer and daemon are separate native components supplied by
   * the Anland release or root manager module.
   */
  suspend fun startWaylandGui(
    width: Int = DisplayModeController.VIRTUAL_DESKTOP_WIDTH,
    height: Int = DisplayModeController.VIRTUAL_DESKTOP_HEIGHT,
    refreshRate: Float = DisplayModeController.TARGET_REFRESH_HZ,
    modeId: Int? = null,
    viewportWidth: Int = DisplayModeController.TARGET_WIDTH,
    viewportHeight: Int = DisplayModeController.TARGET_HEIGHT,
    rootfs: String = DEFAULT_ROOTFS
  ): RootShell.Result {
    if (width <= 0 || height <= 0 || refreshRate <= 0f || viewportWidth <= 0 || viewportHeight <= 0) {
      return RootShell.Result(2, "显示模式参数无效")
    }
    val qRoot = rootShell.quote(rootfs)
    val mode = modeId?.toString() ?: "auto"
    val config = """
      # ALinux-Pro Anland Display Protocol V3 contract
      # Host daemon socket: /data/local/tmp/display_daemon.sock
      # Chroot bind mount:  /run/display.sock
      protocol=anland-display-v3
      surface_owner=surfaceflinger
      daemon_socket=/data/local/tmp/display_daemon.sock
      consumer_socket=/run/display.sock
      drm_device=auto
      render_device=auto
      dma_buf=1
      width=$width
      height=$height
      virtual_width=$width
      virtual_height=$height
      viewport_width=$viewportWidth
      viewport_height=$viewportHeight
      refresh_hz=$refreshRate
      android_mode_id=$mode
      producer=anland-backend-required
      wayland_socket=/run/user/0/wayland-0
    """.trimIndent()
    val qConfig = rootShell.quote(config)
    val guiScript = """
      set -eu
      export HOME=/root
      export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
      export XDG_RUNTIME_DIR=/run/user/0
      export WAYLAND_DISPLAY=wayland-0
      export ANLAND_CONFIG=/etc/alinux/anland.conf
      export ANLAND=1
      export ANLAND_SOCKET=/run/display.sock
      export ANLAND_ANDROID_SURFACE=1
      export ANLAND_DMA_BUF=1
      export ANLAND_WIDTH=$width
      export ANLAND_HEIGHT=$height
      export ANLAND_REFRESH_HZ=$refreshRate
      export ANLAND_RENDER_DEVICE="${'$'}(find /dev/dri -maxdepth 1 -name 'renderD*' | sort | head -n 1)"
      export ANLAND_DRM_DEVICE="${'$'}{ANLAND_RENDER_DEVICE:-${'$'}(find /dev/dri -maxdepth 1 -name 'card*' | sort | head -n 1)}"
      if [ -f /etc/profile.d/alinux-gpu.sh ]; then . /etc/profile.d/alinux-gpu.sh; fi
      mkdir -p /run/user/0 /tmp/alinux-gui /etc/alinux
      chmod 700 /run/user/0

      if [ ! -S "${'$'}ANLAND_SOCKET" ]; then
        echo "Anland socket is not mounted at ${'$'}ANLAND_SOCKET" >&2
        exit 78
      fi

      # A rootfs may ship a producer wrapper from the matching Anland build.
      # This is preferred because it contains the compositor-specific flags.
      producer_wrapper=
      for candidate in \
        /usr/local/bin/start-anland \
        /usr/local/sbin/start-anland \
        /opt/anland/startup.sh \
        /etc/alinux/anland-producer.sh; do
        if [ -x "${'$'}candidate" ]; then producer_wrapper="${'$'}candidate"; break; fi
      done

      if [ -n "${'$'}producer_wrapper" ]; then
        if [ -f /run/user/0/anland-producer.pid ] && kill -0 "${'$'}(cat /run/user/0/anland-producer.pid)" 2>/dev/null; then
          echo "Anland producer already running"
        else
          nohup "${'$'}producer_wrapper" "${'$'}ANLAND_SOCKET" > /tmp/alinux-gui/anland-producer.log 2>&1 &
          echo "${'$'}!" > /run/user/0/anland-producer.pid
        fi
        echo "Anland producer wrapper started at ${'$'}WAYLAND_DISPLAY (${width}x${height}@${refreshRate}Hz)"
        exit 0
      fi

      weston_backend="${'$'}(find /usr/lib /usr/libexec /lib -type f \( -name 'backend-anland.so' -o -name 'anland-backend.so' \) -print -quit 2>/dev/null || true)"
      if command -v weston >/dev/null 2>&1 && [ -n "${'$'}weston_backend" ]; then
        if [ -f /run/user/0/weston.pid ] && kill -0 "${'$'}(cat /run/user/0/weston.pid)" 2>/dev/null; then
          echo "Anland Weston producer already running"
        else
          nohup weston --backend="${'$'}weston_backend" --renderer=vulkan --socket="${'$'}WAYLAND_DISPLAY" --width=$width --height=$height --idle-time=0 > /tmp/alinux-gui/weston.log 2>&1 &
          echo "${'$'}!" > /run/user/0/weston.pid
        fi
        echo "Anland Weston backend started at ${'$'}WAYLAND_DISPLAY (${width}x${height}@${refreshRate}Hz)"
        exit 0
      fi

      if command -v kwin_wayland >/dev/null 2>&1 && kwin_wayland --help 2>&1 | grep -qi anland; then
        if [ -f /run/user/0/kwin.pid ] && kill -0 "${'$'}(cat /run/user/0/kwin.pid)" 2>/dev/null; then
          echo "Anland KWin producer already running"
        else
          nohup env ANLAND=1 ANLAND_SOCKET=/run/display.sock ANLAND_DRM_DEVICE="${'$'}ANLAND_RENDER_DEVICE" kwin_wayland --no-lockscreen --no-global-shortcuts --socket="${'$'}WAYLAND_DISPLAY" > /tmp/alinux-gui/kwin.log 2>&1 &
          echo "${'$'}!" > /run/user/0/kwin.pid
        fi
        echo "Anland KWin backend started at ${'$'}WAYLAND_DISPLAY (${width}x${height}@${refreshRate}Hz)"
        exit 0
      fi

      echo "No Anland-enabled producer found. Install a matching Anland Weston backend, patched KWin, or /usr/local/bin/start-anland." >&2
      echo "A stock headless Weston is intentionally not accepted because it does not speak Anland V3." >&2
      exit 127
    """.trimIndent()
    val qScript = rootShell.quote(guiScript)
    val command = """
      set -e
      test -S /data/local/tmp/display_daemon.sock || { echo "Anland daemon socket missing: /data/local/tmp/display_daemon.sock" >&2; exit 78; }
      mkdir -p $qRoot/etc/alinux $qRoot/run/user/0 $qRoot/tmp/alinux-gui
      if [ ! -e $qRoot/run/display.sock ]; then : > $qRoot/run/display.sock; fi
      mountpoint -q $qRoot/run/display.sock || mount --bind /data/local/tmp/display_daemon.sock $qRoot/run/display.sock
      printf %s $qConfig > $qRoot/etc/alinux/anland.conf
      chmod 644 $qRoot/etc/alinux/anland.conf
      printf %s $qScript > $qRoot/tmp/alinux-gui/start-wayland.sh
      chmod 755 $qRoot/tmp/alinux-gui/start-wayland.sh
      chroot $qRoot /bin/sh /tmp/alinux-gui/start-wayland.sh
    """.trimIndent()
    return rootShell.execute(command, timeoutSeconds = 45)
  }

  suspend fun executeInLinux(command: String, rootfs: String = DEFAULT_ROOTFS): RootShell.Result {
    val script = "chroot ${rootShell.quote(rootfs)} /bin/sh -lc ${rootShell.quote(command)}"
    return rootShell.execute(script, timeoutSeconds = 120)
  }

  suspend fun deployHarness(url: String, rootfs: String = DEFAULT_ROOTFS): RootShell.Result {
    if (!url.startsWith("https://") && !url.startsWith("http://")) {
      return RootShell.Result(2, "下载地址必须以 http:// 或 https:// 开头")
    }
    val qRoot = rootShell.quote(rootfs)
    val qUrl = rootShell.quote(url)
    val qArchive = rootShell.quote("$rootfs/tmp/deepseek-harness.tar.gz")
    val qDir = rootShell.quote("$rootfs/opt/deepseek-harness")
    val startScript = """
      #!/bin/sh
      export HOME=/root
      export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
      cd /opt/deepseek-harness
      if [ -x ./start.sh ]; then exec ./start.sh; fi
      if [ -x ./run.sh ]; then exec ./run.sh; fi
      if [ -f ./package.json ] && command -v pnpm >/dev/null 2>&1; then
        pnpm install --frozen-lockfile || pnpm install
        pnpm run build
        # dsh rejects wildcard hosts. Loopback is shared by the Android process
        # and chroot because chroot does not create a separate network namespace.
        exec pnpm dsh web --no-open --host 127.0.0.1 --port $DEFAULT_HARNESS_PORT
      fi
      if command -v npx >/dev/null 2>&1; then exec npx --yes @deepseek-ai/dsh@0.4.0-rc.1 web --no-open --host 127.0.0.1 --port $DEFAULT_HARNESS_PORT; fi
      if command -v npm >/dev/null 2>&1; then exec npm exec --yes -- @deepseek-ai/dsh@0.4.0-rc.1 web --no-open --host 127.0.0.1 --port $DEFAULT_HARNESS_PORT; fi
      echo "DeepSeek Harness requires Node.js 24 and pnpm (or npm/npx) in the rootfs" >&2
      exit 127
    """.trimIndent()
    val qScript = rootShell.quote(startScript)
    val command = """
      set -e
      mkdir -p $qRoot/opt/deepseek-harness $qRoot/tmp
      if command -v curl >/dev/null 2>&1; then curl -L --fail --retry 2 --connect-timeout 20 $qUrl -o $qArchive; else wget -O $qArchive $qUrl; fi
      rm -rf $qDir
      mkdir -p $qDir
      tar -xf $qArchive -C $qDir --strip-components=1 || tar -xf $qArchive -C $qDir
      printf %s $qScript > $qDir/start.sh
      chmod 755 $qDir/start.sh
      nohup chroot $qRoot /opt/deepseek-harness/start.sh > $qRoot/tmp/deepseek-harness.log 2>&1 &
      echo "DeepSeek Harness deployment started on :$DEFAULT_HARNESS_PORT"
    """.trimIndent()
    return rootShell.execute(command, timeoutSeconds = 300)
  }
}
