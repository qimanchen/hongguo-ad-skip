package local.hongguo.adskip.core;

/**
 * Lets a swipe through only after the same signature has been reported for
 * several samples in a row. A page that is still sliding (after a manual swipe,
 * or while an ad leaves) keeps changing its signature, so it can never be
 * swiped a second time.
 */
public final class SwipeGate {

    private final int stableSamples;
    private int samples;
    private long lastSignature = Long.MIN_VALUE;

    public SwipeGate(int stableSamples) {
        this.stableSamples = stableSamples;
    }

    /** Feeds one sample and returns true once the signature has stayed the same long enough. */
    public boolean accept(long signature) {
        if (signature != lastSignature) {
            reset();
            lastSignature = signature;
        }
        samples++;
        return samples >= stableSamples;
    }

    public void reset() {
        samples = 0;
        lastSignature = Long.MIN_VALUE;
    }

    /** Packs two ints, such as a position or a pair of node counts, into one comparable value. */
    public static long signature(int first, int second) {
        return ((long) first << 32) ^ (second & 0xffffffffL);
    }
}
