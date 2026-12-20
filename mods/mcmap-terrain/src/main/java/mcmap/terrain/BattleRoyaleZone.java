package mcmap.terrain;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

final class BattleRoyaleZone {
    // Stage sizes are expressed in blocks on the original 384-wide Broville arenas.
    private static final double REFERENCE_WIDTH = 384.0;
    static final int[][] SHRINKS = {{120, 300, 256}, {360, 480, 144}, {540, 660, 80}, {720, 840, 0}};

    static double targetWidth(int initial, int[] stage) {
        return initial * (stage[2] / REFERENCE_WIDTH);
    }

    static double circleWidth(int initial, int seconds) {
        double width = initial;
        for (int[] shrink : SHRINKS) {
            if (seconds < shrink[0]) {
                break;
            }
            double target = targetWidth(initial, shrink);
            double progress = Math.min(1, (seconds - shrink[0]) / (double) (shrink[1] - shrink[0]));
            width += (target - width) * progress;
            if (progress < 1) {
                break;
            }
        }
        return width;
    }

    static List<Vec3> randomCircleCenters(ArenaTerrain.Bounds bounds, int initialWidth, RandomSource random) {
        var centers = new ArrayList<Vec3>();
        var center = new Vec3(bounds.centerX(), 0, bounds.centerZ());
        centers.add(center);
        double width = initialWidth;
        for (int[] shrink : SHRINKS) {
            double target = targetWidth(initialWidth, shrink);
            double margin = (width - target) / 2.0;
            center = center.add((random.nextDouble() * 2 - 1) * margin, 0, (random.nextDouble() * 2 - 1) * margin);
            centers.add(center);
            width = target;
        }
        return List.copyOf(centers);
    }

    // Anchor the last circle on a reachable street, never in the giant trunk.
    static List<Vec3> groundFinal(List<Vec3> original, MapDefinition map, int width) {
        var last = original.get(original.size()-1);
        var anchor = map.markers().stream().map(map::absolute)
            .map(p -> new Vec3(p.getX()+.5,0,p.getZ()+.5))
            .min(java.util.Comparator.comparingDouble(last::distanceToSqr)).orElseThrow();
        var centers = new ArrayList<Vec3>();
        centers.add(original.get(0));
        double previousWidth = width;
        for (int i=0;i<SHRINKS.length;i++) {
            double nextWidth = targetWidth(width,SHRINKS[i]);
            double margin = (previousWidth-nextWidth)/2;
            var previous = centers.get(i);
            var aim = original.get(i+1);
            centers.add(new Vec3(axis(aim.x,previous.x,margin,anchor.x,nextWidth/2),0,
                axis(aim.z,previous.z,margin,anchor.z,nextWidth/2)));
            previousWidth = nextWidth;
        }
        return List.copyOf(centers);
    }

    private static double axis(double aim,double previous,double margin,double anchor,double radius) {
        double low=Math.max(previous-margin,anchor-radius);
        double high=Math.min(previous+margin,anchor+radius);
        return Math.max(low,Math.min(aim,high));
    }

    static Vec3 circleCenterAt(List<Vec3> centers, int seconds) {
        for (int i = 0; i < SHRINKS.length; i++) {
            int[] shrink = SHRINKS[i];
            if (seconds < shrink[1]) {
                double progress = Math.max(0, (seconds - shrink[0]) / (double) (shrink[1] - shrink[0]));
                return centers.get(i).lerp(centers.get(i + 1), progress);
            }
        }
        return centers.get(centers.size() - 1);
    }

}
