package com.hugh.qodercall;

public final class AutomationDeciderTest {
    private static int checks = 0;

    private static void check(boolean ok, String msg) {
        checks++;
        if (!ok) throw new AssertionError("FAILED: " + msg);
    }

    public static void main(String[] args) {
        // A. 真机首页初始无 modelRow：先点一次 addButton 展开模型药丸，再开弹窗 -> 自定义 -> 选 group/new-1 -> 语音
        AutomationDecider d = new AutomationDecider();
        AutomationDecider.Signals s = new AutomationDecider.Signals();
        s.startConversation = true; s.addButtonPresent = true;
        AutomationDecider.Decision a1 = d.decide(s, 1000);
        check(a1.action == AutomationDecider.Action.CLICK_ADD_BUTTON, "A1 expand hidden modelRow via addButton");
        d.markExecuted(a1.action, 1000);
        check(d.decide(s, 1200).action == AutomationDecider.Action.NONE, "A1 add cooldown");

        s = new AutomationDecider.Signals();
        s.startConversation = true; s.modelRowPresent = true; s.modelChipMatches = false; s.addButtonPresent = true;
        AutomationDecider.Decision a2 = d.decide(s, 4200);
        check(a2.action == AutomationDecider.Action.OPEN_MODEL_SELECTOR, "A2 click exact modelRow not plus menu");
        d.markExecuted(a2.action, 4200);

        // 弹窗默认停在「默认」标签且 custom 未选中：先点自定义标签
        s = new AutomationDecider.Signals();
        s.modelSheetOpen = true; s.customTabPresent = true; s.customTabSelected = false; s.modelListScrollable = true;
        AutomationDecider.Decision a3 = d.decide(s, 5000);
        check(a3.action == AutomationDecider.Action.CLICK_CUSTOM_MODEL_TAB, "A3 switch to custom model group tab");
        d.markExecuted(a3.action, 5000);

        // 自定义已选中但目标行不在当前视口：滚动列表
        s.customTabSelected = true;
        AutomationDecider.Decision a4 = d.decide(s, 6000);
        check(a4.action == AutomationDecider.Action.SCROLL_MODEL_LIST, "A4 scroll modelList for target option");
        d.markExecuted(a4.action, 6000);

        // 目标行出现：精确选中 magpie/group/new-1
        s.targetOptionPresent = true;
        AutomationDecider.Decision a5 = d.decide(s, 7500);
        check(a5.action == AutomationDecider.Action.SELECT_TARGET_MODEL, "A5 select exact group/new-1 row");
        d.markExecuted(a5.action, 7500);
        // 弹窗关闭但页面尚未刷新药丸文本时：已记录 modelSelected，可直接走语音；弹窗还在时冷却防连点
        check(d.decide(s, 8000).action == AutomationDecider.Action.NONE, "A5 no double click target while sheet closes");
        s.modelSheetOpen = false; s.targetOptionPresent = false; s.modelChipMatches = true; s.startConversation = true;
        AutomationDecider.Decision a6 = d.decide(s, 9000);
        check(a6.action == AutomationDecider.Action.CLICK_START_CONVERSATION, "A6 start voice after target model chosen");
        d.markExecuted(a6.action, 9000);
        s.guideStart = true;
        check(d.decide(s, 9600).action == AutomationDecider.Action.CLICK_GUIDE_START, "A7 guide start");
        s.guideStart = false; s.voiceActive = true;
        check(d.decide(s, 10500).action == AutomationDecider.Action.ALREADY_ACTIVE, "A8 voice active done");

        // B. 当前草稿药丸已经是免费自动组：不开弹窗直接点语音
        AutomationDecider dB = new AutomationDecider();
        AutomationDecider.Signals b = new AutomationDecider.Signals();
        b.modelRowPresent = true; b.modelChipMatches = true; b.startConversation = true;
        check(dB.decide(b, 1000).action == AutomationDecider.Action.CLICK_START_CONVERSATION, "B already target chip skips sheet and starts voice");

        // C. 连续 3 次弹窗都找不到目标模型：FAIL_TERMINAL，绝不退到 Auto 语音
        AutomationDecider dC = new AutomationDecider();
        AutomationDecider.Signals c = new AutomationDecider.Signals();
        c.modelRowPresent = true; c.modelChipMatches = false; c.startConversation = true;
        long t = 10_000;
        for (int i = 0; i < 3; i++) {
            AutomationDecider.Decision open = dC.decide(c, t);
            check(open.action == AutomationDecider.Action.OPEN_MODEL_SELECTOR, "C open attempt " + (i + 1));
            dC.markExecuted(open.action, t);
            // 若弹窗根本没打开，3.5s 后仍在主页（modelRowPresent）直接重试下一次 open
            t += 4000;
        }
        AutomationDecider.Decision cf = dC.decide(c, t);
        check(cf.action == AutomationDecider.Action.FAIL_TERMINAL && cf.terminal, "C 3 failed opens never fallback Auto voice");

        // D. 安全门禁：权限/弹窗不越权
        AutomationDecider dD = new AutomationDecider();
        AutomationDecider.Signals m = new AutomationDecider.Signals();
        m.micPermissionPrompt = true; m.startConversation = true; m.modelChipMatches = true;
        check(dD.decide(m, 100).action == AutomationDecider.Action.WAIT_FOR_PERMISSION, "D1 mic permission manual");
        m.micPermissionPrompt = false; m.overlayPrompt = true; m.overlayCancel = true;
        check(dD.decide(m, 200).action == AutomationDecider.Action.DISMISS_OVERLAY, "D2 overlay prompt safe cancel");
        m.overlayPrompt = false; m.localTabSwitchNeeded = true; m.startConversation = true; m.modelChipMatches = true;
        check(dD.decide(m, 300).action == AutomationDecider.Action.CLICK_LOCAL_TAB, "D3 local chip switch precedes voice");

        System.out.println("PASS: " + checks + "/" + checks + " checks passed");
    }
}
