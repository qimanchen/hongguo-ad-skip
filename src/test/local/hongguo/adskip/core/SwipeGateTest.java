package local.hongguo.adskip.core;

/** Plain-main test runner: no JUnit dependency, fails on the first broken check. */
public final class SwipeGateTest {

    private static int checks;

    public static void main(String[] args) {
        steadyPage();
        movingPage();
        changingPage();
        System.out.println("SwipeGateTest: " + checks + " checks passed");
    }

    private static void check(boolean condition, String name) {
        checks++;
        if (!condition) {
            throw new AssertionError(name);
        }
    }

    private static void steadyPage() {
        SwipeGate gate = new SwipeGate(3);
        long hint = SwipeGate.signature(286, 2355);
        check(!gate.accept(hint), "first sample");
        check(!gate.accept(hint), "second sample");
        check(gate.accept(hint), "third sample at the same position");
        check(gate.accept(hint), "stays open while the page stays put");
    }

    private static void movingPage() {
        SwipeGate gate = new SwipeGate(3);
        gate.accept(SwipeGate.signature(286, 2355));
        gate.accept(SwipeGate.signature(286, 2355));
        check(!gate.accept(SwipeGate.signature(286, 2300)), "hint moved, the page is sliding");
        check(!gate.accept(SwipeGate.signature(286, 2300)), "starts counting again");
        check(gate.accept(SwipeGate.signature(286, 2300)), "third sample after the move");
    }

    private static void changingPage() {
        SwipeGate gate = new SwipeGate(5);
        for (int i = 0; i < 4; i++) {
            check(!gate.accept(SwipeGate.signature(130, 63)), "blank page sample " + i);
        }
        check(!gate.accept(SwipeGate.signature(158, 67)), "tree shape changed while the page settles");
        check(!gate.accept(SwipeGate.signature(130, 63)), "back to the first shape starts over");
        gate.accept(SwipeGate.signature(130, 63));
        gate.accept(SwipeGate.signature(130, 63));
        gate.accept(SwipeGate.signature(130, 63));
        check(gate.accept(SwipeGate.signature(130, 63)), "fifth sample of a steady blank page");

        gate.reset();
        check(!gate.accept(SwipeGate.signature(130, 63)), "reset after a swipe");

        check(SwipeGate.signature(130, 63) != SwipeGate.signature(158, 67), "counts pack into distinct values");
    }
}
