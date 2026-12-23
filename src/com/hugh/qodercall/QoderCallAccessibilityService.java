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
        AccessibilityNodeInfo overlayCancel;
        AccessibilityNodeInfo guideStart;
        AccessibilityNodeInfo startConversation;
        AccessibilityNodeInfo newTask;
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
                safeToast("未自动找到语音入口，请在 Qoder 内手动点「开始语音对话」（如未登录请先登录）");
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
            Found found = new Found();
            int[] budget = new int[]{1200};
            collect(root, found, budget, 0);
            // 统一在遍历结束后计算按钮可见标志，避免子节点遍历先后顺序造成漏判
            found.s.overlayCancel = found.overlayCancel != null;
            found.s.guideStart = found.guideStart != null;
            found.s.startConversation = found.startConversation != null;
            found.s.newTask = found.newTask != null;

            AutomationDecider.Decision d = decider.decide(found.s, now);
            if (d.action == AutomationDecider.Action.ALREADY_ACTIVE) {
                prefs.edit().putLong(StateStore.KEY_DONE_AT, reqAt).apply();
                Log.i(TAG, "Voice conversation already active; automation finished.");
                return;
            }

            AccessibilityNodeInfo target = null;
            switch (d.action) {
                case DISMISS_OVERLAY: target = found.overlayCancel; break;
                case CLICK_GUIDE_START: target = found.guideStart; break;
                case CLICK_START_CONVERSATION: target = found.startConversation; break;
                case CLICK_NEW_TASK: target = found.newTask; break;
                default: break;
            }
            if (target != null && performClick(target)) {
                decider.markExecuted(d.action, now);
                Log.i(TAG, "Executed automation action: " + d.action);
            }
        } catch (RuntimeException e) {
            // 窗口切换瞬间节点失效属常见现象，等下一次无障碍事件即可
            Log.w(TAG, "Transient node error, will retry on next event.");
        }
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

        if (f.overlayCancel == null
                && ("暂不开启".equals(label) || "暂不开启".equals(alt))) {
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
