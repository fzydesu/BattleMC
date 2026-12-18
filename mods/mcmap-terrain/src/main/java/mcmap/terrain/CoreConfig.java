package mcmap.terrain;

import com.google.gson.Gson;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import net.minecraftforge.fml.loading.FMLPaths;

/** Immutable, persisted with each round. Reload only changes subsequent sessions. */
record CoreConfig(String mode, int countdownSeconds, int disconnectGraceSeconds,
                  int minimumTeams, List<String> teams, Timers timers, boolean ranked) {
    record Timers(int deathmatchSeconds, int scoreLimit, int respawnSeconds,
                  int demolitionSeconds, int objectiveSeconds, int activateSeconds, int cancelSeconds) {
        static final Timers DEFAULT = new Timers(480, 30, 3, 150, 35, 3, 5);
        Timers {
            if (deathmatchSeconds < 10 || deathmatchSeconds > 3600 || scoreLimit < 1 || scoreLimit > 999
                    || respawnSeconds < 1 || respawnSeconds > 60 || respawnSeconds >= deathmatchSeconds
                    || demolitionSeconds < 10 || demolitionSeconds > 1800
                    || objectiveSeconds < 3 || objectiveSeconds > 300
                    || activateSeconds < 1 || activateSeconds >= demolitionSeconds
                    || cancelSeconds < 1 || cancelSeconds >= objectiveSeconds) {
                throw new IllegalArgumentException("Invalid mode timers");
            }
        }
    }

    CoreConfig(String mode, int countdownSeconds, int disconnectGraceSeconds, int minimumTeams, List<String> teams) {
        this(mode, countdownSeconds, disconnectGraceSeconds, minimumTeams, teams, Timers.DEFAULT, false);
    }

    CoreConfig withMode(String id) {
        return new CoreConfig(id, countdownSeconds, disconnectGraceSeconds, minimumTeams, teams, timers, ranked);
    }

    private static final Gson JSON = new Gson();
    static final CoreConfig DEFAULTS = new CoreConfig(ModeRegistry.BATTLE_ROYALE, 5, 60, 2,
        List.of("mcb_red", "mcb_yellow", "mcb_blue", "mcb_green"));

    CoreConfig {
        if (timers == null) timers = Timers.DEFAULT;
        teams = List.copyOf(teams);
        if (!ModeRegistry.supports(mode)) throw new IllegalArgumentException("Unknown mode " + mode);
        if (countdownSeconds < 1 || countdownSeconds > 300 || disconnectGraceSeconds < 1
                || disconnectGraceSeconds > 3600) throw new IllegalArgumentException("Invalid timer");
        if (minimumTeams < 2 || minimumTeams > teams.size() || new HashSet<>(teams).size() != teams.size()
                || !TeamManager.NAMES.keySet().containsAll(teams)) {
            throw new IllegalArgumentException("Invalid team list or minimumTeams");
        }
    }

    int countdownTicks() { return countdownSeconds * 20; }
    int disconnectGraceTicks() { return disconnectGraceSeconds * 20; }

    static Path path() {
        return FMLPaths.CONFIGDIR.get().resolve("mcmap-core.json");
    }

    static CoreConfig read(Path path) throws IOException {
        if (Files.notExists(path)) {
            try (var defaults = CoreConfig.class.getResourceAsStream("/mcmap-core.json")) {
                Files.copy(Objects.requireNonNull(defaults), path);
            }
        }
        return decode(Files.readString(path));
    }

    static CoreConfig decode(String text) {
        return Objects.requireNonNull(JSON.fromJson(text, CoreConfig.class), "Empty config");
    }

    String encode() { return JSON.toJson(this); }
}
