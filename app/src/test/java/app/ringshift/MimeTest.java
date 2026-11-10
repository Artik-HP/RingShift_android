package app.ringshift;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import app.ringshift.system.MediaImporter;

import org.junit.Test;

public class MimeTest {
    @Test
    public void supportedExtensions() {
        assertEquals("audio/mpeg", MediaImporter.mimeForName("song.mp3"));
        assertEquals("audio/mpeg", MediaImporter.mimeForName("SONG.MP3"));
        assertEquals("audio/mp4", MediaImporter.mimeForName("a.m4a"));
        assertEquals("audio/x-wav", MediaImporter.mimeForName("a.wav"));
        assertEquals("audio/ogg", MediaImporter.mimeForName("a.ogg"));
    }

    @Test
    public void unsupportedOrMissingExtensions() {
        assertNull(MediaImporter.mimeForName("a.flac"));
        assertNull(MediaImporter.mimeForName("a.txt"));
        assertNull(MediaImporter.mimeForName("noextension"));
        assertNull(MediaImporter.mimeForName(null));
    }
}
