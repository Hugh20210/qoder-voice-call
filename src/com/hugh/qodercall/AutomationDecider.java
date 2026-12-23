package com.hugh.qodercall;

/**
 * 纯 Java 自动化决策器：不依赖 Android API，便于单元测试。
 * 只按精确无障碍文案判断动作，带冷却和次数上限，避免声波动画导致重复连点。
 */
public final class AutomationDecider {
    public static final long COMMAND_TTL_MS = 45_000L;

    public enum Action {
        NONE,
        DISMISS_OVERLAY,
        ALREADY_ACTIVE,
        CLICK_GUIDE_START,
        CLICK_START_CONVERSATION,
        CLICK_NEW_TASK,
        WAIT_FOR_PERMISSION
    }

    public static final class Signals {
        public boolean overlayPrompt;
        public boolean overlayCancel;
        public boolean voiceActive;
        public boolean guideStart;
        public boolean startConversation;
        public boolean newTask;
        public boolean micPermissionPrompt;
    }

    public static final class Decision {
        public final Action action;
        public final boolean terminal;

        Decision(Action action, boolean terminal) {
            this.action = action;
            this.terminal = terminal;
        }
    }

    private Action lastAction = Action.NONE;
    private long lastActionAt = Long.MIN_VALUE;
    private int newTaskClicks = 0;

    public void resetForNewCommand() {
        lastAction = Action.NONE;
        lastActionAt = Long.MIN_VALUE;
        newTaskClicks = 0;
    }

    public Decision decide(Signals s, long now) {
        // 可选悬浮球权限弹窗不阻断语音主流程，点“暂不开启”关掉即可
        if (s.overlayPrompt && s.overlayCancel) {
            return throttled(Action.DISMISS_OVERLAY, 1500L, now);
        }
        // 已经处于语音通话中：直接收工，绝不误点挂断按钮（虽然文案是结束，这里只作状态标志）
        if (s.voiceActive) {
            return new Decision(Action.ALREADY_ACTIVE, true);
        }
        // 麦克风权限交给用户在 Qoder 弹窗里亲手允许，不代点、不跳设置
        if (s.micPermissionPrompt) {
            return new Decision(Action.WAIT_FOR_PERMISSION, false);
        }
        // “开始语音”与“开始语音对话”严格区分；引导页优先点引导的“开始语音”
        if (s.guideStart) {
            return throttled(Action.CLICK_GUIDE_START, 2200L, now);
        }
        if (s.startConversation) {
            return throttled(Action.CLICK_START_CONVERSATION, 3500L, now);
        }
        if (s.newTask && newTaskClicks < 2) {
            return throttled(Action.CLICK_NEW_TASK, 2600L, now);
        }
        return new Decision(Action.NONE, false);
    }

    public void markExecuted(Action action, long now) {
        lastAction = action;
        lastActionAt = now;
        if (action == Action.CLICK_NEW_TASK) {
            newTaskClicks++;
        }
    }

    private Decision throttled(Action action, long cooldownMs, long now) {
        if (lastAction == action && lastActionAt != Long.MIN_VALUE
                && now >= lastActionAt && now - lastActionAt < cooldownMs) {
            return new Decision(Action.NONE, false);
        }
        return new Decision(action, false);
    }
}
