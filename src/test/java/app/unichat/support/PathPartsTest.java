package app.unichat.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PathPartsTest {
    @Test
    void aNameTakesAnotherExtension() {
        assertEquals("gif.webp", PathParts.withExtension("gif.mp4", "webp"));
        assertEquals("IMG_0448.mp4", PathParts.withExtension("IMG_0448.MOV", "mp4"));
        assertEquals("a.b.jpg", PathParts.withExtension("a.b.png", "jpg"), "only the last one is the extension");
        assertEquals("sin extension.jpg", PathParts.withExtension("sin extension", "jpg"));
    }

    /** A hidden file's dot is its name: ".clip" never becomes ".mp4", one name for every hidden file. */
    @Test
    void aHiddenFilesDotIsItsName() {
        assertEquals(".clip.mp4", PathParts.withExtension(".clip", "mp4"));
        assertEquals(".clip.mp4", PathParts.withExtension(".clip.webm", "mp4"));
    }
}
