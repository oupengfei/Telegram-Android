package org.telegram.messenger.tunnel;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.camera.CameraController;
import org.telegram.messenger.camera.CameraInfo;
import org.telegram.messenger.camera.CameraView;
import org.telegram.ui.ActionIntroActivity;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.CameraScanActivity;

import java.util.ArrayList;

/**
 * 扫码统一入口。
 *
 * 解决三类会导致"打开就是一片黑、且没有任何提示"的问题：
 *
 * 1. CameraScanActivity 不会自己申请相机权限 —— 必须调用方先请求（仓库里其它调用方都这么做）。
 * 2. CameraController.initCamera() 一旦 cameraInitied=true 就直接 return（见 CameraController:105），
 *    如果历史上在无权限状态下枚举过相机，列表会一直是空的且永不重试。这里在授权后显式触发一次。
 * 3. CameraScanActivity.initCameraView() 在 !CameraView.isCameraAllowed() 时静默 return，
 *    不创建任何相机视图 → 纯黑。这里提前检查并给出可读提示，而不是让用户对着黑屏。
 *
 * 兜底：showAsSheet 传 gallery=true，扫描页右上角带「从相册选择」，
 * 即使相机被系统拦截，用截图也能扫码。
 */
public final class VlessQrHelper {

    public static final int REQUEST_CODE_CAMERA = ActionIntroActivity.CAMERA_PERMISSION_REQUEST_CODE;

    /** 防重入：权限回调期间保持住待执行的扫码动作 */
    private static QrCallback pendingCallback;
    private static BaseFragment pendingFragment;

    private VlessQrHelper() {
    }

    public interface QrCallback {
        void onQr(String text);
    }

    public static boolean hasCameraPermission(BaseFragment fragment) {
        if (fragment == null || fragment.getParentActivity() == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT < 23) {
            return true;
        }
        return fragment.getParentActivity().checkSelfPermission(Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** 入口：没权限先请求，有权限直接开扫。 */
    public static void requestScan(BaseFragment fragment, QrCallback callback) {
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        pendingCallback = callback;
        pendingFragment = fragment;
        if (!hasCameraPermission(fragment)) {
            fragment.getParentActivity().requestPermissions(
                    new String[]{Manifest.permission.CAMERA}, REQUEST_CODE_CAMERA);
            return;
        }
        openScanner(fragment, callback);
    }

    /**
     * 处理权限结果。由承载它的 Fragment（ProxyListActivity）转发过来。
     *
     * @return true 表示这个请求码归本类处理
     */
    public static boolean onPermissionResult(int requestCode, int[] grantResults) {
        if (requestCode != REQUEST_CODE_CAMERA) {
            return false;
        }
        BaseFragment fragment = pendingFragment;
        QrCallback callback = pendingCallback;
        pendingFragment = null;
        pendingCallback = null;

        if (fragment == null || fragment.getParentActivity() == null) {
            return true;
        }
        if (grantResults != null && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            openScanner(fragment, callback);
        } else {
            VlessUiUtils.showCameraPermissionDialog(fragment);
        }
        return true;
    }

    // ------------------------------------------------------------------

    private static void openScanner(final BaseFragment fragment, final QrCallback callback) {
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        final CameraController controller = CameraController.getInstance();
        if (controller.isCameraInitied()) {
            finishOpen(fragment, callback, controller);
        } else {
            // 从未初始化过：等枚举完成再开，避免"相机列表为空"导致黑屏
            controller.initCamera(() -> AndroidUtilities.runOnUIThread(
                    () -> finishOpen(fragment, callback, controller)));
        }
    }

    private static void finishOpen(BaseFragment fragment, QrCallback callback, CameraController controller) {
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        try {
            if (!CameraView.isCameraAllowed()) {
                // 正在通话或录屏时会走到这里，CameraScanActivity 会静默不建预览
                VlessUiUtils.toast("相机被通话或录屏占用，请稍后再试");
            } else {
                ArrayList<CameraInfo> cameras = controller.getCameras();
                if (cameras == null || cameras.isEmpty()) {
                    VlessUiUtils.toast("未检测到可用相机，可点右上角从相册选择二维码");
                }
            }
        } catch (Throwable t) {
            FileLog.e(t);
        }
        // gallery=true 会显示「从相册选择」按钮，作为相机不可用时的兜底
        CameraScanActivity.showAsSheet(fragment, true, CameraScanActivity.TYPE_QR,
                new CameraScanActivity.CameraScanActivityDelegate() {
                    @Override
                    public void didFindQr(String text) {
                        if (callback != null) {
                            callback.onQr(text);
                        }
                    }
                });
    }
}
