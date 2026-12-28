package app.unichat.api;

import app.unichat.model.Message;

import java.util.List;

/** GIFs that came as videos: sent on as real GIFs where a video wouldn't play by itself, within these limits. */
@CoreOnly
public interface GifConversion {
    /** {@link #longestSeconds} when any length goes, as Telegram has it. */
    int NO_LIMIT = 0;
    List<Integer> LONGEST_CHOICES = List.of(NO_LIMIT, 10, 15, 30);
    List<Integer> MB_CHOICES = List.of(8, 10, 25, 50);
    List<Integer> SIDE_CHOICES = List.of(320, 480, 640, 720);

    /** Off, with the defaults: until the app sets the real one, and in tests. */
    GifConversion NONE = new GifConversion() {
        @Override public boolean on() { return false; }
        @Override public void setOn(boolean on) { /* kept nowhere */ }
        @Override public int longestSeconds() { return NO_LIMIT; }
        @Override public void setLongestSeconds(int s) { /* kept nowhere */ }
        @Override public int maxMb() { return 10; }
        @Override public void setMaxMb(int mb) { /* kept nowhere */ }
        @Override public int largestSide() { return 720; }
        @Override public void setLargestSide(int px) { /* kept nowhere */ }
        @Override public boolean is(Message m) { return false; }
    };

    boolean on();

    void setOn(boolean on);

    int longestSeconds();

    void setLongestSeconds(int s);

    int maxMb();

    void setMaxMb(int mb);

    int largestSide();

    void setLargestSide(int px);

    /** Whether {@code m} is a GIF that came as a video. */
    boolean is(Message m);
}
