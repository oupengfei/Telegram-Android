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
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Cells.TextSettingsCell;

import java.util.List;

/** 订阅页：显示当前订阅地址，提供 更新订阅 / 输入链接 / 扫描二维码。 */
public class VlessSubscriptionFragment extends BaseFragment {

    private LinearLayout content;
    private boolean updating;

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        simpleActionBar.setTitle("订阅");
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
        content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        fragmentView = root;
        refreshRows();
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshRows();
    }

    // ------------------------------------------------------------------

    private void refreshRows() {
        if (content == null || getParentActivity() == null) {
            return;
        }
        final Context context = getParentActivity();
        content.removeAllViews();

        String url = VlessPreferences.getSubUrl();
        int count = VlessPreferences.getSubLinks().size();

        content.addView(sectionHeader(context, "当前订阅"));
        content.addView(infoRow(context,
                url == null ? "未设置" : VlessUiUtils.maskUrl(url),
                url == null ? "点下方任意一项添加订阅地址" : (count + " 个节点")));

        TextSettingsCell update = new TextSettingsCell(context);
        update.setText(updating ? "正在更新…" : "更新订阅", true);
        update.setOnClickListener(v -> {
            if (updating) {
                VlessUiUtils.toast("正在更新，请稍候");
                return;
            }
            updateSubscription();
        });
        content.addView(update);

        TextSettingsCell inputLink = new TextSettingsCell(context);
        inputLink.setText("输入链接", true);
        inputLink.setOnClickListener(v -> showUrlInput());
        content.addView(inputLink);

        TextSettingsCell scan = new TextSettingsCell(context);
        scan.setText("扫描二维码", true);
        scan.setOnClickListener(v -> startScan());
        content.addView(scan);

        content.addView(sectionHeader(context, "说明"));
        content.addView(hint(context,
                "更新订阅只替换订阅来源的节点，手动添加的节点不受影响。\n"
                        + "订阅内容需为 base64 编码的节点列表，只识别 vless://。"));
    }

    private View sectionHeader(Context context, String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextSize(13);
        tv.setGravity(Gravity.LEFT);
        tv.setTextColor(TelegramUi.hintColor(context));
        tv.setPadding(AndroidUtilities.dp(16), AndroidUtilities.dp(14), AndroidUtilities.dp(16), AndroidUtilities.dp(4));
        return tv;
    }

    private View infoRow(Context context, String value, String subtitle) {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(AndroidUtilities.dp(16), AndroidUtilities.dp(10), AndroidUtilities.dp(16), AndroidUtilities.dp(10));

        TextView main = new TextView(context);
        main.setText(value);
        main.setTextSize(15);
        main.setTextColor(TelegramUi.textColor(context));

        TextView sub = new TextView(context);
        sub.setText(subtitle);
        sub.setTextSize(13);
        sub.setTextColor(TelegramUi.hintColor(context));
        sub.setPadding(0, AndroidUtilities.dp(3), 0, 0);

        box.addView(main);
        box.addView(sub);
        return box;
    }

    private View hint(Context context, String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextSize(13);
        tv.setTextColor(TelegramUi.hintColor(context));
        tv.setPadding(AndroidUtilities.dp(16), AndroidUtilities.dp(8), AndroidUtilities.dp(16), AndroidUtilities.dp(16));
        return tv;
    }

    // ------------------------------------------------------------------

    private void showUrlInput() {
        if (getParentActivity() == null) {
            return;
        }
        final EditText input = new EditText(getParentActivity());
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setHint("https://…（订阅地址）");
        String current = VlessPreferences.getSubUrl();
        if (current != null) {
            input.setText(current);
        }

        new AlertDialog.Builder(getParentActivity())
                .setTitle("订阅地址")
                .setMessage("保存后会替换原地址；点「更新订阅」才会拉取节点。")
                .setView(input)
                .setPositiveButton("保存", (dialog, which) -> {
                    String text = input.getText() == null ? "" : input.getText().toString().trim();
                    String lower = text.toLowerCase(java.util.Locale.ROOT);
                    if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
                        VlessUiUtils.toast("订阅地址必须以 http:// 或 https:// 开头");
                        return;
                    }
                    VlessPreferences.setSubUrl(text);
                    VlessUiUtils.toast("订阅地址已保存，点「更新订阅」拉取");
                    refreshRows();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void startScan() {
        VlessQrHelper.requestScan(this, this::handleScanned);
    }

    private void resumeScanAfterPermission() {
        VlessQrHelper.show(this, this::handleScanned);
    }

    private void handleScanned(String text) {
        if (text == null) {
            return;
        }
        final String value = text.trim();
        String lower = value.toLowerCase(java.util.Locale.ROOT);

        if (lower.startsWith("vless://")) {
            VlessUiUtils.toast("这是节点二维码，不是订阅地址；请到「添加节点」里扫");
            return;
        }
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            VlessUiUtils.toast("这个二维码不是订阅链接");
            return;
        }
        // 扫到订阅地址：写入并自动更新一次
        VlessPreferences.setSubUrl(value);
        AndroidUtilities.runOnUIThread(() -> {
            if (getParentActivity() == null) {
                return;
            }
            refreshRows();
            VlessUiUtils.toast("订阅地址已更新，正在拉取节点…");
            updateSubscription();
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

    // ------------------------------------------------------------------

    private void updateSubscription() {
        final String url = VlessPreferences.getSubUrl();
        if (url == null) {
            VlessUiUtils.toast("还没有订阅地址");
            return;
        }
        updating = true;
        refreshRows();

        Utilities.globalQueue.postRunnable(() -> {
            VlessSubscriptionParser.Result result = null;
            String error = null;
            try {
                String body = VlessSubscriptionFetcher.fetch(url);
                result = VlessSubscriptionParser.parse(body);
            } catch (VlessSubscriptionFetcher.FetchException e) {
                error = e.getMessage();
            } catch (Throwable t) {
                FileLog.e(t);
                error = t.getMessage();
            }

            final VlessSubscriptionParser.Result r = result;
            final String err = error;
            AndroidUtilities.runOnUIThread(() -> {
                updating = false;
                if (err != null) {
                    // 失败保留旧节点
                    VlessUiUtils.toast("更新失败：" + err + "\n已保留原有节点");
                    refreshRows();
                    return;
                }
                if (r == null || r.links.isEmpty()) {
                    VlessUiUtils.toast("订阅里没有 vless 节点，已保留原有节点");
                    refreshRows();
                    return;
                }

                List<String> links = r.links;
                // 只写订阅键，手动节点完全不受影响
                VlessPreferences.setSubLinks(links);

                String active = VlessPreferences.getActive();
                boolean activeLost = active != null
                        && !VlessStore.contains(VlessPreferences.getAllLinks(), active);
                if (activeLost) {
                    LocalTunnelManager.stop();
                    VlessPreferences.setActive(null);
                    VlessPreferences.setSuspended(false);
                }

                StringBuilder msg = new StringBuilder("更新成功：").append(links.size()).append(" 条");
                if (r.ignored > 0) {
                    msg.append("，忽略 ").append(r.ignored).append(" 条非 vless");
                }
                if (activeLost) {
                    msg.append("\n当前节点已不在订阅中，已断开");
                }
                VlessUiUtils.toast(msg.toString());
                refreshRows();
            });
        });
    }
}
