package org.telegram.messenger.tunnel;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;

import java.util.List;

/**
 * VLESS 两个弹窗：
 *
 * A. show()            —— 节点列表（手动/订阅分组）+ 输入节点 + 扫描二维码输入节点
 * B. showSubscription() —— 订阅链接（打码）+ 输入订阅链接 + 扫描二维码输入链接 + 更新订阅
 *
 * 两个入口在代理设置页里是平级的两个行。
 */
public final class VlessProxyUi {

    private static final int MAX_LINKS = 500;

    /** 当前正在显示的节点列表弹窗，用于状态变化时原地重建 */
    private static AlertDialog openDialog;
    private static BaseFragment openFragment;
    private static boolean rebuilding;
    /** 上次显示时间：删除当前节点会触发状态回调，用它跳过紧跟其后的重复重建（否则会闪一下） */
    private static long lastShowAt;

    private static void dismissOpenDialog() {
        if (openDialog != null) {
            try {
                openDialog.dismiss();
            } catch (Throwable ignore) {
            }
            openDialog = null;
        }
    }

    /** 内核状态变化（连接/断开/切网重建）时刷新弹窗，否则状态文字会停在旧值 */
    private static final LocalTunnelManager.Listener STATE_LISTENER = (state, message) -> {
        if (rebuilding) {
            return;
        }
        final BaseFragment fragment = openFragment;
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        AndroidUtilities.runOnUIThread(() -> {
            if (rebuilding || openDialog == null) {
                return;
            }
            // 刚重建过就跳过：删除当前节点会同时触发 disconnect 的状态回调，
            // 否则会出现"关→开→关→开"的闪烁
            if (System.currentTimeMillis() - lastShowAt < 300) {
                return;
            }
            rebuilding = true;
            try {
                show(fragment);
            } finally {
                rebuilding = false;
            }
        });
    };

    private VlessProxyUi() {
    }

    // ==================================================================
    // 弹窗 A：节点列表
    // ==================================================================

    public static void show(final BaseFragment fragment) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        // 关键：先关掉可能还开着的旧弹窗，否则会叠成两层
        dismissOpenDialog();
        lastShowAt = System.currentTimeMillis();
        final List<String> manual = VlessPreferences.getManualLinks();
        final List<String> sub = VlessPreferences.getSubLinks();
        final String active = VlessPreferences.getActive();
        final boolean running = LocalTunnelManager.isRunning();

        final AlertDialog[] dialogRef = new AlertDialog[1];
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);

        content.addView(statusView(activity, running, active));

        if (manual.isEmpty() && sub.isEmpty()) {
            content.addView(hintView(activity,
                    "还没有节点。\n可用下面两项粘贴链接或扫二维码添加，\n也可以到同一级的「订阅」里导入。"));
        } else {
            if (!manual.isEmpty()) {
                content.addView(sectionHeader(activity, "手动添加 (" + manual.size() + ")"));
                for (String link : manual) {
                    content.addView(nodeRow(activity, link, link.equals(active), false, dialogRef, fragment));
                }
            }
            if (!sub.isEmpty()) {
                content.addView(sectionHeader(activity, "订阅节点 (" + sub.size() + ")"));
                for (String link : sub) {
                    if (VlessStore.contains(manual, link)) {
                        continue;
                    }
                    content.addView(nodeRow(activity, link, link.equals(active), true, dialogRef, fragment));
                }
            }
        }

        content.addView(actionRow(activity, "输入节点", v -> {
            if (dialogRef[0] != null) {
                dialogRef[0].dismiss();
            }
            showNodeInput(fragment);
        }));
        content.addView(actionRow(activity, "扫描二维码输入节点", v -> {
            if (dialogRef[0] != null) {
                dialogRef[0].dismiss();
            }
            scanNode(fragment);
        }));

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(content);

        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle(running ? "VLESS 节点（已连接）" : "VLESS 节点")
                .setView(scroll)
                .setNegativeButton(running ? "断开隧道" : "关闭", (dialog, which) -> {
                    if (running) {
                        disconnect();
                    }
                });
        dialogRef[0] = builder.show();
        openDialog = dialogRef[0];
        openFragment = fragment;
        LocalTunnelManager.addListener(STATE_LISTENER);
        openDialog.setOnDismissListener(d -> {
            if (openDialog == d) {
                openDialog = null;
                openFragment = null;
                LocalTunnelManager.removeListener(STATE_LISTENER);
            }
        });
    }

    // ==================================================================
    // 弹窗 B：订阅
    // ==================================================================

    public static void showSubscription(final BaseFragment fragment) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        dismissOpenDialog();
        lastShowAt = System.currentTimeMillis();
        final String url = VlessPreferences.getSubUrl();
        final int count = VlessPreferences.getSubLinks().size();

        final AlertDialog[] dialogRef = new AlertDialog[1];
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);

        content.addView(sectionHeader(activity, "当前订阅"));
        content.addView(infoView(activity,
                url == null ? "未设置" : VlessUiUtils.maskUrl(url),
                url == null ? "用下面两项添加订阅地址" : ("已导入 " + count + " 个节点")));

        content.addView(actionRow(activity, "输入订阅链接", v -> {
            if (dialogRef[0] != null) {
                dialogRef[0].dismiss();
            }
            showSubUrlInput(fragment);
        }));
        content.addView(actionRow(activity, "扫描二维码输入链接", v -> {
            if (dialogRef[0] != null) {
                dialogRef[0].dismiss();
            }
            scanSubscription(fragment);
        }));
        content.addView(actionRow(activity, "更新订阅", v -> {
            if (dialogRef[0] != null) {
                dialogRef[0].dismiss();
            }
            updateSubscription(fragment);
        }));

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(content);

        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle("订阅")
                .setView(scroll)
                .setPositiveButton("清除订阅", (dialog, which) -> {
                    if (url == null) {
                        VlessUiUtils.toast("还没有订阅");
                        return;
                    }
                    confirmClearSubscription(fragment);
                })
                .setNegativeButton("关闭", null);
        dialogRef[0] = builder.show();
    }

    // ==================================================================
    // 输入节点
    // ==================================================================

    private static void showNodeInput(final BaseFragment fragment) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        final EditText input = new EditText(activity);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_VARIATION_URI);
        input.setHint("vless://…（一行一条，可一次粘多条）");
        input.setMinLines(3);
        input.setGravity(Gravity.TOP | Gravity.LEFT);

        new AlertDialog.Builder(activity)
                .setTitle("输入节点")
                .setView(input)
                .setPositiveButton("确认添加", (dialog, which) -> {
                    String text = input.getText() == null ? "" : input.getText().toString();
                    importManual(fragment, text);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static void importManual(final BaseFragment fragment, String text) {
        List<String> parsed = VlessStore.parse(text);
        if (parsed.isEmpty()) {
            VlessUiUtils.toast("没找到 vless:// 开头的链接");
            return;
        }
        VlessPreferences.setManualLinks(
                VlessStore.add(VlessStore.join(VlessPreferences.getManualLinks()), text));
        VlessUiUtils.toast("已添加 " + parsed.size() + " 个节点");
        if (fragment.getParentActivity() != null) {
            show(fragment);
        }
    }

    // ==================================================================
    // 订阅相关
    // ==================================================================

    private static void showSubUrlInput(final BaseFragment fragment) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        final EditText input = new EditText(activity);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setHint("https://…（订阅地址）");
        String current = VlessPreferences.getSubUrl();
        if (current != null) {
            input.setText(current);
        }

        new AlertDialog.Builder(activity)
                .setTitle("输入订阅链接")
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
                    showSubscription(fragment);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static void confirmClearSubscription(final BaseFragment fragment) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        new AlertDialog.Builder(activity)
                .setTitle("清除订阅")
                .setMessage("会删除订阅地址和所有订阅节点。\n手动添加的节点不受影响。")
                .setPositiveButton("清除", (dialog, which) -> {
                    String active = VlessPreferences.getActive();
                    boolean activeWasSub = active != null && VlessPreferences.isSubscriptionLink(active);
                    VlessPreferences.clearSubscription();
                    if (activeWasSub) {
                        LocalTunnelManager.stop();
                        VlessPreferences.setActive(null);
                        VlessPreferences.setSuspended(false);
                    }
                    VlessUiUtils.toast("订阅已清除" + (activeWasSub ? "，当前节点已断开" : ""));
                    if (fragment.getParentActivity() != null) {
                        showSubscription(fragment);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static void updateSubscription(final BaseFragment fragment) {
        final String url = VlessPreferences.getSubUrl();
        if (url == null) {
            VlessUiUtils.toast("还没有订阅地址");
            return;
        }
        VlessUiUtils.toast("正在更新订阅…");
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
                if (err != null) {
                    VlessUiUtils.toast("更新失败：" + err + "\n已保留原有节点");
                    return;
                }
                if (r == null || r.links.isEmpty()) {
                    VlessUiUtils.toast("订阅里没有 vless 节点，已保留原有节点");
                    return;
                }

                List<String> links = r.links.size() > MAX_LINKS
                        ? r.links.subList(0, MAX_LINKS) : r.links;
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

                if (fragment.getParentActivity() != null) {
                    showSubscription(fragment);
                }
            });
        });
    }

    // ==================================================================
    // 扫码
    // ==================================================================

    private static void scanNode(final BaseFragment fragment) {
        VlessQrHelper.requestScan(fragment, text -> {
            if (text == null) {
                return;
            }
            String value = text.trim();
            if (!value.toLowerCase(java.util.Locale.ROOT).startsWith("vless://")) {
                VlessUiUtils.toast("这个二维码不是 vless 节点");
                return;
            }
            if (VlessStore.parse(value).isEmpty()) {
                VlessUiUtils.toast("这个二维码内容无法解析");
                return;
            }
            // 扫描页会自行关闭，延后一点再改栈
            AndroidUtilities.runOnUIThread(() -> {
                VlessPreferences.setManualLinks(
                        VlessStore.add(VlessStore.join(VlessPreferences.getManualLinks()), value));
                VlessUiUtils.toast("已添加 1 个节点");
                if (fragment.getParentActivity() != null) {
                    show(fragment);
                }
            }, 250);
        });
    }

    private static void scanSubscription(final BaseFragment fragment) {
        VlessQrHelper.requestScan(fragment, text -> {
            if (text == null) {
                return;
            }
            String value = text.trim();
            String lower = value.toLowerCase(java.util.Locale.ROOT);
            if (lower.startsWith("vless://")) {
                VlessUiUtils.toast("这是节点二维码，请在「VLESS 节点」里扫");
                return;
            }
            if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
                VlessUiUtils.toast("这个二维码不是订阅链接");
                return;
            }
            VlessPreferences.setSubUrl(value);
            AndroidUtilities.runOnUIThread(() -> {
                if (fragment.getParentActivity() == null) {
                    return;
                }
                VlessUiUtils.toast("订阅地址已更新，正在拉取节点…");
                updateSubscription(fragment);
            }, 250);
        });
    }

    // ==================================================================
    // 连接 / 断开 / 删除
    // ==================================================================

    private static void connect(final BaseFragment fragment, final VlessConfig config, final String link) {
        final Context app = ApplicationLoader.applicationContext;
        // 先落盘选中项：start() 会同步广播 STATE_RUNNING，顺序反了界面拿不到节点名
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
                FileLog.e(t);
                error = t.getMessage();
            }
            final boolean success = ok;
            final String message = error;
            AndroidUtilities.runOnUIThread(() -> {
                if (success) {
                    VlessUiUtils.toast("已连接：" + config.getName());
                    if (fragment.getParentActivity() != null) {
                        show(fragment);
                    }
                } else {
                    VlessPreferences.setActive(null);
                    LocalTunnelManager.notifyState();
                    VlessUiUtils.toast("连接失败" + (message == null ? "" : "：" + message));
                }
            });
        }, "vless-connect").start();
    }

    private static void disconnect() {
        // 先清状态再 stop()，否则 STOPPED 通知到达时 active 还在，界面会显示"已连接"
        VlessPreferences.setActive(null);
        VlessPreferences.setSuspended(false);
        LocalTunnelManager.stop();
        VlessUiUtils.toast("隧道已断开");
    }

    /** 长按菜单：重命名 / 删除。手动与订阅节点都支持。 */
    private static void showNodeMenu(final BaseFragment fragment, final String link, final boolean fromSubscription) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        new AlertDialog.Builder(activity)
                .setItems(new CharSequence[]{"重命名", "删除"}, (dialog, which) -> {
                    if (which == 0) {
                        showRenameDialog(fragment, link);
                    } else {
                        confirmDelete(fragment, link, fromSubscription);
                    }
                })
                .show();
    }

    private static void showRenameDialog(final BaseFragment fragment, final String link) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        final EditText input = new EditText(activity);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setText(VlessPreferences.getDisplayName(link));
        input.setSelection(input.getText() == null ? 0 : input.getText().length());

        new AlertDialog.Builder(activity)
                .setTitle("重命名节点")
                .setMessage("留空则恢复为原始名称。")
                .setView(input)
                .setPositiveButton("保存", (dialog, which) -> {
                    String name = input.getText() == null ? "" : input.getText().toString().trim();
                    VlessPreferences.setAlias(link, name);
                    VlessUiUtils.toast(name.isEmpty() ? "已恢复原始名称" : "已重命名为「" + name + "」");
                    if (fragment.getParentActivity() != null) {
                        show(fragment);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static void confirmDelete(final BaseFragment fragment, final String link, final boolean fromSubscription) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        new AlertDialog.Builder(activity)
                .setTitle("删除节点")
                .setMessage("确定删除「" + VlessPreferences.getDisplayName(link) + "」？"
                        + (fromSubscription ? "\n它是订阅节点，下次更新订阅可能会重新出现。" : ""))
                .setPositiveButton("删除", (dialog, which) -> {
                    deleteNode(fragment, link, fromSubscription);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static void deleteNode(final BaseFragment fragment, final String link, final boolean fromSubscription) {
        if (fromSubscription) {
            // 不做墓碑：只从当前列表移除，下次更新订阅若它还在，会重新出现（这是允许的）
            VlessPreferences.setSubLinks(
                    VlessStore.remove(VlessStore.join(VlessPreferences.getSubLinks()), link));
        } else {
            VlessPreferences.setManualLinks(
                    VlessStore.remove(VlessStore.join(VlessPreferences.getManualLinks()), link));
        }
        VlessPreferences.setAlias(link, null);
        if (link.equals(VlessPreferences.getActive())) {
            disconnect();
        }
        VlessUiUtils.toast("已删除");
        if (fragment.getParentActivity() != null) {
            show(fragment);
        }
    }

    // ==================================================================
    // 视图
    // ==================================================================

    private static View nodeRow(final Activity activity, final String link, boolean isActive,
                                final boolean fromSubscription, final AlertDialog[] dialogRef,
                                final BaseFragment fragment) {
        VlessConfig parsed = null;
        try {
            parsed = VlessUriParser.parse(link);
        } catch (VlessParseException ignore) {
        }
        final VlessConfig config = parsed;

        String title;
        String value;
        if (config != null) {
            title = (isActive ? "● " : "○ ") + (fromSubscription ? "⇣ " : "") + VlessPreferences.getDisplayName(link);
            value = config.describe();
        } else {
            title = "⚠ 无法解析的链接";
            value = VlessUiUtils.maskUrl(link);
        }

        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(10), AndroidUtilities.dp(20), AndroidUtilities.dp(10));
        row.setBackground(TelegramUi.getSelectableBackground(activity));
        row.setClickable(true);

        TextView main = new TextView(activity);
        main.setText(title);
        main.setTextSize(16);
        main.setTextColor(config != null ? TelegramUi.textColor(activity) : TelegramUi.errorColor(activity));
        main.setTypeface(isActive ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);

        TextView sub = new TextView(activity);
        sub.setText(value);
        sub.setTextSize(13);
        sub.setTextColor(TelegramUi.hintColor(activity));
        sub.setPadding(0, AndroidUtilities.dp(3), 0, 0);

        row.addView(main);
        row.addView(sub);

        row.setOnClickListener(v -> {
            if (config == null) {
                VlessUiUtils.toast("链接无法解析，删掉重新添加吧");
                return;
            }
            if (dialogRef[0] != null) {
                dialogRef[0].dismiss();
            }
            connect(fragment, config, link);
        });
        row.setOnLongClickListener(v -> {
            showNodeMenu(fragment, link, fromSubscription);
            return true;
        });
        return row;
    }

    private static View actionRow(Activity activity, String text, View.OnClickListener onClick) {
        TextView tv = new TextView(activity);
        tv.setText(text);
        tv.setTextSize(16);
        tv.setTextColor(TelegramUi.textColor(activity));
        tv.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(14), AndroidUtilities.dp(20), AndroidUtilities.dp(14));
        tv.setBackground(TelegramUi.getSelectableBackground(activity));
        tv.setClickable(true);
        tv.setOnClickListener(onClick);
        return tv;
    }

    private static View sectionHeader(Activity activity, String text) {
        TextView tv = new TextView(activity);
        tv.setText(text);
        tv.setTextSize(13);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(TelegramUi.hintColor(activity));
        tv.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(14), AndroidUtilities.dp(20), AndroidUtilities.dp(4));
        return tv;
    }

    private static View infoView(Activity activity, String value, String subtitle) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(10), AndroidUtilities.dp(20), AndroidUtilities.dp(10));

        TextView main = new TextView(activity);
        main.setText(value);
        main.setTextSize(15);
        main.setTextColor(TelegramUi.textColor(activity));

        TextView sub = new TextView(activity);
        sub.setText(subtitle);
        sub.setTextSize(13);
        sub.setTextColor(TelegramUi.hintColor(activity));
        sub.setPadding(0, AndroidUtilities.dp(3), 0, 0);

        box.addView(main);
        box.addView(sub);
        return box;
    }

    /** 顶部状态行：把"连接状态"从圆点里拆出来，圆点只表示选中 */
    private static View statusView(Activity activity, boolean running, String active) {
        String text;
        if (active == null) {
            text = "状态：未选择节点";
        } else if (running) {
            String name = null;
            try {
                name = VlessUriParser.parse(active).getName();
            } catch (VlessParseException ignore) {
            }
            text = "状态：已连接" + (name == null ? "" : " · " + name);
        } else {
            text = "状态：已断开（点节点重新连接）";
        }
        TextView tv = new TextView(activity);
        tv.setText(text);
        tv.setTextSize(13);
        tv.setTextColor(TelegramUi.hintColor(activity));
        tv.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(10), AndroidUtilities.dp(20), AndroidUtilities.dp(10));
        return tv;
    }

    private static View hintView(Activity activity, String text) {
        TextView tv = new TextView(activity);
        tv.setText(text);
        tv.setTextSize(14);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(20), AndroidUtilities.dp(20), AndroidUtilities.dp(20));
        return tv;
    }
}
