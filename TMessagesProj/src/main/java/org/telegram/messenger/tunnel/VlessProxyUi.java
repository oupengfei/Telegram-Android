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
import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.CameraScanActivity;

import java.util.List;

/**
 * VLESS 节点管理界面（对话框形态）。
 *
 * 结构：
 *   ── 手动添加 ──   手动导入的节点，可单独删除
 *   ── 订阅节点 ──   来自订阅，只能通过「立即更新」整体替换或「清除订阅」一起删掉
 *
 * 两者物理隔离（不同 SharedPreferences 键），更新订阅不会动到手动节点。
 */
public final class VlessProxyUi {

    /** 防御：异常大的订阅不应该把 UI 卡死 */
    private static final int MAX_LINKS = 500;

    private VlessProxyUi() {
    }

    // ==================================================================
    // 主对话框
    // ==================================================================

    public static void show(final BaseFragment fragment) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        final List<String> manual = VlessPreferences.getManualLinks();
        final List<String> sub = VlessPreferences.getSubLinks();
        final String active = VlessPreferences.getActive();
        final boolean running = LocalTunnelManager.isRunning();
        final String subUrl = VlessPreferences.getSubUrl();

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, AndroidUtilities.dp(8), 0, AndroidUtilities.dp(8));

        final AlertDialog[] dialogRef = new AlertDialog[1];

        if (manual.isEmpty() && sub.isEmpty()) {
            String text = "还没有节点。\n"
                    + "点「导入链接」粘贴 vless:// 链接（可多行），\n"
                    + "或用「扫码」直接扫节点/订阅二维码。";
            if (subUrl != null) {
                text += "\n\n订阅已设置，点「订阅」→「立即更新」拉取节点。";
            }
            box.addView(emptyView(activity, text));
        } else {
            if (!manual.isEmpty()) {
                box.addView(sectionHeader(activity, "手动添加 (" + manual.size() + ")"));
                for (String link : manual) {
                    box.addView(buildNodeRow(activity, link, link.equals(active) && running, false, dialogRef));
                }
            }
            if (!sub.isEmpty()) {
                box.addView(sectionHeader(activity, "订阅节点 (" + sub.size() + ")"));
                for (String link : sub) {
                    if (VlessStore.contains(manual, link)) {
                        continue; // 与手动重复的以手动为准，不在订阅组里重复显示
                    }
                    box.addView(buildNodeRow(activity, link, link.equals(active) && running, true, dialogRef));
                }
            }
        }

        // 扫码入口放列表底部，比藏在"导入链接"里更容易发现
        box.addView(actionRow(activity, "扫码添加节点", v -> {
            if (dialogRef[0] != null) {
                dialogRef[0].dismiss();
            }
            scanQr(fragment, false);
        }));

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(box);

        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle(running ? "VLESS 节点（已连接）" : "VLESS 节点")
                .setView(scroll)
                .setPositiveButton("导入链接", (dialog, which) -> showImport(fragment))
                .setNeutralButton("订阅", (dialog, which) -> showSubscription(fragment))
                .setNegativeButton(running ? "断开隧道" : "关闭", (dialog, which) -> {
                    if (running) {
                        disconnect();
                    }
                });
        dialogRef[0] = builder.show();
    }

    private static TextView sectionHeader(Activity activity, String text) {
        TextView tv = new TextView(activity);
        tv.setText(text);
        tv.setTextSize(13);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(TelegramUi.hintColor(activity));
        tv.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(14), AndroidUtilities.dp(20), AndroidUtilities.dp(4));
        return tv;
    }

    private static TextView emptyView(Activity activity, String text) {
        TextView tv = new TextView(activity);
        tv.setText(text);
        tv.setTextSize(14);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(20), AndroidUtilities.dp(20), AndroidUtilities.dp(20));
        return tv;
    }

    private static View buildNodeRow(final Activity activity, final String link, boolean isActive,
                                     final boolean fromSubscription, final AlertDialog[] dialogRef) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(10), AndroidUtilities.dp(20), AndroidUtilities.dp(10));
        row.setBackground(TelegramUi.getSelectableBackground(activity));
        row.setClickable(true);

        VlessConfig parsed = null;
        try {
            parsed = VlessUriParser.parse(link);
        } catch (VlessParseException ignore) {
        }
        final VlessConfig config = parsed;

        TextView title = new TextView(activity);
        title.setTextSize(16);
        title.setTextColor(TelegramUi.textColor(activity));
        title.setTypeface(isActive ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        if (config != null) {
            String prefix = isActive ? "● " : "○ ";
            if (fromSubscription) {
                prefix += "⇣ ";
            }
            title.setText(prefix + config.getName());
        } else {
            title.setText("⚠ 这条链接无法解析");
            title.setTextColor(TelegramUi.errorColor(activity));
        }

        TextView subtitle = new TextView(activity);
        subtitle.setTextSize(13);
        subtitle.setTextColor(TelegramUi.hintColor(activity));
        subtitle.setPadding(0, AndroidUtilities.dp(3), 0, 0);
        if (config != null) {
            subtitle.setText(config.describe() + (fromSubscription ? "  · 订阅" : ""));
        } else {
            subtitle.setText(link);
        }

        row.addView(title);
        row.addView(subtitle);

        row.setOnClickListener(v -> {
            if (config == null) {
                toast("链接无法解析，删掉重新导入吧");
                return;
            }
            if (dialogRef[0] != null) {
                dialogRef[0].dismiss();
            }
            connect(config, link);
        });
        row.setOnLongClickListener(v -> {
            if (fromSubscription) {
                toast("订阅节点由订阅维护，请用「订阅」→「立即更新」或「清除订阅」");
            } else {
                confirmDelete(activity, link, config != null ? config.getName() : link);
            }
            return true;
        });
        return row;
    }

    // ==================================================================
    // 手动导入
    // ==================================================================

    private static void showImport(final BaseFragment fragment) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        final EditText input = new EditText(activity);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setHint("vless://…（一行一条，可一次粘多条）");
        input.setMinLines(3);
        input.setGravity(Gravity.TOP | Gravity.LEFT);

        new AlertDialog.Builder(activity)
                .setTitle("导入节点")
                .setView(input)
                .setPositiveButton("导入", (dialog, which) -> {
                    String text = input.getText() == null ? "" : input.getText().toString();
                    importManual(fragment, text);
                })
                .setNeutralButton("扫码", (dialog, which) -> scanQr(fragment, false))
                .setNegativeButton("取消", null)
                .show();
    }

    private static void importManual(final BaseFragment fragment, String text) {
        List<String> parsed = VlessStore.parse(text);
        if (parsed.isEmpty()) {
            toast("没找到 vless:// 开头的链接");
            return;
        }
        List<String> updated = VlessStore.add(VlessStore.join(VlessPreferences.getManualLinks()), text);
        VlessPreferences.setManualLinks(updated);
        toast("已导入 " + parsed.size() + " 个节点");
        if (fragment.getParentActivity() != null) {
            show(fragment);
        }
    }

    // ==================================================================
    // 订阅
    // ==================================================================

    private static void showSubscription(final BaseFragment fragment) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        final String url = VlessPreferences.getSubUrl();
        final int count = VlessPreferences.getSubLinks().size();

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(12), AndroidUtilities.dp(20), AndroidUtilities.dp(8));

        TextView info = new TextView(activity);
        info.setTextSize(14);
        if (url == null) {
            info.setText("还没有订阅地址。\n只会保留一条订阅；更新订阅不会影响手动添加的节点。");
        } else {
            info.setText("当前订阅：" + maskUrl(url) + "\n已导入节点：" + count + " 条");
        }
        box.addView(info);

        // 视图内的两个操作行（对话框只有三个按钮位，其余用行承载）
        box.addView(actionRow(activity, "手动输入订阅地址", v -> showSubUrlInput(fragment)));
        if (url != null) {
            box.addView(actionRow(activity, "清除订阅", v -> confirmClearSubscription(fragment)));
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle("订阅")
                .setView(box)
                .setPositiveButton(url == null ? "输入地址" : "立即更新", (dialog, which) -> {
                    if (url == null) {
                        showSubUrlInput(fragment);
                    } else {
                        updateSubscription(fragment);
                    }
                })
                .setNeutralButton("扫码", (dialog, which) -> scanQr(fragment, true))
                .setNegativeButton("关闭", null);
        builder.show();
    }

    private static View actionRow(Activity activity, String text, View.OnClickListener onClick) {
        TextView tv = new TextView(activity);
        tv.setText(text);
        tv.setTextSize(16);
        tv.setTextColor(TelegramUi.textColor(activity));
        tv.setPadding(0, AndroidUtilities.dp(14), 0, AndroidUtilities.dp(14));
        tv.setBackground(TelegramUi.getSelectableBackground(activity));
        tv.setClickable(true);
        tv.setOnClickListener(onClick);
        return tv;
    }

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
                .setTitle("订阅地址")
                .setMessage("保存后点「立即更新」才会拉取节点。")
                .setView(input)
                .setPositiveButton("保存", (dialog, which) -> {
                    String text = input.getText() == null ? "" : input.getText().toString().trim();
                    String lower = text.toLowerCase(java.util.Locale.ROOT);
                    if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
                        toast("订阅地址必须以 http:// 或 https:// 开头");
                        return;
                    }
                    VlessPreferences.setSubUrl(text);
                    toast("订阅地址已保存，点「立即更新」拉取");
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
                .setMessage("会删除订阅地址和所有订阅节点。\n手动添加的节点不会受影响。")
                .setPositiveButton("清除", (dialog, which) -> {
                    String active = VlessPreferences.getActive();
                    boolean activeWasSub = active != null && VlessPreferences.isSubscriptionLink(active);
                    VlessPreferences.clearSubscription();
                    if (activeWasSub) {
                        LocalTunnelManager.stop();
                        VlessPreferences.setActive(null);
                        VlessPreferences.setSuspended(false);
                    }
                    toast("订阅已清除" + (activeWasSub ? "，当前节点已断开" : ""));
                    if (fragment.getParentActivity() != null) {
                        show(fragment);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static void updateSubscription(final BaseFragment fragment) {
        final String url = VlessPreferences.getSubUrl();
        if (url == null) {
            toast("还没有订阅地址");
            return;
        }
        toast("正在更新订阅…");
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
                    // 失败保留旧节点，不清空
                    toast("更新失败：" + err + "\n已保留原有节点");
                    return;
                }
                if (r == null || r.links.isEmpty()) {
                    toast("订阅里没有 vless 节点，已保留原有节点");
                    return;
                }

                List<String> links = r.links.size() > MAX_LINKS
                        ? r.links.subList(0, MAX_LINKS)
                        : r.links;

                // 只写订阅键，手动节点完全不受影响
                VlessPreferences.setSubLinks(links);

                // 当前选中的节点若已不在任何列表里，停掉隧道
                String active = VlessPreferences.getActive();
                boolean activeLost = active != null && !VlessStore.contains(VlessPreferences.getAllLinks(), active);
                if (activeLost) {
                    LocalTunnelManager.stop();
                    VlessPreferences.setActive(null);
                    VlessPreferences.setSuspended(false);
                }

                StringBuilder msg = new StringBuilder("更新成功：").append(links.size()).append(" 条");
                if (r.ignored > 0) {
                    msg.append("，忽略 ").append(r.ignored).append(" 条非 vless");
                }
                if (r.links.size() > MAX_LINKS) {
                    msg.append("，仅保留前 ").append(MAX_LINKS).append(" 条");
                }
                if (activeLost) {
                    msg.append("\n当前节点已不在订阅中，已断开");
                }
                toast(msg.toString());

                BaseFragment parent = fragment;
                if (parent.getParentActivity() != null) {
                    show(parent);
                }
            });
        });
    }

    /** 订阅地址里通常带账号 token，界面上打码显示。 */
    static String maskUrl(String url) {
        if (url == null) {
            return "";
        }
        int schemeEnd = url.indexOf("://");
        int start = schemeEnd > 0 ? schemeEnd + 3 : 0;
        if (url.length() <= start + 12) {
            return url;
        }
        return url.substring(0, start + 12) + "…" + url.substring(url.length() - 4);
    }

    // ==================================================================
    // 扫码
    // ==================================================================

    private static void scanQr(final BaseFragment fragment, final boolean forSubscription) {
        CameraScanActivity.showAsSheet(fragment, false, CameraScanActivity.TYPE_QR,
                new CameraScanActivity.CameraScanActivityDelegate() {
                    @Override
                    public void didFindQr(String text) {
                        handleScanned(fragment, text, forSubscription);
                    }
                });
    }

    private static void handleScanned(final BaseFragment fragment, String text, boolean forSubscription) {
        if (text == null) {
            return;
        }
        String value = text.trim();
        String lower = value.toLowerCase(java.util.Locale.ROOT);

        if (lower.startsWith("vless://")) {
            if (forSubscription) {
                toast("这是节点二维码，不是订阅地址");
                return;
            }
            importManual(fragment, value);
            return;
        }

        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            VlessPreferences.setSubUrl(value);
            toast(forSubscription ? "订阅地址已保存，" + "点「立即更新」拉取" : "已识别为订阅地址，正在更新…");
            updateSubscription(fragment);
            return;
        }

        toast("这个二维码不是 vless 节点，也不是订阅链接");
    }

    // ==================================================================
    // 连接 / 断开 / 删除
    // ==================================================================

    private static void connect(final VlessConfig config, final String link) {
        final Context app = ApplicationLoader.applicationContext;
        // 先落盘选中项：start() 内部会同步广播 STATE_RUNNING，
        // 若此时 active 还没写，界面拿到的是 null，只能显示"已连接"而不是节点名。
        VlessPreferences.setActive(link);
        toast("正在连接 " + config.getName() + " …");
        new Thread(() -> {
            boolean ok = false;
            String error = null;
            try {
                String envPath = app.getFilesDir().getAbsolutePath();
                ok = LocalTunnelManager.switchTo(config, envPath);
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
                    toast("已连接：" + config.getName());
                } else {
                    VlessPreferences.setActive(null);
                    LocalTunnelManager.notifyState();
                    toast("连接失败" + (message == null ? "" : "：" + message));
                }
            });
        }, "vless-connect").start();
    }

    private static void disconnect() {
        // 顺序很重要：先清状态再 stop()，否则 STOPPED 通知到达时 active 还在，
        // 界面会显示成"已连接"。
        VlessPreferences.setActive(null);
        VlessPreferences.setSuspended(false);
        LocalTunnelManager.stop();
        toast("隧道已断开");
    }

    private static void confirmDelete(final Activity activity, final String link, String name) {
        new AlertDialog.Builder(activity)
                .setTitle("删除节点")
                .setMessage("确定删除「" + name + "」？")
                .setPositiveButton("删除", (dialog, which) -> {
                    VlessPreferences.setManualLinks(
                            VlessStore.remove(VlessStore.join(VlessPreferences.getManualLinks()), link));
                    if (link.equals(VlessPreferences.getActive())) {
                        disconnect();
                    }
                    toast("已删除");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static void toast(final String text) {
        AndroidUtilities.runOnUIThread(() -> {
            try {
                Toast.makeText(ApplicationLoader.applicationContext, text, Toast.LENGTH_LONG).show();
            } catch (Throwable ignore) {
            }
        });
    }
}
