package app.ringshift.ui;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class FormatTest {
    @Test
    public void duration() {
        assertEquals("—", Format.duration(0));
        assertEquals("0:05", Format.duration(5000));
        assertEquals("1:05", Format.duration(65_000));
        assertEquals("10:00", Format.duration(600_000));
    }

    @Test
    public void size() {
        assertEquals("512 Б", Format.size(512));
        assertEquals("2 КБ", Format.size(2048));
        assertEquals("1.5 МБ", Format.size(1_572_864));
    }

    @Test
    public void formatNames() {
        assertEquals("MP3", Format.format("audio/mpeg"));
        assertEquals("M4A", Format.format("audio/mp4"));
        assertEquals("WAV", Format.format("audio/x-wav"));
        assertEquals("OGG", Format.format("audio/ogg"));
        assertEquals("", Format.format("text/plain"));
        assertEquals("", Format.format(null));
    }
}
