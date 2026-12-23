package com.hugh.qodercall;

public final class AutomationDeciderTest {
    private static int checks = 0;

    private static void check(boolean ok, String msg) {
        checks++;
        if (!ok) throw new AssertionError("FAILED: " + msg);
    }

    public static void main(String[] args) {
        // A. 完整目标链路：任务列表 -> 新建任务(云端落地) -> 切连接电脑 -> 开模型选择器 -> 选免费自动组 -> 开始语音 -> 引导 -> 通话中
        AutomationDecider d = new AutomationDecider();
        AutomationDecider.Signals s = new AutomationDecider.Signals();
        s.newTaskAvailable = true;
        AutomationDecider.Decision a1 = d.decide(s, 1000);
        check(a1.action == AutomationDecider.Action.CLICK_NEW_TASK, "A1 click new task");
        d.markExecuted(a1.action, 1000);

        // 新建落地默认在云端，绝不能直接点语音
        s = new AutomationDecider.Signals();
        s.onNewTaskPage = true; s.localTabAvailable = true; s.cloudEvidence = true;
        s.modelChipMatches = true; s.startConversation = true;
        AutomationDecider.Decision a2 = d.decide(s, 2000);
        check(a2.action == AutomationDecider.Action.CLICK_LOCAL_TAB, "A2 force local tab before voice even if chip matches");
        d.markExecuted(a2.action, 2000);
        check(d.decide(s, 2500).action == AutomationDecider.Action.NONE, "A2 local click cooldown");
        s.cloudEvidence = false; s.localTabSelected = true;
        s.modelChipMatches = false; s.modelSelectorAvailable = true;
        AutomationDecider.Decision a3 = d.decide(s, 3000);
        check(a3.action == AutomationDecider.Action.OPEN_MODEL_SELECTOR, "A3 open model selector when target not selected");
        d.markExecuted(a3.action, 3000);

        // 弹窗加载期没有目标行时不乱点
        s = new AutomationDecider.Signals(); s.onNewTaskPage = true; s.localTabAvailable = true; s.localTabSelected = true; s.startConversation = true;
        check(d.decide(s, 3500).action == AutomationDecider.Action.NONE, "A4 wait for model sheet load");
        s.targetModelRowPresent = true; s.modelSelectorAvailable = true;
        AutomationDecider.Decision a4 = d.decide(s, 4000);
        check(a4.action == AutomationDecider.Action.SELECT_TARGET_MODEL, "A5 select free-auto target row");
        d.markExecuted(a4.action, 4000);

        // 选中后模型页面上目标 chip 已显示，允许点语音
        s.targetModelRowPresent = false; s.modelChipMatches = true; s.guideStart = false;
        AutomationDecider.Decision a5 = d.decide(s, 5000);
        check(a5.action == AutomationDecider.Action.CLICK_START_CONVERSATION, "A6 only after model chosen click start voice");
        d.markExecuted(a5.action, 5000);
        s.guideStart = true;
        check(d.decide(s, 5600).action == AutomationDecider.Action.CLICK_GUIDE_START, "A7 click first-use guide start");
        s.guideStart = false; s.voiceActive = true;
        check(d.decide(s, 6500).action == AutomationDecider.Action.ALREADY_ACTIVE, "A8 reach active voice and stop");

        // B. 目标模型始终不存在：超时关弹窗、重试上限后终止，绝不点语音
        AutomationDecider d2 = new AutomationDecider();
        AutomationDecider.Signals b = new AutomationDecider.Signals();
        b.startConversation = true; b.modelSelectorAvailable = true; b.modelChipMatches = false;
        long t = 10_000;
        for (int round = 0; round < 2; round++) {
            AutomationDecider.Decision open = d2.decide(b, t);
            check(open.action == AutomationDecider.Action.OPEN_MODEL_SELECTOR, "B retry open model selector round " + round);
            d2.markExecuted(open.action, t);
            check(d2.decide(b, t + 5000).action == AutomationDecider.Action.NONE, "B never click voice while model missing");
            AutomationDecider.Decision close = d2.decide(b, t + 9500);
            check(close.action == AutomationDecider.Action.CLOSE_MODEL_SHEET, "B close stuck model sheet on timeout");
            d2.markExecuted(close.action, t + 9500);
            t += 15_000;
        }
        AutomationDecider.Decision fail = d2.decide(b, t + 100);
        check(fail.action == AutomationDecider.Action.FAIL_TERMINAL && fail.terminal, "B fail closed after retry cap, never fallback to Auto voice");

        // C. 已经在本地会话页：只需把模型切成免费自动组，不用重建任务
        AutomationDecider d3 = new AutomationDecider();
        AutomationDecider.Signals c = new AutomationDecider.Signals();
        c.startConversation = true; c.modelSelectorAvailable = true; c.modelChipMatches = false;
        AutomationDecider.Decision c1 = d3.decide(c, 1000);
        check(c1.action == AutomationDecider.Action.OPEN_MODEL_SELECTOR, "C existing local composer opens model selector directly without new task");
        d3.markExecuted(c1.action, 1000);
        c.targetModelRowPresent = true;
        AutomationDecider.Decision c2 = d3.decide(c, 1800);
        check(c2.action == AutomationDecider.Action.SELECT_TARGET_MODEL, "C select target row");
        d3.markExecuted(c2.action, 1800);
        c.targetModelRowPresent = false;
        check(d3.decide(c, 2500).action == AutomationDecider.Action.CLICK_START_CONVERSATION, "C start voice after model chosen");

        // C2. 停在旧云端会话且弹窗没有目标行 -> 关弹窗后自动退回“新建任务”而不是终止
        AutomationDecider dCloud = new AutomationDecider();
        AutomationDecider.Signals cl = new AutomationDecider.Signals();
        cl.startConversation = true; cl.modelSelectorAvailable = true; cl.newTaskAvailable = true;
        AutomationDecider.Decision co = dCloud.decide(cl, 1000);
        check(co.action == AutomationDecider.Action.OPEN_MODEL_SELECTOR, "C2 open model sheet on old cloud composer");
        dCloud.markExecuted(co.action, 1000);
        AutomationDecider.Decision cc = dCloud.decide(cl, 11000);
        check(cc.action == AutomationDecider.Action.CLOSE_MODEL_SHEET, "C2 cloud sheet without BYOK target times out and closes");
        dCloud.markExecuted(cc.action, 11000);
        cl.startConversation = false; // 关弹窗后回旧会话，仍找到新建任务入口
        AutomationDecider.Decision cn = dCloud.decide(cl, 11200);
        check(cn.action == AutomationDecider.Action.CLICK_NEW_TASK, "C2 automatically navigates to new task instead of failing");
        dCloud.markExecuted(cn.action, 11200);
        cl.onNewTaskPage = true; cl.localTabAvailable = true; cl.cloudEvidence = true; cl.newTaskAvailable = false;
        check(dCloud.decide(cl, 12000).action == AutomationDecider.Action.CLICK_LOCAL_TAB, "C2 new landing switches from cloud to local computer");

        // D. 安全保护：麦克风权限与悬浮球提示不越权；已在通话不重复点
        AutomationDecider d4 = new AutomationDecider();
        AutomationDecider.Signals m = new AutomationDecider.Signals();
        m.micPermissionPrompt = true; m.startConversation = true; m.modelChipMatches = true;
        check(d4.decide(m, 100).action == AutomationDecider.Action.WAIT_FOR_PERMISSION, "D1 leave mic permission to user");
        m.micPermissionPrompt = false; m.overlayPrompt = true; m.overlayCancel = true;
        check(d4.decide(m, 200).action == AutomationDecider.Action.DISMISS_OVERLAY, "D2 dismiss optional overlay prompt");
        m.overlayPrompt = false; m.voiceActive = true;
        check(d4.decide(m, 300).action == AutomationDecider.Action.ALREADY_ACTIVE, "D3 active voice terminal");

        // E. 无关页面不乱点，点新建任务有次数上限
        AutomationDecider d5 = new AutomationDecider();
        AutomationDecider.Signals u = new AutomationDecider.Signals();
        u.newTaskAvailable = true;
        long nt = 1000;
        for (int i = 0; i < 3; i++) {
            AutomationDecider.Decision r = d5.decide(u, nt);
            check(r.action == AutomationDecider.Action.CLICK_NEW_TASK, "E new task attempt " + i);
            d5.markExecuted(r.action, nt); nt += 3500;
        }
        check(d5.decide(u, nt).action == AutomationDecider.Action.NONE, "E new task capped at 3, never clicks random items");

        System.out.println("PASS: " + checks + "/" + checks + " checks passed");
    }
}
