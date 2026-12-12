package org.telegram.messenger.tunnel;

import android.content.Context;
import android.content.pm.PackageManager;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Cells.TextSettingsCell;

import java.util.List;

/** 添加节点页：输入框 + 确认添加 + 扫描二维码添加。 */
public class VlessAddNodeFragment extends BaseFragment {

    private EditText input;

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        simpleActionBar.setTitle("添加节点");
        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
        if (parentLayout != null && parentLayout.isLayersLayout()) {
            simpleActionBar.setOccupyStatusBar(false);
        }
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        FrameLayout root = new FrameLayout(context);
        ScrollView scroll = new ScrollView(context);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);

        input = new EditText(context);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_VARIATION_URI);
        input.setHint("vless://…（一行一条，可一次粘多条）");
        input.setMinLines(3);
        input.setGravity(Gravity.TOP | Gravity.LEFT);
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        inputParams.setMargins(AndroidUtilities.dp(16), AndroidUtilities.dp(12), AndroidUtilities.dp(16), AndroidUtilities.dp(8));
        content.addView(input, inputParams);

        TextSettingsCell confirm = new TextSettingsCell(context);
        confirm.setText("确认添加", true);
        confirm.setOnClickListener(v -> onConfirm());
        content.addView(confirm);

        TextSettingsCell scan = new TextSettingsCell(context);
        scan.setText("扫描二维码添加", true);
        scan.setOnClickListener(v -> startScan());
        content.addView(scan);

        scroll.addView(content, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        fragmentView = root;
        return fragmentView;
    }

    // ------------------------------------------------------------------

    private void onConfirm() {
        if (input == null) {
            return;
        }
        String text = input.getText() == null ? "" : input.getText().toString();
        List<String> parsed = VlessStore.parse(text);
        if (parsed.isEmpty()) {
            VlessUiUtils.toast("没找到 vless:// 开头的链接");
            return;
        }
        VlessPreferences.setManualLinks(
                VlessStore.add(VlessStore.join(VlessPreferences.getManualLinks()), text));
        VlessUiUtils.toast("已添加 " + parsed.size() + " 个节点");
        finishFragment();
    }

    private void startScan() {
        VlessQrHelper.requestScan(this, this::handleScanned);
    }

    /** 权限授予后重新进入扫码。 */
    private void resumeScanAfterPermission() {
        VlessQrHelper.show(this, this::handleScanned);
    }

    private void handleScanned(String text) {
        if (text == null) {
            return;
        }
        final String value = text.trim();
        if (!value.toLowerCase(java.util.Locale.ROOT).startsWith("vless://")) {
            VlessUiUtils.toast("这个二维码不是 vless 节点");
            return;
        }
        if (VlessStore.parse(value).isEmpty()) {
            VlessUiUtils.toast("这个二维码内容无法解析");
            return;
        }
        // 扫描页会自己关掉，延后一点再改栈，避免在页面弹出过程中 finish
        AndroidUtilities.runOnUIThread(() -> {
            VlessPreferences.setManualLinks(
                    VlessStore.add(VlessStore.join(VlessPreferences.getManualLinks()), value));
            VlessUiUtils.toast("已添加 1 个节点");
            if (getParentActivity() != null) {
                finishFragment();
            }
        }, 250);
    }

    @Override
    public void onRequestPermissionsResultFragment(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode != VlessQrHelper.REQUEST_CODE_CAMERA) {
            return;
        }
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            resumeScanAfterPermission();
        } else {
            VlessUiUtils.showCameraPermissionDialog(this);
        }
    }
}
