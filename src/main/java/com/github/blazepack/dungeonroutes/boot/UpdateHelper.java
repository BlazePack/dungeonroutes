package com.github.blazepack.dungeonroutes.boot;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Date;
import java.util.Optional;

/**
 * Installs a downloaded update after the game has closed (the running jar is locked on Windows).
 *
 * Runs on its own from a single class file: {@code java -cp <dir> ...UpdateHelper <pid> <oldJar> <newJar>}.
 * Keep it plain Java with only JDK classes, and no lambdas or inner classes.
 *
 * It never leaves two copies of the mod in mods/ (Fabric refuses duplicate mod ids): the new jar is copied
 * as {@code .jar.part}, which Fabric ignores, and only renamed to {@code .jar} after the old jar is gone.
 */
public final class UpdateHelper {
    private UpdateHelper() {
    }

    private static void log(String msg) {
        System.out.println("[" + new Date() + "] " + msg);
        System.out.flush();
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 3) {
            log("usage: UpdateHelper <pid> <oldJar> <newJar>");
            return;
        }
        long pid = Long.parseLong(args[0]);
        Path oldJar = Paths.get(args[1]);
        Path newJar = Paths.get(args[2]);
        log("waiting for the game (pid " + pid + ") to exit, then installing " + newJar.getFileName() + " over " + oldJar.getFileName());

        Optional<ProcessHandle> game = ProcessHandle.of(pid);
        long deadline = System.currentTimeMillis() + 10L * 60L * 1000L;
        while (game.isPresent() && game.get().isAlive() && System.currentTimeMillis() < deadline) {
            Thread.sleep(250);
        }

        Path mods = oldJar.toAbsolutePath().getParent();
        String name = newJar.getFileName().toString();
        Path target = mods.resolve(name);
        Path part = mods.resolve(name + ".part");

        for (int attempt = 1; attempt <= 60; attempt++) {
            try {
                Files.copy(newJar, part, StandardCopyOption.REPLACE_EXISTING);
                Files.deleteIfExists(oldJar);
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
                log("installed " + target);
                try {
                    Files.deleteIfExists(newJar);
                } catch (Exception ignored) {
                    // cleaned up on the next launch
                }
                return;
            } catch (Exception e) {
                log("attempt " + attempt + " failed: " + e);
                if (Files.exists(oldJar)) {
                    try {
                        Files.deleteIfExists(part);
                    } catch (Exception ignored) {
                        // a .part file is ignored by Fabric anyway
                    }
                }
                Thread.sleep(500);
            }
        }
        if (Files.exists(oldJar)) {
            log("gave up; the old jar is still in place. Install " + newJar + " by hand.");
        } else {
            log("gave up after removing the old jar. Copy " + newJar + " into " + mods + " by hand.");
        }
    }
}
