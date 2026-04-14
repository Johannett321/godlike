package com.godlike.save;

import java.io.*;
import java.nio.file.*;

public class SaveSystem {

    private static final Path SAVE_DIR  = Paths.get(System.getProperty("user.home"), ".godlike");
    private static final Path SAVE_FILE = SAVE_DIR.resolve("save.dat");

    public static void save(SaveData data) throws IOException {
        Files.createDirectories(SAVE_DIR);
        try (ObjectOutputStream out = new ObjectOutputStream(
                new BufferedOutputStream(Files.newOutputStream(SAVE_FILE)))) {
            out.writeObject(data);
        }
    }

    public static SaveData load() throws IOException, ClassNotFoundException {
        try (ObjectInputStream in = new ObjectInputStream(
                new BufferedInputStream(Files.newInputStream(SAVE_FILE)))) {
            return (SaveData) in.readObject();
        }
    }

    public static boolean hasSave() {
        return Files.exists(SAVE_FILE);
    }
}
