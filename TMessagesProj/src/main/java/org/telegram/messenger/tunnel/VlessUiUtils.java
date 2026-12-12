package org.telegram.messenger.tunnel;

import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;

/** 隧道 UI 的零散工具：toast、地址打码、权限被拒时的引导。 */
public final class VlessUiUtils {

    private VlessUiUtils() {
    }

    public static void toast(final String text) {
        AndroidUtilities.runOnUIThread(() -> {
            try {
                Toast.makeText(ApplicationLoader.applicationContext, text, Toast.LENGTH_LONG).show();
            } catch (Throwable ignore) {
            }
        });
    }

    /** 订阅地址通常带账号 token，列表里打码显示。 */
    public static String maskUrl(String url) {
        if (url == null) {
            return "";
        }
        int i = url.indexOf("://");
        int start = i > 0 ? i + 3 : 0;
        if (url.length() <= start + 14) {
            return url;
        }
        return url.substring(0, start + 12) + "…" + url.substring(url.length() - 4);
    }

    /** 相机权限被永久拒绝时的引导（照 SessionsActivity 的处理）。 */
    public static void showCameraPermissionDialog(final BaseFragment fragment) {
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        new AlertDialog.Builder(fragment.getParentActivity())
                .setMessage(AndroidUtilities.replaceTags(
                        LocaleController.getString(R.string.QRCodePermissionNoCameraWithHint)))
                .setPositiveButton(LocaleController.getString(R.string.PermissionOpenSettings),
                        (dialog, which) -> {
                            try {
                                Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                                intent.setData(Uri.parse("package:" + ApplicationLoader.applicationContext.getPackageName()));
                                fragment.getParentActivity().startActivity(intent);
                            } catch (Exception e) {
                                FileLog.e(e);
                            }
                        })
                .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                .show();
    }
}
