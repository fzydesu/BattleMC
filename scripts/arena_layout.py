"""Shared spacing rules for BattleMC 160 x 160 arenas."""

# Search nearest first, with a stable tie-break so regeneration reproduces the map.
OFFSETS = sorted((dx*dx + dz*dz, dx, dz) for dx in range(-18, 19) for dz in range(-18, 19))


def street_points(reachable, protected):
    """Choose 12 x 12 accessible loot positions clear of spawns, sites and each other."""
    chosen = []
    for z in range(8, 160, 13):
        for x in range(8, 160, 13):
            for _, dx, dz in OFFSETS:
                u, v = x + dx, z + dz
                if (u, v) not in reachable or min(u, v, 159-u, 159-v) < 3:
                    continue
                if all((u-i)**2 + (v-j)**2 >= 36 for i, j in protected + chosen):
                    chosen.append((u, v))
                    break
            else:
                raise ValueError(f"No accessible pickup close to ({x}, {z})")
    return chosen
