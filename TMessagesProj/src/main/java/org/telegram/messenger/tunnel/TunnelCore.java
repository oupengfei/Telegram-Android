package org.telegram.messenger.tunnel;

import org.telegram.messenger.FileLog;

/**
 * 隧道内核的抽象层。业务代码只认这一个接口，换内核（libv2ray → sing-box → 自封装 Xray）
 * 时只改本文件的实现，不牵动 UI 和代理接线。
 *
 * <p><b>当前实现基于 AndroidLibXrayLite 的 libv2ray.aar（v26.12.2）</b>，
 * API 已用 javap 核对过，不是猜的：
 * <pre>
 *   libv2ray.Libv2ray.touch()                                // 加载 libgojni.so
 *   libv2ray.Libv2ray.initCoreEnv(String envPath, String key) // key 传 "" 即可
 *   libv2ray.Libv2ray.newCoreController(CoreCallbackHandler)
 *   libv2ray.CoreController.startLoop(String config, int tunFd) // 非 TUN 模式 tunFd 传 0
 *   libv2ray.CoreController.stopLoop()
 *   libv2ray.CoreController.getIsRunning()
 * </pre>
 *
 * <p><b>注意：</b>本文件依赖 AAR 与 Android SDK，无法在纯 JDK 下单测，
 * 需要放进 Telegram 工程随 Gradle 编译验证（见 README 的集成步骤）。
 */
public final class TunnelCore {

    private static volatile Object controller; // libv2ray.CoreController，反射/强类型二选一
    private static volatile boolean running;

    private TunnelCore() {
    }

    public static synchronized boolean start(String envPath, String configJson) {
        if (running) {
            return true;
        }
        try {
            // 1) 手动加载 so。gomobile 生成的类不会自动 loadLibrary，必须先 touch
            libv2ray.Libv2ray.touch();
            // 2) 环境初始化：envPath 用 App 私有目录（放 cert / geosite 之类）
            libv2ray.Libv2ray.initCoreEnv(envPath, "");
            // 3) 建控制器 + 启动。第二个参数是 tunFd —— 我们不走 TUN，固定 0
            libv2ray.CoreController c = libv2ray.Libv2ray.newCoreController(HANDLER);
            c.startLoop(configJson, 0);
            controller = c;
            running = true;
            return true;
        } catch (Throwable t) {
            FileLog.e(t);
            running = false;
            controller = null;
            return false;
        }
    }

    public static synchronized void stop() {
        try {
            if (controller instanceof libv2ray.CoreController) {
                ((libv2ray.CoreController) controller).stopLoop();
            }
        } catch (Throwable t) {
            FileLog.e(t);
        } finally {
            controller = null;
            running = false;
        }
    }

    public static boolean isRunning() {
        return running;
    }

    /**
     * 内核侧真实网络延迟。与 Telegram 的 checkProxy 互补：
     * 这个量的是"内核能不能出网"，checkProxy 量的是"能不能连上 Telegram DC"。
     */
    public static long measureDelay(String url) {
        Object c = controller;
        if (!(c instanceof libv2ray.CoreController)) {
            return -1;
        }
        try {
            return ((libv2ray.CoreController) c).measureDelay(url);
        } catch (Throwable t) {
            FileLog.e(t);
            return -1;
        }
    }

    private static final libv2ray.CoreCallbackHandler HANDLER = new libv2ray.CoreCallbackHandler() {
        @Override
        public long onEmitStatus(long l, String s) {
            FileLog.d("tunnel-core status " + l + " " + s);
            return 0;
        }

        @Override
        public long shutdown() {
            return 0;
        }

        @Override
        public long startup() {
            return 0;
        }
    };
}
