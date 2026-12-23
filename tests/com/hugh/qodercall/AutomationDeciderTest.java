package com.hugh.qodercall;

public final class AutomationDeciderTest {
    private static int checks = 0;

    private static void check(boolean ok, String msg) {
        checks++;
        if (!ok) throw new AssertionError("FAILED: " + msg);
    }

    public static void main(String[] args) {
        AutomationDecider d = new AutomationDecider();
        AutomationDecider.Signals s = new AutomationDecider.Signals();

        // 1. 完全冷启动：只有新建任务可点时，先点新建任务，冷却期内不重复点
        s.newTask = true;
        AutomationDecider.Decision r1 = d.decide(s, 1000);
        check(r1.action == AutomationDecider.Action.CLICK_NEW_TASK, "cold start clicks new task");
        d.markExecuted(r1.action, 1000);
        check(d.decide(s, 1500).action == AutomationDecider.Action.NONE, "cooldown blocks double tap new task");
        check(d.decide(s, 4000).action == AutomationDecider.Action.CLICK_NEW_TASK, "retry new task after cooldown");
        d.markExecuted(AutomationDecider.Action.CLICK_NEW_TASK, 4000);
        check(d.decide(s, 8000).action == AutomationDecider.Action.NONE, "new task click cap 2 prevents loop");

        // 2. 进入新建任务落地页后出现“开始语音对话”
        d.resetForNewCommand();
        s = new AutomationDecider.Signals();
        s.startConversation = true;
        AutomationDecider.Decision r2 = d.decide(s, 10_000);
        check(r2.action == AutomationDecider.Action.CLICK_START_CONVERSATION, "clicks start conversation entry");
        d.markExecuted(r2.action, 10_000);
        check(d.decide(s, 11_000).action == AutomationDecider.Action.NONE, "start conversation cooldown");
        check(d.decide(s, 13_600).action == AutomationDecider.Action.CLICK_START_CONVERSATION, "start conversation retries after cooldown");

        // 3. 首次引导“开始语音”优先于底下的“开始语音对话”，且两者不会混匹配
        s.guideStart = true;
        AutomationDecider.Decision r3 = d.decide(s, 20_000);
        check(r3.action == AutomationDecider.Action.CLICK_GUIDE_START, "guide start has priority");
        d.markExecuted(r3.action, 20_000);
        check(d.decide(s, 21_000).action == AutomationDecider.Action.NONE, "guide start cooldown");

        // 4. 可选悬浮球弹窗优先级最高，只点“暂不开启”
        s.overlayPrompt = true;
        s.overlayCancel = true;
        AutomationDecider.Decision r4 = d.decide(s, 25_000);
        check(r4.action == AutomationDecider.Action.DISMISS_OVERLAY, "dismiss optional overlay prompt first");
        d.markExecuted(r4.action, 25_000);
        check(d.decide(s, 25_500).action == AutomationDecider.Action.NONE, "overlay dismiss cooldown");

        // 5. 单独出现“暂不开启”文字但没有悬浮球提示上下文，不盲点
        d.resetForNewCommand();
        s = new AutomationDecider.Signals();
        s.overlayCancel = true;
        check(d.decide(s, 30_000).action == AutomationDecider.Action.NONE, "do not click unrelated overlay cancel");

        // 6. 麦克风权限提示存在时绝不点背景里的开始按钮或代授权
        s.micPermissionPrompt = true;
        s.startConversation = true;
        s.guideStart = true;
        check(d.decide(s, 31_000).action == AutomationDecider.Action.WAIT_FOR_PERMISSION, "leave mic permission to user");

        // 7. 已经在通话中：即使其它按钮还在树里也直接结束流程
        s.voiceActive = true;
        AutomationDecider.Decision r7 = d.decide(s, 32_000);
        check(r7.action == AutomationDecider.Action.ALREADY_ACTIVE && r7.terminal, "active voice detected stops automation");

        // 8. 完整无弹窗直通链路：开始对话 -> 通话中结束
        d.resetForNewCommand();
        s = new AutomationDecider.Signals();
        s.startConversation = true;
        check(d.decide(s, 40_000).action == AutomationDecider.Action.CLICK_START_CONVERSATION, "direct flow step 1");
        s.startConversation = false;
        s.voiceActive = true;
        check(d.decide(s, 41_000).action == AutomationDecider.Action.ALREADY_ACTIVE, "direct flow reaches active");

        // 9. 任意页面无匹配文案时不乱点
        s = new AutomationDecider.Signals();
        check(d.decide(s, 50_000).action == AutomationDecider.Action.NONE, "unrelated screen stays idle");

        System.out.println("PASS: " + checks + "/" + checks + " checks passed");
    }
}
