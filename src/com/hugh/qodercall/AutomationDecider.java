package com.hugh.qodercall;

/**
 * v1.3 纯 Java 决策器：基于真机确认的资源 ID（modelRow/modelSheet/custom/modelList/modelOption...）。
 * 强制选中「免费-自动-NEW」(magpie/group/new-1) 并核对模型药丸文本后才点语音；找不到则失败终止。
 */
public final class AutomationDecider {
    public static final long COMMAND_TTL_MS = 75_000L;

    public enum Action {
        NONE,
        WAIT_FOR_PERMISSION,
        DISMISS_OVERLAY,
        ALREADY_ACTIVE,
        CLICK_LOCAL_TAB,
        CLICK_ADD_BUTTON,
        OPEN_MODEL_SELECTOR,
        CLICK_CUSTOM_MODEL_TAB,
        SELECT_TARGET_MODEL,
        SCROLL_MODEL_LIST,
        CLOSE_MODEL_SHEET,
        CLICK_START_CONVERSATION,
        CLICK_GUIDE_START,
        FAIL_TERMINAL
    }

    public static final class Signals {
        public boolean overlayPrompt;
        public boolean overlayCancel;
        public boolean voiceActive;
        public boolean guideStart;
        public boolean micPermissionPrompt;
        public boolean localTabSwitchNeeded;
        public boolean modelSheetOpen;
        public boolean customTabPresent;
        public boolean customTabSelected;
        public boolean targetOptionPresent;
        public boolean modelListScrollable;
        public boolean modelRowPresent;
        public boolean modelChipMatches;
        public boolean addButtonPresent;
        public boolean startConversation;
    }

    public static final class Decision {
        public final Action action;
        public final boolean terminal;

        Decision(Action action, boolean terminal) {
            this.action = action;
            this.terminal = terminal;
        }
    }

    private boolean modelSelected = false;
    private int openAttempts = 0;
    private long sheetSince = 0L;
    private long lastOpenAt = Long.MIN_VALUE;
    private long lastCustomAt = Long.MIN_VALUE;
    private long lastSelectAt = Long.MIN_VALUE;
    private long lastScrollAt = Long.MIN_VALUE;
    private int scrolls = 0;
    private int addAttempts = 0;
    private long lastAddAt = Long.MIN_VALUE;
    private long lastLocalAt = Long.MIN_VALUE;
    private long lastVoiceAt = Long.MIN_VALUE;
    private long lastGuideAt = Long.MIN_VALUE;
    private long lastOverlayAt = Long.MIN_VALUE;
    private long lastCloseAt = Long.MIN_VALUE;

    public void resetForNewCommand() {
        modelSelected = false;
        openAttempts = 0;
        sheetSince = 0L;
        lastOpenAt = Long.MIN_VALUE;
        lastCustomAt = Long.MIN_VALUE;
        lastSelectAt = Long.MIN_VALUE;
        lastScrollAt = Long.MIN_VALUE;
        scrolls = 0;
        addAttempts = 0;
        lastAddAt = Long.MIN_VALUE;
        lastLocalAt = Long.MIN_VALUE;
        lastVoiceAt = Long.MIN_VALUE;
        lastGuideAt = Long.MIN_VALUE;
        lastOverlayAt = Long.MIN_VALUE;
        lastCloseAt = Long.MIN_VALUE;
    }

    public Decision decide(Signals s, long now) {
        if (s.overlayPrompt && s.overlayCancel) {
            return throttled(Action.DISMISS_OVERLAY, 1500L, lastOverlayAt, now);
        }
        if (s.voiceActive) {
            return new Decision(Action.ALREADY_ACTIVE, true);
        }
        if (s.micPermissionPrompt) {
            return new Decision(Action.WAIT_FOR_PERMISSION, false);
        }
        if (s.guideStart) {
            return throttled(Action.CLICK_GUIDE_START, 2200L, lastGuideAt, now);
        }
        if (s.localTabSwitchNeeded) {
            if (lastLocalAt == Long.MIN_VALUE || now - lastLocalAt >= 3000L) {
                return new Decision(Action.CLICK_LOCAL_TAB, false);
            }
            return new Decision(Action.NONE, false);
        }

        // 模型弹窗打开中：点目标选项 -> 切「自定义」标签 -> 滚动加载 -> 超时关弹窗重试
        if (s.modelSheetOpen) {
            if (s.targetOptionPresent) {
                return throttled(Action.SELECT_TARGET_MODEL, 2200L, lastSelectAt, now);
            }
            if (s.customTabPresent && !s.customTabSelected) {
                if (lastCustomAt == Long.MIN_VALUE || now - lastCustomAt >= 2000L) {
                    return new Decision(Action.CLICK_CUSTOM_MODEL_TAB, false);
                }
                return new Decision(Action.NONE, false);
            }
            if (sheetSince > 0L && now - sheetSince > 15000L) {
                if (lastCloseAt == Long.MIN_VALUE || now - lastCloseAt >= 2500L) {
                    return new Decision(Action.CLOSE_MODEL_SHEET, false);
                }
                return new Decision(Action.NONE, false);
            }
            if (sheetSince > 0L && now - sheetSince > 1200L && s.modelListScrollable
                    && scrolls < 12 && (lastScrollAt == Long.MIN_VALUE || now - lastScrollAt >= 1300L)) {
                return new Decision(Action.SCROLL_MODEL_LIST, false);
            }
            return new Decision(Action.NONE, false);
        }

        // 弹窗未打开：模型已核对为免费自动组才允许点绿色语音按钮
        boolean ready = modelSelected || s.modelChipMatches;
        if (ready) {
            if (s.startConversation && (lastVoiceAt == Long.MIN_VALUE || now - lastVoiceAt >= 5000L)) {
                return new Decision(Action.CLICK_START_CONVERSATION, false);
            }
            return new Decision(Action.NONE, false);
        }

        // 尚未选中目标模型：优先打开 modelRow，若首页模型药丸未显示则先点一次 + 展开草稿底栏
        if (s.modelRowPresent) {
            if (openAttempts >= 3) {
                return new Decision(Action.FAIL_TERMINAL, true);
            }
            if (lastOpenAt == Long.MIN_VALUE || now - lastOpenAt >= 3000L) {
                return new Decision(Action.OPEN_MODEL_SELECTOR, false);
            }
            return new Decision(Action.NONE, false);
        }
        if (s.addButtonPresent && addAttempts < 3
                && (lastAddAt == Long.MIN_VALUE || now - lastAddAt >= 3000L)) {
            return new Decision(Action.CLICK_ADD_BUTTON, false);
        }
        return new Decision(Action.NONE, false);
    }

    public void markExecuted(Action action, long now) {
        switch (action) {
            case DISMISS_OVERLAY: lastOverlayAt = now; break;
            case CLICK_LOCAL_TAB: lastLocalAt = now; break;
            case CLICK_ADD_BUTTON: addAttempts++; lastAddAt = now; break;
            case OPEN_MODEL_SELECTOR:
                openAttempts++;
                lastOpenAt = now;
                sheetSince = now;
                scrolls = 0;
                break;
            case CLICK_CUSTOM_MODEL_TAB: lastCustomAt = now; break;
            case SELECT_TARGET_MODEL:
                modelSelected = true;
                lastSelectAt = now;
                break;
            case SCROLL_MODEL_LIST: lastScrollAt = now; scrolls++; break;
            case CLOSE_MODEL_SHEET:
                sheetSince = 0L;
                lastCloseAt = now;
                lastOpenAt = now;
                break;
            case CLICK_START_CONVERSATION: lastVoiceAt = now; break;
            case CLICK_GUIDE_START: lastGuideAt = now; break;
            default: break;
        }
    }

    private Decision throttled(Action action, long cooldownMs, long lastAt, long now) {
        if (lastAt != Long.MIN_VALUE && now >= lastAt && now - lastAt < cooldownMs) {
            return new Decision(Action.NONE, false);
        }
        return new Decision(action, false);
    }
}
