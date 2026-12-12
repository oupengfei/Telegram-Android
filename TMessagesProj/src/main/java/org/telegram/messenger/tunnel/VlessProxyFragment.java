package org.telegram.messenger.tunnel;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Cells.TextSettingsCell;

import java.util.List;

/**
 * 节点列表页：手动添加的节点与订阅节点分组展示，底部两个入口（添加节点 / 订阅）。
 *
 * 刷新策略：onResume() 全量重建 —— 从任何子页面返回都是最新状态，
 * 不依赖通知是否送达（上一版状态不更新的根因就是依赖了通知）。
 */
public class VlessProxyFragment extends BaseFragment {

    private LinearLayout content;

    private final LocalTunnelManager.Listener stateListener = (state, message) -> refreshRows();

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        simpleActionBar.setTitle("VLESS 节点");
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
        LocalTunnelManager.addListener(stateListener);
        refreshRows();
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshRows();
    }

    @Override
    public void onFragmentDestroy() {
        LocalTunnelManager.removeListener(stateListener);
        super.onFragmentDestroy();
    }

    // ------------------------------------------------------------------

    @SuppressLint("SetTextI18n")
    private void refreshRows() {
        if (content == null || getParentActivity() == null) {
            return;
        }
        final Context context = getParentActivity();
        content.removeAllViews();

        List<String> manual = VlessPreferences.getManualLinks();
        List<String> sub = VlessPreferences.getSubLinks();
        String active = VlessPreferences.getActive();
        boolean running = LocalTunnelManager.isRunning();

        if (manual.isEmpty() && sub.isEmpty()) {
            content.addView(hint(context,
                    "还没有节点。\n点「添加节点」粘贴链接或扫码，\n或到「订阅」里导入订阅。"));
        }

        if (!manual.isEmpty()) {
            content.addView(sectionHeader(context, "手动添加 (" + manual.size() + ")"));
            for (String link : manual) {
                content.addView(nodeRow(context, link, link.equals(active) && running, false));
            }
        }

        if (!sub.isEmpty()) {
            content.addView(sectionHeader(context, "订阅节点 (" + sub.size() + ")"));
            for (String link : sub) {
                if (VlessStore.contains(manual, link)) {
                    continue; // 与手动重复的以手动为准
                }
                content.addView(nodeRow(context, link, link.equals(active) && running, true));
            }
        }

        content.addView(actionRow(context, "添加节点", true, v -> {
            if (getParentActivity() != null) {
                presentFragment(new VlessAddNodeFragment());
            }
        }));

        int subCount = sub.size();
        content.addView(actionRow(context, "订阅",
                subCount > 0 ? subCount + " 个节点" : "未设置",
                !manual.isEmpty() || subCount > 0, v -> {
                    if (getParentActivity() != null) {
                        presentFragment(new VlessSubscriptionFragment());
                    }
                }));
    }

    @SuppressLint("SetTextI18n")
    private View nodeRow(Context context, final String link, boolean isActive, final boolean fromSubscription) {
        VlessConfig parsed = null;
        try {
            parsed = VlessUriParser.parse(link);
        } catch (VlessParseException ignore) {
        }
        final VlessConfig config = parsed;

        String name;
        String value;
        if (config != null) {
            name = (isActive ? "● " : "○ ") + (fromSubscription ? "⇣ " : "") + config.getName();
            value = config.describe();
        } else {
            name = "⚠ 无法解析的链接";
            value = VlessUiUtils.maskUrl(link);
        }

        TextSettingsCell cell = new TextSettingsCell(context);
        cell.setTextAndValue(name, value, true);
        cell.setOnClickListener(v -> {
            if (config == null) {
                VlessUiUtils.toast("链接无法解析，删掉重新添加吧");
                return;
            }
            connect(config, link);
        });
        cell.setOnLongClickListener(v -> {
            if (fromSubscription) {
                VlessUiUtils.toast("订阅节点由订阅维护，请到「订阅」里更新或清除");
            } else {
                confirmDelete(link, config != null ? config.getName() : link);
            }
            return true;
        });
        return cell;
    }

    private View actionRow(Context context, CharSequence text, boolean divider, View.OnClickListener onClick) {
        TextSettingsCell cell = new TextSettingsCell(context);
        cell.setText(text, divider);
        cell.setOnClickListener(onClick);
        return cell;
    }

    private View actionRow(Context context, CharSequence text, CharSequence value, boolean divider, View.OnClickListener onClick) {
        TextSettingsCell cell = new TextSettingsCell(context);
        cell.setTextAndValue(text, value, divider);
        cell.setOnClickListener(onClick);
        return cell;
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

    private View hint(Context context, String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextSize(14);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(24), AndroidUtilities.dp(20), AndroidUtilities.dp(24));
        return tv;
    }

    // ------------------------------------------------------------------

    private void connect(final VlessConfig config, final String link) {
        final Context app = org.telegram.messenger.ApplicationLoader.applicationContext;
        // 先落盘选中项：start() 会同步广播 STATE_RUNNING，顺序反了界面就拿不到节点名
        VlessPreferences.setActive(link);
        VlessUiUtils.toast("正在连接 " + config.getName() + " …");
        new Thread(() -> {
            boolean ok = false;
            String error = null;
            try {
                ok = LocalTunnelManager.switchTo(config, app.getFilesDir().getAbsolutePath());
                if (!ok) {
                    error = LocalTunnelManager.getLastError();
                }
            } catch (Throwable t) {
                org.telegram.messenger.FileLog.e(t);
                error = t.getMessage();
            }
            final boolean success = ok;
            final String message = error;
            AndroidUtilities.runOnUIThread(() -> {
                if (success) {
                    VlessUiUtils.toast("已连接：" + config.getName());
                    refreshRows();
                } else {
                    VlessPreferences.setActive(null);
                    LocalTunnelManager.notifyState();
                    VlessUiUtils.toast("连接失败" + (message == null ? "" : "：" + message));
                }
            });
        }, "vless-connect").start();
    }

    private void confirmDelete(final String link, String name) {
        if (getParentActivity() == null) {
            return;
        }
        new AlertDialog.Builder(getParentActivity())
                .setTitle("删除节点")
                .setMessage("确定删除「" + name + "」？")
                .setPositiveButton("删除", (dialog, which) -> {
                    VlessPreferences.setManualLinks(
                            VlessStore.remove(VlessStore.join(VlessPreferences.getManualLinks()), link));
                    if (link.equals(VlessPreferences.getActive())) {
                        VlessPreferences.setActive(null);
                        VlessPreferences.setSuspended(false);
                        LocalTunnelManager.stop();
                    }
                    VlessUiUtils.toast("已删除");
                    refreshRows();
                })
                .setNegativeButton("取消", null)
                .show();
    }
}
