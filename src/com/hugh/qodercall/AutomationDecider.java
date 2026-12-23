package com.hugh.qodercall;

/**
 * v1.2 纯 Java 自动化决策器（匹配 Qoder CN 手机版真实首页布局）：
 * 本机设备确认 -> 左下角 + 菜单/模型项 -> 模型列表滚动选「免费-自动-NEW」-> 收起菜单 -> 点绿色语音钮。
 */
public final class AutomationDecider {
    public static final long COMMAND_TTL_MS = 75_000L;

    public enum Action {
        NONE,
        WAIT_FOR_PERMISSION,
        DISMISS_OVERLAY,
        ALREADY_ACTIVE,
        CLICK_LOCAL_TAB,
        OPEN_PLUS_MENU,
        OPEN_MODEL_SELECTOR,
        SELECT_TARGET_MODEL,
        SCROLL_MODEL_LIST,
        CLOSE_MODEL_SHEET,
        CLOSE_PLUS_MENU,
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
        public boolean plusButtonAvailable;
        public boolean modelMenuItemAvailable;
        public boolean targetModelRowPresent;
        public boolean modelChipMatches;
        public boolean modelListScrollable;
        public boolean plusMenuOpen;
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

    private boolean modelReady = false;
    private long expectingModelSince = -1L;
    private int failedModelCycles = 0;
    private long lastModelOpenAt = Long.MIN_VALUE;
    private long lastScrollAt = Long.MIN_VALUE;
    private int scrolls = 0;
    private int plusOpenCount = 0;
    private long lastPlusOpenAt = Long.MIN_VALUE;
    private boolean menuBackDone = false;
    private long lastLocalAt = Long.MIN_VALUE;
    private long lastVoiceAt = Long.MIN_VALUE;
    private long lastGuideAt = Long.MIN_VALUE;
    private long lastOverlayAt = Long.MIN_VALUE;
    private long lastBackSheetAt = Long.MIN_VALUE;

    public void resetForNewCommand() {
        modelReady = false;
        expectingModelSince = -1L;
        failedModelCycles = 0;
        lastModelOpenAt = Long.MIN_VALUE;
        lastScrollAt = Long.MIN_VALUE;
        scrolls = 0;
        plusOpenCount = 0;
        lastPlusOpenAt = Long.MIN_VALUE;
        menuBackDone = false;
        lastLocalAt = Long.MIN_VALUE;
        lastVoiceAt = Long.MIN_VALUE;
        lastGuideAt = Long.MIN_VALUE;
        lastOverlayAt = Long.MIN_VALUE;
        lastBackSheetAt = Long.MIN_VALUE;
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

        // 顶部若选中了“云端”，先切到旁边的电脑设备标签
        if (s.localTabSwitchNeeded) {
            if (lastLocalAt == Long.MIN_VALUE || now - lastLocalAt >= 3000L) {
                return new Decision(Action.CLICK_LOCAL_TAB, false);
            }
            return new Decision(Action.NONE, false);
        }

        boolean ready = modelReady || (s.modelChipMatches && expectingModelSince < 0L);

        // 目标模型已就绪：先收起可能残留的 + 菜单，再点绿色语音按钮
        if (expectingModelSince < 0L && ready) {
            if (s.plusMenuOpen && !menuBackDone) {
                return new Decision(Action.CLOSE_PLUS_MENU, false);
            }
            if (s.startConversation) {
                if (lastVoiceAt == Long.MIN_VALUE || now - lastVoiceAt >= 5000L) {
                    return new Decision(Action.CLICK_START_CONVERSATION, false);
                }
            }
            return new Decision(Action.NONE, false);
        }

        // 正在模型选择列表中：优先点目标行，找不到则滚动列表加载更多
        if (expectingModelSince > 0L) {
            if (s.targetModelRowPresent) {
                return new Decision(Action.SELECT_TARGET_MODEL, false);
            }
            if (now - expectingModelSince > 16000L) {
                if (lastBackSheetAt == Long.MIN_VALUE || now - lastBackSheetAt >= 2000L) {
                    return new Decision(Action.CLOSE_MODEL_SHEET, false);
                }
                return new Decision(Action.NONE, false);
            }
            if (now - expectingModelSince > 1200L && s.modelListScrollable
                    && (lastScrollAt == Long.MIN_VALUE || now - lastScrollAt >= 1300L) && scrolls < 10) {
                return new Decision(Action.SCROLL_MODEL_LIST, false);
            }
            return new Decision(Action.NONE, false);
        }

        // 尚未选中目标模型：优先点菜单/面板里现成的「模型 / 选择模型」项，否则点左下角 + 打开菜单
        if (failedModelCycles >= 2) {
            return new Decision(Action.FAIL_TERMINAL, true);
        }
        if (s.modelMenuItemAvailable) {
            if (lastModelOpenAt == Long.MIN_VALUE || now - lastModelOpenAt >= 3000L) {
                return new Decision(Action.OPEN_MODEL_SELECTOR, false);
            }
            return new Decision(Action.NONE, false);
        }
        if (s.plusButtonAvailable && plusOpenCount < 4) {
            if (lastPlusOpenAt == Long.MIN_VALUE || now - lastPlusOpenAt >= 3000L) {
                return new Decision(Action.OPEN_PLUS_MENU, false);
            }
        }
        return new Decision(Action.NONE, false);
    }

    public void markExecuted(Action action, long now) {
        switch (action) {
            case DISMISS_OVERLAY: lastOverlayAt = now; break;
            case CLICK_LOCAL_TAB: lastLocalAt = now; break;
            case OPEN_PLUS_MENU: plusOpenCount++; lastPlusOpenAt = now; break;
            case OPEN_MODEL_SELECTOR:
                expectingModelSince = now;
                lastModelOpenAt = now;
                scrolls = 0;
                break;
            case SELECT_TARGET_MODEL:
                modelReady = true;
                expectingModelSince = -1L;
                failedModelCycles = 0;
                menuBackDone = false;
                break;
            case SCROLL_MODEL_LIST: lastScrollAt = now; scrolls++; break;
            case CLOSE_MODEL_SHEET:
                expectingModelSince = -1L;
                failedModelCycles++;
                lastModelOpenAt = now;
                lastBackSheetAt = now;
                break;
            case CLOSE_PLUS_MENU: menuBackDone = true; break;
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
