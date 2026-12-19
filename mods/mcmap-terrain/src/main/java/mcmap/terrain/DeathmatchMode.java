package mcmap.terrain;

final class DeathmatchMode extends TeamRound {
    DeathmatchMode(GameSession game) { super(game); }

    @Override boolean respawns() { return true; }
    @Override int duration() { return timers.deathmatchSeconds() * 20; }

    @Override void update(net.minecraft.server.level.ServerLevel level) {
        if (game.testing && remaining() <= 0) {
            game.ticks = 0;
            game.changed();
        }
    }

    int points(String side) {
        int total = 0;
        for (var p : game.participants.values()) if (p.team.equals(side)) total += p.kills;
        return total;
    }

    @Override String title() {
        var text = new StringBuilder("团队死亡竞赛 · 目标 ").append(timers.scoreLimit());
        for (var side : sides) text.append("  ").append(TeamManager.name(side)).append(" ").append(points(side));
        return text.toString();
    }

    @Override public Result result() {
        int best = -1, active = 0;
        String winner = "", last = "";
        for (var side : sides) {
            if (!inPlay(side)) continue;
            active++;
            last = side;
            int score = points(side);
            if (score > best) { best = score; winner = side; }
            else if (score == best) winner = "";
        }
        if (active < 2) return victory(last);
        return best >= timers.scoreLimit() || remaining() <= 0 ? victory(winner) : null;
    }
}
