package com.hugh.qodercall;

import android.accessibilityservice.AccessibilityService;
import android.content.SharedPreferences;
import android.graphics.Rect;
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
        AccessibilityNodeInfo localChip;
        AccessibilityNodeInfo plusButton;
        AccessibilityNodeInfo plusButtonFallback;
        AccessibilityNodeInfo modelMenuItem;
        AccessibilityNodeInfo targetModelRow;
        AccessibilityNodeInfo scrollable;
        AccessibilityNodeInfo guideStart;
        AccessibilityNodeInfo startConversation;
        AccessibilityNodeInfo overlayCancel;
        boolean cloudChipSelected = false;
        boolean hasCamera = false;
        boolean hasFile = false;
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
                safeToast("未能在「本机 + 免费-自动-NEW」下进入语音，已停止操作（未改用 Auto）。请检查电脑远程控制后重试。");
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
            int[] budget = new int[]{1500};
            collect(root, f, budget, 0);
            if (f.plusButton == null) assignPlusByGeometry(root, f);
            finalizeSignals(f);

            AutomationDecider.Decision d = decider.decide(f.s, now);
            if (d.action == AutomationDecider.Action.ALREADY_ACTIVE) {
                prefs.edit().putLong(StateStore.KEY_DONE_AT, reqAt).apply();
                Log.i(TAG, "Voice conversation active with local/free-auto flow.");
                return;
            }
            if (d.action == AutomationDecider.Action.FAIL_TERMINAL) {
                prefs.edit().putLong(StateStore.KEY_DONE_AT, reqAt).apply();
                safeToast("未找到可选的「免费-自动-NEW」模型，已停在语音前（未用 Auto 代跑）。请确认顶部选中的是本机电脑。");
                return;
            }

            if (d.action == AutomationDecider.Action.CLOSE_MODEL_SHEET
                    || d.action == AutomationDecider.Action.CLOSE_PLUS_MENU) {
                if (performGlobalAction(GLOBAL_ACTION_BACK)) {
                    decider.markExecuted(d.action, now);
                    Log.i(TAG, "Executed back action: " + d.action);
                }
                return;
            }

            if (d.action == AutomationDecider.Action.SCROLL_MODEL_LIST) {
                if (performScroll(f.scrollable)) {
                    decider.markExecuted(d.action, now);
                    Log.i(TAG, "Scrolled model list looking for target model.");
                }
                return;
            }

            AccessibilityNodeInfo target = null;
            switch (d.action) {
                case CLICK_LOCAL_TAB: target = f.localChip; break;
                case OPEN_PLUS_MENU: target = f.plusButton != null ? f.plusButton : f.plusButtonFallback; break;
                case OPEN_MODEL_SELECTOR: target = f.modelMenuItem; break;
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
        f.s.localTabSwitchNeeded = f.cloudChipSelected && f.localChip != null;
        f.s.plusButtonAvailable = (f.plusButton != null || f.plusButtonFallback != null);
        f.s.modelMenuItemAvailable = (f.modelMenuItem != null);
        f.s.targetModelRowPresent = (f.targetModelRow != null);
        f.s.modelListScrollable = (f.scrollable != null);
        f.s.plusMenuOpen = f.hasCamera && f.hasFile;
        f.s.guideStart = (f.guideStart != null);
        f.s.startConversation = (f.startConversation != null);
        f.s.overlayCancel = (f.overlayCancel != null);
    }

    @Override
    public void onInterrupt() {
        decider.resetForNewCommand();
    }

    private void collect(AccessibilityNodeInfo node, Found f, int[] budget, int depth) {
        if (node == null || budget[0]-- <= 0 || depth > 80) return;

        String text = norm(node.getText());
        String desc = norm(node.getContentDescription());
        String viewId = norm(node.getViewIdResourceName());
        String label = !text.isEmpty() ? text : desc;
        String alt = !desc.isEmpty() ? desc : text;
        String combined = label + "|" + alt;

        if ("结束语音对话".equals(label) || "结束语音对话".equals(alt)
                || viewId.contains("realtimeVoice.endButton")) {
            f.s.voiceActive = true;
        }
        if (combined.contains("显示语音悬浮球？")
                || label.startsWith("开启「显示在其他应用上层」权限")
                || desc.startsWith("开启「显示在其他应用上层」权限")) {
            f.s.overlayPrompt = true;
        }
        if (combined.contains("语音对话需要麦克风权限")) {
            f.s.micPermissionPrompt = true;
        }

        if ("相机".equals(label) || "相机".equals(alt)) f.hasCamera = true;
        if ("文件".equals(label) || "文件".equals(alt)) f.hasFile = true;

        // 顶部「云端」芯片被选中时，找同组旁边的电脑设备芯片（例如 Mac-Mini-New）切换
        if (("云端".equals(label) || "云端".equals(alt)) && depth <= 14) {
            AccessibilityNodeInfo cloudClickable = clickableSelfOrAncestor(node);
            if (cloudClickable != null && isSelectedUp(cloudClickable, 2)) {
                f.cloudChipSelected = true;
                if (f.localChip == null) f.localChip = findSiblingChip(cloudClickable);
            }
        }
        // 新建落地页若是「云端工作 / 连接电脑」标签，也一并兼容
        if (("连接电脑".equals(label) || "连接电脑".equals(alt)) && f.localChip == null) {
            f.localChip = clickableSelfOrAncestor(node);
        }

        // 左下角 + 按钮：优先无障碍文案「打开输入选项」，其次文本“+”或 addButton 标识
        if (combined.contains("打开输入选项") || viewId.contains("composer.addButton")) {
            AccessibilityNodeInfo c = clickableSelfOrAncestor(node);
            if (c != null) f.plusButton = c;
        } else if ("+".equals(label) || "+".equals(alt)) {
            AccessibilityNodeInfo c = clickableSelfOrAncestor(node);
            if (c != null && f.plusButtonFallback == null) f.plusButtonFallback = c;
        }

        // + 菜单里的「模型」、选项面板「选择模型」，或任务详情「模型」行
        if (f.modelMenuItem == null
                && ("模型".equals(label) || "模型".equals(alt)
                    || "选择模型".equals(label) || "选择模型".equals(alt)
                    || desc.contains("选择模型"))) {
            AccessibilityNodeInfo c = clickableSelfOrAncestor(node);
            if (c != null) f.modelMenuItem = c;
        }

        // 免费-自动-NEW 路由组目标
        if (containsTargetModel(combined)) {
            AccessibilityNodeInfo c = clickableSelfOrAncestor(node);
            if (c != null) {
                if (f.targetModelRow == null) f.targetModelRow = c;
                f.s.modelChipMatches = true;
            }
        }

        if (f.scrollable == null && node.isScrollable()) {
            f.scrollable = node;
        }

        // 绿色实时语音钮：主标识 contentDescription「开始语音对话」，兼容「实时语音」及 realtimeVoiceButton 标签
        boolean startByLabel = ("开始语音对话".equals(label) || "开始语音对话".equals(alt));
        boolean startByFallback = ("实时语音".equals(label) || "实时语音".equals(alt))
                || viewId.contains("realtimeVoiceButton");
        if (f.startConversation == null && (startByLabel || startByFallback)) {
            AccessibilityNodeInfo c = clickableSelfOrAncestor(node);
            if (c != null) f.startConversation = c;
        }

        if (f.overlayCancel == null && ("暂不开启".equals(label) || "暂不开启".equals(alt))) {
            AccessibilityNodeInfo c = clickableSelfOrAncestor(node);
            if (c != null) f.overlayCancel = c;
        }
        if (f.guideStart == null && ("开始语音".equals(label) || "开始语音".equals(alt))) {
            AccessibilityNodeInfo c = clickableSelfOrAncestor(node);
            if (c != null) f.guideStart = c;
        }

        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) collect(child, f, budget, depth + 1);
        }
    }

    /** 纯图标 + 按钮没有文字时，以底部绿色语音按钮为锚点找同一横排最左侧的小图标按钮。 */
    private void assignPlusByGeometry(AccessibilityNodeInfo root, Found f) {
        if (f.startConversation == null) return;
        Rect anchor = new Rect();
        try { f.startConversation.getBoundsInScreen(anchor); } catch (RuntimeException e) { return; }
        if (anchor.width() <= 0 || anchor.height() <= 0) return;
        float density = getResources().getDisplayMetrics().density;
        int minSize = (int) (28 * density), maxSize = (int) (120 * density);
        int tolY = Math.max(anchor.height(), (int) (48 * density));
        int maxLeftX = (int) (getResources().getDisplayMetrics().widthPixels * 0.40f);

        f.plusButton = bestSquareButton(root, anchor.centerY(), anchor.left, tolY, minSize, maxSize, maxLeftX, new int[]{1500}, 0);
    }

    private AccessibilityNodeInfo bestSquareButton(AccessibilityNodeInfo node, int anchorY, int anchorLeft,
                                                   int tolY, int minSize, int maxSize, int maxLeftX,
                                                   int[] budget, int depth) {
        if (node == null || budget[0]-- <= 0 || depth > 80) return null;
        AccessibilityNodeInfo best = null;
        int bestLeft = Integer.MAX_VALUE;
        Rect tmp = new Rect();
        AccessibilityNodeInfo here = bestCandidate(node, anchorY, anchorLeft, tolY, minSize, maxSize, maxLeftX, tmp);
        if (here != null) {
            here.getBoundsInScreen(tmp);
            best = here;
            bestLeft = tmp.left;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo sub = bestSquareButton(node.getChild(i), anchorY, anchorLeft, tolY, minSize, maxSize, maxLeftX, budget, depth + 1);
            if (sub != null) {
                Rect r = new Rect();
                sub.getBoundsInScreen(r);
                if (r.left < bestLeft) { bestLeft = r.left; best = sub; }
            }
        }
        return best;
    }

    private AccessibilityNodeInfo bestCandidate(AccessibilityNodeInfo node, int anchorY, int anchorLeft,
                                                int tolY, int minSize, int maxSize, int maxLeftX, Rect tmp) {
        if (node == null) return null;
        try {
            if (!node.isClickable() || !node.isEnabled() || node.isEditable()) return null;
            node.getBoundsInScreen(tmp);
            int w = tmp.width(), h = tmp.height(), cy = tmp.centerY(), cx = tmp.centerX();
            if (w < minSize || h < minSize || w > maxSize || h > maxSize) return null;
            if (cx > maxLeftX || tmp.right >= anchorLeft) return null;
            if (Math.abs(cy - anchorY) > tolY) return null;
            if (w < h * 0.55f || w > h * 1.8f) return null;
            return node;
        } catch (RuntimeException e) {
            return null;
        }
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

    private boolean performScroll(AccessibilityNodeInfo node) {
        try {
            if (node != null && node.isScrollable() && node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                return true;
            }
        } catch (RuntimeException ignored) {
        }
        return false;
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
