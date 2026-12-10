package local.hongguo.adskip;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.app.KeyguardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import local.hongguo.adskip.core.AdDetector;
import local.hongguo.adskip.core.SwipeGate;

public class AdSkipService extends AccessibilityService {
    private static final String TAG = "HongguoAdSkip";

    static final String TARGET_PACKAGE = "com.phoenix.read";

    /** Portrait player page; an ad is one page of its vertical pager. */
    private static final String PLAYER_ACTIVITY_SUFFIX = ".ShortSeriesActivity";

    /** Every state of the drama player keeps a text with this character on screen, such as "第24集" or "选集". */
    private static final String PLAYER_TEXT_KEYWORD = "集";

    /** Static ads push no content-change event, so polling is the only trigger that never misses. */
    private static final long POLL_INTERVAL_MS = 300;

    /**
     * Safety net while another app is in front, so it is not probed at full rate; a window
     * event from the target app wakes the scan up immediately.
     */
    private static final long IDLE_POLL_INTERVAL_MS = 1500;
    private static final long MIN_SCAN_INTERVAL_MS = 300;

    /** Gives the ad time to slide out, so its lingering hint cannot trigger a second swipe. */
    private static final long SWIPE_COOLDOWN_MS = 2500;

    /**
     * A hint announces itself, so three steady samples are enough. A blank page is known
     * only by absence, which also describes a menu closing or a page sliding by, so it
     * takes seven: the longest blank moment seen outside an ad lasted 0.4 s, ads stay blank.
     */
    private static final int STABLE_SAMPLES_FOR_HINT = 3;
    private static final int STABLE_SAMPLES_FOR_BLANK = 7;

    /**
     * A blank page is recognised by absence, so the rule gives up after a few tries: a page
     * that does not react is then left alone instead of being swiped forever.
     */
    private static final int MAX_BLANK_SWIPES = 4;

    /** Above this the tree is not read to the end, so an absence can no longer be trusted. */
    private static final int MAX_NODES = 2000;

    private static final int SWIPE_DURATION_MS = 400;
    private static final float SWIPE_START_FRACTION = 0.65f;
    private static final float SWIPE_END_FRACTION = 0.30f;

    /** Diagnostic tree dump. One logcat entry carries about 4 KB, so the dump is split. */
    private static final long DUMP_INTERVAL_MS = 2000;
    private static final int DUMP_CHUNK_CHARS = 1800;
    private static final int DUMP_TEXT_CHARS = 40;
    private static final float DUMP_BOTTOM_FRACTION = 0.9f;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SwipeGate hintGate = new SwipeGate(STABLE_SAMPLES_FOR_HINT);
    private final SwipeGate blankGate = new SwipeGate(STABLE_SAMPLES_FOR_BLANK);
    private final Runnable pollTask = new Runnable() {
        @Override
        public void run() {
            scanIfDue();
            handler.postDelayed(this, inTargetApp ? POLL_INTERVAL_MS : IDLE_POLL_INTERVAL_MS);
        }
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener prefsListener =
            new SharedPreferences.OnSharedPreferenceChangeListener() {
                @Override
                public void onSharedPreferenceChanged(SharedPreferences sharedPrefs, String key) {
                    if (MainActivity.KEY_ENABLED.equals(key)) {
                        syncPolling();
                    } else if (MainActivity.KEY_DIAG.equals(key)) {
                        syncDiag();
                    }
                }
            };

    private SharedPreferences prefs;
    private PowerManager powerManager;
    private KeyguardManager keyguardManager;

    /** Most recent activity window seen in the target app; null until the first one arrives. */
    private String foregroundActivity;
    private boolean polling;
    private boolean diag;
    private boolean inTargetApp;
    private int blankSwipes;
    private long lastScanAt;
    private long lastSwipeAt = Long.MIN_VALUE / 2;
    private long lastDumpAt;
    private String lastLoggedKey = "";

    /** What one traversal of the active window learns about the page in front of the user. */
    private static final class Page {
        final Rect window = new Rect();
        /** Every readable text whose node is visible and lies inside the window. */
        final List<String> texts = new ArrayList<>();
        /** Only filled while the diagnostic dump is on. */
        final List<String> diag = new ArrayList<>();
        int total;
        int visible;
        boolean truncated;
        /** False when keyword lookups alone settled the page and the tree was not read. */
        boolean read = true;
        String hintText;
        int hintLeft;
        int hintTop;
    }

    @Override
    protected void onServiceConnected() {
        prefs = getSharedPreferences(MainActivity.PREFS_NAME, MODE_PRIVATE);
        powerManager = (PowerManager) getSystemService(POWER_SERVICE);
        keyguardManager = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        prefs.registerOnSharedPreferenceChangeListener(prefsListener);
        syncPolling();
        syncDiag();
        Log.i(TAG, "service connected");
    }

    @Override
    public boolean onUnbind(Intent intent) {
        if (prefs != null) {
            prefs.unregisterOnSharedPreferenceChangeListener(prefsListener);
        }
        setPolling(false);
        return super.onUnbind(intent);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Activity windows report a class name ending in "Activity"; popups report a view class.
        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            CharSequence className = event.getClassName();
            if (className != null && className.toString().endsWith("Activity")) {
                foregroundActivity = className.toString();
            }
        }
        scanIfDue();
    }

    @Override
    public void onInterrupt() {
    }

    private void syncPolling() {
        setPolling(prefs.getBoolean(MainActivity.KEY_ENABLED, false));
    }

    private void syncDiag() {
        diag = prefs.getBoolean(MainActivity.KEY_DIAG, false);
        Log.i(TAG, "diagnostic dump " + (diag ? "enabled" : "disabled"));
    }

    private void setPolling(boolean enabled) {
        if (enabled == polling) {
            return;
        }
        polling = enabled;
        handler.removeCallbacks(pollTask);
        resetGates();
        blankSwipes = 0;
        if (enabled) {
            handler.post(pollTask);
        }
        Log.i(TAG, "auto skip " + (enabled ? "enabled" : "disabled"));
    }

    private void scanIfDue() {
        if (!polling) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (now - lastScanAt < MIN_SCAN_INTERVAL_MS || now - lastSwipeAt < SWIPE_COOLDOWN_MS) {
            return;
        }
        lastScanAt = now;
        scan();
    }

    private void scan() {
        // Window content is frozen while the screen is off and must not be acted on while locked.
        if (!powerManager.isInteractive() || keyguardManager.isKeyguardLocked()) {
            return;
        }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        inTargetApp = root != null && TARGET_PACKAGE.contentEquals(root.getPackageName());
        if (root == null) {
            logScan("scan=no-window", null);
            return;
        }
        try {
            // Never descend into a window that belongs to another app.
            if (!inTargetApp) {
                resetGates();
                logScan("scan=other-app", null);
                return;
            }
            // Only the one page the service acts on is inspected at all.
            if (!inPlayer()) {
                resetGates();
                logScan("scan=not-player", null);
                return;
            }
            Page page = new Page();
            root.getBoundsInScreen(page.window);
            AdDetector.State state = readState(root, page);
            logScan(describe(state, page), page.hintText);
            decide(state, page);
            if (diag) {
                dumpIfDue(page);
            }
        } finally {
            root.recycle();
        }
    }

    /**
     * Classifies the page. While the drama itself is playing, which is nearly all the time,
     * two keyword lookups are enough: no swipe hint on screen plus a player text such as
     * "第24集" rules out both cases the service swipes on, so the tree is not read at all.
     * The diagnostic dump always reads the whole tree.
     */
    private AdDetector.State readState(AccessibilityNodeInfo root, Page page) {
        if (!diag
                && !hasOnScreenText(root, page.window, AdDetector.hintKeyword())
                && hasOnScreenText(root, page.window, PLAYER_TEXT_KEYWORD)) {
            page.read = false;
            return AdDetector.State.NONE;
        }
        walk(root, page, diag);
        return AdDetector.classify(page.texts);
    }

    private void decide(AdDetector.State state, Page page) {
        boolean player = inPlayer();
        // Each gate counts only while its own state is on screen.
        if (state != AdDetector.State.READY || !player) {
            hintGate.reset();
        }
        if (state != AdDetector.State.BLANK || !player) {
            blankGate.reset();
        }

        switch (state) {
            case READY:
                if (player && hintGate.accept(SwipeGate.signature(page.hintLeft, page.hintTop))) {
                    swipeUp(page.window, page.hintText);
                }
                break;
            case BLANK:
                // An unread tree may be hiding player text, so its emptiness proves nothing.
                if (player && !page.truncated && blankSwipes < MAX_BLANK_SWIPES
                        && blankGate.accept(SwipeGate.signature(page.total, page.visible))) {
                    blankSwipes++;
                    swipeUp(page.window, null);
                }
                break;
            default:
                // Text came back, so the page moved on and the next blank page starts afresh.
                blankSwipes = 0;
        }
    }

    /**
     * Reads the tree once. This phone reports nodes lying outside the window as visible,
     * so a node counts as on screen only when its bounds fall inside the window.
     */
    private void walk(AccessibilityNodeInfo node, Page page, boolean diag) {
        if (page.total >= MAX_NODES) {
            page.truncated = true;
            return;
        }
        page.total++;
        if (node.isVisibleToUser()) {
            page.visible++;
            Rect bounds = new Rect();
            node.getBoundsInScreen(bounds);
            boolean onScreen = !bounds.isEmpty() && Rect.intersects(bounds, page.window);
            if (onScreen) {
                read(node.getText(), bounds, page);
                read(node.getContentDescription(), bounds, page);
            }
            if (diag) {
                describe(node, bounds, onScreen, page);
            }
        }
        int childCount = node.getChildCount();
        for (int i = 0; i < childCount; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) {
                continue;
            }
            try {
                walk(child, page, diag);
            } finally {
                child.recycle();
            }
        }
    }

    /** True when a visible node lying inside the window carries the keyword in its text. */
    private static boolean hasOnScreenText(AccessibilityNodeInfo root, Rect window,
                                           String keyword) {
        List<AccessibilityNodeInfo> found = root.findAccessibilityNodeInfosByText(keyword);
        if (found == null) {
            return false;
        }
        boolean present = false;
        try {
            for (AccessibilityNodeInfo node : found) {
                CharSequence text = node.getText();
                if (text != null && text.toString().contains(keyword)
                        && isOnScreen(node, window, null)) {
                    present = true;
                    break;
                }
            }
        } finally {
            recycleAll(found);
        }
        return present;
    }

    /** This phone reports nodes lying outside the window as visible, so the position decides. */
    private static boolean isOnScreen(AccessibilityNodeInfo node, Rect window, Rect boundsOut) {
        if (!node.isVisibleToUser()) {
            return false;
        }
        Rect bounds = boundsOut != null ? boundsOut : new Rect();
        node.getBoundsInScreen(bounds);
        return !bounds.isEmpty() && Rect.intersects(bounds, window);
    }

    private static void recycleAll(List<AccessibilityNodeInfo> nodes) {
        for (AccessibilityNodeInfo node : nodes) {
            node.recycle();
        }
    }

    private static void read(CharSequence text, Rect bounds, Page page) {
        if (text == null || text.length() == 0) {
            return;
        }
        page.texts.add(text.toString());
        if (page.hintText == null && AdDetector.isHintLike(text)) {
            page.hintText = text.toString();
            page.hintLeft = bounds.left;
            page.hintTop = bounds.top;
        }
    }

    private void swipeUp(Rect window, CharSequence hint) {
        Path path = new Path();
        float x = window.centerX();
        path.moveTo(x, window.top + window.height() * SWIPE_START_FRACTION);
        path.lineTo(x, window.top + window.height() * SWIPE_END_FRACTION);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, SWIPE_DURATION_MS))
                .build();
        boolean dispatched = dispatchGesture(gesture, new GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription gestureDescription) {
                Log.i(TAG, "swipe completed");
            }

            @Override
            public void onCancelled(GestureDescription gestureDescription) {
                Log.w(TAG, "swipe cancelled");
            }
        }, null);
        lastSwipeAt = SystemClock.uptimeMillis();
        resetGates();
        Log.i(TAG, "swipe up dispatched=" + dispatched + " hint=" + hint
                + " window=" + window.toShortString());
    }

    private boolean inPlayer() {
        return foregroundActivity != null && foregroundActivity.endsWith(PLAYER_ACTIVITY_SUFFIX);
    }

    private void resetGates() {
        hintGate.reset();
        blankGate.reset();
    }

    private String describe(AdDetector.State state, Page page) {
        String outcome = "state=" + state + " scope=" + (inPlayer() ? "player" : "not-player");
        if (page.read) {
            outcome += " texts=" + page.texts.size() + " nodes=" + page.visible + "/" + page.total;
        } else {
            outcome += " texts=1+ nodes=unread";
        }
        if (state == AdDetector.State.BLANK) {
            outcome += " tries=" + blankSwipes;
        }
        return outcome;
    }

    /** Logs a scan outcome only when it changes, so a steady page never floods the log. */
    private void logScan(String outcome, CharSequence hint) {
        if (outcome.equals(lastLoggedKey)) {
            return;
        }
        lastLoggedKey = outcome;
        Log.i(TAG, outcome + " hint=" + hint + " activity=" + foregroundActivity);
    }

    private void dumpIfDue(Page page) {
        long now = SystemClock.uptimeMillis();
        if (now - lastDumpAt < DUMP_INTERVAL_MS) {
            return;
        }
        lastDumpAt = now;
        String head = "nodes=" + page.visible + "/" + page.total;
        if (page.diag.isEmpty()) {
            Log.i(TAG, "dump 1/1 " + head + " (nothing visible to report)");
            return;
        }
        List<String> chunks = split(page.diag);
        for (int i = 0; i < chunks.size(); i++) {
            Log.i(TAG, "dump " + (i + 1) + "/" + chunks.size() + " " + head + "\n" + chunks.get(i));
        }
    }

    private static List<String> split(List<String> lines) {
        List<String> chunks = new ArrayList<>();
        StringBuilder chunk = new StringBuilder();
        for (String line : lines) {
            if (chunk.length() > 0 && chunk.length() + line.length() + 1 > DUMP_CHUNK_CHARS) {
                chunks.add(chunk.toString());
                chunk.setLength(0);
            }
            chunk.append(line).append('\n');
        }
        if (chunk.length() > 0) {
            chunks.add(chunk.toString());
        }
        return chunks;
    }

    /**
     * Diagnostic line for a visible node: its text, or the fact that it belongs to a
     * self-drawn framework, or its position in the bottom strip where the swipe hint lives.
     * A trailing star marks nodes that lie on screen.
     */
    private static void describe(AccessibilityNodeInfo node, Rect bounds, boolean onScreen,
                                 Page page) {
        String className = String.valueOf(node.getClassName());
        String lower = className.toLowerCase(Locale.ROOT);
        CharSequence text = node.getText();
        CharSequence desc = node.getContentDescription();
        if (!isBlank(text) || !isBlank(desc)) {
            page.diag.add(shortName(className) + " text=" + clip(text) + " desc=" + clip(desc)
                    + " " + bounds + (onScreen ? " *" : ""));
        } else if (lower.contains("lynx") || lower.contains("svg") || lower.contains("surface")
                || lower.contains("texture")) {
            page.diag.add(className + " " + bounds);
        } else if (!bounds.isEmpty()
                && bounds.top >= page.window.top + page.window.height() * DUMP_BOTTOM_FRACTION) {
            page.diag.add(shortName(className) + " " + bounds + (onScreen ? " *" : ""));
        }
    }

    private static String shortName(String className) {
        int dot = className.lastIndexOf('.');
        return dot < 0 ? className : className.substring(dot + 1);
    }

    private static String clip(CharSequence text) {
        if (isBlank(text)) {
            return "-";
        }
        String value = text.toString().replace('\n', ' ');
        return value.length() <= DUMP_TEXT_CHARS ? value : value.substring(0, DUMP_TEXT_CHARS) + "…";
    }

    private static boolean isBlank(CharSequence text) {
        return text == null || text.length() == 0;
    }
}
