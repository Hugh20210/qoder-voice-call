package com.hugh.qodercall;

public final class AutomationDeciderTest {
    private static int checks = 0;

    private static void check(boolean ok, String msg) {
        checks++;
        if (!ok) throw new AssertionError("FAILED: " + msg);
    }

    public static void main(String[] args) {
        // A. 用户截图真实场景：首页已选中 Mac 电脑（非云端），底栏只有 + 和绿色语音钮，无模型徽标
        AutomationDecider d = new AutomationDecider();
        AutomationDecider.Signals s = new AutomationDecider.Signals();
        s.startConversation = true; s.plusButtonAvailable = true;
        AutomationDecider.Decision a1 = d.decide(s, 1000);
        check(a1.action == AutomationDecider.Action.OPEN_PLUS_MENU, "A1 tap plus button on home composer");
        d.markExecuted(a1.action, 1000);

        // + 面板展开：出现「模型」项，先点模型而非直接语音
        s = new AutomationDecider.Signals();
        s.startConversation = true; s.plusButtonAvailable = true; s.plusMenuOpen = true; s.modelMenuItemAvailable = true;
        AutomationDecider.Decision a2 = d.decide(s, 1600);
        check(a2.action == AutomationDecider.Action.OPEN_MODEL_SELECTOR, "A2 tap 模型 menu item");
        d.markExecuted(a2.action, 1600);

        // 模型面板列表：默认不在视口，先滚动再命中
        s = new AutomationDecider.Signals();
        s.modelListScrollable = true;
        AutomationDecider.Decision sc = d.decide(s, 3000);
        check(sc.action == AutomationDecider.Action.SCROLL_MODEL_LIST, "A3 scroll model list when target row offscreen");
        d.markExecuted(sc.action, 3000);
        s.targetModelRowPresent = true;
        AutomationDecider.Decision pick = d.decide(s, 4400);
        check(pick.action == AutomationDecider.Action.SELECT_TARGET_MODEL, "A4 select 免费-自动-NEW row");
        d.markExecuted(pick.action, 4400);

        // 选完后 + 菜单还开着：只按一次返回收起菜单，再点绿色语音按钮
        s = new AutomationDecider.Signals();
        s.plusMenuOpen = true; s.startConversation = true; s.modelChipMatches = true;
        AutomationDecider.Decision backMenu = d.decide(s, 5000);
        check(backMenu.action == AutomationDecider.Action.CLOSE_PLUS_MENU, "A5 close leftover plus menu once");
        d.markExecuted(backMenu.action, 5000);
        s.plusMenuOpen = false;
        AutomationDecider.Decision voice = d.decide(s, 5500);
        check(voice.action == AutomationDecider.Action.CLICK_START_CONVERSATION, "A6 click green start voice button after model ready");
        d.markExecuted(voice.action, 5500);
        s.guideStart = true;
        check(d.decide(s, 6000).action == AutomationDecider.Action.CLICK_GUIDE_START, "A7 first-use guide 开始语音");
        s.guideStart = false; s.voiceActive = true;
        check(d.decide(s, 7000).action == AutomationDecider.Action.ALREADY_ACTIVE, "A8 voice active terminal");

        // B. 顶部误选「云端」标签：先点旁边的电脑设备芯片，绝不开始切模型/语音
        AutomationDecider dB = new AutomationDecider();
        AutomationDecider.Signals b = new AutomationDecider.Signals();
        b.localTabSwitchNeeded = true; b.startConversation = true; b.plusButtonAvailable = true;
        check(dB.decide(b, 1000).action == AutomationDecider.Action.CLICK_LOCAL_TAB, "B1 switch from 云端 chip to local computer chip first");
        dB.markExecuted(AutomationDecider.Action.CLICK_LOCAL_TAB, 1000);
        check(dB.decide(b, 1200).action == AutomationDecider.Action.NONE, "B2 local switch cooldown prevents model tap while switching");

        // C. 目标免费自动模型始终不存在：滚完仍无 -> 关弹窗 -> 重试后失败终止，绝不点 Auto 语音
        AutomationDecider dC = new AutomationDecider();
        AutomationDecider.Signals c = new AutomationDecider.Signals();
        c.startConversation = true; c.modelMenuItemAvailable = true; c.modelListScrollable = true;
        long t = 10_000;
        for (int cycle = 0; cycle < 2; cycle++) {
            AutomationDecider.Decision open = dC.decide(c, t);
            check(open.action == AutomationDecider.Action.OPEN_MODEL_SELECTOR, "C open model selector cycle " + cycle);
            dC.markExecuted(open.action, t);
            AutomationDecider.Decision scroll = dC.decide(c, t + 2000);
            check(scroll.action == AutomationDecider.Action.SCROLL_MODEL_LIST, "C scroll search cycle " + cycle);
            dC.markExecuted(scroll.action, t + 2000);
            AutomationDecider.Decision close = dC.decide(c, t + 16500);
            check(close.action == AutomationDecider.Action.CLOSE_MODEL_SHEET, "C timeout close sheet cycle " + cycle);
            dC.markExecuted(close.action, t + 16500);
            t += 20_000;
        }
        AutomationDecider.Decision fail = dC.decide(c, t);
        check(fail.action == AutomationDecider.Action.FAIL_TERMINAL && fail.terminal, "C fail closed without Auto fallback voice");

        // D. 直接模型项入口（不经过 + 菜单）和权限安全保护
        AutomationDecider dD = new AutomationDecider();
        AutomationDecider.Signals e = new AutomationDecider.Signals();
        e.modelMenuItemAvailable = true; e.startConversation = true;
        AutomationDecider.Decision d1 = dD.decide(e, 1000);
        check(d1.action == AutomationDecider.Action.OPEN_MODEL_SELECTOR, "D1 direct model item shortcut works");
        dD.markExecuted(d1.action, 1000);
        e.targetModelRowPresent = true;
        AutomationDecider.Decision d2 = dD.decide(e, 1500);
        check(d2.action == AutomationDecider.Action.SELECT_TARGET_MODEL, "D2 direct select row");
        dD.markExecuted(d2.action, 1500);
        e.targetModelRowPresent = false;
        check(dD.decide(e, 2000).action == AutomationDecider.Action.CLICK_START_CONVERSATION, "D3 direct path starts voice without plus menu back");

        AutomationDecider dSafe = new AutomationDecider();
        AutomationDecider.Signals m = new AutomationDecider.Signals();
        m.micPermissionPrompt = true; m.startConversation = true; m.modelChipMatches = true;
        check(dSafe.decide(m, 100).action == AutomationDecider.Action.WAIT_FOR_PERMISSION, "S1 mic permission never auto clicked");
        m.micPermissionPrompt = false; m.overlayPrompt = true; m.overlayCancel = true;
        check(dSafe.decide(m, 200).action == AutomationDecider.Action.DISMISS_OVERLAY, "S2 optional overlay prompt dismissed");

        System.out.println("PASS: " + checks + "/" + checks + " checks passed");
    }
}
