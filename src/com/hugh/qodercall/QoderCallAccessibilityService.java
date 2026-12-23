package com.hugh.qodercall;

import android.accessibilityservice.AccessibilityService;
import android.content.SharedPreferences;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;

public class QoderCallAccessibilityService extends AccessibilityService {
    private static final String TAG = "QoderCallService";
    private static final String QODER_CN_PKG = "com.qoder.mobile.cn";

    private final AutomationDecider decider = new AutomationDecider();
    private long activeRequestAt = -1L;
    private long lastEvalAt = 0L;
    private boolean timeoutNotified = false;

    private static final class Found {
        final AutomationDecider.Signals s = new AutomationDecider.Signals();
        AccessibilityNodeInfo localTab;
        AccessibilityNodeInfo newTask;
        AccessibilityNodeInfo modelSelector;
        AccessibilityNodeInfo targetModelRow;
        AccessibilityNodeInfo guideStart;
        AccessibilityNodeInfo startConversation;
        AccessibilityNodeInfo overlayCancel;
        boolean chooserMode = false;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        SharedPreferences prefs = StateStore.prefs(this);
        long reqAt = prefs.getLong(StateStore.KEY_REQUEST_AT, 0L);
        long doneAt = prefs.getLong(StateStore.KEY_DONE_AT, -1L);
        long now = System.currentTimeMillis();

        if (reqAt <= 0L || doneAt == reqAt) return;

        if (now - reqAt > AutomationDecider.COMMAND_TTL_MS) {
            prefs.edit().putLong(StateStore.KEY_DONE_AT, reqAt).apply();
            if (!timeoutNotified) {
                timeoutNotified = true;
                safeToast("未能在「本机 + 免费-自动-NEW」下进入语音，已停止操作（未改用 Auto）。请检查电脑远程控制与模型列表后重试。");
            }
            return;
        }

        if (now - lastEvalAt < 350L) return;
        lastEvalAt = now;

        if (reqAt != activeRequestAt) {
            activeRequestAt = reqAt;
            timeoutNotified = false;
            decider.resetForNewCommand();
        }

        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;
        try {
            CharSequence pkg = root.getPackageName();
            if (pkg != null && !QODER_CN_PKG.contentEquals(pkg)) return;
            Found f = new Found();
            int[] budget = new int[]{1400};
            collect(root, f, budget, 0);
            finalizeSignals(f);

            AutomationDecider.Decision d = decider.decide(f.s, now);
            if (d.action == AutomationDecider.Action.ALREADY_ACTIVE) {
                prefs.edit().putLong(StateStore.KEY_DONE_AT, reqAt).apply();
                Log.i(TAG, "Voice conversation active with local/free-auto flow.");
                return;
            }
            if (d.action == AutomationDecider.Action.FAIL_TERMINAL) {
                prefs.edit().putLong(StateStore.KEY_DONE_AT, reqAt).apply();
                safeToast("未找到可选的「免费-自动-NEW」模型，已停在语音前（未用 Auto 代跑）。请确认连接的是本机电脑而非云端。");
                return;
            }

            if (d.action == AutomationDecider.Action.CLOSE_MODEL_SHEET) {
                if (performGlobalAction(GLOBAL_ACTION_BACK)) {
                    decider.markExecuted(d.action, now);
                    Log.i(TAG, "Closed model sheet after target row timeout.");
                }
                return;
            }

            AccessibilityNodeInfo target = null;
            switch (d.action) {
                case CLICK_NEW_TASK: target = f.newTask; break;
                case CLICK_LOCAL_TAB: target = f.localTab; break;
                case OPEN_MODEL_SELECTOR: target = f.modelSelector; break;
                case SELECT_TARGET_MODEL: target = f.targetModelRow; break;
                case CLICK_GUIDE_START: target = f.guideStart; break;
                case CLICK_START_CONVERSATION: target = f.startConversation; break;
                case DISMISS_OVERLAY: target = f.overlayCancel; break;
                default: break;
            }
            if (target != null && performClick(target)) {
                decider.markExecuted(d.action, now);
                Log.i(TAG, "Executed action: " + d.action);
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Transient node error, retry on next event.");
        }
    }

    private void finalizeSignals(Found f) {
        f.s.overlayCancel = f.overlayCancel != null;
        f.s.guideStart = f.guideStart != null;
        f.s.startConversation = f.startConversation != null;
        f.s.newTaskAvailable = f.newTask != null;
        f.s.modelSelectorAvailable = f.modelSelector != null;
        f.s.localTabAvailable = f.localTab != null;
        f.s.targetModelRowPresent = f.targetModelRow != null;
    }

    @Override
    public void onInterrupt() {
        decider.resetForNewCommand();
    }

    private void collect(AccessibilityNodeInfo node, Found f, int[] budget, int depth) {
        if (node == null || budget[0]-- <= 0 || depth > 80) return;

        String text = norm(node.getText());
        String desc = norm(node.getContentDescription());
        String label = !text.isEmpty() ? text : desc;
        String alt = !desc.isEmpty() ? desc : text;
        boolean hasLocal = label.equals("本地") || alt.equals("本地");
        boolean hasConnectPc = label.equals("连接电脑") || alt.equals("连接电脑");
        boolean hasCloudTab = label.equals("云端工作") || alt.equals("云端工作");

        if ("结束语音对话".equals(label) || "结束语音对话".equals(alt)) {
            f.s.voiceActive = true;
        }
        if (label.contains("显示语音悬浮球？") || desc.contains("显示语音悬浮球？")
                || label.startsWith("开启「显示在其他应用上层」权限")
                || desc.startsWith("开启「显示在其他应用上层」权限")) {
            f.s.overlayPrompt = true;
        }
        if (label.contains("语音对话需要麦克风权限") || desc.contains("语音对话需要麦克风权限")) {
            f.s.micPermissionPrompt = true;
        }

        // 新建任务落地页特征：连接电脑/云端工作切换标签，或新建页输入框提示
        if (hasConnectPc || hasCloudTab || label.contains("描述你的任务...") || desc.contains("描述你的任务...")) {
            f.s.onNewTaskPage = true;
        }
        // 云端工作当前态证据：顶部云端标签被选中，或页面出现云端专属提示/副标题
        if (label.contains("在云端听候你的派遣") || label.contains("从这里发起你的云端任务")
                || desc.contains("在云端听候你的派遣") || desc.contains("从这里发起你的云端任务")) {
            f.s.cloudEvidence = true;
        }

        // 本地标签：优先「连接电脑」；若处于「选择环境」弹窗则认精确「本地」
        if (hasConnectPc && f.localTab == null) {
            AccessibilityNodeInfo c = clickableSelfOrAncestor(node);
            if (c != null) {
                f.localTab = c;
                if (c.isSelected() || (c.getParent() != null && c.getParent().isSelected())) f.s.localTabSelected = true;
            }
        }
        if (hasCloudTab) {
            AccessibilityNodeInfo c = clickableSelfOrAncestor(node);
            if (c != null && (c.isSelected() || (c.getParent() != null && c.getParent().isSelected()))) {
                f.s.cloudEvidence = true;
            }
        }

        // 模型选择器：精确文本或 contentDescription「选择模型」
        if (f.modelSelector == null && ("选择模型".equals(label) || "选择模型".equals(alt)
                || desc.contains("选择模型") || label.contains("选择模型"))) {
            AccessibilityNodeInfo c = clickableSelfOrAncestor(node);
            if (c != null) f.modelSelector = c;
        }

        // 目标免费自动路由组（显示名“免费-自动-NEW · routing group”或原始 group/new-1）
        if (containsTargetModel(label) || containsTargetModel(alt)) {
            AccessibilityNodeInfo c = clickableSelfOrAncestor(node);
            if (c != null) {
                f.targetModelRow = c; // 若模型弹窗处于打开状态，作为待点行；否则代表当前模型 chip 已匹配
                f.s.modelChipMatches = true;
            }
        }

        if (f.overlayCancel == null && ("暂不开启".equals(label) || "暂不开启".equals(alt))) {
            AccessibilityNodeInfo c = clickableSelfOrAncestor(node);
            if (c != null) f.overlayCancel = c;
        }
        if (f.guideStart == null && ("开始语音".equals(label) || "开始语音".equals(alt))) {
            AccessibilityNodeInfo c = clickableSelfOrAncestor(node);
            if (c != null) f.guideStart = c;
        }
        if (f.startConversation == null
                && ("开始语音对话".equals(label) || "开始语音对话".equals(alt))) {
            AccessibilityNodeInfo c = clickableSelfOrAncestor(node);
            if (c != null) f.startConversation = c;
        }
        if (f.newTask == null && ("新建任务".equals(label) || "新建任务".equals(alt))) {
            AccessibilityNodeInfo c = clickableSelfOrAncestor(node);
            if (c != null) f.newTask = c;
        }

        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) collect(child, f, budget, depth + 1);
        }
    }

    private boolean containsTargetModel(String s) {
        if (s == null || s.isEmpty()) return false;
        String lower = s.toLowerCase();
        return lower.contains("免费-自动-new") || lower.contains("group/new-1");
    }

    private AccessibilityNodeInfo clickableSelfOrAncestor(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo cur = node;
        for (int i = 0; i < 6 && cur != null; i++) {
            if (cur.isClickable() && cur.isEnabled()) return cur;
            cur = cur.getParent();
        }
        return null;
    }

    private boolean performClick(AccessibilityNodeInfo node) {
        try {
            return node.isEnabled() && node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static String norm(CharSequence cs) {
        if (cs == null) return "";
        return cs.toString().replaceAll("\\s+", "").trim();
    }

    private void safeToast(String msg) {
        try {
            Toast.makeText(getApplicationContext(), msg, Toast.LENGTH_LONG).show();
        } catch (RuntimeException ignored) {
        }
    }
}
