package com.hugh.qodercall;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private static final String QODER_CN_PKG = "com.qoder.mobile.cn";
    private boolean launchedThisInstance = false;
    private TextView statusView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        startOrShowSetup();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (launchedThisInstance) return;
        boolean awaiting = StateStore.prefs(this)
                .getBoolean(StateStore.KEY_AWAIT_ACCESSIBILITY, false);
        if (awaiting && isAccessibilityEnabled()) {
            StateStore.prefs(this).edit()
                    .putBoolean(StateStore.KEY_AWAIT_ACCESSIBILITY, false).apply();
            // 从系统无障碍设置返回后自动执行首次通话
            getWindow().getDecorView().postDelayed(new Runnable() {
                @Override public void run() {
                    if (!launchedThisInstance && isAccessibilityEnabled()) startQoderAndFinish();
                }
            }, 250L);
        } else if (statusView != null) {
            statusView.setText(isAccessibilityEnabled()
                    ? "已检测到无障碍服务已开启，点击下方按钮即可通话。"
                    : "当前还未开启无障碍服务。点下方按钮去系统设置中开启。");
        }
    }

    private void startOrShowSetup() {
        if (isAccessibilityEnabled()) {
            startQoderAndFinish();
        } else {
            showSetupUi();
        }
    }

    private void startQoderAndFinish() {
        if (launchedThisInstance) return;
        PackageManager pm = getPackageManager();
        Intent launch = pm.getLaunchIntentForPackage(QODER_CN_PKG);
        if (launch == null) {
            showSetupUi();
            if (statusView != null) statusView.setText("未检测到 Qoder CN 国内版（com.qoder.mobile.cn）。请先在魅族 20 上安装并登录。");
            Toast.makeText(this, "请先安装 Qoder CN 国内版", Toast.LENGTH_LONG).show();
            return;
        }
        launchedThisInstance = true;
        StateStore.requestCall(this);
        try {
            // 直接显式启动已导出的 com.qoder.mobile.MainActivity，跳过 DomesticLaunchActivity 启动页跳转
            Intent direct = new Intent(Intent.ACTION_MAIN);
            direct.setClassName(QODER_CN_PKG, "com.qoder.mobile.MainActivity");
            direct.addCategory(Intent.CATEGORY_LAUNCHER);
            direct.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                startActivity(direct);
            } catch (Exception directErr) {
                launch.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(launch);
            }
            overridePendingTransition(0, 0);
            finish();
        } catch (Exception e) {
            launchedThisInstance = false;
            StateStore.cancelPending(this);
            showSetupUi();
            if (statusView != null) statusView.setText("拉起 Qoder CN 失败：" + e.getClass().getSimpleName());
        }
    }

    private boolean isAccessibilityEnabled() {
        try {
            AccessibilityManager am = (AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
            if (am != null) {
                for (AccessibilityServiceInfo info : am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
                    if (info.getResolveInfo() != null && info.getResolveInfo().serviceInfo != null) {
                        String pkg = info.getResolveInfo().serviceInfo.packageName;
                        String cls = info.getResolveInfo().serviceInfo.name;
                        if (getPackageName().equals(pkg) && cls != null && cls.endsWith(".QoderCallAccessibilityService")) {
                            return true;
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable rounded(int color, int r) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(r));
        return d;
    }

    private void showSetupUi() {
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.rgb(245, 248, 250)));
        getWindow().setStatusBarColor(Color.rgb(245, 248, 250));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(28), dp(40), dp(28), dp(28));
        root.setBackgroundColor(Color.rgb(245, 248, 250));

        TextView badge = new TextView(this);
        badge.setText("🎤");
        badge.setTextSize(36);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(rounded(Color.rgb(39, 189, 81), 24));
        root.addView(badge, new LinearLayout.LayoutParams(dp(84), dp(84)));

        TextView title = new TextView(this);
        title.setText("可达鸭电话");
        title.setTextSize(23);
        title.setTextColor(Color.rgb(24, 38, 30));
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(18), 0, dp(10));
        root.addView(title);

        TextView desc = new TextView(this);
        desc.setText("可达鸭电话 v1.4.3 · 强制本机 + 免费自动模型\n\n基于真机控件 ID：直接点击模型药丸（modelRow）→ 自定义 → 免费-自动-NEW（group/new-1），核对药丸文本后点绿色语音钮。切不到目标模型会停在语音前，不拿 Auto 代跑。\n\n只需首次开启一次无障碍权限：在列表找到「Qoder 语音自动接通」，打开开关并确认系统提示，返回本页就会自动拨打。\n\n本应用自身不联网、不录音；首次进入 Qoder 如需登录或允许麦克风权限，请手动完成一次。");
        desc.setTextSize(15);
        desc.setTextColor(Color.rgb(75, 90, 82));
        desc.setLineSpacing(0, 1.3f);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.setMargins(0, 0, 0, dp(18));
        root.addView(desc, dLp);

        statusView = new TextView(this);
        statusView.setText(isAccessibilityEnabled()
                ? "已检测到无障碍服务已开启，点击下方按钮即可通话。"
                : "当前还未开启无障碍服务。点下方按钮去系统设置中开启。");
        statusView.setTextSize(14);
        statusView.setTextColor(Color.rgb(39, 150, 70));
        statusView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.setMargins(0, 0, 0, dp(18));
        root.addView(statusView, sLp);

        Button settings = new Button(this);
        settings.setText("去开启无障碍服务");
        settings.setTextSize(16);
        settings.setTextColor(Color.WHITE);
        settings.setBackground(rounded(Color.rgb(39, 189, 81), 14));
        settings.setOnClickListener(v -> openAccessibilitySettings());
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
        bLp.setMargins(0, 0, 0, dp(12));
        root.addView(settings, bLp);

        Button retry = new Button(this);
        retry.setText("无障碍已开启，立即通话");
        retry.setTextSize(15);
        retry.setTextColor(Color.rgb(30, 145, 65));
        retry.setBackground(rounded(Color.rgb(224, 247, 229), 14));
        retry.setOnClickListener(v -> {
            if (isAccessibilityEnabled()) startQoderAndFinish();
            else Toast.makeText(this, "还未检测到无障碍服务，请先在设置中开启「Qoder 语音自动接通」", Toast.LENGTH_LONG).show();
        });
        root.addView(retry, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50)));

        setContentView(root);
    }

    private void openAccessibilitySettings() {
        StateStore.prefs(this).edit().putBoolean(StateStore.KEY_AWAIT_ACCESSIBILITY, true).apply();
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }
}
