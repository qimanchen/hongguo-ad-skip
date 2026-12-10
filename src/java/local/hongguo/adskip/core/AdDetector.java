package local.hongguo.adskip.core;

import java.util.Collection;
import java.util.regex.Pattern;

/**
 * Classifies the page in front of the user from every readable text that is on
 * screen. Pure logic with no Android dependency, so the rules are unit tested
 * on a desktop JDK by build.ps1.
 *
 * <p>The rule set is a white list of the drama player: a page that shows any
 * player text is left alone, a countdown is waited for, and everything else is
 * either announced as swipeable or is a page that exposes nothing at all, which
 * only a self-drawn ad layer can be.
 */
public final class AdDetector {

    public enum State {
        /** At least one readable text is on screen and no other rule applies. */
        NONE,
        /** Ad countdown still running; swiping now is swallowed by the ad layer. */
        LOCKED,
        /** Ad shown and its countdown finished; swiping up continues the drama. */
        READY,
        /** A page where swiping up opens an ad instead of closing it. */
        BLOCKED,
        /** Nothing readable on screen: a self-drawn layer covers the player. */
        BLANK
    }

    /** The countdown is part of the hint text itself, e.g. "8秒后可继续上滑观看短剧". */
    private static final Pattern COUNTDOWN = Pattern.compile("\\d+\\s*[秒sS]\\s*后");

    /** Copy of the "watch an ad to unlock" card, where swiping up enters a full-screen ad. */
    private static final String[] BLOCK_MARKERS = {"试看结束", "看广告支持正版", "向上滑动进入"};

    private static final String HINT_KEYWORD = "上滑";

    private AdDetector() {
    }

    public static String hintKeyword() {
        return HINT_KEYWORD;
    }

    public static String[] blockMarkers() {
        return BLOCK_MARKERS.clone();
    }

    public static boolean isHintLike(CharSequence text) {
        return text != null && text.toString().contains(HINT_KEYWORD);
    }

    public static boolean isSwipeHint(CharSequence text) {
        String value = normalize(text);
        return value.contains("上滑") && value.contains("继续")
                && (value.contains("短剧") || value.contains("剧集"));
    }

    public static boolean isCountdownHint(CharSequence text) {
        return isSwipeHint(text) && COUNTDOWN.matcher(normalize(text)).find();
    }

    public static boolean isBlockMarker(CharSequence text) {
        String value = normalize(text);
        for (String marker : BLOCK_MARKERS) {
            if (value.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Maps every readable text on screen to a state.
     *
     * <p>BLOCKED beats LOCKED, which beats READY. A screen that exposes no text
     * at all is BLANK, which is how self-drawn ads that hide from accessibility
     * are caught without knowing anything about them.
     */
    public static State classify(Collection<? extends CharSequence> onScreenTexts) {
        if (onScreenTexts == null) {
            return State.NONE;
        }
        State state = State.NONE;
        boolean anyText = false;
        for (CharSequence text : onScreenTexts) {
            if (text == null || text.length() == 0) {
                continue;
            }
            anyText = true;
            if (isBlockMarker(text)) {
                return State.BLOCKED;
            }
            if (isCountdownHint(text)) {
                state = State.LOCKED;
            } else if (state == State.NONE && isSwipeHint(text)) {
                state = State.READY;
            }
        }
        return anyText ? state : State.BLANK;
    }

    private static String normalize(CharSequence text) {
        return text == null ? "" : text.toString().replaceAll("\\s+", "");
    }
}
