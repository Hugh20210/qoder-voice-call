package com.hugh.qodercall;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.SharedPreferences;
import android.graphics.Path;
import android.graphics.Rect;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;

public class QoderCallAccessibilityService extends AccessibilityService {
    private static final String TAG = "QoderCallService";
    private static final String QODER_CN_PKG = "com.qoder.mobile.cn";
    private static final String ID_SHEET = "composer.modelSheet";
    private static final String ID_ROW = "composer.modelRow";
    private static final String ID_CUSTOM_TAB = "composer.modelGroup.custom";
    private static final String ID_LIST = "composer.modelList";
    private static final String ID_TARGET_OPTION = "composer.modelOption.magpie/group/new-1";
    private static final String ID_ADD = "composer.addButton";
    private static final String ID_START_VOICE = "composer.realtimeVoiceButton";

    private final AutomationDecider decider = new AutomationDecider();
    private long activeRequestAt = -1L;
    private long lastEvalAt = 0L;
    private boolean timeoutNotified = false;

    private static final class Found {
        final AutomationDecider.Signals s = new AutomationDecider.Signals();
        AccessibilityNodeInfo localChip;
        boolean cloudChipSelected = false;
        AccessibilityNodeInfo modelRow;
        AccessibilityNodeInfo customTab;
        AccessibilityNodeInfo targetOption;
        AccessibilityNodeInfo listScrollable;
        AccessibilityNodeInfo addButton;
        AccessibilityNodeInfo startVoice;
        AccessibilityNodeInfo guideStart;
        AccessibilityNodeInfo overlayCancel;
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
                safeToast("进入语音超时，已停止自动操作（未改用 Auto）。");
            }
            return;
        }
        if (now - lastEvalAt < 300L) return;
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
            int[] budget = new int[]{1800};
            collect(root, f, budget, 0);
            finalizeSignals(f);

            AutomationDecider.Decision d = decider.decide(f.s, now);
            if (d.action == AutomationDecider.Action.ALREADY_ACTIVE) {
                prefs.edit().putLong(StateStore.KEY_DONE_AT, reqAt).apply();
                Log.i(TAG, "Voice active with free-auto model.");
                return;
            }
            if (d.action == AutomationDecider.Action.FAIL_TERMINAL) {
                prefs.edit().putLong(StateStore.KEY_DONE_AT, reqAt).apply();
                safeToast("未能选中「免费-自动-NEW」，已停在语音前（未用其他模型代跑）。");
                return;
            }
            if (d.action == AutomationDecider.Action.CLOSE_MODEL_SHEET) {
                if (performGlobalAction(GLOBAL_ACTION_BACK)) decider.markExecuted(d.action, now);
                return;
            }
            if (d.action == AutomationDecider.Action.SCROLL_MODEL_LIST) {
                if (performListScroll(f.listScrollable)) {
                    decider.markExecuted(d.action, now);
                    Log.i(TAG, "Scrolled modelList.");
                }
                return;
            }

            AccessibilityNodeInfo target = null;
            switch (d.action) {
                case CLICK_LOCAL_TAB: target = f.localChip; break;
                case CLICK_ADD_BUTTON: target = f.addButton; break;
                case OPEN_MODEL_SELECTOR: target = f.modelRow; break;
                case CLICK_CUSTOM_MODEL_TAB: target = f.customTab; break;
                case SELECT_TARGET_MODEL: target = f.targetOption; break;
                case CLICK_START_CONVERSATION: target = f.startVoice; break;
                case CLICK_GUIDE_START: target = f.guideStart; break;
                case DISMISS_OVERLAY: target = f.overlayCancel; break;
                default: break;
            }
            if (target != null && performClick(target)) {
                decider.markExecuted(d.action, now);
                Log.i(TAG, "Executed action: " + d.action);
            } else if (d.action == AutomationDecider.Action.OPEN_MODEL_SELECTOR) {
                // 若 + 浮层挡住 modelRow 导致点击失败，先返回收起遮挡层再重试
                performGlobalAction(GLOBAL_ACTION_BACK);
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Transient node error, retry on next event.");
        }
    }

    private void finalizeSignals(Found f) {
        f.s.localTabSwitchNeeded = f.cloudChipSelected && f.localChip != null;
        f.s.modelRowPresent = f.modelRow != null;
        f.s.customTabPresent = f.customTab != null;
        f.s.customTabSelected = f.customTab != null && isSelectedUp(f.customTab, 1);
        f.s.targetOptionPresent = f.targetOption != null;
        f.s.modelListScrollable = f.listScrollable != null;
        f.s.addButtonPresent = f.addButton != null;
        f.s.startConversation = f.startVoice != null;
        f.s.guideStart = f.guideStart != null;
        f.s.overlayCancel = f.overlayCancel != null;
    }

    @Override
    public void onInterrupt() {
        decider.resetForNewCommand();
    }

    private void collect(AccessibilityNodeInfo node, Found f, int[] budget, int depth) {
        if (node == null || budget[0]-- <= 0 || depth > 90) return;

        String id = safeId(node);
        String text = norm(node.getText());
        String desc = norm(node.getContentDescription());
        String label = !text.isEmpty() ? text : desc;
        String alt = !desc.isEmpty() ? desc : text;
        String combined = label + "|" + alt;

        if (id.equals(ID_SHEET)) f.s.modelSheetOpen = true;
        if (id.contains("realtimeVoice.endButton") || "结束语音对话".equals(label) || "结束语音对话".equals(alt)) {
            f.s.voiceActive = true;
        }
        if (combined.contains("显示语音悬浮球？") || label.startsWith("开启「显示在其他应用上层」权限")
                || desc.startsWith("开启「显示在其他应用上层」权限")) {
            f.s.overlayPrompt = true;
        }
        if (combined.contains("语音对话需要麦克风权限")) f.s.micPermissionPrompt = true;

        if (id.equals(ID_CUSTOM_TAB) && f.customTab == null) f.customTab = node;
        if (id.equals(ID_TARGET_OPTION) && f.targetOption == null) {
            AccessibilityNodeInfo c = clickableSelfOrAncestor(node);
            f.targetOption = c != null ? c : node;
        }
        if (id.equals(ID_LIST) && node.isScrollable() && f.listScrollable == null) {
            f.listScrollable = node;
        }
        if (id.equals(ID_ROW) && f.modelRow == null) {
            AccessibilityNodeInfo c = clickableSelfOrAncestor(node);
            AccessibilityNodeInfo rowNode = c != null ? c : node;
            f.modelRow = rowNode;
            String rowText = collectSubtreeText(rowNode, new int[]{80}, 0);
            String low = rowText.toLowerCase();
            if (low.contains("免费-自动-new") || low.contains("group/new-1")) f.s.modelChipMatches = true;
        }
        if (id.equals(ID_ADD) && f.addButton == null) {
            f.addButton = clickableSelfOrAncestor(node);
        }
        if ((id.equals(ID_START_VOICE) || "开始语音对话".equals(label) || "开始语音对话".equals(alt)) && f.startVoice == null) {
            AccessibilityNodeInfo c = clickableSelfOrAncestor(node);
            if (c != null) f.startVoice = c;
        }
        if (f.guideStart == null && ("开始语音".equals(label) || "开始语音".equals(alt))) {
            AccessibilityNodeInfo c = clickableSelfOrAncestor(node);
            if (c != null) f.guideStart = c;
        }
        if (f.overlayCancel == null && ("暂不开启".equals(label) || "暂不开启".equals(alt))) {
            AccessibilityNodeInfo c = clickableSelfOrAncestor(node);
            if (c != null) f.overlayCancel = c;
        }

        // 顶部「云端」标签若被选中，找同组旁边的电脑设备标签切回本地
        if (depth <= 14 && ("云端".equals(label) || "云端".equals(alt))) {
            AccessibilityNodeInfo c = clickableSelfOrAncestor(node);
            if (c != null && isSelectedUp(c, 2)) {
                f.cloudChipSelected = true;
                if (f.localChip == null) f.localChip = findSiblingChip(c);
            }
        }

        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) collect(child, f, budget, depth + 1);
        }
    }

    private String collectSubtreeText(AccessibilityNodeInfo node, int[] budget, int depth) {
        if (node == null || budget[0]-- <= 0 || depth > 12) return "";
        StringBuilder sb = new StringBuilder();
        sb.append(node.getText() == null ? "" : node.getText().toString()).append(' ');
        sb.append(node.getContentDescription() == null ? "" : node.getContentDescription().toString()).append(' ');
        for (int i = 0; i < node.getChildCount(); i++) {
            sb.append(collectSubtreeText(node.getChild(i), budget, depth + 1)).append(' ');
        }
        return sb.toString();
    }

    private String safeId(AccessibilityNodeInfo node) {
        try { return node.getViewIdResourceName() == null ? "" : node.getViewIdResourceName(); }
        catch (RuntimeException e) { return ""; }
    }

    private boolean isSelectedUp(AccessibilityNodeInfo node, int levels) {
        AccessibilityNodeInfo cur = node;
        for (int i = 0; i < levels && cur != null; i++) {
            if (cur.isSelected()) return true;
            cur = cur.getParent();
        }
        return false;
    }

    private AccessibilityNodeInfo findSiblingChip(AccessibilityNodeInfo cloudChip) {
        AccessibilityNodeInfo parent = cloudChip.getParent();
        for (int level = 0; level < 2 && parent != null; level++) {
            for (int i = 0; i < parent.getChildCount(); i++) {
                AccessibilityNodeInfo child = parent.getChild(i);
                if (child == null || child == cloudChip) continue;
                String t = norm(child.getText());
                if ("云端".equals(t)) continue;
                AccessibilityNodeInfo clickable = clickableSelfOrAncestor(child);
                if (clickable == null) clickable = findClickableInside(child, 0);
                if (clickable != null) return clickable;
            }
            parent = parent.getParent();
        }
        return null;
    }

    private AccessibilityNodeInfo findClickableInside(AccessibilityNodeInfo node, int depth) {
        if (node == null || depth > 3) return null;
        if (node.isClickable() && node.isEnabled()) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo r = findClickableInside(node.getChild(i), depth + 1);
            if (r != null) return r;
        }
        return null;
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
        try { return node.isEnabled() && node.performAction(AccessibilityNodeInfo.ACTION_CLICK); }
        catch (RuntimeException e) { return false; }
    }

    private boolean performListScroll(AccessibilityNodeInfo listNode) {
        if (listNode == null) return false;
        try {
            if (listNode.isScrollable() && listNode.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                return true;
            }
            Rect b = new Rect();
            listNode.getBoundsInScreen(b);
            if (b.width() < 20 || b.height() < 100) return false;
            float cx = b.centerX();
            float startY = b.bottom - 50f;
            float endY = b.top + 50f;
            Path p = new Path();
            p.moveTo(cx, startY);
            p.lineTo(cx, endY);
            GestureDescription gd = new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(p, 0L, 320L)).build();
            return dispatchGesture(gd, null, null);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static String norm(CharSequence cs) {
        if (cs == null) return "";
        return cs.toString().replaceAll("\\s+", "").trim();
    }

    private void safeToast(String msg) {
        try { Toast.makeText(getApplicationContext(), msg, Toast.LENGTH_LONG).show(); }
        catch (RuntimeException ignored) {}
    }
}
