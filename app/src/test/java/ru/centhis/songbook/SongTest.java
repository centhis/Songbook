package ru.centhis.songbook;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

import ru.centhis.songbook.data.Song;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class SongTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    private Song load(String... lines) throws IOException {
        File file = folder.newFile();
        Files.write(file.toPath(), Arrays.asList(lines), StandardCharsets.UTF_8);
        return new Song(file.getPath());
    }

    @Test public void readsUniqueChordsInOrderAndKeepsOriginalKey() throws IOException {
        Song song = load("Am  C  Am", "Пробная строка", "Dm", "Припев");
        assertEquals(Arrays.asList("A#m", "C#", "D#m"), song.getChords(1));
        assertEquals(Arrays.asList("Am", "C", "Dm"), song.getChords(0));
    }

    @Test public void preservesSpacingAndClassifiesLines() throws IOException {
        Song song = load("Am    C", "Пробная строка");
        String[][] lines = song.getSongTextWithBreaks(80, 0);
        assertEquals(2, lines.length);
        assertArrayEquals(new String[]{"Am    C", "chord"}, lines[0]);
        assertArrayEquals(new String[]{"Пробная строка", "text"}, lines[1]);
    }

    @Test public void readsSavedTextWithCyrillicAndEmptyLines() throws IOException {
        String[] lines = {"Куплет", "", "Ёж и ёлка"};
        File target = folder.newFile();
        load(lines).saveToFile(lines, target.getPath());
        assertArrayEquals(lines, new Song(target.getPath()).getSongText());
    }
}
