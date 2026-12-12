package org.telegram.messenger.tunnel;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;

import org.telegram.ui.ActionBar.ActionIntroActivity;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.CameraScanActivity;

/**
 * 扫码统一入口。
 *
 * 关键点：{@link CameraScanActivity} **不会自己申请相机权限**，
 * 直接调用 showAsSheet 会得到一个纯黑的预览（CameraController 初始化静默失败）。
 * 仓库里其它调用方（SessionsActivity / ActionIntroActivity / WalletActivity）
 * 都是先 checkSelfPermission + requestPermissions，授权后再开扫描。这里照做。
 */
public final class VlessQrHelper {

    /** 与 Telegram 其它扫码入口共用同一个请求码，保证 onRequestPermissionsResultFragment 能收到。 */
    public static final int REQUEST_CODE_CAMERA = ActionIntroActivity.CAMERA_PERMISSION_REQUEST_CODE;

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

    /** 没权限就请求，有权限直接开扫描。 */
    public static void requestScan(BaseFragment fragment, QrCallback callback) {
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        if (!hasCameraPermission(fragment)) {
            fragment.getParentActivity().requestPermissions(
                    new String[]{Manifest.permission.CAMERA}, REQUEST_CODE_CAMERA);
            return;
        }
        show(fragment, callback);
    }

    /** 权限已授予后调用。扫描命中后 CameraScanActivity 会自己 removeSelfFromStack()。 */
    public static void show(BaseFragment fragment, QrCallback callback) {
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        CameraScanActivity.showAsSheet(fragment, false, CameraScanActivity.TYPE_QR,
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
