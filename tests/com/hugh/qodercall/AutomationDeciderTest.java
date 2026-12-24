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
        s.startConversation = true; s.addButtonPresent = true;
        check(d.decide(s, 1000).action == AutomationDecider.Action.CLICK_ADD_BUTTON, "1 expand hidden row");
        d.markExecuted(AutomationDecider.Action.CLICK_ADD_BUTTON, 1000);

        s = new AutomationDecider.Signals();
        s.startConversation = true; s.modelRowPresent = true;
        check(d.decide(s, 3200).action == AutomationDecider.Action.OPEN_MODEL_SELECTOR, "2 open modelRow");
        d.markExecuted(AutomationDecider.Action.OPEN_MODEL_SELECTOR, 3200);

        s = new AutomationDecider.Signals();
        s.modelSheetOpen = true; s.customTabPresent = true; s.customTabSelected = false;
        check(d.decide(s, 3700).action == AutomationDecider.Action.CLICK_CUSTOM_MODEL_TAB, "3 switch custom tab quickly");
        d.markExecuted(AutomationDecider.Action.CLICK_CUSTOM_MODEL_TAB, 3700);
        s.customTabSelected = true; s.modelListScrollable = true;
        // 从开弹窗 3200 算，3700 时已超 500ms，上次因 time 4100 已满足应直接滚动 -> 单独测精确边界
        AutomationDecider dScroll = new AutomationDecider();
        AutomationDecider.Signals q = new AutomationDecider.Signals();
        q.modelRowPresent = true;
        dScroll.markExecuted(AutomationDecider.Action.OPEN_MODEL_SELECTOR, 1000);
        q = new AutomationDecider.Signals(); q.modelSheetOpen = true; q.customTabPresent = true; q.customTabSelected = true; q.modelListScrollable = true;
        check(dScroll.decide(q, 1490).action == AutomationDecider.Action.NONE, "5 <500ms after sheet open waits");
        check(dScroll.decide(q, 1550).action == AutomationDecider.Action.SCROLL_MODEL_LIST, "6 >=500ms scrolls immediately");
        dScroll.markExecuted(AutomationDecider.Action.SCROLL_MODEL_LIST, 1550);

        // 选目标行 -> 500ms 内等动画，到 500ms 主动快关弹窗 -> 药丸文本确认后才点语音
        AutomationDecider d2 = new AutomationDecider();
        AutomationDecider.Signals m = new AutomationDecider.Signals();
        m.modelRowPresent = true;
        d2.markExecuted(AutomationDecider.Action.OPEN_MODEL_SELECTOR, 2000);
        m = new AutomationDecider.Signals(); m.modelSheetOpen = true; m.customTabPresent = true; m.customTabSelected = true; m.targetOptionPresent = true;
        check(d2.decide(m, 2200).action == AutomationDecider.Action.SELECT_TARGET_MODEL, "7 select target option");
        d2.markExecuted(AutomationDecider.Action.SELECT_TARGET_MODEL, 2200);
        check(d2.decide(m, 2600).action == AutomationDecider.Action.NONE, "8 within 500ms waits animation");
        check(d2.decide(m, 2750).action == AutomationDecider.Action.CLOSE_SHEET_QUICK, "9 >=500ms quick closes sheet");
        d2.markExecuted(AutomationDecider.Action.CLOSE_SHEET_QUICK, 2750);
        // 弹窗若因慢还没关，绝不在未核对药丸时乱点语音
        check(d2.decide(m, 3000).action == AutomationDecider.Action.NONE, "10 sheet still open never clicks voice");
        // 弹窗关闭且药丸已变成免费自动 -> 立刻点语音
        AutomationDecider.Signals done = new AutomationDecider.Signals();
        done.modelRowPresent = true; done.modelChipMatches = true; done.startConversation = true;
        check(d2.decide(done, 3050).action == AutomationDecider.Action.CLICK_START_CONVERSATION, "11 chip verified then immediate start voice");

        // 点过目标行但药丸仍未变成目标文本：绝不开通语音（严格核对兜底）
        AutomationDecider d3 = new AutomationDecider();
        d3.markExecuted(AutomationDecider.Action.OPEN_MODEL_SELECTOR, 1000);
        AutomationDecider.Signals wrongChip = new AutomationDecider.Signals();
        wrongChip.modelRowPresent = true; wrongChip.modelChipMatches = false; wrongChip.startConversation = true;
        check(d3.decide(wrongChip, 5000).action == AutomationDecider.Action.OPEN_MODEL_SELECTOR, "12 unverified chip never starts voice even after row tap");

        // 连续 3 次打不开弹窗：失败终止，不用 Auto 代跑
        AutomationDecider d4 = new AutomationDecider();
        long t = 1000;
        for (int i = 0; i < 3; i++) { d4.markExecuted(AutomationDecider.Action.OPEN_MODEL_SELECTOR, t); t += 2500; }
        check(d4.decide(wrongChip, t + 4000).action == AutomationDecider.Action.FAIL_TERMINAL, "13 fail closed after 3 attempts");

        // 安全门禁
        AutomationDecider d5 = new AutomationDecider();
        AutomationDecider.Signals g = new AutomationDecider.Signals();
        g.voiceActive = true; g.startConversation = true; g.modelChipMatches = true;
        check(d5.decide(g, 10).action == AutomationDecider.Action.ALREADY_ACTIVE, "14 cross-window active detected terminal");
        g.voiceActive = false; g.micPermissionPrompt = true;
        check(d5.decide(g, 20).action == AutomationDecider.Action.WAIT_FOR_PERMISSION, "15 mic permission manual");

        // 历史语音详情页无 modelRow 也无 +：触发有限次 backNav，绝不无限退
        AutomationDecider db = new AutomationDecider();
        AutomationDecider.Signals vh = new AutomationDecider.Signals();
        vh.startConversation = true; vh.backNavAvailable = true;
        for (int i = 0; i < 3; i++) {
            long bt = 10_000 + i * 2500;
            check(db.decide(vh, bt).action == AutomationDecider.Action.CLICK_BACK_NAV, "backNav step " + i);
            db.markExecuted(AutomationDecider.Action.CLICK_BACK_NAV, bt);
            check(db.decide(vh, bt + 800).action == AutomationDecider.Action.NONE, "backNav cooldown " + i);
        }
        check(db.decide(vh, 30_000).action == AutomationDecider.Action.NONE, "backNav capped at 3 never exits app");

        // 打开弹窗保护期回归：点击 modelRow 后 1.5s 即使 sheetOpen 标志暂未出现，也绝不触发 backNav 或重复 open
        AutomationDecider dg = new AutomationDecider();
        AutomationDecider.Signals gSig = new AutomationDecider.Signals();
        gSig.modelRowPresent = true; gSig.startConversation = true;
        check(dg.decide(gSig, 1000).action == AutomationDecider.Action.OPEN_MODEL_SELECTOR, "grace open click");
        dg.markExecuted(AutomationDecider.Action.OPEN_MODEL_SELECTOR, 1000);
        gSig.backNavAvailable = true; gSig.modelRowPresent = false; // 模拟过渡帧主窗口暂时无药丸
        check(dg.decide(gSig, 1600).action == AutomationDecider.Action.NONE, "grace period blocks premature BACK_NAV");
        check(dg.decide(gSig, 4400).action == AutomationDecider.Action.NONE, "still grace before 3.5s window");

        System.out.println("PASS: " + checks + "/" + checks + " checks passed");
    }
}
