package com.hugh.qodercall;

/** v1.4 纯 Java 快速决策器：严格核对模型药丸文本为免费自动组后才允许点语音。 */
public final class AutomationDecider {
    public static final long COMMAND_TTL_MS = 60_000L;

    public enum Action {
        NONE, WAIT_FOR_PERMISSION, DISMISS_OVERLAY, ALREADY_ACTIVE,
        CLICK_LOCAL_TAB, CLICK_ADD_BUTTON, OPEN_MODEL_SELECTOR,
        CLICK_CUSTOM_MODEL_TAB, SELECT_TARGET_MODEL, CLOSE_SHEET_QUICK,
        SCROLL_MODEL_LIST, CLOSE_MODEL_SHEET,
        CLICK_START_CONVERSATION, CLICK_GUIDE_START, CLICK_BACK_NAV, FAIL_TERMINAL
    }

    public static final class Signals {
        public boolean overlayPrompt, overlayCancel, voiceActive, guideStart, micPermissionPrompt;
        public boolean localTabSwitchNeeded;
        public boolean modelSheetOpen, customTabPresent, customTabSelected;
        public boolean targetOptionPresent, modelListScrollable;
        public boolean modelRowPresent, modelChipMatches, addButtonPresent, startConversation;
        public boolean backNavAvailable;
    }

    public static final class Decision {
        public final Action action;
        public final boolean terminal;
        Decision(Action action, boolean terminal) { this.action = action; this.terminal = terminal; }
    }

    private int openAttempts = 0, scrolls = 0, addAttempts = 0;
    private long sheetSince = 0L;
    private long lastOpenAt = Long.MIN_VALUE, lastCustomAt = Long.MIN_VALUE, lastSelectAt = Long.MIN_VALUE;
    private long lastScrollAt = Long.MIN_VALUE, lastAddAt = Long.MIN_VALUE, lastLocalAt = Long.MIN_VALUE;
    private long lastVoiceAt = Long.MIN_VALUE, lastGuideAt = Long.MIN_VALUE, lastOverlayAt = Long.MIN_VALUE;
    private long lastCloseAt = Long.MIN_VALUE;
    private boolean closeQuickDone = false;
    private int backNavCount = 0;
    private long lastBackNavAt = Long.MIN_VALUE;

    public void resetForNewCommand() {
        openAttempts = 0; scrolls = 0; addAttempts = 0; sheetSince = 0L;
        lastOpenAt = Long.MIN_VALUE; lastCustomAt = Long.MIN_VALUE; lastSelectAt = Long.MIN_VALUE;
        lastScrollAt = Long.MIN_VALUE; lastAddAt = Long.MIN_VALUE; lastLocalAt = Long.MIN_VALUE;
        lastVoiceAt = Long.MIN_VALUE; lastGuideAt = Long.MIN_VALUE; lastOverlayAt = Long.MIN_VALUE;
        lastCloseAt = Long.MIN_VALUE; closeQuickDone = false;
        backNavCount = 0; lastBackNavAt = Long.MIN_VALUE;
    }

    public Decision decide(Signals s, long now) {
        if (s.overlayPrompt && s.overlayCancel) return throttled(Action.DISMISS_OVERLAY, 1200L, lastOverlayAt, now);
        if (s.voiceActive) return new Decision(Action.ALREADY_ACTIVE, true);
        if (s.micPermissionPrompt) return new Decision(Action.WAIT_FOR_PERMISSION, false);
        if (s.guideStart) return throttled(Action.CLICK_GUIDE_START, 1800L, lastGuideAt, now);
        if (s.localTabSwitchNeeded) {
            if (lastLocalAt == Long.MIN_VALUE || now - lastLocalAt >= 2500L) return new Decision(Action.CLICK_LOCAL_TAB, false);
            return new Decision(Action.NONE, false);
        }

        if (s.modelSheetOpen) {
            // 已在本次任务里点过目标行：给 500ms 动画时间，若弹窗还没关立即主动收起，随后核对药丸文本
            if (lastSelectAt != Long.MIN_VALUE) {
                if (!closeQuickDone && now - lastSelectAt >= 500L) return new Decision(Action.CLOSE_SHEET_QUICK, false);
                return new Decision(Action.NONE, false);
            }
            if (s.targetOptionPresent) return throttled(Action.SELECT_TARGET_MODEL, 1600L, lastSelectAt, now);
            if (s.customTabPresent && !s.customTabSelected) {
                if (lastCustomAt == Long.MIN_VALUE || now - lastCustomAt >= 1400L) return new Decision(Action.CLICK_CUSTOM_MODEL_TAB, false);
                return new Decision(Action.NONE, false);
            }
            if (sheetSince > 0L && now - sheetSince > 12000L) {
                if (lastCloseAt == Long.MIN_VALUE || now - lastCloseAt >= 2000L) return new Decision(Action.CLOSE_MODEL_SHEET, false);
                return new Decision(Action.NONE, false);
            }
            if (sheetSince > 0L && now - sheetSince > 500L && s.modelListScrollable
                    && scrolls < 14 && (lastScrollAt == Long.MIN_VALUE || now - lastScrollAt >= 850L)) {
                return new Decision(Action.SCROLL_MODEL_LIST, false);
            }
            return new Decision(Action.NONE, false);
        }

        // 弹窗已关：必须读到模型药丸文本确认是「免费-自动-NEW」才允许发起语音
        if (s.modelChipMatches) {
            if (s.startConversation && (lastVoiceAt == Long.MIN_VALUE || now - lastVoiceAt >= 3500L)) {
                return new Decision(Action.CLICK_START_CONVERSATION, false);
            }
            return new Decision(Action.NONE, false);
        }

        // 打开弹窗保护期（3.5s）：弹窗窗口切换动画期间绝不点返回或重复点模型药丸
        if (sheetSince > 0L && now - sheetSince < 3500L) {
            return new Decision(Action.NONE, false);
        }

        if (s.modelRowPresent) {
            if (openAttempts >= 3) return new Decision(Action.FAIL_TERMINAL, true);
            if (lastOpenAt == Long.MIN_VALUE || now - lastOpenAt >= 2200L) return new Decision(Action.OPEN_MODEL_SELECTOR, false);
            return new Decision(Action.NONE, false);
        }
        if (s.addButtonPresent && addAttempts < 3 && (lastAddAt == Long.MIN_VALUE || now - lastAddAt >= 2200L)) {
            return new Decision(Action.CLICK_ADD_BUTTON, false);
        }
        // 历史语音详情页等既无模型药丸也无 + 的页面：有限次退回主界面（绝不退出 Qoder）
        if (s.backNavAvailable && backNavCount < 3
                && (lastBackNavAt == Long.MIN_VALUE || now - lastBackNavAt >= 2000L)) {
            return new Decision(Action.CLICK_BACK_NAV, false);
        }
        return new Decision(Action.NONE, false);
    }

    public void markExecuted(Action action, long now) {
        switch (action) {
            case DISMISS_OVERLAY: lastOverlayAt = now; break;
            case CLICK_LOCAL_TAB: lastLocalAt = now; break;
            case CLICK_ADD_BUTTON: addAttempts++; lastAddAt = now; break;
            case OPEN_MODEL_SELECTOR:
                openAttempts++; lastOpenAt = now; sheetSince = now; scrolls = 0; closeQuickDone = false; break;
            case CLICK_CUSTOM_MODEL_TAB: lastCustomAt = now; break;
            case SELECT_TARGET_MODEL: lastSelectAt = now; break;
            case CLOSE_SHEET_QUICK: closeQuickDone = true; lastCloseAt = now; break;
            case SCROLL_MODEL_LIST: lastScrollAt = now; scrolls++; break;
            case CLOSE_MODEL_SHEET: sheetSince = 0L; lastCloseAt = now; lastOpenAt = now; break;
            case CLICK_BACK_NAV: backNavCount++; lastBackNavAt = now; break;
            case CLICK_START_CONVERSATION: lastVoiceAt = now; break;
            case CLICK_GUIDE_START: lastGuideAt = now; break;
            default: break;
        }
    }

    private Decision throttled(Action action, long cooldownMs, long lastAt, long now) {
        if (lastAt != Long.MIN_VALUE && now >= lastAt && now - lastAt < cooldownMs) return new Decision(Action.NONE, false);
        return new Decision(action, false);
    }
}
