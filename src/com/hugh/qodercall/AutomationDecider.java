package com.hugh.qodercall;

/**
 * v1.1 纯 Java 自动化决策器：强制「本机环境 + 免费自动路由组」完成后才允许进入语音。
 * 不依赖 Android API，方便在 JVM 上做全流程单元测试。
 */
public final class AutomationDecider {
    public static final long COMMAND_TTL_MS = 75_000L;

    public enum Action {
        NONE,
        WAIT_FOR_PERMISSION,
        DISMISS_OVERLAY,
        ALREADY_ACTIVE,
        CLICK_NEW_TASK,
        CLICK_LOCAL_TAB,
        OPEN_MODEL_SELECTOR,
        SELECT_TARGET_MODEL,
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
        public boolean startConversation;
        public boolean micPermissionPrompt;
        public boolean onNewTaskPage;
        public boolean localTabAvailable;
        public boolean localTabSelected;
        public boolean cloudEvidence;
        public boolean modelChipMatches;
        public boolean targetModelRowPresent;
        public boolean modelSelectorAvailable;
        public boolean newTaskAvailable;
    }

    public static final class Decision {
        public final Action action;
        public final boolean terminal;

        Decision(Action action, boolean terminal) {
            this.action = action;
            this.terminal = terminal;
        }
    }

    private int localClicks = 0;
    private long lastLocalClickAt = Long.MIN_VALUE;
    private int newTaskTries = 0;
    private long lastNewTaskAt = Long.MIN_VALUE;
    private int modelOpenAttempts = 0;
    private long lastOpenModelAt = Long.MIN_VALUE;
    private long awaitingModelSince = -1L;
    private long lastCloseAt = Long.MIN_VALUE;
    private long lastStartVoiceAt = Long.MIN_VALUE;
    private long lastGuideAt = Long.MIN_VALUE;
    private long lastOverlayAt = Long.MIN_VALUE;
    private boolean modelReady = false;
    private boolean preferNewTask = false;

    public void resetForNewCommand() {
        localClicks = 0;
        lastLocalClickAt = Long.MIN_VALUE;
        newTaskTries = 0;
        lastNewTaskAt = Long.MIN_VALUE;
        modelOpenAttempts = 0;
        lastOpenModelAt = Long.MIN_VALUE;
        awaitingModelSince = -1L;
        lastCloseAt = Long.MIN_VALUE;
        lastStartVoiceAt = Long.MIN_VALUE;
        lastGuideAt = Long.MIN_VALUE;
        lastOverlayAt = Long.MIN_VALUE;
        modelReady = false;
        preferNewTask = false;
    }

    public Decision decide(Signals s, long now) {
        if (s.overlayPrompt && s.overlayCancel) {
            return throttled(Action.DISMISS_OVERLAY, 1500L, lastOverlayAt, now);
        }
        if (s.voiceActive) {
            return new Decision(Action.ALREADY_ACTIVE, true);
        }
        // 首次麦克风权限必须用户在 Qoder 系统弹窗里亲手允许
        if (s.micPermissionPrompt) {
            return new Decision(Action.WAIT_FOR_PERMISSION, false);
        }
        // 首次语音引导只会在我们点过开始语音后出现
        if (s.guideStart) {
            return throttled(Action.CLICK_GUIDE_START, 2200L, lastGuideAt, now);
        }

        // 在旧会话里找不到本地外挂模型时，退回“新建任务”页去切本机环境
        if (preferNewTask && !s.onNewTaskPage && s.newTaskAvailable) {
            if (lastNewTaskAt == Long.MIN_VALUE || now - lastNewTaskAt >= 3000L) {
                return new Decision(Action.CLICK_NEW_TASK, false);
            }
            return new Decision(Action.NONE, false);
        }

        boolean inComposer = s.startConversation;
        // 既不在新建任务落地页，也不在已有会话输入页：先点一次“新建任务”
        if (!s.onNewTaskPage && !inComposer) {
            if (s.newTaskAvailable && newTaskTries < 3
                    && (lastNewTaskAt == Long.MIN_VALUE || now - lastNewTaskAt >= 3000L)) {
                return new Decision(Action.CLICK_NEW_TASK, false);
            }
            return new Decision(Action.NONE, false);
        }

        // 新建任务落地页：强制切到「连接电脑」本地环境，不留在云端工作
        boolean localOk = true;
        if (s.onNewTaskPage && s.localTabAvailable) {
            localOk = !s.cloudEvidence && (s.localTabSelected || localClicks > 0);
            if (!localOk) {
                if (now - lastLocalClickAt >= 3500L || lastLocalClickAt == Long.MIN_VALUE) {
                    return new Decision(Action.CLICK_LOCAL_TAB, false);
                }
                return new Decision(Action.NONE, false);
            }
        }

        // 正在等待模型弹窗：只点“免费-自动-NEW”那一行，不点别的模型
        if (awaitingModelSince > 0L) {
            if (s.targetModelRowPresent) {
                return new Decision(Action.SELECT_TARGET_MODEL, false);
            }
            if (now - awaitingModelSince > 9000L) {
                return new Decision(Action.CLOSE_MODEL_SHEET, false);
            }
            return new Decision(Action.NONE, false);
        }

        boolean ready = modelReady || s.modelChipMatches;
        if (ready) {
            if (inComposer && (lastStartVoiceAt == Long.MIN_VALUE || now - lastStartVoiceAt >= 5000L)) {
                return new Decision(Action.CLICK_START_CONVERSATION, false);
            }
            return new Decision(Action.NONE, false);
        }

        // 尚未选中外挂模型：打开模型选择器，最多给 3 次尝试机会；绝不带着 Auto 进语音
        if (s.modelSelectorAvailable) {
            if (modelOpenAttempts >= 3) {
                return new Decision(Action.FAIL_TERMINAL, true);
            }
            if (lastOpenModelAt == Long.MIN_VALUE || now - lastOpenModelAt >= 5000L) {
                return new Decision(Action.OPEN_MODEL_SELECTOR, false);
            }
        }
        return new Decision(Action.NONE, false);
    }

    public void markExecuted(Action action, long now) {
        switch (action) {
            case DISMISS_OVERLAY: lastOverlayAt = now; break;
            case CLICK_NEW_TASK:
                newTaskTries++;
                lastNewTaskAt = now;
                preferNewTask = false;
                modelOpenAttempts = 0;
                awaitingModelSince = -1L;
                modelReady = false;
                break;
            case CLICK_LOCAL_TAB: localClicks++; lastLocalClickAt = now; break;
            case OPEN_MODEL_SELECTOR:
                modelOpenAttempts++;
                lastOpenModelAt = now;
                awaitingModelSince = now;
                break;
            case SELECT_TARGET_MODEL:
                modelReady = true;
                awaitingModelSince = -1L;
                lastOpenModelAt = now;
                break;
            case CLOSE_MODEL_SHEET:
                awaitingModelSince = -1L;
                preferNewTask = true;
                lastCloseAt = now;
                lastOpenModelAt = now;
                modelOpenAttempts++;
                break;
            case CLICK_START_CONVERSATION: lastStartVoiceAt = now; break;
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
