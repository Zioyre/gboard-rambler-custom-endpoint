package dev.zioyre.ramblercustomendpoint.audio;

/**
 * Silence auto-stop: fires once {@code timeoutMs} of continuous silence follows detected speech,
 * or when nobody spoke at all for {@link #noSpeechTimeoutMs()}. A timeout of 0 disables it.
 *
 * <p>The speech level adapts to the room. {@code VOICE_RECOGNITION} capture has no AGC, so normal
 * speech often sits below −37 dBFS. With a fixed threshold a loud first sentence followed by quieter
 * speech looked like silence, and dictation auto-stopped after the first full stop. The threshold
 * is {@link #MARGIN_LEVELS} above the noise floor (the minimum level over the last
 * {@link #FLOOR_WINDOW_MS}), clamped to [{@link #MIN_SPEECH_LEVEL}, {@code speechLevel}].</p>
 */
public final class SilenceDetector {
    public static final int DEFAULT_SPEECH_LEVEL = 38; // ≈ −37 dBFS on the LevelMeter scale
    public static final int MIN_NO_SPEECH_TIMEOUT_MS = 8000;
    /** Lowest speech threshold, ≈ −48 dBFS. */
    public static final int MIN_SPEECH_LEVEL = 20;
    /** Speech must be this far above the noise floor (15 levels ≈ 9 dB). */
    public static final int MARGIN_LEVELS = 15;
    public static final int FLOOR_WINDOW_MS = 3000;

    private final int[] window = new int[64];
    private int windowSize;
    private int windowPos;
    private int windowFrames;

    private final int timeoutMs;
    private final int speechLevel;
    private boolean heardSpeech;
    private long silenceMs;
    private long totalMs;
    private boolean fired;

    public SilenceDetector(int timeoutMs) {
        this(timeoutMs, DEFAULT_SPEECH_LEVEL);
    }

    public SilenceDetector(int timeoutMs, int speechLevel) {
        this.timeoutMs = Math.max(0, timeoutMs);
        this.speechLevel = speechLevel;
    }

    public boolean isEnabled() {
        return timeoutMs > 0;
    }

    public long noSpeechTimeoutMs() {
        return Math.max(MIN_NO_SPEECH_TIMEOUT_MS, 2L * timeoutMs);
    }

    public boolean heardSpeech() {
        return heardSpeech;
    }

    /** @return true exactly once, on the frame that should trigger an automatic stop. */
    public boolean update(int level, int frameMs) {
        if (!isEnabled() || fired) {
            return false;
        }
        totalMs += frameMs;
        if (level >= threshold(level, frameMs)) {
            heardSpeech = true;
            silenceMs = 0;
            return false;
        }
        silenceMs += frameMs;
        boolean stop = heardSpeech ? silenceMs >= timeoutMs : totalMs >= noSpeechTimeoutMs();
        if (stop) {
            fired = true;
        }
        return stop;
    }

    /** Current speech threshold (after adding {@code level} to the noise-floor window). */
    private int threshold(int level, int frameMs) {
        if (windowFrames == 0) {
            windowFrames = Math.max(1, Math.min(window.length,
                    FLOOR_WINDOW_MS / Math.max(1, frameMs)));
        }
        window[windowPos] = level;
        windowPos = (windowPos + 1) % windowFrames;
        if (windowSize < windowFrames) {
            windowSize++;
        }
        int floor = Integer.MAX_VALUE;
        for (int i = 0; i < windowSize; i++) {
            floor = Math.min(floor, window[i]);
        }
        long adaptive = (long) floor + MARGIN_LEVELS;
        int lowest = Math.min(MIN_SPEECH_LEVEL, speechLevel);
        return (int) Math.max(lowest, Math.min(speechLevel, adaptive));
    }
}
