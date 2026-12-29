# ALinux-Pro

ALinux-Pro 是一个面向已获得 root 授权的 Android 设备的 Linux chroot 启动器。

## 当前实现

- Jetpack Compose 控制台，提供概览、root 终端、Harness 部署和 MCP 四个工作区。
- `su -c` root 执行层，以及 `/data/local/alinux/rootfs` 的 proc、sys、dev 挂载准备流程。
- 通过 Android EGL 渲染器与 root 属性探测 GPU 通道，chroot 共享主机内核。
- 默认下载 DeepSeek 官方 `deepseek-ai/deepseek-harness` 源码，并支持替换为其他 Harness 构建产物。部署到 rootfs 后需要 Node.js 24 及 pnpm，或可用的 npm/npx，应用执行官方构建与 `dsh web`，监听本地 8089 端口，8088 由 ALinux-Pro 控制页占用。缺少运行时会写入 `rootfs/tmp/deepseek-harness.log` 并返回明确错误。
- 全屏 WebView 打开 `http://127.0.0.1:8088` 控制页，chroot 内 Harness 默认监听 `http://127.0.0.1:8089`，控制页提供跳转入口。
- 回环地址 `127.0.0.1:8765/mcp` 上的 MCP JSON-RPC 服务，带持久化 Bearer token，提供 `linux.exec`、`linux.status`、`linux.start` 和 `harness.open`。
- Anland 高性能 GUI 入口。`AnlandDisplayActivity` 请求手机物理视口 3168×1440@120Hz，并默认创建独立的 3840×2160 Linux 虚拟桌面。Surface 创建后把宿主 `/data/local/tmp/display_daemon.sock` 绑定到 rootfs `/run/display.sock`，再启动带 Anland backend 的 Wayland producer。视口支持单指平移、双指缩放和双击重置。

## 构建

```bash
./gradlew :app:assembleDebug --no-daemon
```

构建工具的 JVM 最大内存已在 `gradle.properties` 限制为 2G。

## 设备要求

需要设备已解锁 root，并在 root 管理器中为应用授权 `su`。应用不会把 MCP 绑定到局域网。GPU 能力取决于设备内核、驱动、rootfs 用户空间和 Harness 自身，chroot 不会自动提供跨设备的 GPU 驱动。

## Mesa GPU 集成

GPU 通道使用 `lfdevs/mesa-for-android-container` 的 Android/容器构建路径，并在概览页提供 ARM64 Mesa release bundle 的一键安装。默认下载的是 Ubuntu Noble arm64 产物，适用于对应 rootfs。安装后应用会执行 proc、sys、dev 挂载，映射 `/dev/dri`、`/dev/kgsl-3d0`、`/dev/mali0` 和 `/dev/mali` 中存在的节点，再写入 `/etc/profile.d/alinux-gpu.sh`。

设备驱动不同的时候，应在概览页替换为同仓库中匹配设备的 Turnip/Freedreno 或 PanVK 包。Mali kbase 方案对应 `test/panvk-kbase-26.3.1` 分支，Adreno 方案需要与 KGSL 设备匹配的 Freedreno/Turnip 构建。

## 3168×1440@120 Anland GUI

Harness 页面中的高性能 GUI 按钮会打开 Android Surface，并优先选择设备提供的 3168×1440@120Hz 物理模式。Linux 默认画布为 3840×2160，允许超出手机视口，通过单指平移、双指缩放和双击重置查看。应用会检查宿主 `/data/local/tmp/display_daemon.sock`，将它绑定到 rootfs `/run/display.sock`，再启动带 Anland backend 的 producer。rootfs 需要提供上游 Anland Android consumer、匹配的 `anland-daemon` 模块，以及 patched Weston/KWin 或 `/usr/local/bin/start-anland` 包装脚本。普通 headless Weston 不会被当作 Anland producer。应用负责 SurfaceFlinger 物理模式请求、虚拟画布尺寸、视口变换和 root/chroot 编排，V3 consumer/daemon 负责真实的 SCM_RIGHTS、dma-buf、eventfd 和 fence 传输。当前工作区没有 root Android 真机，无法宣称这部分已经实机跑通。Android 可能受系统功耗、温控或其他窗口影响而拒绝模式切换，Activity 会显示最终选择的 Display.Mode。
