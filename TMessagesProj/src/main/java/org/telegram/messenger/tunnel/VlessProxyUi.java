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
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;

import java.util.List;

/**
 * VLESS 节点的管理界面（对话框形态）。
 *
 * 为什么不做成独立页面：主页面的 Fragment 体系（simpleActionBar / RecyclerListView /
 * 主题描述）侵入面太大，而这里只需要"列表 + 导入 + 切换"。对话框用 Telegram 自己的
 * AlertDialog，主题、深色模式、字体都自动跟随。
 */
public final class VlessProxyUi {

    private VlessProxyUi() {
    }

    /** 打开节点管理对话框。 */
    public static void show(final BaseFragment fragment) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        final List<String> links = VlessPreferences.getLinks();
        final String active = VlessPreferences.getActive();
        final boolean running = LocalTunnelManager.isRunning();

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, AndroidUtilities.dp(8), 0, AndroidUtilities.dp(8));

        // 行点击时要用它关掉对话框，必须声明在列表构建之前
        final AlertDialog[] dialogRef = new AlertDialog[1];

        if (links.isEmpty()) {
            TextView empty = new TextView(activity);
            empty.setText("还没有节点。\n点下面「导入链接」，粘贴一条或多条 vless:// 链接，每行一条。");
            empty.setTextSize(14);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(20), AndroidUtilities.dp(20), AndroidUtilities.dp(20));
            box.addView(empty);
        } else {
            for (String link : links) {
                box.addView(buildNodeRow(activity, link, link.equals(active) && running, dialogRef));
            }
        }

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(box);

        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle(running ? "VLESS 节点（已连接）" : "VLESS 节点")
                .setView(scroll)
                .setPositiveButton("导入链接", (dialog, which) -> showImport(fragment))
                .setNegativeButton(running ? "断开隧道" : "关闭", (dialog, which) -> {
                    if (running) {
                        disconnect();
                    }
                });
        dialogRef[0] = builder.show();
    }

    private static View buildNodeRow(final Activity activity, final String link, boolean isActive,
                                     final AlertDialog[] dialogRef) {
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
        // lambda 只能捕获 effectively final 的变量，这里固化一份
        final VlessConfig config = parsed;

        TextView title = new TextView(activity);
        title.setTextSize(16);
        title.setTextColor(TelegramUi.textColor(activity));
        title.setTypeface(isActive ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        if (config != null) {
            title.setText((isActive ? "● " : "○ ") + config.getName());
        } else {
            title.setText("⚠ 这条链接无法解析");
            title.setTextColor(TelegramUi.errorColor(activity));
        }

        TextView subtitle = new TextView(activity);
        subtitle.setTextSize(13);
        subtitle.setTextColor(TelegramUi.hintColor(activity));
        subtitle.setPadding(0, AndroidUtilities.dp(3), 0, 0);
        subtitle.setText(config != null ? config.describe() : link);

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
            confirmDelete(activity, link, config != null ? config.getName() : link);
            return true;
        });
        return row;
    }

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
                    List<String> parsed = VlessStore.parse(text);
                    if (parsed.isEmpty()) {
                        toast("没找到 vless:// 开头的链接");
                        return;
                    }
                    List<String> updated = VlessStore.add(VlessStore.join(VlessPreferences.getLinks()), text);
                    VlessPreferences.setLinks(updated);
                    toast("已导入 " + parsed.size() + " 个节点");
                    if (fragment.getParentActivity() != null) {
                        show(fragment);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static void connect(final VlessConfig config, final String link) {
        final Context app = ApplicationLoader.applicationContext;
        // 先把选中项落盘：start() 内部会同步广播 STATE_RUNNING，
        // 若此时 active 还没写，界面拿到的是 null，只能显示"已连接"而不是节点名。
        VlessPreferences.setActive(link);
        toast("正在连接 " + config.getName() + " …");
        new Thread(() -> {
            boolean ok = false;
            String error = null;
            try {
                String envPath = app.getFilesDir().getAbsolutePath();
                // 用 switchTo 而不是 start：运行中切换节点时必须真正重启内核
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
                    // 回滚选中项，否则界面会显示一个其实没连上的节点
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
                    VlessPreferences.setLinks(VlessStore.remove(VlessStore.join(VlessPreferences.getLinks()), link));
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
                Toast.makeText(ApplicationLoader.applicationContext, text, Toast.LENGTH_SHORT).show();
            } catch (Throwable ignore) {
            }
        });
    }
}
