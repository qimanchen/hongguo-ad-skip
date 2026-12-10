package local.hongguo.adskip.core;

import static local.hongguo.adskip.core.AdDetector.State.BLOCKED;
import static local.hongguo.adskip.core.AdDetector.State.BLANK;
import static local.hongguo.adskip.core.AdDetector.State.LOCKED;
import static local.hongguo.adskip.core.AdDetector.State.NONE;
import static local.hongguo.adskip.core.AdDetector.State.READY;

import java.util.Arrays;

/** Plain-main test runner: no JUnit dependency, fails on the first broken check. */
public final class AdDetectorTest {

    private static int checks;

    public static void main(String[] args) {
        readyHints();
        countdownHints();
        blockedPages();
        normalPages();
        blankPages();
        priorities();
        System.out.println("AdDetectorTest: " + checks + " checks passed");
    }

    private static void check(boolean condition, String name) {
        checks++;
        if (!condition) {
            throw new AssertionError(name);
        }
    }

    private static AdDetector.State state(String... texts) {
        return AdDetector.classify(Arrays.asList(texts));
    }

    private static void readyHints() {
        check(state("上滑继续观看短剧") == READY, "hint observed in the Hongguo 7.1.9.32 snapshot");
        check(state("继续上滑观看短剧") == READY, "variant decompiled from 7.4.3.32");
        check(state("上滑继续看短剧") == READY, "short variant decompiled from 7.4.3.32");
        check(state("上滑继续观看剧集") == READY, "episode wording");
    }

    private static void countdownHints() {
        check(state("8秒后可继续上滑观看短剧") == LOCKED, "countdown observed in the snapshot");
        check(state("0秒后可继续上滑观看短剧") == LOCKED, "last countdown second");
        check(state("12 秒后可继续上滑观看短剧") == LOCKED, "space inside the countdown");
        check(state("5s后可继续上滑观看短剧") == LOCKED, "latin second letter");
    }

    private static void blockedPages() {
        check(state("试看结束，解锁后可观看完整内容") == BLOCKED, "unlock card title");
        check(state("看广告支持正版短剧") == BLOCKED, "unlock card heading");
        check(state("向上滑动进入全屏广告") == BLOCKED, "swipe opens an ad");
    }

    private static void normalPages() {
        check(state("全屏观看", "雪国列车，我靠空间囤满百亿物资", "第7集 | 社畜林凡在上一世雪灾末日…", "展开",
                "作者声明：内容由AI生成", "选集", " · 已完结 · 全80集", "立即领取", "返回") == NONE,
                "texts of a normal playback page");
        check(state("广告", "返回", "立即领取") == NONE, "ad page texts without the swipe hint");
        check(state("上滑看下集") == NONE, "next episode hint is not an ad");
        check(state("上滑精彩继续") == NONE, "generic swipe hint is not an ad");
        check(state("上滑查看下一集") == NONE, "next episode swipe is not an ad");
        check(AdDetector.classify(null) == NONE, "no reading at all is never treated as a blank page");

        // Texts read on a ColorOS 17 phone with Hongguo 7.4.5.32.
        check(state("全屏观看", "我不是龙神，我是个哑巴", "第24集 | 全球人类被迫降临危机…", "展开",
                "作者声明：内容由AI生成", "3.6万", "4", "535", "分享", "选集 · 已完结 · 全317集", "选集",
                " · 已完结 · 全317集", "清屏", "第24集", "1.0x") == NONE, "normal playback");
        check(state("选集 · 已完结 · 全317集", "选集", " · 已完结 · 全317集", "恢复", "第24集", "1.0x") == NONE,
                "clean-screen playback still shows player controls");
        check(state("微信", "朋友圈", "抖音好友", "当前倍速", "设置默认倍速", "0.75x", "1x", "2x", "清晰度", "1080P",
                "不感兴趣", "清屏播放", "弹幕", "弹幕设置", "下载到本地") == NONE, "more menu hides the player controls");
    }

    private static void blankPages() {
        check(state() == BLANK, "game ad page: nothing readable on screen");
        check(state("", null) == BLANK, "nodes without text");
        check(state("选集 · 已完结 · 全317集", "清屏") == NONE,
                "page caught mid-scroll shows the previous page's bottom bar");
    }

    private static void priorities() {
        check(state("8秒后可继续上滑观看短剧", "上滑继续观看短剧") == LOCKED, "countdown beats ready");
        check(state("上滑继续观看短剧", "试看结束，解锁后可观看完整内容") == BLOCKED, "blocked beats ready");
        check(state("立即领取", "返回", "广告", "8秒后可继续上滑观看短剧") == LOCKED, "snapshot page while counting");
        check(state("立即领取", "返回", "广告", "上滑继续观看短剧") == READY, "snapshot page when ready");
    }
}
